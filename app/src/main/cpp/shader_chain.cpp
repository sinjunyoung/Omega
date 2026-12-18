#include "shader_chain.h"

#include <GLES2/gl2ext.h>

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <cstring>

#include "log.h"

namespace {

constexpr unsigned kMaxSize = 8192;
constexpr int kPreviousNames = 7;

const GLfloat kVertexCoords[16] = {
    0.0f, 0.0f, 0.0f, 1.0f,
    1.0f, 0.0f, 0.0f, 1.0f,
    0.0f, 1.0f, 0.0f, 1.0f,
    1.0f, 1.0f, 0.0f, 1.0f,
};

const GLfloat kTexCoords[16] = {
    0.0f, 0.0f, 0.0f, 0.0f,
    1.0f, 0.0f, 0.0f, 0.0f,
    0.0f, 1.0f, 0.0f, 0.0f,
    1.0f, 1.0f, 0.0f, 0.0f,
};

const GLfloat kMvp[16] = {
    2.0f, 0.0f, 0.0f, 0.0f,
    0.0f, 2.0f, 0.0f, 0.0f,
    0.0f, 0.0f, 1.0f, 0.0f,
    -1.0f, -1.0f, 0.0f, 1.0f,
};

const GLfloat kMvpFlipped[16] = {
    2.0f, 0.0f, 0.0f, 0.0f,
    0.0f, -2.0f, 0.0f, 0.0f,
    0.0f, 0.0f, 1.0f, 0.0f,
    -1.0f, 1.0f, 0.0f, 1.0f,
};

const GLfloat kIdentityTransform[4] = {1.0f, 1.0f, 0.0f, 0.0f};

const char* kSimpleVertex = R"(
attribute vec4 VertexCoord;
attribute vec4 TexCoord;
uniform mat4 MVPMatrix;
uniform vec4 uTexTransform;
varying vec2 vTex;
void main() {
    vTex = TexCoord.xy * uTexTransform.xy + uTexTransform.zw;
    gl_Position = MVPMatrix * VertexCoord;
}
)";

const char* kSimpleFragment = R"(
precision mediump float;
uniform sampler2D Texture;
varying vec2 vTex;
void main() {
    gl_FragColor = texture2D(Texture, vTex);
}
)";

const char* kDefines =
    "#define PARAMETER_UNIFORM\n"
    "#define _HAS_ORIGINALASPECT_UNIFORMS\n"
    "#define _HAS_FRAMETIME_UNIFORMS\n";

std::string shaderLog(GLuint shader) {
    GLint length = 0;
    glGetShaderiv(shader, GL_INFO_LOG_LENGTH, &length);
    std::string log(static_cast<size_t>(std::max(length, 1)), '\0');
    glGetShaderInfoLog(shader, length, nullptr, log.data());
    return log;
}

GLuint compileStage(GLenum type, const std::vector<const char*>& parts, std::string& error) {
    GLuint shader = glCreateShader(type);
    if (shader == 0) {
        error = "glCreateShader failed";
        return 0;
    }
    glShaderSource(shader, static_cast<GLsizei>(parts.size()), parts.data(), nullptr);
    glCompileShader(shader);
    GLint ok = GL_FALSE;
    glGetShaderiv(shader, GL_COMPILE_STATUS, &ok);
    if (ok != GL_TRUE) {
        error = shaderLog(shader);
        glDeleteShader(shader);
        return 0;
    }
    return shader;
}

GLuint linkStages(GLuint vertex, GLuint fragment, std::string& error) {
    GLuint program = glCreateProgram();
    glAttachShader(program, vertex);
    glAttachShader(program, fragment);
    glLinkProgram(program);
    glDeleteShader(vertex);
    glDeleteShader(fragment);
    GLint ok = GL_FALSE;
    glGetProgramiv(program, GL_LINK_STATUS, &ok);
    if (ok != GL_TRUE) {
        GLint length = 0;
        glGetProgramiv(program, GL_INFO_LOG_LENGTH, &length);
        error.assign(static_cast<size_t>(std::max(length, 1)), '\0');
        glGetProgramInfoLog(program, length, nullptr, error.data());
        glDeleteProgram(program);
        return 0;
    }
    return program;
}

