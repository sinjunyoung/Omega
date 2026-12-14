#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <sstream>
#include <memory>
#include "shader_chain.h"

static std::string slurp(const std::string& p) { std::ifstream f(p, std::ios::binary); std::stringstream s; s << f.rdbuf(); return s.str(); }

int main(int argc, char** argv) {
    if (argc < 4) return 2;
    const char* spec = argv[1];
    const char* out = argv[2];
    int frames = atoi(argv[3]);
    unsigned vw = argc > 4 ? atoi(argv[4]) : 960, vh = argc > 5 ? atoi(argv[5]) : 640;
    auto getDisplay = (PFNEGLGETPLATFORMDISPLAYEXTPROC)eglGetProcAddress("eglGetPlatformDisplayEXT");
    EGLDisplay d = getDisplay(EGL_PLATFORM_SURFACELESS_MESA, EGL_DEFAULT_DISPLAY, nullptr);
    if (!eglInitialize(d, nullptr, nullptr)) { printf("init fail\n"); return 1; }
    EGLint attrs[] = {EGL_RENDERABLE_TYPE, 0x40, EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_NONE};
    EGLConfig cfg; EGLint n = 0;
    if (!eglChooseConfig(d, attrs, &cfg, 1, &n) || n == 0) { printf("config fail\n"); return 1; }
    EGLint pb[] = {EGL_WIDTH, (EGLint)vw, EGL_HEIGHT, (EGLint)vh, EGL_NONE};
    EGLSurface s = eglCreatePbufferSurface(d, cfg, pb);
    eglBindAPI(EGL_OPENGL_ES_API);
    EGLint ca[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    EGLContext c = eglCreateContext(d, cfg, EGL_NO_CONTEXT, ca);
    if (!eglMakeCurrent(d, s, s, c)) { printf("current fail\n"); return 1; }

    auto config = std::make_shared<ShaderConfig>();
    std::ifstream in(spec);
    std::string line;
    while (std::getline(in, line)) {
        std::istringstream ls(line);
        std::string kind; std::getline(ls, kind, '\t');
        if (kind == "pass") {
            ShaderPassConfig p; std::string file, alias; int fb, srgb, mip;
            std::getline(ls, file, '\t');
            ls >> p.filter >> p.scaleTypeX >> p.scaleTypeY >> p.scaleX >> p.scaleY >> p.wrap >> fb >> srgb >> mip >> p.frameCountMod >> alias;
            p.floatFramebuffer = fb; p.srgbFramebuffer = srgb; p.mipmapInput = mip; p.alias = alias == "-" ? "" : alias;
            p.source = slurp(file);
            config->passes.push_back(p);
        } else if (kind == "lut") {
            ShaderLutConfig l; std::string raw; int lin, mip;
            std::getline(ls, l.name, '\t');
            ls >> l.width >> l.height >> lin >> mip >> l.wrap >> raw;
            l.linear = lin; l.mipmap = mip;
            std::string data = slurp(raw); l.rgba.assign(data.begin(), data.end());
            config->luts.push_back(l);
        } else if (kind == "param") {
            std::string name; float v; std::getline(ls, name, '\t'); ls >> v; config->parameters.emplace_back(name, v);
        } else if (kind == "final") { ls >> config->finalFilter; }
        else if (kind == "feedback") { ls >> config->feedbackPass; }
    }

    const unsigned sw = 240, sh = 160;
    std::vector<uint8_t> px(sw * sh * 4);
    for (unsigned y = 0; y < sh; ++y) for (unsigned x = 0; x < sw; ++x) {
        uint8_t* p = &px[(y * sw + x) * 4];
        int bar = x * 3 / sw;
        p[0] = bar == 0 ? 255 : 0; p[1] = bar == 1 ? 255 : 0; p[2] = bar == 2 ? 255 : 0; p[3] = 255;
        if (x > 110 && x < 130 && y > 70 && y < 90) { p[0] = p[1] = p[2] = 255; }
        if (y < 20) { uint8_t g = x * 255 / sw; p[0] = p[1] = p[2] = g; }
    }
    GLuint tex; glGenTextures(1, &tex); glBindTexture(GL_TEXTURE_2D, tex);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, sw, sh, 0, GL_RGBA, GL_UNSIGNED_BYTE, px.data());

    ShaderChain chain;
    chain.configure(config);
    float transform[4] = {1, 1, 0, 0};
    for (int f = 0; f < frames; ++f) {
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glViewport(0, 0, vw, vh);
        glClearColor(0, 0, 0, 1); glClear(GL_COLOR_BUFFER_BIT);
        ShaderFrame frame{tex, sw, sh, transform, vw, vh, (uint64_t)f, (float)vw / vh, 3};
        if (!chain.draw(0, frame)) { printf("FAIL %s\n", chain.error().c_str()); return 3; }
    }
    glFinish();
    std::vector<uint8_t> outpx(vw * vh * 4);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glReadPixels(0, 0, vw, vh, GL_RGBA, GL_UNSIGNED_BYTE, outpx.data());
    FILE* o = fopen(out, "wb");
    fprintf(o, "P6\n%u %u\n255\n", vw, vh);
    for (int y = vh - 1; y >= 0; --y) for (unsigned x = 0; x < vw; ++x) fwrite(&outpx[(y * vw + x) * 4], 1, 3, o);
    fclose(o);
    printf("OK\n");
    return 0;
}
