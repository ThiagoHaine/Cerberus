#include "vkr_bloodframe.h"

#include <android/hardware_buffer.h>
#include <android/log.h>
#include <dlfcn.h>
#include <unistd.h>
#include <vulkan/vulkan.h>
#include <vulkan/vulkan_android.h>

#include <algorithm>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#define BF_LOGI(...) __android_log_print(ANDROID_LOG_INFO, "VkrBloodframe", __VA_ARGS__)
#define BF_LOGW(...) __android_log_print(ANDROID_LOG_WARN, "VkrBloodframe", __VA_ARGS__)
#define BF_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "VkrBloodframe", __VA_ARGS__)

namespace {

constexpr int32_t VK_FORMAT_R8G8B8A8_UNORM_VALUE = 37;

struct BbLsfgConfig {
    void* vk_get_instance_proc_addr;
    const char* dll_path;
    uint8_t device_uuid[16];
    uint8_t driver_uuid[16];
    float flow_scale;
    int32_t performance;
    int32_t generation_count;
    int32_t shared_format;
    int32_t hdr;
    int32_t fp16;
};

struct BbLsfgConfigV2 {
    uint32_t struct_size;
    uint32_t version;
    int32_t backend;
    int32_t reserved;
    BbLsfgConfig config;
    const char* model_path;
};

struct BbLsfgInfo {
    uint64_t input_ahb_usage;
    uint64_t output_ahb_usage;
    int32_t sync_fd_ok;
    int32_t input_copy;
    int32_t output_copy;
};

struct BbLsfgPresent {
    int32_t out_ready_fd[3];
    int32_t batch_complete_fd;
    int32_t gpu_synced;
};

using FnInitV2 = int (*)(const BbLsfgConfigV2*, BbLsfgInfo*, char*, size_t);
using FnCreateCtx = int (*)(AHardwareBuffer*, AHardwareBuffer*, AHardwareBuffer* const*, uint32_t,
                            uint32_t, uint32_t, int32_t, char*, size_t);
using FnPresent = int (*)(int, int, uint32_t, BbLsfgPresent*, char*, size_t);
using FnWait = int (*)(int, uint64_t);
using FnDestroyCtx = void (*)(int);
using FnShutdown = void (*)();
using FnDiagnostics = int (*)(char*, size_t);
using FnBackend = int (*)();

struct AhbImage {
    AHardwareBuffer* ahb = nullptr;
    VkImage image = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
};

uint32_t findMemType(VkPhysicalDevice phys, uint32_t bits, VkMemoryPropertyFlags props) {
    VkPhysicalDeviceMemoryProperties mp{};
    vkGetPhysicalDeviceMemoryProperties(phys, &mp);
    for (uint32_t i = 0; i < mp.memoryTypeCount; i++) {
        if ((bits & (1u << i)) && (mp.memoryTypes[i].propertyFlags & props) == props) return i;
    }
    for (uint32_t i = 0; i < mp.memoryTypeCount; i++) {
        if (bits & (1u << i)) return i;
    }
    return 0;
}

bool importAhb(VkDevice device, VkPhysicalDevice phys, AHardwareBuffer* ahb, AhbImage& out,
               VkImageUsageFlags usage) {
    auto getProps = reinterpret_cast<PFN_vkGetAndroidHardwareBufferPropertiesANDROID>(
        vkGetDeviceProcAddr(device, "vkGetAndroidHardwareBufferPropertiesANDROID"));
    if (!getProps) return false;

    VkAndroidHardwareBufferFormatPropertiesANDROID fmtP{};
    fmtP.sType = VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_FORMAT_PROPERTIES_ANDROID;
    VkAndroidHardwareBufferPropertiesANDROID props{};
    props.sType = VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID;
    props.pNext = &fmtP;
    if (getProps(device, ahb, &props) != VK_SUCCESS) return false;

    AHardwareBuffer_Desc desc{};
    AHardwareBuffer_describe(ahb, &desc);

    VkExternalMemoryImageCreateInfo emi{};
    emi.sType = VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO;
    emi.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;

    VkImageCreateInfo ii{};
    ii.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
    ii.pNext = &emi;
    ii.imageType = VK_IMAGE_TYPE_2D;
    ii.format = VK_FORMAT_R8G8B8A8_UNORM;
    ii.extent = {desc.width, desc.height, 1};
    ii.mipLevels = 1;
    ii.arrayLayers = 1;
    ii.samples = VK_SAMPLE_COUNT_1_BIT;
    ii.tiling = VK_IMAGE_TILING_OPTIMAL;
    ii.usage = usage;
    ii.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    ii.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    if (vkCreateImage(device, &ii, nullptr, &out.image) != VK_SUCCESS) return false;

    VkImportAndroidHardwareBufferInfoANDROID imp{};
    imp.sType = VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID;
    imp.buffer = ahb;

    VkMemoryDedicatedAllocateInfo ded{};
    ded.sType = VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO;
    ded.pNext = &imp;
    ded.image = out.image;

    VkMemoryAllocateInfo mai{};
    mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
    mai.pNext = &ded;
    mai.allocationSize = props.allocationSize;
    mai.memoryTypeIndex = findMemType(phys, props.memoryTypeBits, 0);
    if (vkAllocateMemory(device, &mai, nullptr, &out.memory) != VK_SUCCESS) {
        vkDestroyImage(device, out.image, nullptr);
        out.image = VK_NULL_HANDLE;
        return false;
    }
    vkBindImageMemory(device, out.image, out.memory, 0);
    out.ahb = ahb;
    return true;
}

void destroyAhbImage(VkDevice device, AhbImage& img) {
    if (img.image) vkDestroyImage(device, img.image, nullptr);
    if (img.memory) vkFreeMemory(device, img.memory, nullptr);
    if (img.ahb) AHardwareBuffer_release(img.ahb);
    img = {};
}

void transition(VkCommandBuffer cmd, VkImage image, VkImageLayout oldL, VkImageLayout newL,
                VkAccessFlags srcA, VkAccessFlags dstA, VkPipelineStageFlags srcS,
                VkPipelineStageFlags dstS) {
    VkImageMemoryBarrier b{};
    b.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    b.srcAccessMask = srcA;
    b.dstAccessMask = dstA;
    b.oldLayout = oldL;
    b.newLayout = newL;
    b.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.image = image;
    b.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    b.subresourceRange.levelCount = 1;
    b.subresourceRange.layerCount = 1;
    vkCmdPipelineBarrier(cmd, srcS, dstS, 0, 0, nullptr, 0, nullptr, 1, &b);
}

void blitImage(VkCommandBuffer cmd, VkImage src, VkImageLayout srcLayout, VkImage dst,
               VkImageLayout dstLayout, uint32_t w, uint32_t h) {
    VkImageBlit blit{};
    blit.srcSubresource.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    blit.srcSubresource.layerCount = 1;
    blit.srcOffsets[1] = {(int32_t)w, (int32_t)h, 1};
    blit.dstSubresource.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    blit.dstSubresource.layerCount = 1;
    blit.dstOffsets[1] = {(int32_t)w, (int32_t)h, 1};
    vkCmdBlitImage(cmd, src, srcLayout, dst, dstLayout, 1, &blit, VK_FILTER_NEAREST);
}

}  // namespace

