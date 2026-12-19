#include "vulkan_bridge.h"

#include <dlfcn.h>
#include <sys/stat.h>
#include <unistd.h>

#include <cstring>

#include "log.h"

#ifdef OMEGA_ADRENOTOOLS
#include <adrenotools/driver.h>
#endif

namespace {

const char* const kSharedExtensions[] = {
    VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME,
    VK_KHR_SAMPLER_YCBCR_CONVERSION_EXTENSION_NAME,
    VK_KHR_EXTERNAL_MEMORY_EXTENSION_NAME,
    VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME,
    VK_KHR_DEDICATED_ALLOCATION_EXTENSION_NAME,
    VK_KHR_GET_MEMORY_REQUIREMENTS_2_EXTENSION_NAME,
    VK_KHR_MAINTENANCE1_EXTENSION_NAME,
    VK_KHR_BIND_MEMORY_2_EXTENSION_NAME,
    // Optional: the frame copy's completion goes to OpenGL as a sync fd instead of a CPU wait.
    VK_KHR_EXTERNAL_SEMAPHORE_EXTENSION_NAME,
    VK_KHR_EXTERNAL_SEMAPHORE_FD_EXTENSION_NAME,
};

const char* const kInstanceExtensions[] = {
    VK_KHR_GET_PHYSICAL_DEVICE_PROPERTIES_2_EXTENSION_NAME,
    VK_KHR_EXTERNAL_MEMORY_CAPABILITIES_EXTENSION_NAME,
    VK_KHR_EXTERNAL_SEMAPHORE_CAPABILITIES_EXTENSION_NAME,
    VK_KHR_SURFACE_EXTENSION_NAME,
    VK_KHR_ANDROID_SURFACE_EXTENSION_NAME,
};

VulkanBridge* self(void* handle) {
    return static_cast<VulkanBridge*>(handle);
}

std::vector<const char*> mergeNames(const char* const* names, uint32_t count, const std::vector<const char*>& extras) {
    std::vector<const char*> merged(names, names + count);
    for (const char* extra : extras) {
        bool present = false;
        for (const char* name : merged) {
            if (std::strcmp(name, extra) == 0) {
                present = true;
                break;
            }
        }
        if (!present) {
            merged.push_back(extra);
        }
    }
    return merged;
}

std::mutex g_loaderMutex;
std::string g_driverDirectory;
std::string g_driverLibrary;
std::string g_hookDirectory;
std::string g_tempDirectory;
std::string g_loadedKey;
std::string g_driverInfo;
void* g_vulkan = nullptr;

bool loadVulkan() {
    std::lock_guard<std::mutex> lock(g_loaderMutex);
    const std::string key = g_driverDirectory + "|" + g_driverLibrary;
    if (g_vulkan != nullptr && key == g_loadedKey) {
        return true;
    }
    void* handle = nullptr;
#ifdef OMEGA_ADRENOTOOLS
    if (!g_driverLibrary.empty() && !g_driverDirectory.empty()) {
        std::string directory = g_driverDirectory.back() == '/' ? g_driverDirectory : g_driverDirectory + "/";
        if (!g_tempDirectory.empty()) {
            mkdir(g_tempDirectory.c_str(), 0700);
        }
        std::string temp = g_tempDirectory.empty() || g_tempDirectory.back() == '/' ? g_tempDirectory : g_tempDirectory + "/";
        handle = adrenotools_open_libvulkan(RTLD_NOW, ADRENOTOOLS_DRIVER_CUSTOM, temp.empty() ? nullptr : temp.c_str(),
                                            g_hookDirectory.c_str(), directory.c_str(), g_driverLibrary.c_str(), nullptr, nullptr);
        if (handle != nullptr) {
            LOGI("Custom Vulkan driver opened: %s%s", directory.c_str(), g_driverLibrary.c_str());
        } else {
            LOGE("Custom Vulkan driver %s could not be opened, using the system driver", g_driverLibrary.c_str());
        }
    }
#else
    if (!g_driverLibrary.empty()) {
        LOGI("Custom Vulkan drivers are not supported on this ABI");
    }
#endif
    if (handle == nullptr) {
        handle = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    }
    if (handle == nullptr) {
        LOGE("libvulkan.so could not be opened: %s", dlerror());
        return false;
    }
    auto getInstanceProcAddr = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(handle, "vkGetInstanceProcAddr"));
    if (getInstanceProcAddr == nullptr) {
        LOGE("vkGetInstanceProcAddr missing");
        return false;
    }
    volkInitializeCustom(getInstanceProcAddr);
    g_vulkan = handle;
    g_loadedKey = key;
    return true;
}

}

void VulkanBridge::selectDriver(const std::string& directory, const std::string& library, const std::string& hookDirectory, const std::string& tempDirectory) {
    std::lock_guard<std::mutex> lock(g_loaderMutex);
    g_driverDirectory = directory;
    g_driverLibrary = library;
    g_hookDirectory = hookDirectory;
    g_tempDirectory = tempDirectory;
}

std::string VulkanBridge::driverInfo() {
    std::lock_guard<std::mutex> lock(g_loaderMutex);
    return g_driverInfo;
}

