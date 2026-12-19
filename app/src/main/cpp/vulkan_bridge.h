#pragma once

#include <android/hardware_buffer.h>
#include <media/NdkImageReader.h>
#include "volk.h"

#include <atomic>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>

#include "libretro.h"
#include "libretro_vulkan.h"

class VulkanBridge {
public:
    // Frames in flight: the core renders into sync index i while the GPU may still be working on the
    // other indices, and the host image for index i is what the output draws for that frame.
    static constexpr uint32_t kSlots = 3;

    ~VulkanBridge();

    static void selectDriver(const std::string& directory, const std::string& library, const std::string& hookDirectory, const std::string& tempDirectory);
    static std::string driverInfo();
    // The device's own GPU as the system Vulkan driver reports it: "vendorID|deviceName", or empty.
    static std::string systemGpu();

    void setNegotiation(const retro_hw_render_context_negotiation_interface_vulkan* negotiation);
    bool initialize();
    bool ready() const { return device_ != VK_NULL_HANDLE; }
    const retro_hw_render_interface_vulkan* interface() const { return ready() ? &interface_ : nullptr; }
    // Submits the core's frame and its copy into the host image of the current slot without waiting
    // for the GPU (except on the memory-copy path), then moves on to the next slot, waiting only for
    // the frame that last used it.
    bool copyFrame(unsigned width, unsigned height);
    void destroy();

    // The slot copyFrame writes next / the slot the last frame went to.
    uint32_t writeSlot() const { return current_.load(); }
    uint32_t frameSlot() const { return frameSlot_; }
    // A sync fd signalled when the last frame's copy is done (the caller owns it and closes it), or -1
    // when the copy is already done. A caller that cannot wait on the fd on its GPU calls waitFrame().
    int takeFrameFd();
    void waitFrame();

    bool sharedMemory() const { return slots_[0].hardwareBuffer != nullptr; }
    AHardwareBuffer* hardwareBuffer(uint32_t slot) const { return slots_[slot % kSlots].hardwareBuffer; }
    const std::vector<uint8_t>& pixels() const { return pixels_; }
    unsigned width() const { return targetWidth_; }
    unsigned height() const { return targetHeight_; }
    uint64_t generation() const { return generation_; }

private:
    static void setImage(void* handle, const retro_vulkan_image* image, uint32_t count, const VkSemaphore* semaphores, uint32_t family);
    static uint32_t syncIndex(void* handle);
    static uint32_t syncIndexMask(void* handle);
    static void setCommandBuffers(void* handle, uint32_t count, const VkCommandBuffer* buffers);
    static void waitSyncIndex(void* handle);
    static void lockQueue(void* handle);
    static void unlockQueue(void* handle);
    static void setSignalSemaphore(void* handle, VkSemaphore semaphore);
    static VkInstance wrapInstance(void* opaque, const VkInstanceCreateInfo* info);
    static VkDevice wrapDevice(VkPhysicalDevice gpu, void* opaque, const VkDeviceCreateInfo* info);

    bool createInstance();
    bool createDevice();
    void createSurface();
    void describeDevice();
    struct Slot {
        VkCommandBuffer command = VK_NULL_HANDLE;
        VkFence fence = VK_NULL_HANDLE;
        std::atomic<bool> pending{false};
        VkSemaphore exportSemaphore = VK_NULL_HANDLE;
        AHardwareBuffer* hardwareBuffer = nullptr;
        VkImage image = VK_NULL_HANDLE;
        VkDeviceMemory memory = VK_NULL_HANDLE;
    };

    bool ensureTarget(unsigned width, unsigned height);
    bool createSharedTarget(Slot& slot, unsigned width, unsigned height);
    bool createLocalTarget(unsigned width, unsigned height);
    void destroyTarget();
    void waitSlot(uint32_t index);
    void waitAllSlots();
    void setupSemaphoreExport();
    void closeFrameFd();
    uint32_t memoryType(uint32_t bits, VkMemoryPropertyFlags flags) const;
    bool hasDeviceExtension(const char* name) const;
    bool negotiatesV2() const;

    const retro_hw_render_context_negotiation_interface_vulkan* negotiation_ = nullptr;
    retro_hw_render_interface_vulkan interface_{};

    VkInstance instance_ = VK_NULL_HANDLE;
    VkSurfaceKHR surface_ = VK_NULL_HANDLE;
    AImageReader* surfaceReader_ = nullptr;
    VkPhysicalDevice gpu_ = VK_NULL_HANDLE;
    VkDevice device_ = VK_NULL_HANDLE;
    VkQueue queue_ = VK_NULL_HANDLE;
    uint32_t queueFamily_ = 0;
    bool foreignQueue_ = false;
    bool sharedSupported_ = false;
    std::vector<VkExtensionProperties> deviceExtensions_;
    std::vector<const char*> instanceExtras_;
    std::vector<const char*> deviceExtras_;
    PFN_vkGetAndroidHardwareBufferPropertiesANDROID getBufferProperties_ = nullptr;

    std::mutex queueMutex_;
    VkCommandPool pool_ = VK_NULL_HANDLE;
    Slot slots_[kSlots];
    // Sync index the core renders into: read from the core's own threads too.
    std::atomic<uint32_t> current_{0};
    uint32_t frameSlot_ = 0;
    int frameFd_ = -1;
    PFN_vkGetSemaphoreFdKHR getSemaphoreFd_ = nullptr;
    bool exportSupported_ = false;

    // set_image / set_command_buffers / set_signal_semaphore may come from a core thread other than
    // the one that presents (frames handed over through presentPendingFrame).
    std::mutex frameStateMutex_;
    retro_vulkan_image image_{};
    bool hasImage_ = false;
    std::vector<VkSemaphore> waitSemaphores_;
    std::vector<VkPipelineStageFlags> waitStages_;
    std::vector<VkCommandBuffer> coreCommands_;
    VkSemaphore signalSemaphore_ = VK_NULL_HANDLE;

    bool local_ = false;
    VkBuffer readback_ = VK_NULL_HANDLE;
    VkDeviceMemory readbackMemory_ = VK_NULL_HANDLE;
    void* readbackMapped_ = nullptr;
    std::vector<uint8_t> pixels_;
    unsigned targetWidth_ = 0;
    unsigned targetHeight_ = 0;
    uint64_t generation_ = 0;
};