struct VkrBloodframe {
    void* lib = nullptr;
    FnInitV2 init_v2 = nullptr;
    FnCreateCtx create_ctx = nullptr;
    FnPresent present = nullptr;
    FnWait wait = nullptr;
    FnDestroyCtx destroy_ctx = nullptr;
    FnShutdown shutdown = nullptr;
    FnDiagnostics diagnostics = nullptr;
    FnBackend backend = nullptr;

    VkInstance instance = VK_NULL_HANDLE;
    VkDevice device = VK_NULL_HANDLE;
    VkPhysicalDevice physical = VK_NULL_HANDLE;
    PFN_vkGetInstanceProcAddr gipa = nullptr;

    std::string model_path;
    std::string diag_line;
    BbLsfgInfo info{};

    uint32_t multiplier = 2;
    float flow_scale = 0.8f;
    bool performance = true;
    bool initialized = false;

    uint32_t width = 0;
    uint32_t height = 0;
    int ctx = -1;
    uint32_t toggle = 0;

    AhbImage inputs[2]{};
    AhbImage outputs[VKR_BF_MAX_GENERATIONS]{};
    uint32_t out_count = 0;

    std::mutex mutex;
};

static bool loadSymbols(VkrBloodframe* bf) {
    bf->init_v2 = reinterpret_cast<FnInitV2>(dlsym(bf->lib, "bb_lsfg_init_v2"));
    bf->create_ctx = reinterpret_cast<FnCreateCtx>(dlsym(bf->lib, "bb_lsfg_create_context"));
    bf->present = reinterpret_cast<FnPresent>(dlsym(bf->lib, "bb_lsfg_present"));
    bf->wait = reinterpret_cast<FnWait>(dlsym(bf->lib, "bb_lsfg_wait"));
    bf->destroy_ctx = reinterpret_cast<FnDestroyCtx>(dlsym(bf->lib, "bb_lsfg_destroy_context"));
    bf->shutdown = reinterpret_cast<FnShutdown>(dlsym(bf->lib, "bb_lsfg_shutdown"));
    bf->diagnostics = reinterpret_cast<FnDiagnostics>(dlsym(bf->lib, "bb_lsfg_diagnostics"));
    bf->backend = reinterpret_cast<FnBackend>(dlsym(bf->lib, "bb_lsfg_backend"));
    return bf->init_v2 && bf->create_ctx && bf->present && bf->wait && bf->destroy_ctx && bf->shutdown;
}

