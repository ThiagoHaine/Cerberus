#pragma once

#include <stdbool.h>
#include <stdint.h>

#include "vk_dispatch.h"

#ifdef __cplusplus
extern "C" {
#endif

#define VKR_BF_MAX_GENERATIONS 3u

typedef struct VkrBloodframe VkrBloodframe;

/** Create MAKO/BloodFrame runtime. model_path must point at the MAKO-FG model/ dir. */
VkrBloodframe* vkr_bf_create(VkInstance instance, VkDevice device, VkPhysicalDevice physical_device,
                             PFN_vkGetInstanceProcAddr gipa, const char* native_lib_dir,
                             const char* model_path);

void vkr_bf_destroy(VkrBloodframe* bf);

void vkr_bf_configure(VkrBloodframe* bf, uint32_t multiplier, float flow_scale, bool performance);

bool vkr_bf_prepare(VkrBloodframe* bf, uint32_t width, uint32_t height);

void vkr_bf_forget(VkrBloodframe* bf);

/**
 * After the host has finished writing `source` (GENERAL layout), copy it into the
 * BloodFrame input AHB, run MAKO generation, and blit generated frames into
 * `out_images[0..generations)`. Uses its own command buffer on `queue`.
 * Returns generations actually produced.
 */
uint32_t vkr_bf_generate(VkrBloodframe* bf, VkQueue queue, uint32_t queue_family,
                         VkCommandPool cmd_pool, VkImage source, uint32_t width, uint32_t height,
                         uint32_t generations, VkImage* out_images);

const char* vkr_bf_backend_name(const VkrBloodframe* bf);

#ifdef __cplusplus
}
#endif
