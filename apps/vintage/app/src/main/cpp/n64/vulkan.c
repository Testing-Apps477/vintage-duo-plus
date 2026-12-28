/*
 * The Vulkan side of the N64 frontend, for ParaLLEl-RDP (the renderer Gopher64 uses): the libretro Vulkan interface
 * the core draws through, and each frame's picture copied back to memory for the app's own screen.
 *
 * The core picks and creates the device itself (the context negotiation interface), on an instance made here; this
 * side owns them after. Frames go round two sync slots, as RetroArch does: the core waits on a slot (wait_sync_index)
 * before it uses that slot's things again, and the slot's fence is the copy of its last picture. The copy of a
 * picture is taken a frame later, so neither the core nor the GPU waits on the other.
 *
 * Emu thread only, except lock_queue/unlock_queue (the core's own threads submit too).
 */
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>
#include "vulkan.h"
#ifdef _WIN32
#include <windows.h>
#endif

#define LOG_TAG "N64DuoVulkan"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#define SLOTS 2

struct Slot {
    VkCommandBuffer cmd;
    VkFence fence;               /* signalled when this slot's copy (and so its picture) is done */
    VkBuffer buffer;
    VkDeviceMemory memory;
    VkDeviceSize size;
    void* mapped;
    bool coherent;
    unsigned w, h;
};

static struct {
    bool up;
    VkInstance instance;
    VkPhysicalDevice gpu;
    VkDevice device;
    VkQueue queue;
    uint32_t queueFamily;
    VkCommandPool pool;
    struct Slot slot[SLOTS];
    uint32_t index;              /* the slot of the frame being made */
    int pending;                 /* the slot whose copy is on its way, or -1 */
    bool haveImage;
    struct retro_vulkan_image image;
    uint32_t waitCount;
    VkSemaphore wait[4];
    struct retro_hw_render_interface_vulkan iface;
    pthread_mutex_t queueLock;
    retro_vulkan_destroy_device_t destroyDevice;
} vk = {.pending = -1, .queueLock = PTHREAD_MUTEX_INITIALIZER};

/* ---- what the core calls --------------------------------------------------------------------- */

static void set_image(void* handle, const struct retro_vulkan_image* image, uint32_t num_semaphores,
                      const VkSemaphore* semaphores, uint32_t src_queue_family) {
    (void) handle;
    (void) src_queue_family;
    vk.image = *image;
    vk.haveImage = image != NULL && image->create_info.image != VK_NULL_HANDLE;
    vk.waitCount = num_semaphores > 4 ? 4 : num_semaphores;
    for (uint32_t i = 0; i < vk.waitCount; i++) vk.wait[i] = semaphores[i];
}

static uint32_t get_sync_index(void* handle) {
    (void) handle;
    return vk.index;
}

static uint32_t get_sync_index_mask(void* handle) {
    (void) handle;
    return (1u << SLOTS) - 1u;
}

static void wait_sync_index(void* handle) {
    (void) handle;
    vkWaitForFences(vk.device, 1, &vk.slot[vk.index].fence, VK_TRUE, UINT64_MAX);
}

static void lock_queue(void* handle) {
    (void) handle;
    pthread_mutex_lock(&vk.queueLock);
}

static void unlock_queue(void* handle) {
    (void) handle;
    pthread_mutex_unlock(&vk.queueLock);
}

/* ParaLLEl-RDP submits its own work; anything handed here is submitted as it comes. */
static void set_command_buffers(void* handle, uint32_t num_cmd, const VkCommandBuffer* cmd) {
    (void) handle;
    VkSubmitInfo submit = {.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO, .commandBufferCount = num_cmd, .pCommandBuffers = cmd};
    pthread_mutex_lock(&vk.queueLock);
    vkQueueSubmit(vk.queue, 1, &submit, VK_NULL_HANDLE);
    pthread_mutex_unlock(&vk.queueLock);
}

static void set_signal_semaphore(void* handle, VkSemaphore semaphore) {
    (void) handle;
    (void) semaphore;
}

/* ---- setting up ------------------------------------------------------------------------------ */

static void slot_buffer_free(struct Slot* s) {
    if (s->mapped) vkUnmapMemory(vk.device, s->memory);
    if (s->buffer) vkDestroyBuffer(vk.device, s->buffer, NULL);
    if (s->memory) vkFreeMemory(vk.device, s->memory, NULL);
    s->mapped = NULL;
    s->buffer = VK_NULL_HANDLE;
    s->memory = VK_NULL_HANDLE;
    s->size = 0;
}