static bool fillDeviceUuids(VkrBloodframe* bf, uint8_t device_uuid[16], uint8_t driver_uuid[16]) {
    auto getProps2 = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties2>(
        bf->gipa(bf->instance, "vkGetPhysicalDeviceProperties2"));
    if (!getProps2) {
        getProps2 = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties2>(
            bf->gipa(bf->instance, "vkGetPhysicalDeviceProperties2KHR"));
    }
    if (!getProps2) {
        memset(device_uuid, 0, 16);
        memset(driver_uuid, 0, 16);
        return false;
    }
    VkPhysicalDeviceIDProperties idProps{};
    idProps.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_ID_PROPERTIES;
    VkPhysicalDeviceProperties2 props2{};
    props2.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2;
    props2.pNext = &idProps;
    getProps2(bf->physical, &props2);
    memcpy(device_uuid, idProps.deviceUUID, 16);
    memcpy(driver_uuid, idProps.driverUUID, 16);
    return true;
}

static bool initRuntime(VkrBloodframe* bf) {
    if (bf->initialized) return true;
    BbLsfgConfigV2 v2{};
    v2.struct_size = sizeof(v2);
    v2.version = 2;
    v2.backend = 1;  // BB_LSFG_BACKEND_MAKO_EXPERIMENTAL
    v2.config.vk_get_instance_proc_addr = reinterpret_cast<void*>(bf->gipa);
    v2.config.dll_path = nullptr;
    fillDeviceUuids(bf, v2.config.device_uuid, v2.config.driver_uuid);
    v2.config.flow_scale = bf->flow_scale;
    v2.config.performance = bf->performance ? 1 : 0;
    v2.config.generation_count = (int32_t)std::clamp(bf->multiplier, 2u, 4u) - 1;
    v2.config.shared_format = VK_FORMAT_R8G8B8A8_UNORM_VALUE;
    v2.config.hdr = 0;
    v2.config.fp16 = 1;
    v2.model_path = bf->model_path.c_str();

    char err[1024]{};
    if (bf->init_v2(&v2, &bf->info, err, sizeof(err)) != 0) {
        BF_LOGE("bb_lsfg_init_v2 failed: %s", err);
        return false;
    }
    bf->initialized = true;
    if (bf->diagnostics) {
        char buf[512]{};
        if (bf->diagnostics(buf, sizeof(buf)) == 0) {
            bf->diag_line = buf;
            BF_LOGI("%s", buf);
        }
    }
    BF_LOGI("MAKO BloodFrame ready model=%s gens=%d inUsage=0x%llx outUsage=0x%llx",
            bf->model_path.c_str(), v2.config.generation_count,
            (unsigned long long)bf->info.input_ahb_usage,
            (unsigned long long)bf->info.output_ahb_usage);
    return true;
}

VkrBloodframe* vkr_bf_create(VkInstance instance, VkDevice device, VkPhysicalDevice physical_device,
                             PFN_vkGetInstanceProcAddr gipa, const char* native_lib_dir,
                             const char* model_path) {
    if (!instance || !device || !physical_device || !gipa || !model_path || !*model_path) return nullptr;

    auto* bf = new VkrBloodframe();
    bf->instance = instance;
    bf->device = device;
    bf->physical = physical_device;
    bf->gipa = gipa;
    bf->model_path = model_path;

    std::string libPath = "libbloodframe.so";
    if (native_lib_dir && *native_lib_dir) {
        libPath = std::string(native_lib_dir) + "/libbloodframe.so";
    }
    bf->lib = dlopen(libPath.c_str(), RTLD_NOW);
    if (!bf->lib) {
        bf->lib = dlopen("libbloodframe.so", RTLD_NOW);
    }
    if (!bf->lib) {
        BF_LOGE("dlopen libbloodframe.so failed: %s", dlerror());
        delete bf;
        return nullptr;
    }
    if (!loadSymbols(bf)) {
        BF_LOGE("BloodFrame symbols missing");
        dlclose(bf->lib);
        delete bf;
        return nullptr;
    }
    if (!initRuntime(bf)) {
        dlclose(bf->lib);
        delete bf;
        return nullptr;
    }
    return bf;
}