GLint wrapMode(int wrap) {
    switch (wrap) {
        case 1: return GL_REPEAT;
        case 2: return GL_MIRRORED_REPEAT;
        default: return GL_CLAMP_TO_EDGE;
    }
}

unsigned clampSize(float value) {
    long rounded = std::lround(value);
    return static_cast<unsigned>(std::clamp<long>(rounded, 1, kMaxSize));
}

}

ShaderChain::~ShaderChain() {
    releaseGl(false);
}

void ShaderChain::configure(std::shared_ptr<const ShaderConfig> config) {
    releaseGl(true);
    config_ = std::move(config);
    failed_ = false;
    error_.clear();
    parameters_.clear();
    if (config_ != nullptr) {
        for (const auto& parameter : config_->parameters) {
            parameters_[parameter.first] = parameter.second;
        }
    }
}

void ShaderChain::setParameter(const std::string& name, float value) {
    parameters_[name] = value;
}

void ShaderChain::releaseGl(bool current) {
    if (current) {
        for (Program& program : programs_) {
            if (program.id != 0) {
                glDeleteProgram(program.id);
            }
        }
        if (prepare_ != 0) {
            glDeleteProgram(prepare_);
        }
        if (blit_ != 0) {
            glDeleteProgram(blit_);
        }
        if (!lutTextures_.empty()) {
            glDeleteTextures(static_cast<GLsizei>(lutTextures_.size()), lutTextures_.data());
        }
        for (OutputState& output : outputs_) {
            for (Target& target : output.history) {
                destroyTarget(target);
            }
            for (Target& target : output.passes) {
                destroyTarget(target);
            }
            destroyTarget(output.feedbackPrevious);
        }
    }
    programs_.clear();
    prepare_ = 0;
    blit_ = 0;
    lutTextures_.clear();
    for (OutputState& output : outputs_) {
        output = OutputState();
    }
    historySize_ = 1;
    built_ = false;
}

GLuint ShaderChain::compileProgram(const std::string& source, const std::string& aliases, int glesMajor) {
    std::string mapped;
    const char* body = source.c_str();
    const char* existing = std::strstr(body, "#version");
    if (existing != nullptr) {
        char* end = nullptr;
        unsigned number = static_cast<unsigned>(std::strtoul(existing + 8, &end, 10));
        body = end;
        const char* extra = "";
        if (glesMajor >= 3) {
            if (number >= 130 && number < 330) {
                number = 300;
                extra = " es";
            } else if (number == 330) {
                number = 310;
                extra = " es";
            } else if (number > 330) {
                number = 320;
                extra = " es";
            } else {
                number = 100;
            }
        } else {
            number = 100;
        }
        mapped = "#version " + std::to_string(number) + extra + "\n";
    }
    std::vector<std::string> versions{mapped};
    if (glesMajor >= 3) {
        versions.push_back(mapped.find(" es") != std::string::npos ? "#version 100\n" : "#version 300 es\n");
    }
    std::string first;
    for (const std::string& version : versions) {
        for (bool precision : {false, true}) {
            std::string error;
            GLuint program = linkProgram(version, aliases, body, precision, error);
            if (program != 0) {
                if (&version != &versions.front() || precision) {
                    LOGI("Shader compiled with fallback (%s precision %d)", version.empty() ? "no version" : version.substr(0, version.size() - 1).c_str(), precision ? 1 : 0);
                }
                return program;
            }
            if (first.empty()) {
                first = error;
            }
        }
    }
    error_ = first;
    return 0;
}

GLuint ShaderChain::linkProgram(const std::string& version, const std::string& aliases, const char* body, bool precision, std::string& error) {
    const char* fragmentPrecision = precision
        ? "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\n"
        : "";
    GLuint vertex = compileStage(GL_VERTEX_SHADER, {version.c_str(), "#define VERTEX\n", kDefines, aliases.c_str(), body}, error);
    if (vertex == 0) {
        error = "vertex: " + error;
        return 0;
    }
    GLuint fragment = compileStage(GL_FRAGMENT_SHADER, {version.c_str(), "#define FRAGMENT\n", kDefines, aliases.c_str(), fragmentPrecision, body}, error);
    if (fragment == 0) {
        glDeleteShader(vertex);
        error = "fragment: " + error;
        return 0;
    }
    GLuint program = linkStages(vertex, fragment, error);
    if (program == 0) {
        error = "link: " + error;
    }
    return program;
}