std::string VulkanBridge::systemGpu() {
    // Its own handle and function pointers, so the loaded driver and volk's table stay as they are.
    void* handle = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (handle == nullptr) {
        return {};
    }
    std::string result;
    auto getInstanceProcAddr = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(handle, "vkGetInstanceProcAddr"));
    auto createInstance = getInstanceProcAddr != nullptr
        ? reinterpret_cast<PFN_vkCreateInstance>(getInstanceProcAddr(VK_NULL_HANDLE, "vkCreateInstance")) : nullptr;
    VkInstance instance = VK_NULL_HANDLE;
    if (createInstance != nullptr) {
        VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
        app.pApplicationName = "Omega GPU probe";
        app.apiVersion = VK_API_VERSION_1_0;
        VkInstanceCreateInfo info{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
        info.pApplicationInfo = &app;
        if (createInstance(&info, nullptr, &instance) != VK_SUCCESS) {
            instance = VK_NULL_HANDLE;
        }
    }
    if (instance != VK_NULL_HANDLE) {
        auto enumerate = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(getInstanceProcAddr(instance, "vkEnumeratePhysicalDevices"));
        auto properties = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(getInstanceProcAddr(instance, "vkGetPhysicalDeviceProperties"));
        auto destroy = reinterpret_cast<PFN_vkDestroyInstance>(getInstanceProcAddr(instance, "vkDestroyInstance"));
        uint32_t count = 1;
        VkPhysicalDevice gpu = VK_NULL_HANDLE;
        if (enumerate != nullptr && properties != nullptr) {
            VkResult status = enumerate(instance, &count, &gpu);
            if ((status == VK_SUCCESS || status == VK_INCOMPLETE) && count > 0 && gpu != VK_NULL_HANDLE) {
                VkPhysicalDeviceProperties props{};
                properties(gpu, &props);
                result = std::to_string(props.vendorID) + "|" + props.deviceName;
                LOGI("System GPU: 0x%x %s", props.vendorID, props.deviceName);
            }
        }
        if (destroy != nullptr) {
            destroy(instance, nullptr);
        }
    }
    dlclose(handle);
    return result;
}

VulkanBridge::~VulkanBridge() {
    destroy();
}

void VulkanBridge::setNegotiation(const retro_hw_render_context_negotiation_interface_vulkan* negotiation) {
    negotiation_ = negotiation;
}

