#include "VulkanRendererContext.h"
#include "../lsfg/vk_dispatch.h"

#include <algorithm>
#include <cstring>
#include <string>
#include <sys/stat.h>

void VulkanRendererContext::createCompositePass() {
    VkAttachmentDescription att{};
    att.format = swapchainFmt;
    att.samples = VK_SAMPLE_COUNT_1_BIT;
    att.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
    att.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
    att.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
    att.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
    att.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    att.finalLayout = VK_IMAGE_LAYOUT_GENERAL;

    VkAttachmentReference ref{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};

    VkSubpassDescription sp{};
    sp.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
    sp.colorAttachmentCount = 1;
    sp.pColorAttachments = &ref;

    VkSubpassDependency deps[2]{};
    deps[0].srcSubpass = VK_SUBPASS_EXTERNAL;
    deps[0].dstSubpass = 0;
    deps[0].srcStageMask = VK_PIPELINE_STAGE_TRANSFER_BIT | VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT;
    deps[0].dstStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
    deps[0].srcAccessMask = VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_SHADER_READ_BIT;
    deps[0].dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;

    deps[1].srcSubpass = 0;
    deps[1].dstSubpass = VK_SUBPASS_EXTERNAL;
    deps[1].srcStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
    deps[1].dstStageMask = VK_PIPELINE_STAGE_TRANSFER_BIT | VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT;
    deps[1].srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
    deps[1].dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_SHADER_READ_BIT;

    VkRenderPassCreateInfo rci{};
    rci.sType = VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO;
    rci.attachmentCount = 1;
    rci.pAttachments = &att;
    rci.subpassCount = 1;
    rci.pSubpasses = &sp;
    rci.dependencyCount = 2;
    rci.pDependencies = deps;

    if (vk_.CreateRenderPass(device, &rci, nullptr, &compositePass) != VK_SUCCESS) {
        RLOG_E("Failed to create composite pass");
    }
}

void VulkanRendererContext::destroyOneComposite(VkCompositeTarget& c) {
    if (c.framebuffer != VK_NULL_HANDLE) { vk_.DestroyFramebuffer(device, c.framebuffer, nullptr); c.framebuffer = VK_NULL_HANDLE; }
    if (c.view != VK_NULL_HANDLE)        { vk_.DestroyImageView(device, c.view, nullptr); c.view = VK_NULL_HANDLE; }
    if (c.image != VK_NULL_HANDLE)       { vk_.DestroyImage(device, c.image, nullptr); c.image = VK_NULL_HANDLE; }
    if (c.memory != VK_NULL_HANDLE)      { vk_.FreeMemory(device, c.memory, nullptr); c.memory = VK_NULL_HANDLE; }
    c.width = c.height = 0;
}

void VulkanRendererContext::destroyCompositeTargets() {
    dropPendingGens("composite targets destroyed");
    for (uint32_t i = 0; i < VK_MAX_COMPOSITE_TARGETS; i++) {
        destroyOneComposite(composite[i]);
    }
    compositeCount = 0;
    compositeBuilt = false;
}