static void forgetUnlocked(VkrBloodframe* bf) {
    if (!bf) return;
    if (bf->ctx >= 0 && bf->destroy_ctx) {
        bf->destroy_ctx(bf->ctx);
        bf->ctx = -1;
    }
    for (auto& in : bf->inputs) destroyAhbImage(bf->device, in);
    for (uint32_t i = 0; i < VKR_BF_MAX_GENERATIONS; i++) destroyAhbImage(bf->device, bf->outputs[i]);
    bf->out_count = 0;
    bf->width = bf->height = 0;
    bf->toggle = 0;
}

void vkr_bf_forget(VkrBloodframe* bf) {
    if (!bf) return;
    std::lock_guard<std::mutex> lock(bf->mutex);
    forgetUnlocked(bf);
}

void vkr_bf_destroy(VkrBloodframe* bf) {
    if (!bf) return;
    {
        std::lock_guard<std::mutex> lock(bf->mutex);
        forgetUnlocked(bf);
        if (bf->initialized && bf->shutdown) bf->shutdown();
        bf->initialized = false;
    }
    if (bf->lib) dlclose(bf->lib);
    delete bf;
}

void vkr_bf_configure(VkrBloodframe* bf, uint32_t multiplier, float flow_scale, bool performance) {
    if (!bf) return;
    std::lock_guard<std::mutex> lock(bf->mutex);
    const uint32_t prevMult = bf->multiplier;
    const float prevFlow = bf->flow_scale;
    const bool prevPerf = bf->performance;
    bf->multiplier = multiplier < 2 ? 2u : (multiplier > 4 ? 4u : multiplier);
    bf->flow_scale = std::clamp(flow_scale, 0.25f, 1.0f);
    bf->performance = performance;
    // BloodFrame takes these at init; recreate runtime when they change.
    if (bf->initialized &&
        (prevMult != bf->multiplier || prevFlow != bf->flow_scale || prevPerf != bf->performance)) {
        if (bf->ctx >= 0 && bf->destroy_ctx) {
            bf->destroy_ctx(bf->ctx);
            bf->ctx = -1;
        }
        bf->shutdown();
        bf->initialized = false;
        initRuntime(bf);
        bf->width = bf->height = 0;  // force prepare
    }
}

