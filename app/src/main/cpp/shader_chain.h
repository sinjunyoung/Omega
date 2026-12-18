#pragma once

#include <GLES3/gl3.h>

#include <array>
#include <cstdint>
#include <memory>
#include <string>
#include <unordered_map>
#include <utility>
#include <vector>

struct ShaderPassConfig {
    std::string source;
    int filter = -1;
    int scaleTypeX = -1;
    int scaleTypeY = -1;
    float scaleX = 1.0f;
    float scaleY = 1.0f;
    int wrap = 0;
    bool floatFramebuffer = false;
    bool srgbFramebuffer = false;
    bool mipmapInput = false;
    unsigned frameCountMod = 0;
    size_t group = 0;
    std::string alias;
};

struct ShaderLutConfig {
    std::string name;
    unsigned width = 0;
    unsigned height = 0;
    std::vector<uint8_t> rgba;
    bool linear = false;
    bool mipmap = false;
    int wrap = 0;
};

struct ShaderConfig {
    std::vector<ShaderPassConfig> passes;
    std::vector<ShaderLutConfig> luts;
    std::vector<std::pair<std::string, float>> parameters;
    int finalFilter = -1;
    int feedbackPass = -1;
};

struct ShaderFrame {
    GLuint texture;
    unsigned width;
    unsigned height;
    const float* transform;
    unsigned viewportWidth;
    unsigned viewportHeight;
    uint64_t frameCount;
    float aspect;
    int glesMajor;
    int viewportX = 0;
    int viewportY = 0;
};

class ShaderChain {
public:
    ~ShaderChain();

    void configure(std::shared_ptr<const ShaderConfig> config);
    bool active() const { return config_ != nullptr && !failed_; }
    bool failed() const { return failed_; }
    const std::string& error() const { return error_; }
    void setParameter(const std::string& name, float value);
    void releaseGl(bool current);
    bool draw(int output, const ShaderFrame& frame);

private:
    enum class SourceKind { Original, Previous, Pass, Lut, Feedback };

    struct Binding {
        SourceKind kind;
        int index;
        GLint texture;
        GLint textureSize;
        GLint inputSize;
    };

    struct Program {
        GLuint id = 0;
        GLint texture = -1;
        GLint mvp = -1;
        GLint frameCount = -1;
        GLint frameDirection = -1;
        GLint outputSize = -1;
        GLint textureSize = -1;
        GLint inputSize = -1;
        GLint finalViewportSize = -1;
        GLint originalAspect = -1;
        GLint originalAspectRotated = -1;
        GLint rotation = -1;
        GLint time = -1;
        std::vector<std::pair<GLint, int>> attributes;
        std::vector<Binding> bindings;
        std::vector<std::pair<GLint, std::string>> parameters;
    };

    struct Target {
        GLuint texture = 0;
        GLuint framebuffer = 0;
        unsigned width = 0;
        unsigned height = 0;
        GLenum format = 0;
    };

    struct OutputState {
        std::vector<Target> history;
        size_t head = 0;
        uint64_t lastFrame = UINT64_MAX;
        std::vector<Target> passes;
        Target feedback;
        Target feedbackPrevious;
    };

    bool build(int glesMajor);
    GLuint compileProgram(const std::string& source, const std::string& aliases, int glesMajor);
    GLuint linkProgram(const std::string& version, const std::string& aliases, const char* body, bool precision, std::string& error);
    void inspect(size_t pass, Program& program);
    bool ensureTarget(Target& target, unsigned width, unsigned height, GLenum format);
    void destroyTarget(Target& target);
    void bindInput(GLuint texture, int filter, int wrap, bool mipmap);
    void drawQuad(const Program& program, bool flip);
    GLuint prepareProgram();
    std::pair<unsigned, unsigned> passSize(size_t pass, unsigned inputWidth, unsigned inputHeight, unsigned viewportWidth, unsigned viewportHeight) const;
    bool rendersToScreen(size_t pass) const;
    GLenum passFormat(size_t pass) const;
    int inputFilter(size_t pass) const;

    std::shared_ptr<const ShaderConfig> config_;
    bool built_ = false;
    bool failed_ = false;
    std::string error_;
    std::vector<Program> programs_;
    GLuint prepare_ = 0;
    GLuint blit_ = 0;
    std::vector<GLuint> lutTextures_;
    std::unordered_map<std::string, float> parameters_;
    std::array<OutputState, 2> outputs_;
    size_t historySize_ = 1;
    bool halfFloat_ = false;
    int glesMajor_ = 3;
};
