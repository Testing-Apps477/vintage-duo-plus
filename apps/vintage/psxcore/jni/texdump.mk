# Included by the core's Android.mk in place of the NDK's shared library rule (see Android.mk here).
# --wrap sends the core's calls to these two functions through texdump.c, which calls the real ones.
LOCAL_SRC_FILES  += $(PSXCORE_JNI)/texdump.c
LOCAL_C_INCLUDES += $(GPU_DIR)
LOCAL_LDFLAGS    += -Wl,--wrap=renderer_do_cmd_list -Wl,--wrap=renderer_update_caches
include $(PSXCORE_NDK_SHARED_LIBRARY)
