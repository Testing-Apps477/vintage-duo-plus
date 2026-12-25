#ifndef FRAME_CAMERA_H
#define FRAME_CAMERA_H

#include "Types.h"

// Each frame's camera, for the app's frame smoothing: the perspective projection most of a display list's
// vertices were drawn with (the game's projection times its view), with the viewport that put them on screen,
// matched to the frame buffer the VI shows. Read only; nothing the game sees changes.
void FrameCamera_StartDList();
void FrameCamera_Vertices(u32 count);
void FrameCamera_EndDList();
void FrameCamera_Present(u32 origin);

// out: the 4x4 projection (row-vector form, 16 floats), then viewport scale x, y and translation x, y, then the
// frame buffer's width and height (22 floats). Returns a number that changes with every new camera, 0 for none.
extern "C" u32 retro_gbaduo_frame_camera(float *out);

#endif