void ShaderChain::inspect(size_t pass, Program& program) {
    GLuint id = program.id;
    glUseProgram(id);
    auto uniform = [id](const std::string& name) { return glGetUniformLocation(id, name.c_str()); };
    program.texture = uniform("Texture");
    program.mvp = uniform("MVPMatrix");
    program.frameCount = uniform("FrameCount");
    program.frameDirection = uniform("FrameDirection");
    program.outputSize = uniform("OutputSize");
    program.textureSize = uniform("TextureSize");
    program.inputSize = uniform("InputSize");
    program.finalViewportSize = uniform("FinalViewportSize");
    program.originalAspect = uniform("OriginalAspect");
    program.originalAspectRotated = uniform("OriginalAspectRotated");
    program.rotation = uniform("Rotation");
    program.time = uniform("Time");

    GLint count = 0;
    glGetProgramiv(id, GL_ACTIVE_ATTRIBUTES, &count);
    for (GLint i = 0; i < count; ++i) {
        char name[128];
        GLsizei length = 0;
        GLint size = 0;
        GLenum type = 0;
        glGetActiveAttrib(id, static_cast<GLuint>(i), sizeof(name), &length, &size, &type, name);
        GLint location = glGetAttribLocation(id, name);
        if (location < 0) {
            continue;
        }
        std::string attribute(name, static_cast<size_t>(length));
        int kind = 2;
        if (attribute == "VertexCoord") {
            kind = 0;
        } else if (attribute.size() >= 8 && attribute.compare(attribute.size() - 8, 8, "TexCoord") == 0) {
            kind = 1;
        }
        program.attributes.emplace_back(location, kind);
    }

    auto add = [&](const std::string& base, SourceKind kind, int index) {
        Binding binding{kind, index, uniform(base + "Texture"), uniform(base + "TextureSize"), uniform(base + "InputSize")};
        if (binding.texture >= 0 || binding.textureSize >= 0 || binding.inputSize >= 0) {
            program.bindings.push_back(binding);
            if (kind == SourceKind::Previous && binding.texture >= 0) {
                historySize_ = std::max(historySize_, static_cast<size_t>(index) + 2);
            }
        }
    };
    const size_t group = std::min(config_->passes[pass].group, pass);
    const unsigned number = static_cast<unsigned>(pass - group) + 1;
    add("Orig", SourceKind::Original, 0);
    if (number > 1) {
        add("PassPrev" + std::to_string(number), SourceKind::Original, 0);
    }
    for (size_t i = 0; i < pass; ++i) {
        if (i >= group) {
            const unsigned local = static_cast<unsigned>(i - group) + 1;
            add("Pass" + std::to_string(local), SourceKind::Pass, static_cast<int>(i));
            add("PassPrev" + std::to_string(number - local), SourceKind::Pass, static_cast<int>(i));
        }
        const std::string& alias = config_->passes[i].alias;
        if (!alias.empty()) {
            add(alias, SourceKind::Pass, static_cast<int>(i));
        }
    }
    add("Prev", SourceKind::Previous, 0);
    for (int i = 1; i < kPreviousNames; ++i) {
        add("Prev" + std::to_string(i), SourceKind::Previous, i);
    }
    if (config_->feedbackPass >= 0) {
        add("Feedback", SourceKind::Feedback, 0);
    }
    for (size_t i = 0; i < config_->luts.size(); ++i) {
        GLint location = uniform(config_->luts[i].name);
        if (location >= 0) {
            program.bindings.push_back(Binding{SourceKind::Lut, static_cast<int>(i), location, -1, -1});
        }
    }
    for (const auto& parameter : config_->parameters) {
        GLint location = uniform(parameter.first);
        if (location >= 0) {
            program.parameters.emplace_back(location, parameter.first);
        }
    }
}