bool vkr_bf_prepare(VkrBloodframe* bf, uint32_t width, uint32_t height) {
    if (!bf || width < 2 || height < 2) return false;
    std::lock_guard<std::mutex> lock(bf->mutex);
    if (!bf->initialized && !initRuntime(bf)) return false;
    if (bf->ctx >= 0 && bf->width == width && bf->height == height) return true;

    if (bf->ctx >= 0 && bf->destroy_ctx) {
        bf->destroy_ctx(bf->ctx);
        bf->ctx = -1;
    }
    for (auto& in : bf->inputs) destroyAhbImage(bf->device, in);
    for (uint32_t i = 0; i < VKR_BF_MAX_GENERATIONS; i++) destroyAhbImage(bf->device, bf->outputs[i]);

    bf->out_count = bf->multiplier > 1 ? bf->multiplier - 1 : 1;
    if (bf->out_count > VKR_BF_MAX_GENERATIONS) bf->out_count = VKR_BF_MAX_GENERATIONS;

    uint64_t inUsage = bf->info.input_ahb_usage
                           ? bf->info.input_ahb_usage
                           : (AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE |
                              AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT);
    uint64_t outUsage = bf->info.output_ahb_usage
                            ? bf->info.output_ahb_usage
                            : (AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE |
                               AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT);

    // Host-side VkImage only blits into/out of these AHBs. BloodFrame imports the
    // same AHB on its own device for compute/storage writes — do not request
    // STORAGE here or Turnip rejects the external image create.
    auto allocOne = [&](AhbImage& dst, uint64_t usage, VkImageUsageFlags vkUsage,
                        const char* role) -> bool {
        auto allocateAhb = [](uint32_t w, uint32_t h, uint64_t u, AHardwareBuffer** out) {
            AHardwareBuffer_Desc d{};
            d.width = w;
            d.height = h;
            d.layers = 1;
            d.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
            d.usage = u;
            return AHardwareBuffer_allocate(&d, out);
        };
        AHardwareBuffer* ahb = nullptr;
        uint64_t used = usage;
        int allocRc = allocateAhb(width, height, used, &ahb);
        if ((allocRc != 0 || !ahb) && (usage & AHARDWAREBUFFER_USAGE_GPU_DATA_BUFFER) != 0) {
            BF_LOGE("%s AHB allocate failed rc=%d usage=0x%llx %ux%u", role, allocRc,
                    (unsigned long long)usage, width, height);
            if (ahb) {
                AHardwareBuffer_release(ahb);
                ahb = nullptr;
            }
            used = usage & ~static_cast<uint64_t>(AHARDWAREBUFFER_USAGE_GPU_DATA_BUFFER);
            allocRc = allocateAhb(width, height, used, &ahb);
            BF_LOGE("%s AHB retry without DATA_BUFFER rc=%d usage=0x%llx", role, allocRc,
                    (unsigned long long)used);
        }
        if (allocRc != 0 || !ahb) {
            BF_LOGE("%s AHB allocate failed rc=%d usage=0x%llx %ux%u", role, allocRc,
                    (unsigned long long)used, width, height);
            AHardwareBuffer* probe = nullptr;
            const int probeRc = allocateAhb(1280, 720, usage, &probe);
            BF_LOGE("%s AHB probe 1280x720 full usage rc=%d", role, probeRc);
            if (probe) AHardwareBuffer_release(probe);
            return false;
        }
        if (!importAhb(bf->device, bf->physical, ahb, dst, vkUsage)) {
            BF_LOGE("%s AHB Vulkan import failed usage=0x%llx vkUsage=0x%x %ux%u", role,
                    (unsigned long long)usage, (unsigned)vkUsage, width, height);
            AHardwareBuffer_release(ahb);
            return false;
        }
        return true;
    };

    const VkImageUsageFlags hostInUsage =
        VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT |
        VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
    const VkImageUsageFlags hostOutUsage =
        VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT |
        VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;

    for (int i = 0; i < 2; i++) {
        if (!allocOne(bf->inputs[i], inUsage, hostInUsage, "input")) {
            forgetUnlocked(bf);
            return false;
        }
    }
    AHardwareBuffer* outs[VKR_BF_MAX_GENERATIONS]{};
    for (uint32_t i = 0; i < bf->out_count; i++) {
        if (!allocOne(bf->outputs[i], outUsage, hostOutUsage, "output")) {
            forgetUnlocked(bf);
            return false;
        }
        outs[i] = bf->outputs[i].ahb;
    }

    char err[1024]{};
    int ctx = bf->create_ctx(bf->inputs[0].ahb, bf->inputs[1].ahb, outs, bf->out_count, width,
                             height, VK_FORMAT_R8G8B8A8_UNORM_VALUE, err, sizeof(err));
    if (ctx < 0) {
        BF_LOGE("bb_lsfg_create_context failed: %s", err);
        forgetUnlocked(bf);
        return false;
    }
    bf->ctx = ctx;
    bf->width = width;
    bf->height = height;
    bf->toggle = 0;
    BF_LOGI("BloodFrame context %d ready %ux%u outs=%u", ctx, width, height, bf->out_count);
    return true;
}