bool VulkanRendererContext::createOneComposite(VkCompositeTarget& c, uint32_t w, uint32_t h) {
    c.width = w;
    c.height = h;

    VkImageCreateInfo ic{};
    ic.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
    ic.imageType = VK_IMAGE_TYPE_2D;
    ic.format = swapchainFmt;
    ic.extent.width = w;
    ic.extent.height = h;
    ic.extent.depth = 1;
    ic.mipLevels = 1;
    ic.arrayLayers = 1;
    ic.samples = VK_SAMPLE_COUNT_1_BIT;
    ic.tiling = VK_IMAGE_TILING_OPTIMAL;
    ic.usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT
             | VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
    ic.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    ic.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    if (vk_.CreateImage(device, &ic, nullptr, &c.image) != VK_SUCCESS) return false;

    VkMemoryRequirements mr;
    vk_.GetImageMemoryRequirements(device, c.image, &mr);
    VkMemoryAllocateInfo ai{};
    ai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
    ai.allocationSize = mr.size;
    try {
        ai.memoryTypeIndex = findMemType(mr.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
    } catch (...) {
        vk_.DestroyImage(device, c.image, nullptr);
        c.image = VK_NULL_HANDLE;
        return false;
    }
    if (vk_.AllocateMemory(device, &ai, nullptr, &c.memory) != VK_SUCCESS) {
        vk_.DestroyImage(device, c.image, nullptr);
        c.image = VK_NULL_HANDLE;
        return false;
    }
    vk_.BindImageMemory(device, c.image, c.memory, 0);

    VkImageViewCreateInfo vi{};
    vi.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
    vi.image = c.image;
    vi.viewType = VK_IMAGE_VIEW_TYPE_2D;
    vi.format = ic.format;
    vi.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    vi.subresourceRange.levelCount = 1;
    vi.subresourceRange.layerCount = 1;
    if (vk_.CreateImageView(device, &vi, nullptr, &c.view) != VK_SUCCESS) {
        vk_.FreeMemory(device, c.memory, nullptr);
        vk_.DestroyImage(device, c.image, nullptr);
        c.memory = VK_NULL_HANDLE;
        c.image = VK_NULL_HANDLE;
        return false;
    }

    if (compositePass == VK_NULL_HANDLE) {
        createCompositePass();
    }

    VkFramebufferCreateInfo fbci{};
    fbci.sType = VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO;
    fbci.renderPass = compositePass;
    fbci.attachmentCount = 1;
    fbci.pAttachments = &c.view;
    fbci.width = w;
    fbci.height = h;
    fbci.layers = 1;
    if (vk_.CreateFramebuffer(device, &fbci, nullptr, &c.framebuffer) != VK_SUCCESS) {
        vk_.DestroyImageView(device, c.view, nullptr);
        vk_.FreeMemory(device, c.memory, nullptr);
        vk_.DestroyImage(device, c.image, nullptr);
        c.view = VK_NULL_HANDLE;
        c.memory = VK_NULL_HANDLE;
        c.image = VK_NULL_HANDLE;
        return false;
    }

    return true;
}

bool VulkanRendererContext::createCompositeTargets(uint32_t w, uint32_t h, uint32_t count) {
    if (count == 0 || count > VK_MAX_COMPOSITE_TARGETS) return false;
    if (compositeBuilt && compositeCount == count
        && composite[0].width == w && composite[0].height == h) {
        return true;
    }

    destroyCompositeTargets();
    for (uint32_t i = 0; i < count; i++) {
        if (!createOneComposite(composite[i], w, h)) {
            destroyCompositeTargets();
            return false;
        }
    }
    compositeCount = count;
    compositeBuilt = true;
    return true;
}

void VulkanRendererContext::destroyLsfg() {
    if (bloodframe) {
        vkr_bf_destroy(bloodframe);
        bloodframe = nullptr;
    }
    if (lsfg) {
        vkr_lsfg_destroy(lsfg);
        lsfg = nullptr;
    }
    framegenRealFrames = 0;
    framegenMadeFrames = 0;
}

void VulkanRendererContext::createLsfg() {
    if (bloodframe || lsfg || !device || !physicalDevice) return;

    if (!makoModelPath.empty() && gipa) {
        bloodframe = vkr_bf_create(instance, device, physicalDevice, gipa,
                                   adrenoNativeLibDir.empty() ? nullptr : adrenoNativeLibDir.c_str(),
                                   makoModelPath.c_str());
        if (bloodframe) {
            vkr_bf_configure(bloodframe, framegenMultiplier ? framegenMultiplier : 2u,
                             framegenFlowScale > 0.0f ? framegenFlowScale : 0.8f,
                             framegenPerformance);
            RLOG("BloodFrame/MAKO frame generation ready (%s)", vkr_bf_backend_name(bloodframe));
            return;
        }
        RLOG_E("BloodFrame/MAKO init failed at %s", makoModelPath.c_str());
    }

    if (lsfgCachePath.empty() || !vkd.CreateComputePipelines) return;
    lsfg = vkr_lsfg_create(device, physicalDevice, lsfgCachePath.c_str());
    if (!lsfg) {
        RLOG_E("LSFG shaders unavailable at %s; frame generation stays off", lsfgCachePath.c_str());
        return;
    }
    vkr_lsfg_configure(lsfg, framegenMultiplier ? framegenMultiplier : 2u,
                       framegenTargetRate,
                       framegenFlowScale > 0.0f ? framegenFlowScale : 0.7f,
                       framegenRefreshRate);
}

uint32_t VulkanRendererContext::framegenExtraImages() const {
    if (!framegenRequested) return 0;
    // BloodFrame presents one swapchain image at a time. Extra images do not
    // raise the Android BufferQueue dequeue limit and only make Acquire time out.
    if (bloodframe != nullptr || !makoModelPath.empty()) return 0;
    if (framegenTargetRate != 0) return VKR_LSFG_MAX_GENERATIONS;

    uint32_t generations = framegenMultiplier > 1 ? framegenMultiplier - 1 : 1;
    return generations > VKR_LSFG_MAX_GENERATIONS ? VKR_LSFG_MAX_GENERATIONS : generations;
}

bool VulkanRendererContext::compositeFormatSupported() {
    if (swapchainFmt == VK_FORMAT_UNDEFINED) return false;

    VkFormatProperties props{};
    vk_.GetPhysicalDeviceFormatProperties(physicalDevice, swapchainFmt, &props);

    const VkFormatFeatureFlags required = VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT
                                        | VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT
                                        | VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT
                                        | VK_FORMAT_FEATURE_BLIT_SRC_BIT
                                        | VK_FORMAT_FEATURE_BLIT_DST_BIT;
    return (props.optimalTilingFeatures & required) == required;
}

void VulkanRendererContext::blitCompositeToSwapchain(VkCommandBuffer cmd, const VkCompositeTarget& src, VkImage dst) {
    transition(cmd, dst,
               VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
               0, VK_ACCESS_TRANSFER_WRITE_BIT,
               VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);

    VkImageBlit blit{};
    blit.srcSubresource.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    blit.srcSubresource.layerCount = 1;
    blit.dstSubresource.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    blit.dstSubresource.layerCount = 1;
    // Padded FG targets are taller than the swapchain (Adreno storage alignment).
    // Copy the top-left 1:1 instead of squashing the padding into the display.
    if (src.width > swapchainExt.width || src.height > swapchainExt.height) {
        blit.srcOffsets[1].x = (int32_t)std::min(src.width, swapchainExt.width);
        blit.srcOffsets[1].y = (int32_t)std::min(src.height, swapchainExt.height);
        blit.dstOffsets[1].x = blit.srcOffsets[1].x;
        blit.dstOffsets[1].y = blit.srcOffsets[1].y;
    } else {
        blit.srcOffsets[1].x = (int32_t)src.width;
        blit.srcOffsets[1].y = (int32_t)src.height;
        blit.dstOffsets[1].x = (int32_t)swapchainExt.width;
        blit.dstOffsets[1].y = (int32_t)swapchainExt.height;
    }
    blit.srcOffsets[1].z = 1;
    blit.dstOffsets[1].z = 1;
    vk_.CmdBlitImage(cmd, src.image, VK_IMAGE_LAYOUT_GENERAL,
                     dst, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &blit, VK_FILTER_NEAREST);

    transition(cmd, dst,
               VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
               VK_ACCESS_TRANSFER_WRITE_BIT, 0,
               VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT);
}

uint64_t VulkanRendererContext::framegenAcquireTimeoutNs() const {
    float hz = framegenRefreshRate > 1.0f ? framegenRefreshRate : 60.0f;
    uint64_t timeout = (uint64_t)(1000000000.0f / hz);
    if (timeout < 8000000ULL) timeout = 8000000ULL;
    if (timeout > 33000000ULL) timeout = 33000000ULL;
    return timeout;
}

void VulkanRendererContext::dropPendingGens(const char* reason) {
    if (pendingGenCount == 0) {
        pendingGenDrain.store(false, std::memory_order_release);
        return;
    }
    const uint32_t dropped = pendingGenCount;
    pendingGenCount = 0;
    pendingGenDrain.store(false, std::memory_order_release);
    framegenAcquireMisses += dropped;
    static uint32_t logs = 0;
    if (logs++ % 120 == 0) {
        __android_log_print(ANDROID_LOG_INFO, WLOG_TAG,
                            "Dropped %u pending generated frame(s): %s", dropped, reason ? reason : "");
    }
}

bool VulkanRendererContext::presentOneComposite(const VkCompositeTarget& src, bool generated, uint64_t acquireTimeoutNs) {
    if (swapchain == VK_NULL_HANDLE || src.image == VK_NULL_HANDLE) return false;
    if (currentFrame >= cmdBufs.size() || cmdBufs[currentFrame] == VK_NULL_HANDLE) return false;
    if (currentFrame >= imgAvailSems.size() || currentFrame >= inFlightFences.size()) return false;

    VkFence fence = inFlightFences[currentFrame];
    if (fence != VK_NULL_HANDLE &&
        (!vk_.GetFenceStatus || vk_.GetFenceStatus(device, fence) == VK_NOT_READY)) {
        vk_.WaitForFences(device, 1, &fence, VK_TRUE, UINT64_MAX);
    }

    uint32_t imgIdx = 0;
    VkSemaphore acquireSem = imgAvailSems[currentFrame];
    VkResult acq = vk_.AcquireNextImageKHR(device, swapchain, acquireTimeoutNs, acquireSem, VK_NULL_HANDLE, &imgIdx);
    if (acq == VK_TIMEOUT || acq == VK_NOT_READY) {
        if (generated) {
            const uint64_t n = ++framegenAcquireMisses;
            if (n % 120 == 1) {
                __android_log_print(ANDROID_LOG_INFO, WLOG_TAG,
                                    "Generated frame acquire deferred: returned %d (swapchain images=%zu pending=%u)",
                                    (int)acq, swapchainImages.size(), pendingGenCount);
            }
        }
        return false;
    }
    if (acq == VK_ERROR_OUT_OF_DATE_KHR || acq == VK_ERROR_SURFACE_LOST_KHR) {
        fbResized.store(true);
        dirtyCV.notify_one();
        return false;
    }
    if (acq != VK_SUCCESS && acq != VK_SUBOPTIMAL_KHR) {
        if (generated) {
            const uint64_t n = ++framegenAcquireMisses;
            if (n % 120 == 1) {
                __android_log_print(ANDROID_LOG_INFO, WLOG_TAG,
                                    "Generated frame acquire failed: returned %d", (int)acq);
            }
        }
        return false;
    }
    if (imgIdx >= swapchainImages.size()) {
        RLOG_E("presentOneComposite: invalid image index=%u", imgIdx);
        return false;
    }

    if (imgInFlight.size() != swapchainImages.size()) imgInFlight.assign(swapchainImages.size(), VK_NULL_HANDLE);
    if (imgInFlight[imgIdx] != VK_NULL_HANDLE && imgInFlight[imgIdx] != fence) {
        if (!vk_.GetFenceStatus || vk_.GetFenceStatus(device, imgInFlight[imgIdx]) == VK_NOT_READY) {
            vk_.WaitForFences(device, 1, &imgInFlight[imgIdx], VK_TRUE, UINT64_MAX);
        }
    }
    imgInFlight[imgIdx] = fence;

    auto restoreSignaledFence = [&]() {
        if (inFlightFences[currentFrame] != VK_NULL_HANDLE) {
            vk_.DestroyFence(device, inFlightFences[currentFrame], nullptr);
            inFlightFences[currentFrame] = VK_NULL_HANDLE;
        }
        VkFenceCreateInfo fi{};
        fi.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
        fi.flags = VK_FENCE_CREATE_SIGNALED_BIT;
        vk_.CreateFence(device, &fi, nullptr, &inFlightFences[currentFrame]);
    };
    auto releaseAcquiredImage = [&]() {
        VkPresentInfoKHR release{};
        release.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
        release.waitSemaphoreCount = 1;
        release.pWaitSemaphores = &acquireSem;
        release.swapchainCount = 1;
        release.pSwapchains = &swapchain;
        release.pImageIndices = &imgIdx;
        vk_.QueuePresentKHR(graphicsQueue, &release);
        currentFrame = (currentFrame + 1) % MAX_FRAMES_IN_FLIGHT;
    };

    vk_.ResetCommandBuffer(cmdBufs[currentFrame], 0);
    VkCommandBufferBeginInfo beginInfo{};
    beginInfo.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    beginInfo.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    if (vk_.BeginCommandBuffer(cmdBufs[currentFrame], &beginInfo) != VK_SUCCESS) {
        releaseAcquiredImage();
        return false;
    }
    blitCompositeToSwapchain(cmdBufs[currentFrame], src, swapchainImages[imgIdx]);
    if (vk_.EndCommandBuffer(cmdBufs[currentFrame]) != VK_SUCCESS) {
        releaseAcquiredImage();
        return false;
    }

    VkSemaphore signalSem = renderDoneSems[currentFrame];
    if (imgIdx < swapchainRenderFinished.size() && swapchainRenderFinished[imgIdx] != VK_NULL_HANDLE) {
        signalSem = swapchainRenderFinished[imgIdx];
    }
    VkPipelineStageFlags waitStage = VK_PIPELINE_STAGE_TRANSFER_BIT;
    VkSubmitInfo submitInfo{};
    submitInfo.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    submitInfo.waitSemaphoreCount = 1;
    submitInfo.pWaitSemaphores = &acquireSem;
    submitInfo.pWaitDstStageMask = &waitStage;
    submitInfo.commandBufferCount = 1;
    submitInfo.pCommandBuffers = &cmdBufs[currentFrame];
    submitInfo.signalSemaphoreCount = 1;
    submitInfo.pSignalSemaphores = &signalSem;

    vk_.ResetFences(device, 1, &inFlightFences[currentFrame]);
    if (vk_.QueueSubmit(graphicsQueue, 1, &submitInfo, inFlightFences[currentFrame]) != VK_SUCCESS) {
        RLOG_E("presentOneComposite: submit failed");
        restoreSignaledFence();
        VkPresentInfoKHR release{};
        release.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
        release.waitSemaphoreCount = 1;
        release.pWaitSemaphores = &acquireSem;
        release.swapchainCount = 1;
        release.pSwapchains = &swapchain;
        release.pImageIndices = &imgIdx;
        vk_.QueuePresentKHR(graphicsQueue, &release);
        currentFrame = (currentFrame + 1) % MAX_FRAMES_IN_FLIGHT;
        return false;
    }
    // The BufferQueue stays dequeued until the GPU signals and the WSI queues the
    // buffer. Waiting here lets QueuePresent return the slot before the next acquire.
    vk_.WaitForFences(device, 1, &inFlightFences[currentFrame], VK_TRUE, UINT64_MAX);

    VkPresentInfoKHR present{};
    present.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
    present.waitSemaphoreCount = 1;
    present.pWaitSemaphores = &signalSem;
    present.swapchainCount = 1;
    present.pSwapchains = &swapchain;
    present.pImageIndices = &imgIdx;
    VkResult presented = vk_.QueuePresentKHR(graphicsQueue, &present);
    currentFrame = (currentFrame + 1) % MAX_FRAMES_IN_FLIGHT;
    if (presented == VK_ERROR_OUT_OF_DATE_KHR || presented == VK_ERROR_SURFACE_LOST_KHR) {
        fbResized.store(true);
        dirtyCV.notify_one();
        return false;
    }
    if (presented != VK_SUCCESS && presented != VK_SUBOPTIMAL_KHR) {
        if (generated && framegenPresentFailures++ % 120 == 0) {
            __android_log_print(ANDROID_LOG_INFO, WLOG_TAG,
                                "generated frame present failed (%d, failures=%llu)",
                                (int)presented, (unsigned long long)framegenPresentFailures);
        }
        return false;
    }
    presentedFrames.fetch_add(1, std::memory_order_relaxed);
    if (generated) framegenMadeFrames++;
    return true;
}

void VulkanRendererContext::presentNextPendingGenLocked() {
    if (surfaceDetached.load(std::memory_order_acquire) || swapchain == VK_NULL_HANDLE) return;
    if (pendingGenCount == 0) {
        pendingGenDrain.store(false, std::memory_order_release);
        return;
    }
    const uint32_t slot = pendingGenSlots[0];
    if (slot >= VK_MAX_COMPOSITE_TARGETS || composite[slot].image == VK_NULL_HANDLE) {
        dropPendingGens("generated composite missing");
        return;
    }
    if (!presentOneComposite(composite[slot], true, framegenAcquireTimeoutNs())) {
        if (fbResized.load()) dropPendingGens("swapchain out of date");
        return;
    }
    for (uint32_t i = 1; i < pendingGenCount; i++) pendingGenSlots[i - 1] = pendingGenSlots[i];
    pendingGenCount--;
    if (pendingGenCount == 0) pendingGenDrain.store(false, std::memory_order_release);
    else pendingGenDrain.store(true, std::memory_order_release);
}

void VulkanRendererContext::presentNextPendingGen() {
    std::shared_lock<std::shared_mutex> frameLock(frameMutex);
    presentNextPendingGenLocked();
}

void VulkanRendererContext::setFrameGenerationEnabled(bool enabled) {
    if (!framegenArmed) {
        if (enabled && !framegenArmWarned) {
            framegenArmWarned = true;
            RLOG("Frame generation requested but renderer was not armed at launch; ignoring");
        }
        return;
    }
    if (framegenRequested == enabled) return;
    std::unique_lock<std::shared_mutex> fl(frameMutex);
    std::lock_guard<std::mutex> lk(renderMutex);
    framegenRequested = enabled;
    if (!enabled) {
        if (device) vk_.DeviceWaitIdle(device);
        destroyLsfg();
    } else if (device && (!makoModelPath.empty() || !lsfgCachePath.empty())) {
        createLsfg();
    }
    fbResized.store(true);
    dirtyCV.notify_one();
    RLOG("Frame generation composite path %s (supported=%d bloodframe=%d)",
         enabled ? "enabled" : "disabled", (int)framegenSupported, bloodframe != nullptr);
}

bool VulkanRendererContext::isFrameGenerationSupported() const {
    return framegenArmed && framegenSupported;
}

void VulkanRendererContext::setFrameGenerationShaders(const std::string& cachePath) {
    if (!framegenArmed) return;
    std::unique_lock<std::shared_mutex> fl(frameMutex);
    std::lock_guard<std::mutex> lk(renderMutex);
    if (device) vk_.DeviceWaitIdle(device);
    destroyLsfg();
    lsfgCachePath = cachePath;
    // Directory with weights.bin is treated as a MAKO model path.
    struct stat st{};
    std::string weights = cachePath + "/weights.bin";
    if (!cachePath.empty() && stat(weights.c_str(), &st) == 0 && S_ISREG(st.st_mode)) {
        makoModelPath = cachePath;
        lsfgCachePath.clear();
    }
    if (framegenRequested && device && (!makoModelPath.empty() || !lsfgCachePath.empty())) {
        createLsfg();
    }
    fbResized.store(true);
    dirtyCV.notify_one();
}

void VulkanRendererContext::setFrameGenerationModelPath(const std::string& modelPath) {
    if (!framegenArmed) return;
    std::unique_lock<std::shared_mutex> fl(frameMutex);
    std::lock_guard<std::mutex> lk(renderMutex);
    if (device) vk_.DeviceWaitIdle(device);
    destroyLsfg();
    makoModelPath = modelPath;
    if (framegenRequested && device && !makoModelPath.empty()) {
        createLsfg();
    }
    fbResized.store(true);
    dirtyCV.notify_one();
}

void VulkanRendererContext::setSourceFrameCount(uint64_t count) {
    framegenSourceFrames.store(count, std::memory_order_relaxed);
}

void VulkanRendererContext::setFrameGenerationRefreshRate(float hz) {
    const int32_t mhz = hz > 0.0f ? (int32_t)(hz * 1000.0f + 0.5f) : 0;
    framegenRefreshMhz.store(mhz, std::memory_order_relaxed);
}

void VulkanRendererContext::setFrameGenerationMode(int multiplier, int targetRate, int flowScalePct) {
    if (!framegenArmed) return;
    std::unique_lock<std::shared_mutex> fl(frameMutex);
    std::lock_guard<std::mutex> lk(renderMutex);
    const uint32_t previous_images = framegenExtraImages();
    framegenMultiplier = multiplier < 2 ? 2u : (uint32_t)multiplier;
    framegenTargetRate = targetRate < 0 ? 0u : (uint32_t)targetRate;
    framegenFlowScale = flowScalePct <= 0 ? 0.7f : (float)flowScalePct / 100.0f;
    if (bloodframe) {
        vkr_bf_configure(bloodframe, framegenMultiplier, framegenFlowScale, framegenPerformance);
    } else if (lsfg) {
        vkr_lsfg_configure(lsfg, framegenMultiplier, framegenTargetRate,
                           framegenFlowScale, framegenRefreshRate);
    }
    if (framegenExtraImages() != previous_images) {
        fbResized.store(true);
        dirtyCV.notify_one();
    }
}

void VulkanRendererContext::setFrameGenerationPerformance(bool enabled) {
    if (!framegenArmed) return;
    std::unique_lock<std::shared_mutex> fl(frameMutex);
    std::lock_guard<std::mutex> lk(renderMutex);
    framegenPerformance = enabled;
    if (bloodframe) {
        vkr_bf_configure(bloodframe, framegenMultiplier, framegenFlowScale, framegenPerformance);
    }
}

uint64_t VulkanRendererContext::getGeneratedFrameCount() const {
    return framegenMadeFrames;
}

uint64_t VulkanRendererContext::getPresentedFrameCount() const {
    return presentedFrames.load(std::memory_order_relaxed);
}

uint64_t VulkanRendererContext::getRealFrameCount() const {
    return framegenRealFrames;
}

uint64_t VulkanRendererContext::getSourceFrameCount() const {
    return framegenSourceFrames.load(std::memory_order_relaxed);
}
