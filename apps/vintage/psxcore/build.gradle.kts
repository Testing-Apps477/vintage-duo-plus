// PCSX ReARMed's libretro core (engine/pcsx_rearmed), built with its own jni/Android.mk (through jni/ here, which
// adds the texture dumper) the way
// RetroArch's Android builds make it: libretro.so, with the ARM64 dynarec and the NEON GPU (the one
// with the 2x enhanced resolution). The app's core.c opens it with dlopen; this module only packages it.
plugins {
    id("com.android.library")
}

android {
    namespace = "com.khumam.gbaduo.psxcore"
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
                arguments += listOf("APP_PLATFORM=android-30", "APP_OPTIM=release")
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