GLuint ShaderChain::prepareProgram() {
    std::string error;
    GLuint vertex = compileStage(GL_VERTEX_SHADER, {kSimpleVertex}, error);
    if (vertex == 0) {
        error_ = "simple vertex: " + error;
        return 0;
    }
    GLuint fragment = compileStage(GL_FRAGMENT_SHADER, {kSimpleFragment}, error);
    if (fragment == 0) {
        glDeleteShader(vertex);
        error_ = "simple fragment: " + error;
        return 0;
    }
    GLuint program = linkStages(vertex, fragment, error);
    if (program == 0) {
        error_ = "simple link: " + error;
    }
    return program;
}

bool ShaderChain::build(int glesMajor) {
    const char* extensions = reinterpret_cast<const char*>(glGetString(GL_EXTENSIONS));
    std::string list = extensions != nullptr ? extensions : "";
    halfFloat_ = glesMajor >= 3 && (list.find("GL_EXT_color_buffer_half_float") != std::string::npos || list.find("GL_EXT_color_buffer_float") != std::string::npos);
    glesMajor_ = glesMajor;

    std::string aliases;
    for (const auto& pass : config_->passes) {
        if (!pass.alias.empty()) {
            aliases += "#define " + pass.alias + "_ALIAS\n";
        }
    }

    historySize_ = 1;
    programs_.resize(config_->passes.size());
    for (size_t i = 0; i < config_->passes.size(); ++i) {
        programs_[i].id = compileProgram(config_->passes[i].source, aliases, glesMajor);
        if (programs_[i].id == 0) {
            error_ = "pass " + std::to_string(i) + " " + error_;
            LOGE("Shader %s", error_.c_str());
            return false;
        }
        inspect(i, programs_[i]);
    }
    prepare_ = prepareProgram();
    blit_ = prepare_ != 0 ? prepareProgram() : 0;
    if (prepare_ == 0 || blit_ == 0) {
        LOGE("Shader %s", error_.c_str());
        return false;
    }

    lutTextures_.assign(config_->luts.size(), 0);
    if (!lutTextures_.empty()) {
        glGenTextures(static_cast<GLsizei>(lutTextures_.size()), lutTextures_.data());
    }
    glActiveTexture(GL_TEXTURE0);
    glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
    for (size_t i = 0; i < config_->luts.size(); ++i) {
        const ShaderLutConfig& lut = config_->luts[i];
        glBindTexture(GL_TEXTURE_2D, lutTextures_[i]);
        glTexImage2D(GL_TEXTURE_2D, 0, glesMajor >= 3 ? GL_RGBA8 : GL_RGBA, static_cast<GLsizei>(lut.width), static_cast<GLsizei>(lut.height), 0, GL_RGBA, GL_UNSIGNED_BYTE, lut.rgba.data());
        if (lut.mipmap) {
            glGenerateMipmap(GL_TEXTURE_2D);
        }
    }
    glBindTexture(GL_TEXTURE_2D, 0);
    glUseProgram(0);
    built_ = true;
    LOGI("Shader ready: %zu passes, %zu LUTs, history %zu, half float %d", programs_.size(), lutTextures_.size(), historySize_, halfFloat_ ? 1 : 0);
    return true;
}

GLenum ShaderChain::passFormat(size_t pass) const {
    if (glesMajor_ < 3) {
        return GL_RGBA;
    }
    const ShaderPassConfig& config = config_->passes[pass];
    if (config.srgbFramebuffer) {
        return GL_SRGB8_ALPHA8;
    }
    if (config.floatFramebuffer && halfFloat_) {
        return GL_RGBA16F;
    }
    return GL_RGBA8;
}