bool VulkanBridge::initialize() {
    if (ready()) {
        return true;
    }
    if (!loadVulkan()) {
        return false;
    }
    if (!createInstance() || !createDevice()) {
        destroy();
        return false;
    }
    VkCommandPoolCreateInfo poolInfo{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
    poolInfo.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
    poolInfo.queueFamilyIndex = queueFamily_;
    if (vkCreateCommandPool(device_, &poolInfo, nullptr, &pool_) != VK_SUCCESS) {
        destroy();
        return false;
    }
    VkCommandBufferAllocateInfo commandInfo{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
    commandInfo.commandPool = pool_;
    commandInfo.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
    commandInfo.commandBufferCount = 1;
    VkFenceCreateInfo fenceInfo{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    for (Slot& slot : slots_) {
        if (vkAllocateCommandBuffers(device_, &commandInfo, &slot.command) != VK_SUCCESS ||
            vkCreateFence(device_, &fenceInfo, nullptr, &slot.fence) != VK_SUCCESS) {
            destroy();
            return false;
        }
        slot.pending = false;
    }
    current_ = 0;
    frameSlot_ = 0;
    setupSemaphoreExport();

    interface_ = {};
    interface_.interface_type = RETRO_HW_RENDER_INTERFACE_VULKAN;
    interface_.interface_version = RETRO_HW_RENDER_INTERFACE_VULKAN_VERSION;
    interface_.handle = this;
    interface_.instance = instance_;
    interface_.gpu = gpu_;
    interface_.device = device_;
    interface_.get_device_proc_addr = vkGetDeviceProcAddr;
    interface_.get_instance_proc_addr = vkGetInstanceProcAddr;
    interface_.queue = queue_;
    interface_.queue_index = queueFamily_;
    interface_.set_image = setImage;
    interface_.get_sync_index = syncIndex;
    interface_.get_sync_index_mask = syncIndexMask;
    interface_.set_command_buffers = setCommandBuffers;
    interface_.wait_sync_index = waitSyncIndex;
    interface_.lock_queue = lockQueue;
    interface_.unlock_queue = unlockQueue;
    interface_.set_signal_semaphore = setSignalSemaphore;
    LOGI("Vulkan ready (queue family %u, shared memory %d, sync fd %d, %u frames in flight)", queueFamily_,
         sharedSupported_ ? 1 : 0, exportSupported_ ? 1 : 0, kSlots);
    return true;
}

bool VulkanBridge::createInstance() {
    VkApplicationInfo fallback{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    fallback.pApplicationName = "Omega";
    fallback.pEngineName = "Omega";
    fallback.apiVersion = VK_API_VERSION_1_1;
    const VkApplicationInfo* requested = negotiation_ != nullptr && negotiation_->get_application_info != nullptr
        ? negotiation_->get_application_info()
        : nullptr;
    VkApplicationInfo application = requested != nullptr ? *requested : fallback;

    uint32_t loaderVersion = VK_API_VERSION_1_0;
    auto enumerateVersion = reinterpret_cast<PFN_vkEnumerateInstanceVersion>(vkGetInstanceProcAddr(VK_NULL_HANDLE, "vkEnumerateInstanceVersion"));
    if (enumerateVersion != nullptr) {
        enumerateVersion(&loaderVersion);
    }
    if (application.apiVersion < VK_API_VERSION_1_1 && loaderVersion >= VK_API_VERSION_1_1) {
        application.apiVersion = VK_API_VERSION_1_1;
    }

    uint32_t count = 0;
    vkEnumerateInstanceExtensionProperties(nullptr, &count, nullptr);
    std::vector<VkExtensionProperties> available(count);
    vkEnumerateInstanceExtensionProperties(nullptr, &count, available.data());
    std::vector<const char*> enabled;
    for (const char* name : kInstanceExtensions) {
        for (const auto& extension : available) {
            if (std::strcmp(extension.extensionName, name) == 0) {
                enabled.push_back(name);
                break;
            }
        }
    }

    if (negotiatesV2() && negotiation_->create_instance != nullptr) {
        instanceExtras_ = enabled;
        instance_ = negotiation_->create_instance(vkGetInstanceProcAddr, &application, wrapInstance, this);
        if (instance_ == VK_NULL_HANDLE) {
            LOGE("Core could not create the Vulkan instance");
            return false;
        }
        volkLoadInstance(instance_);
        return true;
    }

    VkInstanceCreateInfo info{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
    info.pApplicationInfo = &application;
    info.enabledExtensionCount = static_cast<uint32_t>(enabled.size());
    info.ppEnabledExtensionNames = enabled.data();
    VkResult result = vkCreateInstance(&info, nullptr, &instance_);
    if (result != VK_SUCCESS) {
        LOGE("vkCreateInstance failed: %d", result);
        instance_ = VK_NULL_HANDLE;
        return false;
    }
    volkLoadInstance(instance_);
    return true;
}

bool VulkanBridge::negotiatesV2() const {
    return negotiation_ != nullptr && negotiation_->interface_version >= 2;
}

VkInstance VulkanBridge::wrapInstance(void* opaque, const VkInstanceCreateInfo* info) {
    if (info == nullptr) {
        return VK_NULL_HANDLE;
    }
    std::vector<const char*> names = mergeNames(info->ppEnabledExtensionNames, info->enabledExtensionCount, self(opaque)->instanceExtras_);
    VkInstanceCreateInfo merged = *info;
    merged.enabledExtensionCount = static_cast<uint32_t>(names.size());
    merged.ppEnabledExtensionNames = names.data();
    VkInstance instance = VK_NULL_HANDLE;
    VkResult result = vkCreateInstance(&merged, nullptr, &instance);
    if (result != VK_SUCCESS) {
        LOGE("vkCreateInstance for the core failed: %d", result);
        return VK_NULL_HANDLE;
    }
    return instance;
}

VkDevice VulkanBridge::wrapDevice(VkPhysicalDevice gpu, void* opaque, const VkDeviceCreateInfo* info) {
    if (info == nullptr || gpu == VK_NULL_HANDLE) {
        return VK_NULL_HANDLE;
    }
    uint32_t count = 0;
    vkEnumerateDeviceExtensionProperties(gpu, nullptr, &count, nullptr);
    std::vector<VkExtensionProperties> available(count);
    vkEnumerateDeviceExtensionProperties(gpu, nullptr, &count, available.data());
    std::vector<const char*> extras;
    for (const char* name : self(opaque)->deviceExtras_) {
        for (const auto& extension : available) {
            if (std::strcmp(extension.extensionName, name) == 0) {
                extras.push_back(name);
                break;
            }
        }
    }
    std::vector<const char*> names = mergeNames(info->ppEnabledExtensionNames, info->enabledExtensionCount, extras);
    VkDeviceCreateInfo merged = *info;
    merged.enabledExtensionCount = static_cast<uint32_t>(names.size());
    merged.ppEnabledExtensionNames = names.data();
    VkDevice device = VK_NULL_HANDLE;
    VkResult result = vkCreateDevice(gpu, &merged, nullptr, &device);
    if (result != VK_SUCCESS) {
        LOGE("vkCreateDevice for the core failed: %d", result);
        return VK_NULL_HANDLE;
    }
    return device;
}

void VulkanBridge::createSurface() {
    if (surface_ != VK_NULL_HANDLE || vkCreateAndroidSurfaceKHR == nullptr) {
        return;
    }
    if (surfaceReader_ == nullptr && AImageReader_new(640, 480, AIMAGE_FORMAT_RGBA_8888, 2, &surfaceReader_) != AMEDIA_OK) {
        surfaceReader_ = nullptr;
        LOGE("AImageReader_new failed");
        return;
    }
    ANativeWindow* window = nullptr;
    if (AImageReader_getWindow(surfaceReader_, &window) != AMEDIA_OK || window == nullptr) {
        LOGE("AImageReader_getWindow failed");
        return;
    }
    VkAndroidSurfaceCreateInfoKHR info{VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR};
    info.window = window;
    VkResult result = vkCreateAndroidSurfaceKHR(instance_, &info, nullptr, &surface_);
    if (result != VK_SUCCESS) {
        surface_ = VK_NULL_HANDLE;
        LOGE("vkCreateAndroidSurfaceKHR failed: %d", result);
        return;
    }
    LOGI("Vulkan surface for the core created");
}

bool VulkanBridge::createDevice() {
    uint32_t count = 0;
    vkEnumeratePhysicalDevices(instance_, &count, nullptr);
    if (count == 0) {
        LOGE("No Vulkan device");
        return false;
    }
    std::vector<VkPhysicalDevice> devices(count);
    vkEnumeratePhysicalDevices(instance_, &count, devices.data());
    gpu_ = devices[0];
    describeDevice();

    uint32_t extensionCount = 0;
    vkEnumerateDeviceExtensionProperties(gpu_, nullptr, &extensionCount, nullptr);
    deviceExtensions_.resize(extensionCount);
    vkEnumerateDeviceExtensionProperties(gpu_, nullptr, &extensionCount, deviceExtensions_.data());

    sharedSupported_ = true;
    std::vector<const char*> required;
    for (const char* name : kSharedExtensions) {
        if (hasDeviceExtension(name)) {
            required.push_back(name);
        } else if (std::strcmp(name, VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME) == 0 ||
                   std::strcmp(name, VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME) == 0) {
            sharedSupported_ = false;
        }
    }
    if (!sharedSupported_) {
        required.clear();
    }
    foreignQueue_ = sharedSupported_;

    if (negotiatesV2() && negotiation_->create_device2 != nullptr) {
        createSurface();
        deviceExtras_ = required;
        retro_vulkan_context context{};
        bool created = negotiation_->create_device2(&context, instance_, gpu_, surface_, vkGetInstanceProcAddr, wrapDevice, this);
        if (!created) {
            LOGI("Core declined the chosen Vulkan device, letting it choose");
            context = {};
            created = negotiation_->create_device2(&context, instance_, VK_NULL_HANDLE, surface_, vkGetInstanceProcAddr, wrapDevice, this);
        }
        if (!created) {
            LOGE("Core could not create the Vulkan device");
            return false;
        }
        gpu_ = context.gpu != VK_NULL_HANDLE ? context.gpu : gpu_;
        device_ = context.device;
        queue_ = context.queue;
        queueFamily_ = context.queue_family_index;
        LOGI("Vulkan device created by the core (negotiation v2)");
    } else if (negotiation_ != nullptr && negotiation_->create_device != nullptr) {
        createSurface();
        retro_vulkan_context context{};
        if (!negotiation_->create_device(&context, instance_, gpu_, surface_, vkGetInstanceProcAddr,
                                         required.data(), static_cast<unsigned>(required.size()), nullptr, 0, nullptr)) {
            LOGE("Core could not create the Vulkan device");
            return false;
        }
        gpu_ = context.gpu != VK_NULL_HANDLE ? context.gpu : gpu_;
        device_ = context.device;
        queue_ = context.queue;
        queueFamily_ = context.queue_family_index;
    } else {
        uint32_t familyCount = 0;
        vkGetPhysicalDeviceQueueFamilyProperties(gpu_, &familyCount, nullptr);
        std::vector<VkQueueFamilyProperties> families(familyCount);
        vkGetPhysicalDeviceQueueFamilyProperties(gpu_, &familyCount, families.data());
        bool found = false;
        for (uint32_t i = 0; i < familyCount; ++i) {
            if (families[i].queueFlags & VK_QUEUE_GRAPHICS_BIT) {
                queueFamily_ = i;
                found = true;
                break;
            }
        }
        if (!found) {
            LOGE("No Vulkan graphics queue");
            return false;
        }
        float priority = 1.0f;
        VkDeviceQueueCreateInfo queueInfo{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
        queueInfo.queueFamilyIndex = queueFamily_;
        queueInfo.queueCount = 1;
        queueInfo.pQueuePriorities = &priority;
        VkDeviceCreateInfo info{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
        info.queueCreateInfoCount = 1;
        info.pQueueCreateInfos = &queueInfo;
        info.enabledExtensionCount = static_cast<uint32_t>(required.size());
        info.ppEnabledExtensionNames = required.data();
        VkResult result = vkCreateDevice(gpu_, &info, nullptr, &device_);
        if (result != VK_SUCCESS) {
            LOGE("vkCreateDevice failed: %d", result);
            device_ = VK_NULL_HANDLE;
            return false;
        }
        vkGetDeviceQueue(device_, queueFamily_, 0, &queue_);
    }
    if (device_ == VK_NULL_HANDLE || queue_ == VK_NULL_HANDLE) {
        LOGE("Vulkan device or queue missing");
        return false;
    }
    if (sharedSupported_) {
        getBufferProperties_ = reinterpret_cast<PFN_vkGetAndroidHardwareBufferPropertiesANDROID>(
            vkGetDeviceProcAddr(device_, "vkGetAndroidHardwareBufferPropertiesANDROID"));
        sharedSupported_ = getBufferProperties_ != nullptr;
    }
    return true;
}

bool VulkanBridge::hasDeviceExtension(const char* name) const {
    for (const auto& extension : deviceExtensions_) {
        if (std::strcmp(extension.extensionName, name) == 0) {
            return true;
        }
    }
    return false;
}

uint32_t VulkanBridge::memoryType(uint32_t bits, VkMemoryPropertyFlags flags) const {
    VkPhysicalDeviceMemoryProperties properties{};
    vkGetPhysicalDeviceMemoryProperties(gpu_, &properties);
    for (uint32_t i = 0; i < properties.memoryTypeCount; ++i) {
        if ((bits & (1u << i)) != 0 && (properties.memoryTypes[i].propertyFlags & flags) == flags) {
            return i;
        }
    }
    return UINT32_MAX;
}

void VulkanBridge::setupSemaphoreExport() {
    exportSupported_ = false;
    getSemaphoreFd_ = nullptr;
    if (!sharedSupported_ || !hasDeviceExtension(VK_KHR_EXTERNAL_SEMAPHORE_EXTENSION_NAME) ||
        !hasDeviceExtension(VK_KHR_EXTERNAL_SEMAPHORE_FD_EXTENSION_NAME)) {
        return;
    }
    auto properties = reinterpret_cast<PFN_vkGetPhysicalDeviceExternalSemaphoreProperties>(
        vkGetInstanceProcAddr(instance_, "vkGetPhysicalDeviceExternalSemaphoreProperties"));
    if (properties == nullptr) {
        properties = reinterpret_cast<PFN_vkGetPhysicalDeviceExternalSemaphoreProperties>(
            vkGetInstanceProcAddr(instance_, "vkGetPhysicalDeviceExternalSemaphorePropertiesKHR"));
    }
    if (properties == nullptr) {
        return;
    }
    VkPhysicalDeviceExternalSemaphoreInfo info{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_EXTERNAL_SEMAPHORE_INFO};
    info.handleType = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
    VkExternalSemaphoreProperties result{VK_STRUCTURE_TYPE_EXTERNAL_SEMAPHORE_PROPERTIES};
    properties(gpu_, &info, &result);
    if ((result.externalSemaphoreFeatures & VK_EXTERNAL_SEMAPHORE_FEATURE_EXPORTABLE_BIT) == 0) {
        LOGI("Vulkan semaphores cannot be exported as sync fds");
        return;
    }
    getSemaphoreFd_ = reinterpret_cast<PFN_vkGetSemaphoreFdKHR>(vkGetDeviceProcAddr(device_, "vkGetSemaphoreFdKHR"));
    if (getSemaphoreFd_ == nullptr) {
        return;
    }
    VkExportSemaphoreCreateInfo exportInfo{VK_STRUCTURE_TYPE_EXPORT_SEMAPHORE_CREATE_INFO};
    exportInfo.handleTypes = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
    VkSemaphoreCreateInfo semaphoreInfo{VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO};
    semaphoreInfo.pNext = &exportInfo;
    for (Slot& slot : slots_) {
        if (vkCreateSemaphore(device_, &semaphoreInfo, nullptr, &slot.exportSemaphore) != VK_SUCCESS) {
            slot.exportSemaphore = VK_NULL_HANDLE;
            for (Slot& created : slots_) {
                if (created.exportSemaphore != VK_NULL_HANDLE) {
                    vkDestroySemaphore(device_, created.exportSemaphore, nullptr);
                    created.exportSemaphore = VK_NULL_HANDLE;
                }
            }
            LOGI("Exportable Vulkan semaphore could not be created");
            return;
        }
    }
    exportSupported_ = true;
}

void VulkanBridge::waitSlot(uint32_t index) {
    Slot& slot = slots_[index % kSlots];
    if (!slot.pending) {
        return;
    }
    vkWaitForFences(device_, 1, &slot.fence, VK_TRUE, UINT64_MAX);
    vkResetFences(device_, 1, &slot.fence);
    slot.pending = false;
}

void VulkanBridge::waitAllSlots() {
    for (uint32_t i = 0; i < kSlots; ++i) {
        waitSlot(i);
    }
}

void VulkanBridge::closeFrameFd() {
    if (frameFd_ >= 0) {
        close(frameFd_);
        frameFd_ = -1;
    }
}

int VulkanBridge::takeFrameFd() {
    int fd = frameFd_;
    frameFd_ = -1;
    return fd;
}

void VulkanBridge::waitFrame() {
    if (ready()) {
        waitSlot(frameSlot_);
    }
}

bool VulkanBridge::ensureTarget(unsigned width, unsigned height) {
    if (slots_[0].image != VK_NULL_HANDLE && width == targetWidth_ && height == targetHeight_) {
        return true;
    }
    // Frames in flight still copy into the old images.
    waitAllSlots();
    closeFrameFd();
    destroyTarget();
    bool shared = sharedSupported_;
    for (Slot& slot : slots_) {
        if (!shared) {
            break;
        }
        shared = createSharedTarget(slot, width, height);
    }
    if (shared) {
        local_ = false;
        LOGI("Vulkan frame shared through %u hardware buffers (%ux%u)", kSlots, width, height);
    } else {
        destroyTarget();
        if (!createLocalTarget(width, height)) {
            destroyTarget();
            return false;
        }
        local_ = true;
        LOGI("Vulkan frame copied through memory (%ux%u)", width, height);
    }
    targetWidth_ = width;
    targetHeight_ = height;
    ++generation_;
    return true;
}

bool VulkanBridge::createSharedTarget(Slot& slot, unsigned width, unsigned height) {
    AHardwareBuffer_Desc desc{};
    desc.width = width;
    desc.height = height;
    desc.layers = 1;
    desc.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
    desc.usage = AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT;
    if (AHardwareBuffer_allocate(&desc, &slot.hardwareBuffer) != 0) {
        slot.hardwareBuffer = nullptr;
        return false;
    }
    VkAndroidHardwareBufferFormatPropertiesANDROID format{VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_FORMAT_PROPERTIES_ANDROID};
    VkAndroidHardwareBufferPropertiesANDROID properties{VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID};
    properties.pNext = &format;
    if (getBufferProperties_(device_, slot.hardwareBuffer, &properties) != VK_SUCCESS || format.format == VK_FORMAT_UNDEFINED ||
        (format.formatFeatures & VK_FORMAT_FEATURE_BLIT_DST_BIT) == 0) {
        return false;
    }
    VkExternalMemoryImageCreateInfo external{VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO};
    external.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;
    VkImageCreateInfo info{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
    info.pNext = &external;
    info.imageType = VK_IMAGE_TYPE_2D;
    info.format = format.format;
    info.extent = {width, height, 1};
    info.mipLevels = 1;
    info.arrayLayers = 1;
    info.samples = VK_SAMPLE_COUNT_1_BIT;
    info.tiling = VK_IMAGE_TILING_OPTIMAL;
    info.usage = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
    info.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    info.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    if (vkCreateImage(device_, &info, nullptr, &slot.image) != VK_SUCCESS) {
        slot.image = VK_NULL_HANDLE;
        return false;
    }
    VkImportAndroidHardwareBufferInfoANDROID import{VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID};
    import.buffer = slot.hardwareBuffer;
    VkMemoryDedicatedAllocateInfo dedicated{VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO};
    dedicated.pNext = &import;
    dedicated.image = slot.image;
    VkMemoryAllocateInfo allocation{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    allocation.pNext = &dedicated;
    allocation.allocationSize = properties.allocationSize;
    allocation.memoryTypeIndex = memoryType(properties.memoryTypeBits, 0);
    if (allocation.memoryTypeIndex == UINT32_MAX ||
        vkAllocateMemory(device_, &allocation, nullptr, &slot.memory) != VK_SUCCESS) {
        slot.memory = VK_NULL_HANDLE;
        return false;
    }
    return vkBindImageMemory(device_, slot.image, slot.memory, 0) == VK_SUCCESS;
}

bool VulkanBridge::createLocalTarget(unsigned width, unsigned height) {
    // One image is enough: this path waits for every frame before reading it back.
    Slot& slot = slots_[0];
    VkImageCreateInfo info{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
    info.imageType = VK_IMAGE_TYPE_2D;
    info.format = VK_FORMAT_R8G8B8A8_UNORM;
    info.extent = {width, height, 1};
    info.mipLevels = 1;
    info.arrayLayers = 1;
    info.samples = VK_SAMPLE_COUNT_1_BIT;
    info.tiling = VK_IMAGE_TILING_OPTIMAL;
    info.usage = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
    info.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    info.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    if (vkCreateImage(device_, &info, nullptr, &slot.image) != VK_SUCCESS) {
        slot.image = VK_NULL_HANDLE;
        return false;
    }
    VkMemoryRequirements imageRequirements{};
    vkGetImageMemoryRequirements(device_, slot.image, &imageRequirements);
    VkMemoryAllocateInfo imageAllocation{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    imageAllocation.allocationSize = imageRequirements.size;
    imageAllocation.memoryTypeIndex = memoryType(imageRequirements.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
    if (imageAllocation.memoryTypeIndex == UINT32_MAX ||
        vkAllocateMemory(device_, &imageAllocation, nullptr, &slot.memory) != VK_SUCCESS) {
        slot.memory = VK_NULL_HANDLE;
        return false;
    }
    vkBindImageMemory(device_, slot.image, slot.memory, 0);

    VkDeviceSize size = static_cast<VkDeviceSize>(width) * height * 4;
    VkBufferCreateInfo bufferInfo{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
    bufferInfo.size = size;
    bufferInfo.usage = VK_BUFFER_USAGE_TRANSFER_DST_BIT;
    bufferInfo.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    if (vkCreateBuffer(device_, &bufferInfo, nullptr, &readback_) != VK_SUCCESS) {
        readback_ = VK_NULL_HANDLE;
        return false;
    }
    VkMemoryRequirements bufferRequirements{};
    vkGetBufferMemoryRequirements(device_, readback_, &bufferRequirements);
    VkMemoryAllocateInfo bufferAllocation{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    bufferAllocation.allocationSize = bufferRequirements.size;
    bufferAllocation.memoryTypeIndex = memoryType(bufferRequirements.memoryTypeBits,
                                                  VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
    if (bufferAllocation.memoryTypeIndex == UINT32_MAX ||
        vkAllocateMemory(device_, &bufferAllocation, nullptr, &readbackMemory_) != VK_SUCCESS) {
        readbackMemory_ = VK_NULL_HANDLE;
        return false;
    }
    vkBindBufferMemory(device_, readback_, readbackMemory_, 0);
    if (vkMapMemory(device_, readbackMemory_, 0, size, 0, &readbackMapped_) != VK_SUCCESS) {
        readbackMapped_ = nullptr;
        return false;
    }
    pixels_.resize(static_cast<size_t>(size));
    return true;
}

void VulkanBridge::destroyTarget() {
    if (device_ != VK_NULL_HANDLE) {
        if (readbackMapped_ != nullptr) {
            vkUnmapMemory(device_, readbackMemory_);
        }
        if (readback_ != VK_NULL_HANDLE) {
            vkDestroyBuffer(device_, readback_, nullptr);
        }
        if (readbackMemory_ != VK_NULL_HANDLE) {
            vkFreeMemory(device_, readbackMemory_, nullptr);
        }
        for (Slot& slot : slots_) {
            if (slot.image != VK_NULL_HANDLE) {
                vkDestroyImage(device_, slot.image, nullptr);
            }
            if (slot.memory != VK_NULL_HANDLE) {
                vkFreeMemory(device_, slot.memory, nullptr);
            }
        }
    }
    readbackMapped_ = nullptr;
    readback_ = VK_NULL_HANDLE;
    readbackMemory_ = VK_NULL_HANDLE;
    for (Slot& slot : slots_) {
        slot.image = VK_NULL_HANDLE;
        slot.memory = VK_NULL_HANDLE;
        if (slot.hardwareBuffer != nullptr) {
            AHardwareBuffer_release(slot.hardwareBuffer);
            slot.hardwareBuffer = nullptr;
        }
    }
    local_ = false;
    pixels_.clear();
    targetWidth_ = 0;
    targetHeight_ = 0;
}

bool VulkanBridge::copyFrame(unsigned width, unsigned height) {
    closeFrameFd();
    bool hasImage;
    {
        std::lock_guard<std::mutex> lock(frameStateMutex_);
        hasImage = hasImage_;
    }
    if (!ready() || !hasImage || width == 0 || height == 0) {
        static int skipped = 0;
        if (skipped++ < 5) {
            LOGI("Vulkan frame skipped: ready %d image %d size %ux%u", ready() ? 1 : 0, hasImage ? 1 : 0, width, height);
        }
        return false;
    }
    if (!ensureTarget(width, height)) {
        return false;
    }
    retro_vulkan_image image{};
    std::vector<VkSemaphore> waitSemaphores;
    std::vector<VkPipelineStageFlags> waitStages;
    std::vector<VkCommandBuffer> commands;
    VkSemaphore coreSignal = VK_NULL_HANDLE;
    {
        std::lock_guard<std::mutex> lock(frameStateMutex_);
        image = image_;
        waitSemaphores.swap(waitSemaphores_);
        waitStages.swap(waitStages_);
        commands.swap(coreCommands_);
        coreSignal = signalSemaphore_;
        signalSemaphore_ = VK_NULL_HANDLE;
    }

    const uint32_t index = current_.load();
    Slot& slot = slots_[index];
    waitSlot(index);
    const VkImage target = local_ ? slots_[0].image : slot.image;
    const VkCommandBuffer command = slot.command;

    const VkImage source = image.create_info.image;
    VkImageSubresourceRange range = image.create_info.subresourceRange;
    range.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    range.levelCount = 1;
    range.layerCount = 1;
    const VkImageLayout sourceLayout = image.image_layout;

    vkResetCommandBuffer(command, 0);
    VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    vkBeginCommandBuffer(command, &begin);

    VkImageMemoryBarrier before[2]{};
    before[0].sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    before[0].srcAccessMask = VK_ACCESS_MEMORY_WRITE_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_SHADER_WRITE_BIT | VK_ACCESS_TRANSFER_WRITE_BIT;
    before[0].dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
    before[0].oldLayout = sourceLayout;
    before[0].newLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
    before[0].srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    before[0].dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    before[0].image = source;
    before[0].subresourceRange = range;
    before[1].sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    before[1].srcAccessMask = 0;
    before[1].dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
    before[1].oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    before[1].newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    before[1].srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    before[1].dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    before[1].image = target;
    before[1].subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    vkCmdPipelineBarrier(command, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0,
                         0, nullptr, 0, nullptr, 2, before);

    VkImageBlit blit{};
    blit.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, range.baseMipLevel, range.baseArrayLayer, 1};
    blit.srcOffsets[1] = {static_cast<int32_t>(width), static_cast<int32_t>(height), 1};
    blit.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
    blit.dstOffsets[1] = {static_cast<int32_t>(width), static_cast<int32_t>(height), 1};
    vkCmdBlitImage(command, source, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, target, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                   1, &blit, VK_FILTER_NEAREST);

    VkImageMemoryBarrier after[2]{};
    after[0].sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    after[0].srcAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
    after[0].dstAccessMask = VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
    after[0].oldLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
    after[0].newLayout = sourceLayout;
    after[0].srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    after[0].dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    after[0].image = source;
    after[0].subresourceRange = range;
    after[1].sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    after[1].srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
    after[1].image = target;
    after[1].subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    after[1].oldLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    if (!local_) {
        after[1].dstAccessMask = 0;
        after[1].newLayout = VK_IMAGE_LAYOUT_GENERAL;
        after[1].srcQueueFamilyIndex = foreignQueue_ ? queueFamily_ : VK_QUEUE_FAMILY_IGNORED;
        after[1].dstQueueFamilyIndex = foreignQueue_ ? VK_QUEUE_FAMILY_FOREIGN_EXT : VK_QUEUE_FAMILY_IGNORED;
    } else {
        after[1].dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
        after[1].newLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
        after[1].srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        after[1].dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    }
    vkCmdPipelineBarrier(command, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, 0,
                         0, nullptr, 0, nullptr, 2, after);

    if (local_) {
        VkBufferImageCopy copy{};
        copy.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        copy.imageExtent = {width, height, 1};
        vkCmdCopyImageToBuffer(command, target, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, readback_, 1, &copy);
        VkBufferMemoryBarrier host{VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER};
        host.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
        host.dstAccessMask = VK_ACCESS_HOST_READ_BIT;
        host.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        host.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        host.buffer = readback_;
        host.size = VK_WHOLE_SIZE;
        vkCmdPipelineBarrier(command, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_HOST_BIT, 0,
                             0, nullptr, 1, &host, 0, nullptr);
    }
    vkEndCommandBuffer(command);

    commands.push_back(command);
    const bool exporting = !local_ && exportSupported_ && slot.exportSemaphore != VK_NULL_HANDLE;
    VkSemaphore signals[2];
    uint32_t signalCount = 0;
    if (coreSignal != VK_NULL_HANDLE) {
        signals[signalCount++] = coreSignal;
    }
    if (exporting) {
        signals[signalCount++] = slot.exportSemaphore;
    }
    VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};
    submit.waitSemaphoreCount = static_cast<uint32_t>(waitSemaphores.size());
    submit.pWaitSemaphores = waitSemaphores.data();
    submit.pWaitDstStageMask = waitStages.data();
    submit.commandBufferCount = static_cast<uint32_t>(commands.size());
    submit.pCommandBuffers = commands.data();
    submit.signalSemaphoreCount = signalCount;
    submit.pSignalSemaphores = signalCount > 0 ? signals : nullptr;
    VkResult result;
    {
        std::lock_guard<std::mutex> lock(queueMutex_);
        result = vkQueueSubmit(queue_, 1, &submit, slot.fence);
    }
    if (result != VK_SUCCESS) {
        LOGE("vkQueueSubmit failed: %d", result);
        return false;
    }
    slot.pending = true;
    frameSlot_ = index;

    if (local_) {
        waitSlot(index);
        if (readbackMapped_ != nullptr) {
            std::memcpy(pixels_.data(), readbackMapped_, pixels_.size());
        }
    } else if (exporting) {
        VkSemaphoreGetFdInfoKHR fdInfo{VK_STRUCTURE_TYPE_SEMAPHORE_GET_FD_INFO_KHR};
        fdInfo.semaphore = slot.exportSemaphore;
        fdInfo.handleType = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
        int fd = -1;
        VkResult exported = getSemaphoreFd_(device_, &fdInfo, &fd);
        if (exported == VK_SUCCESS) {
            // -1 is a valid answer: the copy has already finished.
            frameFd_ = fd;
        } else {
            // The semaphore stays signalled, so it is not used again: wait on the CPU from now on.
            LOGE("vkGetSemaphoreFdKHR failed: %d, waiting for frames on the CPU", exported);
            exportSupported_ = false;
            waitSlot(index);
        }
    } else {
        waitSlot(index);
    }

    // The next sync index the core renders into must be free: wait only for the frame that used it.
    const uint32_t next = (index + 1) % kSlots;
    waitSlot(next);
    current_.store(next);
    return true;
}

void VulkanBridge::destroy() {
    if (device_ != VK_NULL_HANDLE) {
        {
            std::lock_guard<std::mutex> lock(queueMutex_);
            vkDeviceWaitIdle(device_);
        }
        closeFrameFd();
        destroyTarget();
        for (Slot& slot : slots_) {
            if (slot.fence != VK_NULL_HANDLE) {
                vkDestroyFence(device_, slot.fence, nullptr);
            }
            if (slot.exportSemaphore != VK_NULL_HANDLE) {
                vkDestroySemaphore(device_, slot.exportSemaphore, nullptr);
            }
        }
        if (pool_ != VK_NULL_HANDLE) {
            vkDestroyCommandPool(device_, pool_, nullptr);
        }
        if (negotiation_ != nullptr && negotiation_->destroy_device != nullptr) {
            negotiation_->destroy_device();
        }
        vkDestroyDevice(device_, nullptr);
    }
    closeFrameFd();
    if (surface_ != VK_NULL_HANDLE && instance_ != VK_NULL_HANDLE) {
        vkDestroySurfaceKHR(instance_, surface_, nullptr);
    }
    surface_ = VK_NULL_HANDLE;
    if (surfaceReader_ != nullptr) {
        AImageReader_delete(surfaceReader_);
        surfaceReader_ = nullptr;
    }
    for (Slot& slot : slots_) {
        slot.fence = VK_NULL_HANDLE;
        slot.command = VK_NULL_HANDLE;
        slot.exportSemaphore = VK_NULL_HANDLE;
        slot.pending = false;
    }
    current_ = 0;
    frameSlot_ = 0;
    exportSupported_ = false;
    getSemaphoreFd_ = nullptr;
    pool_ = VK_NULL_HANDLE;
    device_ = VK_NULL_HANDLE;
    queue_ = VK_NULL_HANDLE;
    if (instance_ != VK_NULL_HANDLE) {
        vkDestroyInstance(instance_, nullptr);
        instance_ = VK_NULL_HANDLE;
    }
    gpu_ = VK_NULL_HANDLE;
    {
        std::lock_guard<std::mutex> lock(frameStateMutex_);
        hasImage_ = false;
        waitSemaphores_.clear();
        waitStages_.clear();
        coreCommands_.clear();
        signalSemaphore_ = VK_NULL_HANDLE;
    }
    interface_ = {};
}

void VulkanBridge::setImage(void* handle, const retro_vulkan_image* image, uint32_t count, const VkSemaphore* semaphores, uint32_t) {
    VulkanBridge* bridge = self(handle);
    static int logged = 0;
    if (logged++ < 3) {
        LOGI("Vulkan set_image %p view %p layout %d format %d semaphores %u", image, image != nullptr ? reinterpret_cast<void*>(image->image_view) : nullptr,
             image != nullptr ? static_cast<int>(image->image_layout) : -1, image != nullptr ? static_cast<int>(image->create_info.format) : -1, count);
    }
    std::lock_guard<std::mutex> lock(bridge->frameStateMutex_);
    if (image == nullptr) {
        bridge->hasImage_ = false;
        return;
    }
    bridge->image_ = *image;
    bridge->hasImage_ = true;
    for (uint32_t i = 0; i < count; ++i) {
        bridge->waitSemaphores_.push_back(semaphores[i]);
        bridge->waitStages_.push_back(VK_PIPELINE_STAGE_ALL_COMMANDS_BIT);
    }
}

uint32_t VulkanBridge::syncIndex(void* handle) {
    return self(handle)->current_.load();
}

uint32_t VulkanBridge::syncIndexMask(void*) {
    return (1u << kSlots) - 1;
}

void VulkanBridge::setCommandBuffers(void* handle, uint32_t count, const VkCommandBuffer* buffers) {
    VulkanBridge* bridge = self(handle);
    std::lock_guard<std::mutex> lock(bridge->frameStateMutex_);
    bridge->coreCommands_.assign(buffers, buffers + count);
}

void VulkanBridge::waitSyncIndex(void*) {
    // Nothing to wait for, as in RetroArch: copyFrame waits for a slot's last frame before it hands
    // that sync index out, so the index the core gets is always free.
}

void VulkanBridge::lockQueue(void* handle) {
    self(handle)->queueMutex_.lock();
}

void VulkanBridge::unlockQueue(void* handle) {
    self(handle)->queueMutex_.unlock();
}

void VulkanBridge::setSignalSemaphore(void* handle, VkSemaphore semaphore) {
    VulkanBridge* bridge = self(handle);
    std::lock_guard<std::mutex> lock(bridge->frameStateMutex_);
    bridge->signalSemaphore_ = semaphore;
}

void VulkanBridge::describeDevice() {
    VkPhysicalDeviceProperties properties{};
    vkGetPhysicalDeviceProperties(gpu_, &properties);
    std::string info = properties.deviceName;
    if (vkGetPhysicalDeviceProperties2 != nullptr && properties.apiVersion >= VK_API_VERSION_1_2) {
        VkPhysicalDeviceDriverProperties driver{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DRIVER_PROPERTIES};
        VkPhysicalDeviceProperties2 extended{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2};
        extended.pNext = &driver;
        vkGetPhysicalDeviceProperties2(gpu_, &extended);
        if (driver.driverName[0] != '\0') {
            info += " · ";
            info += driver.driverName;
        }
        if (driver.driverInfo[0] != '\0') {
            info += " ";
            info += driver.driverInfo;
        }
    }
    info += " · Vulkan " + std::to_string(VK_VERSION_MAJOR(properties.apiVersion)) + "." +
        std::to_string(VK_VERSION_MINOR(properties.apiVersion)) + "." + std::to_string(VK_VERSION_PATCH(properties.apiVersion));
    LOGI("Vulkan device: %s", info.c_str());
    std::lock_guard<std::mutex> lock(g_loaderMutex);
    g_driverInfo = info;
}