/* Memory the CPU reads fast: cached if there is such, coherent if it can be. */
static int pick_memory(uint32_t bits) {
    VkPhysicalDeviceMemoryProperties props;
    vkGetPhysicalDeviceMemoryProperties(vk.gpu, &props);
    const VkMemoryPropertyFlags wants[] = {
        VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_CACHED_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT,
        VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_CACHED_BIT,
        VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT,
        VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT,
    };
    for (unsigned w = 0; w < sizeof(wants) / sizeof(wants[0]); w++) {
        for (uint32_t i = 0; i < props.memoryTypeCount; i++) {
            if ((bits & (1u << i)) && (props.memoryTypes[i].propertyFlags & wants[w]) == wants[w]) return (int) i;
        }
    }
    return -1;
}

static bool slot_buffer(struct Slot* s, VkDeviceSize size) {
    if (s->size >= size) return true;
    slot_buffer_free(s);
    VkBufferCreateInfo info = {
        .sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO,
        .size = size,
        .usage = VK_BUFFER_USAGE_TRANSFER_DST_BIT,
        .sharingMode = VK_SHARING_MODE_EXCLUSIVE,
    };
    if (vkCreateBuffer(vk.device, &info, NULL, &s->buffer) != VK_SUCCESS) return false;
    VkMemoryRequirements req;
    vkGetBufferMemoryRequirements(vk.device, s->buffer, &req);
    int type = pick_memory(req.memoryTypeBits);
    if (type < 0) { slot_buffer_free(s); return false; }
    VkPhysicalDeviceMemoryProperties props;
    vkGetPhysicalDeviceMemoryProperties(vk.gpu, &props);
    s->coherent = (props.memoryTypes[type].propertyFlags & VK_MEMORY_PROPERTY_HOST_COHERENT_BIT) != 0;
    VkMemoryAllocateInfo alloc = {
        .sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,
        .allocationSize = req.size,
        .memoryTypeIndex = (uint32_t) type,
    };
    if (vkAllocateMemory(vk.device, &alloc, NULL, &s->memory) != VK_SUCCESS) { slot_buffer_free(s); return false; }
    if (vkBindBufferMemory(vk.device, s->buffer, s->memory, 0) != VK_SUCCESS ||
        vkMapMemory(vk.device, s->memory, 0, VK_WHOLE_SIZE, 0, &s->mapped) != VK_SUCCESS) {
        slot_buffer_free(s);
        return false;
    }
    s->size = size;
    return true;
}

