// SwanStation's libretro core (engine/swanstation), with the changes in overlay/ that let it load HD textures:
// libswanstation.so. It's the PS1 emulator a player can pick instead of PCSX ReARMed; the app's psx/core.c opens it
// with dlopen, and this module only packages it.
plugins {
    id("com.android.library")
}

android {
    namespace = "com.khumam.gbaduo.swancore"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        minSdk = 30
        ndk {
            abiFilters += "arm64-v8a"
        }
        externalNativeBuild {
            cmake {
                // The core is the hot loop: optimised in debug builds too.
                arguments += listOf("-DANDROID_STL=c++_static", "-DCMAKE_BUILD_TYPE=RelWithDebInfo")
                targets += "swanstation_libretro"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("CMakeLists.txt")
            version = "3.22.1"
        }
    }
}
