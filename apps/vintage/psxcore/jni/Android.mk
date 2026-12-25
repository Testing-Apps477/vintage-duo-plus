# PCSX ReARMed's libretro core for the app: the core's own jni/Android.mk, untouched, plus our texture dumper
# (texdump.c). The core's file ends with "include $(BUILD_SHARED_LIBRARY)"; texdump.mk stands in for that, adds
# our source to the module it describes, and then includes the NDK's real one.
PSXCORE_JNI := $(call my-dir)
PSXCORE_NDK_SHARED_LIBRARY := $(BUILD_SHARED_LIBRARY)
BUILD_SHARED_LIBRARY := $(PSXCORE_JNI)/texdump.mk

include $(PSXCORE_JNI)/../../engine/pcsx_rearmed/jni/Android.mk

BUILD_SHARED_LIBRARY := $(PSXCORE_NDK_SHARED_LIBRARY)
