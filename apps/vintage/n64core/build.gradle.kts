// Mupen64Plus-Next's libretro core (engine/mupen64plus), built with GLideN64 on OpenGL ES 3 and the ARM64 dynarec:
// libmupen64plus_next.so. The app's n64/core.c opens it with dlopen; this module only packages it.
// jni/Android.mk is ours (the core's own names its library libretro.so, which the PS1 core already is).
plugins {
    id("com.android.library")
}

android {
    namespace = "com.khumam.gbaduo.n64core"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        minSdk = 30
        ndk {
            abiFilters += "arm64-v8a"
        }
        externalNativeBuild {
            ndkBuild {
                // The core is the hot loop: optimised in debug builds too.
                arguments += listOf("APP_PLATFORM=android-30", "APP_OPTIM=release", "APP_STL=c++_static", "APP_SHORT_COMMANDS=true")
                cFlags += listOf("-O2")
            }
        }
    }

    externalNativeBuild {
        ndkBuild {
            path = file("jni/Android.mk")
        }
    }
}
