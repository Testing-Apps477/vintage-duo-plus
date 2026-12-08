// What the DS rewind (rewind_jni.c) needs from ds_core.cpp beyond core_api.h: the pictures of both screens, kept
// small for every frame, and the input of each frame so it can be played again. Emu thread only, between frames.

#ifndef DSDUO_REWIND_H
#define DSDUO_REWIND_H

#include <stdbool.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define DSDUO_PIC_W 256
#define DSDUO_PIC_H 192

/* Both screens now (top, then bottom) as RGB565 at 256x192, whatever the renderer's scale. */
void dsduo_picture_take(uint16_t* out);

/* Shows a picture from [dsduo_picture_take] on both screens until the next frame is drawn. */
void dsduo_picture_show(const uint16_t* in);

/* The buttons and stylus the last frame ran with. */
void dsduo_last_input(uint32_t* keys, int* touchX, int* touchY, bool* touchDown);

/* Runs one frame with this input instead of the player's. */
void dsduo_replay_frame(uint32_t keys, int touchX, int touchY, bool touchDown);

/* Drops the sound made so far (frames played again make it a second time). */
void dsduo_audio_discard(void);

#ifdef __cplusplus
}
#endif

#endif