uint32_t vkr_bf_generate(VkrBloodframe* bf, VkQueue queue, uint32_t /*queue_family*/,
                         VkCommandPool cmd_pool, VkImage source, uint32_t width, uint32_t height,
                         uint32_t generations, VkImage* out_images) {
    if (!bf || !queue || !cmd_pool || !source || !out_images || generations == 0) return 0;
    std::lock_guard<std::mutex> lock(bf->mutex);
    if (bf->ctx < 0 || bf->width != width || bf->height != height) return 0;
    if (generations > bf->out_count) generations = bf->out_count;

    VkCommandBufferAllocateInfo cai{};
    cai.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
    cai.commandPool = cmd_pool;
    cai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
    cai.commandBufferCount = 1;
    VkCommandBuffer cmd = VK_NULL_HANDLE;
    if (vkAllocateCommandBuffers(bf->device, &cai, &cmd) != VK_SUCCESS) return 0;

    VkFenceCreateInfo fi{};
    fi.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
    VkFence fence = VK_NULL_HANDLE;
    if (vkCreateFence(bf->device, &fi, nullptr, &fence) != VK_SUCCESS) {
        vkFreeCommandBuffers(bf->device, cmd_pool, 1, &cmd);
        return 0;
    }

    const uint32_t slot = bf->toggle & 1u;
    AhbImage& in = bf->inputs[slot];

    VkCommandBufferBeginInfo bi{};
    bi.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    vkBeginCommandBuffer(cmd, &bi);
    transition(cmd, source, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
               VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT, VK_ACCESS_TRANSFER_READ_BIT,
               VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
    transition(cmd, in.image, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 0,
               VK_ACCESS_TRANSFER_WRITE_BIT, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,
               VK_PIPELINE_STAGE_TRANSFER_BIT);
    blitImage(cmd, source, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, in.image,
              VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, width, height);
    transition(cmd, source, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_GENERAL,
               VK_ACCESS_TRANSFER_READ_BIT, VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT,
               VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT);
    transition(cmd, in.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_GENERAL,
               VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT,
               VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);
    vkEndCommandBuffer(cmd);

    VkSubmitInfo si{};
    si.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    si.commandBufferCount = 1;
    si.pCommandBuffers = &cmd;
    if (vkQueueSubmit(queue, 1, &si, fence) != VK_SUCCESS) {
        vkDestroyFence(bf->device, fence, nullptr);
        vkFreeCommandBuffers(bf->device, cmd_pool, 1, &cmd);
        return 0;
    }
    vkWaitForFences(bf->device, 1, &fence, VK_TRUE, UINT64_MAX);
    vkResetFences(bf->device, 1, &fence);
    vkResetCommandBuffer(cmd, 0);

    BbLsfgPresent presentOut{};
    char err[1024]{};
    if (bf->present(bf->ctx, -1, generations, &presentOut, err, sizeof(err)) != 0) {
        BF_LOGW("bb_lsfg_present failed: %s", err);
        vkDestroyFence(bf->device, fence, nullptr);
        vkFreeCommandBuffers(bf->device, cmd_pool, 1, &cmd);
        return 0;
    }
    bf->wait(bf->ctx, 5'000'000'000ull);
    for (int i = 0; i < 3; i++) {
        if (presentOut.out_ready_fd[i] >= 0) close(presentOut.out_ready_fd[i]);
    }
    if (presentOut.batch_complete_fd >= 0) close(presentOut.batch_complete_fd);

    vkBeginCommandBuffer(cmd, &bi);
    for (uint32_t g = 0; g < generations; g++) {
        transition(cmd, bf->outputs[g].image, VK_IMAGE_LAYOUT_GENERAL,
                   VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_ACCESS_SHADER_WRITE_BIT,
                   VK_ACCESS_TRANSFER_READ_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                   VK_PIPELINE_STAGE_TRANSFER_BIT);
        transition(cmd, out_images[g], VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                   0, VK_ACCESS_TRANSFER_WRITE_BIT, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,
                   VK_PIPELINE_STAGE_TRANSFER_BIT);
        blitImage(cmd, bf->outputs[g].image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, out_images[g],
                  VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, width, height);
        transition(cmd, bf->outputs[g].image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                   VK_IMAGE_LAYOUT_GENERAL, VK_ACCESS_TRANSFER_READ_BIT, VK_ACCESS_SHADER_WRITE_BIT,
                   VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);
        transition(cmd, out_images[g], VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_GENERAL,
                   VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_TRANSFER_READ_BIT,
                   VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
    }
    vkEndCommandBuffer(cmd);
    if (vkQueueSubmit(queue, 1, &si, fence) != VK_SUCCESS) {
        vkDestroyFence(bf->device, fence, nullptr);
        vkFreeCommandBuffers(bf->device, cmd_pool, 1, &cmd);
        return 0;
    }
    vkWaitForFences(bf->device, 1, &fence, VK_TRUE, UINT64_MAX);

    bf->toggle++;
    vkDestroyFence(bf->device, fence, nullptr);
    vkFreeCommandBuffers(bf->device, cmd_pool, 1, &cmd);
    return generations;
}

const char* vkr_bf_backend_name(const VkrBloodframe* bf) {
    if (!bf) return "none";
    if (!bf->diag_line.empty()) return bf->diag_line.c_str();
    return "mako-experimental";
}
