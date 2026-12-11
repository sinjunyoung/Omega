#pragma once

#include <GPU.h>
#include <GPU3D.h>

#include <memory>

class HalfRateRenderer final : public melonDS::Renderer3D {
public:
    explicit HalfRateRenderer(std::unique_ptr<melonDS::Renderer3D> inner, bool enabled)
        : melonDS::Renderer3D(inner->Accelerated), inner_(std::move(inner)), enabled_(enabled) {}

    void setEnabled(bool enabled) {
        enabled_ = enabled;
        previousSkipped_ = true;
    }

    melonDS::Renderer3D& inner() { return *inner_; }

    void Reset(melonDS::GPU& gpu) override {
        previousSkipped_ = true;
        rendered_ = false;
        inner_->Reset(gpu);
    }

    void VCount144(melonDS::GPU& gpu) override { inner_->VCount144(gpu); }
    void Stop(const melonDS::GPU& gpu) override { inner_->Stop(gpu); }

    void RenderFrame(melonDS::GPU& gpu) override {
        bool capturePending = (gpu.GPU2D_A.CaptureCnt & (1u << 31)) != 0;
        bool skip = enabled_ && rendered_ && !previousSkipped_ && !capturePending;
        previousSkipped_ = skip;
        if (skip) {
            return;
        }
        inner_->RenderFrame(gpu);
        rendered_ = true;
    }

    void RestartFrame(melonDS::GPU& gpu) override { inner_->RestartFrame(gpu); }
    melonDS::u32* GetLine(int line) override { return inner_->GetLine(line); }
    void Blit(const melonDS::GPU& gpu) override { inner_->Blit(gpu); }
    void SetupAccelFrame() override { inner_->SetupAccelFrame(); }
    void PrepareCaptureFrame() override { inner_->PrepareCaptureFrame(); }
    void SetOutputTexture(int buffer, melonDS::u32 texture) override { inner_->SetOutputTexture(buffer, texture); }
    void BindOutputTexture(int buffer) override { inner_->BindOutputTexture(buffer); }
    bool NeedsShaderCompile() override { return inner_->NeedsShaderCompile(); }
    void ShaderCompileStep(int& current, int& count) override { inner_->ShaderCompileStep(current, count); }

private:
    std::unique_ptr<melonDS::Renderer3D> inner_;
    bool enabled_;
    bool previousSkipped_ = true;
    bool rendered_ = false;
};