bool ShaderChain::ensureTarget(Target& target, unsigned width, unsigned height, GLenum format) {
    if (target.texture != 0 && target.width == width && target.height == height && target.format == format) {
        return true;
    }
    if (target.texture == 0) {
        glGenTextures(1, &target.texture);
    }
    if (target.framebuffer == 0) {
        glGenFramebuffers(1, &target.framebuffer);
    }
    GLenum attempt = format;
    for (int round = 0; round < 2; ++round) {
        glBindTexture(GL_TEXTURE_2D, target.texture);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        GLenum type = attempt == GL_RGBA16F ? GL_HALF_FLOAT : GL_UNSIGNED_BYTE;
        glTexImage2D(GL_TEXTURE_2D, 0, static_cast<GLint>(attempt), static_cast<GLsizei>(width), static_cast<GLsizei>(height), 0, GL_RGBA, type, nullptr);
        glBindFramebuffer(GL_FRAMEBUFFER, target.framebuffer);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, target.texture, 0);
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
            target.width = width;
            target.height = height;
            target.format = format;
            return true;
        }
        if (attempt == GL_RGBA || attempt == GL_RGBA8) {
            break;
        }
        attempt = glesMajor_ >= 3 ? GL_RGBA8 : GL_RGBA;
    }
    LOGE("Shader framebuffer %ux%u is incomplete", width, height);
    destroyTarget(target);
    return false;
}

void ShaderChain::destroyTarget(Target& target) {
    if (target.framebuffer != 0) {
        glDeleteFramebuffers(1, &target.framebuffer);
    }
    if (target.texture != 0) {
        glDeleteTextures(1, &target.texture);
    }
    target = Target();
}

void ShaderChain::bindInput(GLuint texture, int filter, int wrap, bool mipmap) {
    glBindTexture(GL_TEXTURE_2D, texture);
    bool linear = filter == 1;
    if (mipmap) {
        glGenerateMipmap(GL_TEXTURE_2D);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, linear ? GL_LINEAR_MIPMAP_LINEAR : GL_NEAREST_MIPMAP_NEAREST);
    } else {
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, linear ? GL_LINEAR : GL_NEAREST);
    }
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, linear ? GL_LINEAR : GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, wrapMode(wrap));
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, wrapMode(wrap));
}

void ShaderChain::drawQuad(const Program& program, bool flip) {
    if (program.mvp >= 0) {
        glUniformMatrix4fv(program.mvp, 1, GL_FALSE, flip ? kMvpFlipped : kMvp);
    }
    for (const auto& attribute : program.attributes) {
        GLuint location = static_cast<GLuint>(attribute.first);
        if (attribute.second == 0) {
            glEnableVertexAttribArray(location);
            glVertexAttribPointer(location, 4, GL_FLOAT, GL_FALSE, 0, kVertexCoords);
        } else if (attribute.second == 1) {
            glEnableVertexAttribArray(location);
            glVertexAttribPointer(location, 4, GL_FLOAT, GL_FALSE, 0, kTexCoords);
        } else {
            glDisableVertexAttribArray(location);
            glVertexAttrib4f(location, 1.0f, 1.0f, 1.0f, 1.0f);
        }
    }
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    for (const auto& attribute : program.attributes) {
        if (attribute.second != 2) {
            glDisableVertexAttribArray(static_cast<GLuint>(attribute.first));
        }
    }
}

int ShaderChain::inputFilter(size_t pass) const {
    if (pass < config_->passes.size()) {
        return config_->passes[pass].filter == 1 ? 1 : 0;
    }
    return config_->finalFilter == 0 ? 0 : 1;
}

bool ShaderChain::rendersToScreen(size_t pass) const {
    if (pass + 1 != config_->passes.size()) {
        return false;
    }
    const ShaderPassConfig& config = config_->passes[pass];
    if (config.scaleTypeX < 0 && config.scaleTypeY < 0) {
        return true;
    }
    return config.scaleTypeX == 1 && config.scaleTypeY == 1 && config.scaleX == 1.0f && config.scaleY == 1.0f;
}

std::pair<unsigned, unsigned> ShaderChain::passSize(size_t pass, unsigned inputWidth, unsigned inputHeight, unsigned viewportWidth, unsigned viewportHeight) const {
    const ShaderPassConfig& config = config_->passes[pass];
    auto axis = [](int type, float scale, unsigned input, unsigned viewport) {
        switch (type) {
            case 1: return clampSize(static_cast<float>(viewport) * scale);
            case 2: return clampSize(scale);
            case 0: return clampSize(static_cast<float>(input) * scale);
            default: return clampSize(static_cast<float>(input));
        }
    };
    return {axis(config.scaleTypeX, config.scaleX, inputWidth, viewportWidth), axis(config.scaleTypeY, config.scaleY, inputHeight, viewportHeight)};
}