bool n64vk_up(const struct retro_hw_render_context_negotiation_interface_vulkan* negotiation) {
    if (vk.up) return true;
    if (!negotiation || !negotiation->create_device) {
        LOGE("the core gave no way to make its Vulkan device");
        return false;
    }
#ifdef _WIN32
    if (!LoadLibraryA("vulkan-1.dll")) { /* linked to be looked for at the first call */
        LOGE("no Vulkan on this PC");
        return false;
    }
#endif
    const VkApplicationInfo* app = negotiation->get_application_info ? negotiation->get_application_info() : NULL;
    VkApplicationInfo fallback = {
        .sType = VK_STRUCTURE_TYPE_APPLICATION_INFO,
        .pApplicationName = "Vintage Duo Plus",
        .apiVersion = VK_API_VERSION_1_1,
    };
    VkInstanceCreateInfo info = {
        .sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO,
        .pApplicationInfo = app ? app : &fallback,
    };
    if (vkCreateInstance(&info, NULL, &vk.instance) != VK_SUCCESS) {
        LOGE("no Vulkan instance");
        return false;
    }
    uint32_t count = 8;
    VkPhysicalDevice gpus[8];
    VkResult r = vkEnumeratePhysicalDevices(vk.instance, &count, gpus);
    if ((r != VK_SUCCESS && r != VK_INCOMPLETE) || count == 0) {
        LOGE("no Vulkan GPU");
        n64vk_down();
        return false;
    }
    /* A PC can have two: the graphics card goes before the processor's own. */
    VkPhysicalDevice gpu = gpus[0];
    for (uint32_t i = count; i-- > 0;) {
        VkPhysicalDeviceProperties found;
        vkGetPhysicalDeviceProperties(gpus[i], &found);
        if (found.deviceType == VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU) gpu = gpus[i];
    }
    struct retro_vulkan_context context;
    memset(&context, 0, sizeof(context));
    const VkPhysicalDeviceFeatures none = {0}; /* the core reads what is asked for without a look at NULL */
    if (!negotiation->create_device(&context, vk.instance, gpu, VK_NULL_HANDLE, vkGetInstanceProcAddr,
                                    NULL, 0, NULL, 0, &none)) {
        LOGE("the core could not make its Vulkan device");
        n64vk_down();
        return false;
    }
    if (negotiation->interface_version >= 1) vk.destroyDevice = negotiation->destroy_device;
    vk.gpu = context.gpu;
    vk.device = context.device;
    vk.queue = context.queue;
    vk.queueFamily = context.queue_family_index;

    VkCommandPoolCreateInfo poolInfo = {
        .sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO,
        .flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT,
        .queueFamilyIndex = vk.queueFamily,
    };
    if (vkCreateCommandPool(vk.device, &poolInfo, NULL, &vk.pool) != VK_SUCCESS) {
        n64vk_down();
        return false;
    }
    for (int i = 0; i < SLOTS; i++) {
        VkCommandBufferAllocateInfo cmdInfo = {
            .sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,
            .commandPool = vk.pool,
            .level = VK_COMMAND_BUFFER_LEVEL_PRIMARY,
            .commandBufferCount = 1,
        };
        VkFenceCreateInfo fenceInfo = {.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO, .flags = VK_FENCE_CREATE_SIGNALED_BIT};
        if (vkAllocateCommandBuffers(vk.device, &cmdInfo, &vk.slot[i].cmd) != VK_SUCCESS ||
            vkCreateFence(vk.device, &fenceInfo, NULL, &vk.slot[i].fence) != VK_SUCCESS) {
            n64vk_down();
            return false;
        }
    }

    vk.iface = (struct retro_hw_render_interface_vulkan) {
        .interface_type = RETRO_HW_RENDER_INTERFACE_VULKAN,
        .interface_version = RETRO_HW_RENDER_INTERFACE_VULKAN_VERSION,
        .handle = &vk,
        .instance = vk.instance,
        .gpu = vk.gpu,
        .device = vk.device,
        .get_device_proc_addr = vkGetDeviceProcAddr,
        .get_instance_proc_addr = vkGetInstanceProcAddr,
        .queue = vk.queue,
        .queue_index = vk.queueFamily,
        .set_image = set_image,
        .get_sync_index = get_sync_index,
        .get_sync_index_mask = get_sync_index_mask,
        .set_command_buffers = set_command_buffers,
        .wait_sync_index = wait_sync_index,
        .lock_queue = lock_queue,
        .unlock_queue = unlock_queue,
        .set_signal_semaphore = set_signal_semaphore,
    };
    vk.index = 0;
    vk.pending = -1;
    vk.up = true;
    VkPhysicalDeviceProperties props;
    vkGetPhysicalDeviceProperties(vk.gpu, &props);
    LOGI("Vulkan %u.%u on %s", VK_VERSION_MAJOR(props.apiVersion), VK_VERSION_MINOR(props.apiVersion), props.deviceName);
    return true;
}

const struct retro_hw_render_interface_vulkan* n64vk_interface(void) {
    return vk.up ? &vk.iface : NULL;
}

bool n64vk_is_up(void) {
    return vk.up;
}

void n64vk_down(void) {
    if (vk.device) {
        vkDeviceWaitIdle(vk.device);
        for (int i = 0; i < SLOTS; i++) {
            slot_buffer_free(&vk.slot[i]);
            if (vk.slot[i].fence) vkDestroyFence(vk.device, vk.slot[i].fence, NULL);
        }
        if (vk.pool) vkDestroyCommandPool(vk.device, vk.pool, NULL);
        if (vk.destroyDevice) vk.destroyDevice();
        vkDestroyDevice(vk.device, NULL);
    }
    if (vk.instance) vkDestroyInstance(vk.instance, NULL);
    memset(vk.slot, 0, sizeof(vk.slot));
    vk.instance = VK_NULL_HANDLE;
    vk.gpu = VK_NULL_HANDLE;
    vk.device = VK_NULL_HANDLE;
    vk.queue = VK_NULL_HANDLE;
    vk.pool = VK_NULL_HANDLE;
    vk.destroyDevice = NULL;
    vk.haveImage = false;
    vk.pending = -1;
    vk.index = 0;
    vk.up = false;
}

/* ---- each frame ------------------------------------------------------------------------------ */

bool n64vk_take(uint32_t* out, unsigned maxW, unsigned maxH, unsigned* w, unsigned* h) {
    int i = vk.pending;
    if (i < 0) return false;
    vk.pending = -1;
    struct Slot* s = &vk.slot[i];
    vkWaitForFences(vk.device, 1, &s->fence, VK_TRUE, UINT64_MAX);
    if (!s->coherent) {
        VkMappedMemoryRange range = {.sType = VK_STRUCTURE_TYPE_MAPPED_MEMORY_RANGE, .memory = s->memory, .size = VK_WHOLE_SIZE};
        vkInvalidateMappedMemoryRanges(vk.device, 1, &range);
    }
    unsigned width = s->w < maxW ? s->w : maxW;
    unsigned height = s->h < maxH ? s->h : maxH;
    const uint32_t* in = s->mapped;
    for (unsigned y = 0; y < height; y++) {
        const uint32_t* row = in + (size_t) y * s->w;
        uint32_t* dst = out + (size_t) y * width;
        for (unsigned x = 0; x < width; x++) dst[x] = row[x] | 0xFF000000u;
    }
    *w = width;
    *h = height;
    return true;
}

