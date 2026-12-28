/* The Vulkan side of the N64 frontend (ParaLLEl-RDP): see vulkan.c. */
#pragma once
#include <stdbool.h>
#include <stdint.h>
#include "libretro.h"
#include "libretro_vulkan.h"

bool n64vk_up(const struct retro_hw_render_context_negotiation_interface_vulkan* negotiation);
void n64vk_down(void);
bool n64vk_is_up(void);
const struct retro_hw_render_interface_vulkan* n64vk_interface(void);
/* The core's picture for this frame ([width] x [height]): starts its copy back. */
bool n64vk_frame(unsigned width, unsigned height);
/* After each frame's picture: moves to the next sync slot; [copied] the picture's copy started. */
int n64vk_advance(bool copied);
/* The picture on its way, into [out] (rows of [*w] pixels); false when there is none. */
bool n64vk_take(uint32_t* out, unsigned maxW, unsigned maxH, unsigned* w, unsigned* h);
/* Whether there is a picture on its way and it is done, waiting at most [nanos] for it. */
bool n64vk_ready(uint64_t nanos);
void n64vk_drop_pending(void);