bool ShaderChain::draw(int output, const ShaderFrame& frame) {
    if (config_ == nullptr || failed_ || config_->passes.empty() || output < 0 || output >= static_cast<int>(outputs_.size())) {
        return false;
    }
    if (!built_ && !build(frame.glesMajor)) {
        failed_ = true;
        releaseGl(true);
        return false;
    }
    if (frame.glesMajor < 3) {
        glesMajor_ = frame.glesMajor;
    }
    OutputState& state = outputs_[output];
    const bool newFrame = state.lastFrame != frame.frameCount;
    state.lastFrame = frame.frameCount;
    const unsigned sourceWidth = std::max(frame.width, 1u);
    const unsigned sourceHeight = std::max(frame.height, 1u);
    const size_t passes = config_->passes.size();

    if (state.history.size() != historySize_) {
        for (Target& target : state.history) {
            destroyTarget(target);
        }
        state.history.assign(historySize_, Target());
        state.head = 0;
    } else if (newFrame && historySize_ > 1) {
        state.head = (state.head + 1) % historySize_;
    }
    state.passes.resize(passes);
    const int feedback = config_->feedbackPass;
    if (newFrame && feedback >= 0 && feedback < static_cast<int>(passes)) {
        std::swap(state.passes[static_cast<size_t>(feedback)], state.feedbackPrevious);
    }

    Target& original = state.history[state.head];
    if (!ensureTarget(original, sourceWidth, sourceHeight, glesMajor_ >= 3 ? GL_RGBA8 : GL_RGBA)) {
        return false;
    }
    glBindFramebuffer(GL_FRAMEBUFFER, original.framebuffer);
    glViewport(0, 0, static_cast<GLsizei>(sourceWidth), static_cast<GLsizei>(sourceHeight));
    glUseProgram(prepare_);
    glActiveTexture(GL_TEXTURE0);
    if (glesMajor_ >= 3) {
        glBindSampler(0, 0);
    }
    bindInput(frame.texture, 0, 0, false);
    glUniform1i(glGetUniformLocation(prepare_, "Texture"), 0);
    glUniform4fv(glGetUniformLocation(prepare_, "uTexTransform"), 1, frame.transform);
    glUniformMatrix4fv(glGetUniformLocation(prepare_, "MVPMatrix"), 1, GL_FALSE, kMvp);
    GLint prepareVertex = glGetAttribLocation(prepare_, "VertexCoord");
    GLint prepareTex = glGetAttribLocation(prepare_, "TexCoord");
    if (prepareVertex >= 0 && prepareTex >= 0) {
        glEnableVertexAttribArray(static_cast<GLuint>(prepareVertex));
        glEnableVertexAttribArray(static_cast<GLuint>(prepareTex));
        glVertexAttribPointer(static_cast<GLuint>(prepareVertex), 4, GL_FLOAT, GL_FALSE, 0, kVertexCoords);
        glVertexAttribPointer(static_cast<GLuint>(prepareTex), 4, GL_FLOAT, GL_FALSE, 0, kTexCoords);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
        glDisableVertexAttribArray(static_cast<GLuint>(prepareVertex));
        glDisableVertexAttribArray(static_cast<GLuint>(prepareTex));
    }

    GLint maxUnits = 8;
    glGetIntegerv(GL_MAX_TEXTURE_IMAGE_UNITS, &maxUnits);

    GLuint input = original.texture;
    unsigned inputWidth = sourceWidth;
    unsigned inputHeight = sourceHeight;
    const unsigned frameCount = static_cast<unsigned>(frame.frameCount & 0xFFFFFFFFu);

    for (size_t i = 0; i < passes; ++i) {
        const ShaderPassConfig& config = config_->passes[i];
        const Program& program = programs_[i];
        const bool screen = rendersToScreen(i);
        unsigned outputWidth = frame.viewportWidth;
        unsigned outputHeight = frame.viewportHeight;
        if (screen) {
            glBindFramebuffer(GL_FRAMEBUFFER, 0);
        } else {
            auto size = passSize(i, inputWidth, inputHeight, frame.viewportWidth, frame.viewportHeight);
            outputWidth = size.first;
            outputHeight = size.second;
            if (!ensureTarget(state.passes[i], outputWidth, outputHeight, passFormat(i))) {
                return false;
            }
            glBindFramebuffer(GL_FRAMEBUFFER, state.passes[i].framebuffer);
        }
        if (screen) {
            glViewport(frame.viewportX, frame.viewportY, static_cast<GLsizei>(outputWidth), static_cast<GLsizei>(outputHeight));
        } else {
            glViewport(0, 0, static_cast<GLsizei>(outputWidth), static_cast<GLsizei>(outputHeight));
        }
        if (!screen) {
            glClearColor(0.0f, 0.0f, 0.0f, 0.0f);
            glClear(GL_COLOR_BUFFER_BIT);
        }
        glUseProgram(program.id);

        glActiveTexture(GL_TEXTURE0);
        bindInput(input, inputFilter(i), config.wrap, config.mipmapInput);
        if (program.texture >= 0) {
            glUniform1i(program.texture, 0);
        }
        if (program.frameCount >= 0) {
            glUniform1i(program.frameCount, static_cast<GLint>(config.frameCountMod > 0 ? frameCount % config.frameCountMod : frameCount));
        }
        if (program.frameDirection >= 0) {
            glUniform1i(program.frameDirection, 1);
        }
        if (program.outputSize >= 0) {
            glUniform2f(program.outputSize, static_cast<GLfloat>(outputWidth), static_cast<GLfloat>(outputHeight));
        }
        if (program.textureSize >= 0) {
            glUniform2f(program.textureSize, static_cast<GLfloat>(inputWidth), static_cast<GLfloat>(inputHeight));
        }
        if (program.inputSize >= 0) {
            glUniform2f(program.inputSize, static_cast<GLfloat>(inputWidth), static_cast<GLfloat>(inputHeight));
        }
        if (program.finalViewportSize >= 0) {
            glUniform2f(program.finalViewportSize, static_cast<GLfloat>(frame.viewportWidth), static_cast<GLfloat>(frame.viewportHeight));
        }
        if (program.originalAspect >= 0) {
            glUniform1f(program.originalAspect, frame.aspect);
        }
        if (program.originalAspectRotated >= 0) {
            glUniform1f(program.originalAspectRotated, frame.aspect);
        }
        if (program.rotation >= 0) {
            glUniform1i(program.rotation, 0);
        }
        if (program.time >= 0) {
            glUniform1f(program.time, static_cast<GLfloat>(frameCount) / 60.0f);
        }

        GLint unit = 1;
        for (const Binding& binding : program.bindings) {
            GLuint texture = 0;
            unsigned width = 0;
            unsigned height = 0;
            int filter = 0;
            int wrap = 0;
            switch (binding.kind) {
                case SourceKind::Original:
                    texture = original.texture;
                    width = sourceWidth;
                    height = sourceHeight;
                    filter = inputFilter(0);
                    wrap = config_->passes[0].wrap;
                    break;
                case SourceKind::Previous: {
                    size_t slot = (state.head + historySize_ - (static_cast<size_t>(binding.index) + 1) % historySize_) % historySize_;
                    const Target& previous = state.history[slot].texture != 0 ? state.history[slot] : original;
                    texture = previous.texture;
                    width = previous.width;
                    height = previous.height;
                    filter = inputFilter(0);
                    wrap = config_->passes[0].wrap;
                    break;
                }
                case SourceKind::Pass: {
                    const Target& target = state.passes[static_cast<size_t>(binding.index)];
                    texture = target.texture;
                    width = target.width;
                    height = target.height;
                    filter = inputFilter(static_cast<size_t>(binding.index) + 1);
                    size_t next = static_cast<size_t>(binding.index) + 1;
                    wrap = next < passes ? config_->passes[next].wrap : 0;
                    break;
                }
                case SourceKind::Feedback: {
                    const Target& previous = state.feedbackPrevious.texture != 0 ? state.feedbackPrevious : original;
                    texture = previous.texture;
                    width = previous.width;
                    height = previous.height;
                    filter = inputFilter(static_cast<size_t>(feedback) + 1);
                    break;
                }
                case SourceKind::Lut: {
                    const ShaderLutConfig& lut = config_->luts[static_cast<size_t>(binding.index)];
                    texture = lutTextures_[static_cast<size_t>(binding.index)];
                    width = lut.width;
                    height = lut.height;
                    filter = lut.linear ? 1 : 0;
                    wrap = lut.wrap;
                    break;
                }
            }
            if (binding.texture >= 0 && texture != 0 && unit < maxUnits) {
                glActiveTexture(GL_TEXTURE0 + static_cast<GLenum>(unit));
                if (glesMajor_ >= 3) {
                    glBindSampler(static_cast<GLuint>(unit), 0);
                }
                glBindTexture(GL_TEXTURE_2D, texture);
                bool linear = filter == 1;
                bool mipmapped = binding.kind == SourceKind::Lut && config_->luts[static_cast<size_t>(binding.index)].mipmap;
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, mipmapped ? (linear ? GL_LINEAR_MIPMAP_LINEAR : GL_NEAREST_MIPMAP_NEAREST) : (linear ? GL_LINEAR : GL_NEAREST));
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, linear ? GL_LINEAR : GL_NEAREST);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, wrapMode(wrap));
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, wrapMode(wrap));
                glUniform1i(binding.texture, unit);
                ++unit;
            }
            if (binding.textureSize >= 0) {
                glUniform2f(binding.textureSize, static_cast<GLfloat>(width), static_cast<GLfloat>(height));
            }
            if (binding.inputSize >= 0) {
                glUniform2f(binding.inputSize, static_cast<GLfloat>(width), static_cast<GLfloat>(height));
            }
        }
        for (const auto& parameter : program.parameters) {
            auto value = parameters_.find(parameter.second);
            if (value != parameters_.end()) {
                glUniform1f(parameter.first, value->second);
            }
        }

        glActiveTexture(GL_TEXTURE0);
        drawQuad(program, screen);
        for (GLint used = unit - 1; used >= 1; --used) {
            glActiveTexture(GL_TEXTURE0 + static_cast<GLenum>(used));
            glBindTexture(GL_TEXTURE_2D, 0);
        }
        glActiveTexture(GL_TEXTURE0);

        if (!screen) {
            input = state.passes[i].texture;
            inputWidth = state.passes[i].width;
            inputHeight = state.passes[i].height;
        }
    }

    if (!rendersToScreen(passes - 1)) {
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glViewport(frame.viewportX, frame.viewportY, static_cast<GLsizei>(frame.viewportWidth), static_cast<GLsizei>(frame.viewportHeight));
        glUseProgram(blit_);
        glActiveTexture(GL_TEXTURE0);
        bindInput(input, inputFilter(passes), 0, false);
        glUniform1i(glGetUniformLocation(blit_, "Texture"), 0);
        glUniform4fv(glGetUniformLocation(blit_, "uTexTransform"), 1, kIdentityTransform);
        glUniformMatrix4fv(glGetUniformLocation(blit_, "MVPMatrix"), 1, GL_FALSE, kMvpFlipped);
        GLint vertex = glGetAttribLocation(blit_, "VertexCoord");
        GLint tex = glGetAttribLocation(blit_, "TexCoord");
        if (vertex >= 0 && tex >= 0) {
            glEnableVertexAttribArray(static_cast<GLuint>(vertex));
            glEnableVertexAttribArray(static_cast<GLuint>(tex));
            glVertexAttribPointer(static_cast<GLuint>(vertex), 4, GL_FLOAT, GL_FALSE, 0, kVertexCoords);
            glVertexAttribPointer(static_cast<GLuint>(tex), 4, GL_FLOAT, GL_FALSE, 0, kTexCoords);
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
            glDisableVertexAttribArray(static_cast<GLuint>(vertex));
            glDisableVertexAttribArray(static_cast<GLuint>(tex));
        }
    }
    glBindTexture(GL_TEXTURE_2D, 0);
    glUseProgram(0);
    return true;
}
