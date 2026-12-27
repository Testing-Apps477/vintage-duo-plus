# Mupen64Plus-Next for the app: the core's own libretro/jni/Android.mk, for arm64 only, with GLideN64 on OpenGL ES 3,
# ParaLLEl-RDP on Vulkan with the ParaLLEl RSP (the renderer Gopher64 uses) and the new dynarec. Left out: Angrylion
# (too slow on a phone).
# Builds libmupen64plus_next.so.
LOCAL_PATH := $(call my-dir)

ROOT_DIR     := $(LOCAL_PATH)/../../engine/mupen64plus
LIBRETRO_DIR := $(ROOT_DIR)/libretro
INCFLAGS     := -I$(ROOT_DIR)/GLideN64/src/GLideNHQ/inc

platform     := android
COREFLAGS    :=
COREASMFLAGS :=
CORELDLIBS   :=
DYNAFLAGS    :=
GLES         :=
GLES3        := 1
GLFLAGS      :=
HAVE_NEON    :=
SOURCES_C    :=
SOURCES_CXX  :=
SOURCES_ASM  :=
SOURCES_NASM :=
ANDROID      := 1
HAVE_PARALLEL_RSP := 1
HAVE_PARALLEL_RDP := 1
HAVE_THR_AL       := 0
LLE               := 1
LOCAL_SHORT_COMMANDS := true
WITH_DYNAREC := aarch64
GLLIB := -lGLESv3

include $(ROOT_DIR)/Makefile.common

# Our copies of some GLideN64 files: three with one or two calls added for the frame smoother's camera (see
# gliden64/FrameCamera.h: it only reads what the renderer already has), and GraphicsDrawer.cpp for widescreen. Copied from the pinned core, so keep them in
# step when the core is updated.
OUR_GLIDEN64 := $(LOCAL_PATH)/gliden64
SOURCES_CXX  := $(filter-out $(VIDEODIR_GLIDEN64)/src/gSP.cpp $(VIDEODIR_GLIDEN64)/src/RSP.cpp $(VIDEODIR_GLIDEN64)/src/VI.cpp \
                  $(VIDEODIR_GLIDEN64)/src/GraphicsDrawer.cpp,$(SOURCES_CXX)) $(OUR_GLIDEN64)/GraphicsDrawer.cpp \
                $(OUR_GLIDEN64)/gSP.cpp $(OUR_GLIDEN64)/RSP.cpp $(OUR_GLIDEN64)/VI.cpp $(OUR_GLIDEN64)/FrameCamera.cpp

# Ours: what a game draws flat keeps its shape in N64 widescreen (see wide/Wide2D.h). Only the Windows app turns it on. Our
# copy of ParaLLEl's rdp.cpp hands it the commands.
OUR_WIDE     := $(LOCAL_PATH)/wide
SOURCES_CXX  := $(filter-out %/mupen64plus-video-paraLLEl/rdp.cpp,$(SOURCES_CXX)) $(OUR_WIDE)/rdp.cpp $(OUR_WIDE)/Wide2D.cpp
INCFLAGS     += -I$(OUR_WIDE) -I$(ROOT_DIR)/mupen64plus-video-paraLLEl

# Ours: turning a cheat off while the game runs (see the file).
SOURCES_C    += $(LOCAL_PATH)/cheats/CheatUndo.c
# And saving a state without running the game on (see the file, and --wrap below).
SOURCES_C    += $(LOCAL_PATH)/cheats/SaveOnly.c

# The dynarec's assembly needs C struct offsets. On Linux they come from the compiled asm_defines.c, as the core's
# own build does it; elsewhere (Windows, no awk) from asm_defines/, generated the same way for arm64.
# CI checks the two still agree.
AWK_DEST_DIR     := $(NDK_APP_OUT)/local/$(TARGET_ARCH_ABI)/asm_defines
ASM_DEFINES_NASM := $(AWK_DEST_DIR)/asm_defines_nasm.h
ASM_DEFINES_GAS  := $(AWK_DEST_DIR)/asm_defines_gas.h
STRINGS ?= $(NDK_ROOT)/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strings
AWK     ?= awk
TR      ?= tr
GENERATE_ASM_DEFINES := $(if $(wildcard $(STRINGS)),1,)

COREFLAGS += -D__LIBRETRO__ -DOS_ANDROID -DUSE_FILE32API -DM64P_PLUGIN_API -DM64P_CORE_PROTOTYPES -D_ENDUSER_RELEASE -DSINC_LOWER_QUALITY -DMUPENPLUSAPI -DTXFILTER_LIB -D__VEC4_OPT $(INCFLAGS) $(GLFLAGS) $(DYNAFLAGS) -DANDROID -DEGL_EGLEXT_PROTOTYPES -DHAVE_POSIX_MEMALIGN=1
ifeq ($(LLE), 1)
COREFLAGS += -DHAVE_LLE
endif
ifeq ($(HAVE_PARALLEL_RSP), 1)
COREFLAGS += -DHAVE_MMAP=1
endif


include $(CLEAR_VARS)
LOCAL_MODULE           := mupen64plus_next
LOCAL_SRC_FILES        := $(SOURCES_CXX) $(SOURCES_C) $(SOURCES_ASM)
LOCAL_C_INCLUDES       := $(if $(GENERATE_ASM_DEFINES),$(AWK_DEST_DIR),$(LOCAL_PATH)/asm_defines)
LOCAL_ASMFLAGS         := $(COREASMFLAGS) -I$(if $(GENERATE_ASM_DEFINES),$(AWK_DEST_DIR),$(LOCAL_PATH)/asm_defines)/
LOCAL_CPPFLAGS         := -std=gnu++11 $(CXXFLAGS) $(COREFLAGS)
LOCAL_CFLAGS           := $(CFLAGS) $(COREFLAGS) -Wno-incompatible-function-pointer-types -Wno-int-conversion
LOCAL_LDFLAGS          := -Wl,-version-script=$(LIBRETRO_DIR)/link.T -Wl,--wrap=savestates_save
LOCAL_LDLIBS           := -llog -lEGL $(GLLIB) $(CORELDLIBS)
LOCAL_CPP_FEATURES     := exceptions
LOCAL_ARM_NEON         := true
LOCAL_CONLYFLAGS       := -std=gnu11

include $(BUILD_SHARED_LIBRARY)

ifneq ($(GENERATE_ASM_DEFINES),)
ASM_DEFINES_OBJ := $(LOCAL_OBJS_DIR)/$(call get-object-name,$(CORE_DIR)/src/asm_defines/asm_defines.c)

$(ASM_DEFINES_NASM): $(ASM_DEFINES_OBJ) $(CORE_DIR)/tools/gen_asm_defines.awk
	@mkdir -p $(dir $@)
	$(STRINGS) "$<" | $(TR) -d '\r' | $(AWK) \
		-v dest_dir="$(dir $@)" \
		-f $(CORE_DIR)/tools/gen_asm_defines.awk

$(ASM_DEFINES_GAS): $(ASM_DEFINES_NASM)

$(foreach src,$(SOURCES_ASM),$(eval $(LOCAL_OBJS_DIR)/$(call get-object-name,$(src)) : $(ASM_DEFINES_GAS)))
endif
