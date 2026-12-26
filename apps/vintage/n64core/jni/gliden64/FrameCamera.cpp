#include <string.h>
#include <math.h>
#include "FrameCamera.h"
#include "gSP.h"
#include "gDP.h"
#include "VI.h"

#ifdef _WIN32
#define EXPORTED __declspec(dllexport)
#else
#define EXPORTED __attribute__((visibility("default")))
#endif

namespace {

const int BUCKETS = 8;
const int KEPT = 4;
const int VALUES = 22;

struct Bucket {
	float projection[4][4];
	float viewport[4];
	u32 address;
	u32 width;
	u32 vertices;
};

struct Camera {
	float values[VALUES];
	u32 address;
	u32 serial;
};

Bucket buckets[BUCKETS];
int bucketCount = 0;
int lastBucket = -1;
Camera kept[KEPT];
int keptNext = 0;
u32 serial = 0;
Camera presented;
u32 changes = 0;
u32 lastOrigin = 0xFFFFFFFF;

bool perspective(float m[4][4])
{
	return fabsf(m[2][3]) > 0.01f;
}

} // namespace

void FrameCamera_StartDList()
{
	bucketCount = 0;
	lastBucket = -1;
}

void FrameCamera_Vertices(u32 count)
{
	if (!perspective(gSP.matrix.projection))
		return;
	const u32 address = gDP.colorImage.address;
	if (lastBucket >= 0) {
		Bucket &b = buckets[lastBucket];
		if (b.address == address && memcmp(b.projection, gSP.matrix.projection, sizeof(b.projection)) == 0) {
			b.vertices += count;
			return;
		}
	}
	for (int i = 0; i < bucketCount; ++i) {
		Bucket &b = buckets[i];
		if (b.address == address && memcmp(b.projection, gSP.matrix.projection, sizeof(b.projection)) == 0) {
			b.vertices += count;
			lastBucket = i;
			return;
		}
	}
	if (bucketCount == BUCKETS)
		return;
	Bucket &b = buckets[bucketCount];
	memcpy(b.projection, gSP.matrix.projection, sizeof(b.projection));
	b.viewport[0] = gSP.viewport.vscale[0];
	b.viewport[1] = gSP.viewport.vscale[1];
	b.viewport[2] = gSP.viewport.vtrans[0];
	b.viewport[3] = gSP.viewport.vtrans[1];
	b.address = address;
	b.width = gDP.colorImage.width;
	b.vertices = count;
	lastBucket = bucketCount++;
}

void FrameCamera_EndDList()
{
	++changes;
	int best = -1;
	for (int i = 0; i < bucketCount; ++i) {
		if (best < 0 || buckets[i].vertices > buckets[best].vertices)
			best = i;
	}
	bucketCount = 0;
	lastBucket = -1;
	if (best < 0)
		return;
	const Bucket &b = buckets[best];
	int slot = keptNext;
	for (int i = 0; i < KEPT; ++i) {
		if (kept[i].serial != 0 && kept[i].address == b.address) {
			slot = i;
			break;
		}
	}
	if (slot == keptNext)
		keptNext = (keptNext + 1) % KEPT;
	Camera &c = kept[slot];
	memcpy(c.values, b.projection, sizeof(b.projection));
	memcpy(c.values + 16, b.viewport, sizeof(b.viewport));
	c.values[20] = (float)b.width;
	c.values[21] = (float)(VI.height > 0 ? VI.height : b.width * 3 / 4);
	c.address = b.address;
	c.serial = ++serial;
	if (serial == 0)
		c.serial = serial = 1;
}

void FrameCamera_Changed()
{
	++changes;
}

void FrameCamera_Present(u32 origin)
{
	if (origin != lastOrigin) {
		lastOrigin = origin;
		++changes;
	}
	// The VI shows a frame buffer from a little past its start (a line or so in): the nearest one at or below it.
	int best = -1;
	for (int i = 0; i < KEPT; ++i) {
		if (kept[i].serial == 0 || kept[i].address > origin || origin - kept[i].address > 0x80000)
			continue;
		if (best < 0 || kept[i].address > kept[best].address)
			best = i;
	}
	if (best >= 0)
		presented = kept[best];
}

extern "C" EXPORTED u32 retro_gbaduo_frame_changes(void)
{
	return changes;
}

extern "C" EXPORTED u32 retro_gbaduo_frame_camera(float *out)
{
	if (presented.serial == 0 || out == nullptr)
		return 0;
	memcpy(out, presented.values, sizeof(presented.values));
	return presented.serial;
}
