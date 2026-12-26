// PPSSPP's libretro core (engine/ppsspp), drawing with OpenGL ES 3: libppsspp_libretro.so. The app's psp/core.c opens
// it with dlopen; this module only packages it, with the files the core reads at run time (its fonts, compat.ini and
// so on) as the app's assets under psp/PPSSPP.
//
// The submodule stays as it is upstream: gbaduo.cmake adds shim/ to its libretro target.
plugins {
    id("com.android.library")
}

val ppsspp = rootProject.file("engine/ppsspp")

/** What the core opens from its assets folder while a game runs; the rest is PPSSPP's own menus. */
val pspAssets by tasks.registering(Sync::class) {
    from(ppsspp.resolve("assets")) {
        include("compat.ini", "compatvr.ini", "langregion.ini", "knownfuncs.ini", "ppge_atlas.*", "flash0/**")
        include(listOf("en_US", "ja_JP", "fr_FR", "de_DE", "es_ES", "it_IT", "pt_PT", "ru_RU", "nl_NL", "ko_KR", "zh_TW", "zh_CN")
            .map { "lang/$it.ini" })
    }
    into(layout.buildDirectory.dir("pspAssets/psp/PPSSPP"))
    doFirst {
        if (!ppsspp.resolve("assets/compat.ini").isFile) {
            throw GradleException("PPSSPP's source is missing at $ppsspp: see \"PSP\" in README-PLUS.md for the submodule commands")
        }
    }
}

android {
    namespace = "com.khumam.gbaduo.pspcore"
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
                arguments += listOf("-DANDROID_STL=c++_static", "-DCMAKE_BUILD_TYPE=RelWithDebInfo",
                    "-DLIBRETRO=ON", "-DUSE_DISCORD=OFF", "-DUSE_MINIUPNPC=OFF",
                    "-DCMAKE_PROJECT_PPSSPP_INCLUDE=${file("gbaduo.cmake").invariantSeparatorsPath}")
                targets += "ppsspp_libretro"
            }
        }
    }

    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("pspAssets"))

    externalNativeBuild {
        cmake {
            path = ppsspp.resolve("CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

tasks.named("preBuild") { dependsOn(pspAssets) }
