#pragma once

#include <android/hardware_buffer.h>
#include <media/NdkImageReader.h>
#include "volk.h"

#include <cstdint>
#include <mutex>
#include <string>
#include <vector>

#include "libretro.h"
#include "libretro_vulkan.h"

class VulkanBridge {
public:
    ~VulkanBridge();

    static void selectDriver(const std::string& directory, const std::string& library, const std::string& hookDirectory, const std::string& tempDirectory);
    static std::string driverInfo();
    // The device's own GPU as the system Vulkan driver reports it: "vendorID|deviceName", or empty.
    static std::string systemGpu();

    void setNegotiation(const retro_hw_render_context_negotiation_interface_vulkan* negotiation);
    bool initialize();
    bool ready() const { return device_ != VK_NULL_HANDLE; }
    const retro_hw_render_interface_vulkan* interface() const { return ready() ? &interface_ : nullptr; }
    bool copyFrame(unsigned width, unsigned height);
    void destroy();

    bool sharedMemory() const { return hardwareBuffer_ != nullptr; }
    AHardwareBuffer* hardwareBuffer() const { return hardwareBuffer_; }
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
    bool ensureTarget(unsigned width, unsigned height);
    bool createSharedTarget(unsigned width, unsigned height);
    bool createLocalTarget(unsigned width, unsigned height);
    void destroyTarget();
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
    VkCommandBuffer command_ = VK_NULL_HANDLE;
    VkFence fence_ = VK_NULL_HANDLE;

    retro_vulkan_image image_{};
    bool hasImage_ = false;
    std::vector<VkSemaphore> waitSemaphores_;
    std::vector<VkPipelineStageFlags> waitStages_;
    std::vector<VkCommandBuffer> coreCommands_;
    VkSemaphore signalSemaphore_ = VK_NULL_HANDLE;

    AHardwareBuffer* hardwareBuffer_ = nullptr;
    VkImage target_ = VK_NULL_HANDLE;
    VkDeviceMemory targetMemory_ = VK_NULL_HANDLE;
    VkBuffer readback_ = VK_NULL_HANDLE;
    VkDeviceMemory readbackMemory_ = VK_NULL_HANDLE;
    void* readbackMapped_ = nullptr;
    std::vector<uint8_t> pixels_;
    unsigned targetWidth_ = 0;
    unsigned targetHeight_ = 0;
    uint64_t generation_ = 0;
};