bool n64vk_ready(uint64_t nanos) {
    return vk.pending >= 0 && vkWaitForFences(vk.device, 1, &vk.slot[vk.pending].fence, VK_TRUE, nanos) == VK_SUCCESS;
}

void n64vk_drop_pending(void) {
    vk.pending = -1;
}

bool n64vk_frame(unsigned width, unsigned height) {
    if (!vk.up || !vk.haveImage || width == 0 || height == 0) return false;
    vk.haveImage = false;
    struct Slot* s = &vk.slot[vk.index];
    /* The core waited on this slot (wait_sync_index) before it drew into it, so its last copy is done. */
    vkWaitForFences(vk.device, 1, &s->fence, VK_TRUE, UINT64_MAX);
    if (!slot_buffer(s, (VkDeviceSize) width * height * 4)) return false;
    vkResetFences(vk.device, 1, &s->fence);

    VkImage image = vk.image.create_info.image;
    VkImageLayout layout = vk.image.image_layout;
    VkImageSubresourceRange range = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    vkResetCommandBuffer(s->cmd, 0);
    VkCommandBufferBeginInfo begin = {
        .sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO,
        .flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT,
    };
    vkBeginCommandBuffer(s->cmd, &begin);
    VkImageMemoryBarrier toCopy = {
        .sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER,
        .srcAccessMask = VK_ACCESS_MEMORY_WRITE_BIT,
        .dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT,
        .oldLayout = layout,
        .newLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
        .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
        .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
        .image = image,
        .subresourceRange = range,
    };
    vkCmdPipelineBarrier(s->cmd, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0,
                         0, NULL, 0, NULL, 1, &toCopy);
    VkBufferImageCopy region = {
        .bufferOffset = 0,
        .bufferRowLength = 0,
        .bufferImageHeight = 0,
        .imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1},
        .imageOffset = {0, 0, 0},
        .imageExtent = {width, height, 1},
    };
    vkCmdCopyImageToBuffer(s->cmd, image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, s->buffer, 1, &region);
    VkImageMemoryBarrier back = toCopy;
    back.srcAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
    back.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
    back.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
    back.newLayout = layout;
    VkBufferMemoryBarrier toHost = {
        .sType = VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER,
        .srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT,
        .dstAccessMask = VK_ACCESS_HOST_READ_BIT,
        .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
        .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
        .buffer = s->buffer,
        .offset = 0,
        .size = VK_WHOLE_SIZE,
    };
    vkCmdPipelineBarrier(s->cmd, VK_PIPELINE_STAGE_TRANSFER_BIT,
                         VK_PIPELINE_STAGE_HOST_BIT | VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, 0,
                         0, NULL, 1, &toHost, 1, &back);
    vkEndCommandBuffer(s->cmd);

    VkPipelineStageFlags stages[4] = {
        VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
        VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
    };
    VkSubmitInfo submit = {
        .sType = VK_STRUCTURE_TYPE_SUBMIT_INFO,
        .waitSemaphoreCount = vk.waitCount,
        .pWaitSemaphores = vk.wait,
        .pWaitDstStageMask = stages,
        .commandBufferCount = 1,
        .pCommandBuffers = &s->cmd,
    };
    pthread_mutex_lock(&vk.queueLock);
    VkResult r = vkQueueSubmit(vk.queue, 1, &submit, s->fence);
    pthread_mutex_unlock(&vk.queueLock);
    vk.waitCount = 0;
    if (r != VK_SUCCESS) {
        LOGE("copy submit failed (%d)", r);
        /* Leave the fence signalled so nothing waits on it forever. */
        VkSubmitInfo empty = {.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO};
        pthread_mutex_lock(&vk.queueLock);
        vkQueueSubmit(vk.queue, 1, &empty, s->fence);
        pthread_mutex_unlock(&vk.queueLock);
        return false;
    }
    s->w = width;
    s->h = height;
    return true;
}

/* After a frame's copy started (or not): the next frame uses the next slot. Returns the slot just used. */
int n64vk_advance(bool copied) {
    int used = (int) vk.index;
    if (copied) vk.pending = used;
    vk.index = (vk.index + 1) % SLOTS;
    return used;
}
