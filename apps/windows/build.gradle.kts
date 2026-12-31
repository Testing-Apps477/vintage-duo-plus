import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.3"
}

// The desktop app is the Android app's own code wherever that code isn't about Android: the companion packs' engine and
// renderer, the pack catalog, ROM reading and the native cores' interface. Those files are compiled from apps/vintage
// as they are. src/main/kotlin/android stands in for the few Android calls they make.
val vintage = file("../vintage")
val shared = listOf(
    "companion/{Action,AmbientControl,Binding,CompanionController,CompanionSnapshot,CrcAliases,JsonTree,Layout,LuaScript}.kt",
    "companion/{NativeCoreMemoryReader,PackAssignments,PackCatalog,PackDownloader,PackInstaller,PackManifest,PackScreen}.kt",
    "companion/{PackStore,PackStyles,RomVersion,ValuesReader,WideControl,WritePermissionControl}.kt",
    "companion/{PreparedCompanion,RetainedScriptSnapshot}.kt",
    "companion/{layout,style,tree}/*.kt",
    "companion/ui/{CompanionPlatform,CompanionScreen,CssLayout,CssPainter,CssRasterGrid,DragDrop,MouseTouch}.kt",
    "companion/{CompanionSettings,PackFingerprint}.kt",
    "artwork/{ArtworkHttp,ArtworkModels,ArtworkProvider,LibretroArtworkProvider}.kt",
    "emu/{Console,NativeCore,CursorProfile,CursorProfileParser,CompanionInput,FeMapCursorNavigator}.kt",
    "emu/{GameScriptAccess,Rewind,WideView}.kt",
    "ds/{DsSettings,DsBios}.kt",
    "n64/{N64Settings,N64Textures,SixtyFps}.kt",
    "disc/{DiscFiles,Bios,PsxEmulator,PsxSettings,PsxTextures}.kt",
    "psp/{PspDisc,PspSaves,PspSettings}.kt",
    "storage/GameSettings.kt",
    "emu/{ShaderChoice,ShaderLibrary,ShaderPreset}.kt",
    "emu/shaderlib/*.kt",
    "emu/{AspectRatio,ColorCorrection,PerfOverlay,RewindTimeline,ScaleSettings,TiltShift}.kt",
    "player/{AutoState,FastForwardSpeed,GameSpeed,QuickMenuItems}.kt",
    "cheats/{CheatList,CheatSession,ChtFile,RetroArchCheats}.kt",
    "achievements/{AchievementPopupStyle,AchievementRules,AchievementSets,HardcoreMode,RaNative,RetroAchievements,SetCompleteSound,UnlockSound}.kt",
    "library/TexturePackFiles.kt",
    "transfer/{TransferSaves,TransferLink,TransferWords}.kt",
    "library/{GameTitle,RomArchive,RomHeader,RomIndex}.kt",
    "library/artwork/{SteamGridDb,UrlHttp}.kt",
    "library/ui/AppTheme.kt",
).flatMap { pattern ->
    // Gradle's patterns have no {a,b}.
    val group = Regex("""\{([^}]*)}""").find(pattern)
    group?.groupValues?.get(1)?.split(',')?.map { pattern.replaceRange(group.range, it) } ?: listOf(pattern)
}.map { "com/khumam/gbaduo/$it" }

kotlin {
    jvmToolchain(21)
    sourceSets.main {
        kotlin.srcDirs(
            vintage.resolve("app/src/main/java"),
            vintage.resolve("plus/src/main/java"),
        )
    }
}

// Of the Android app's folders only the files listed above; everything in this module.
sourceSets.main {
    val listed = shared.map { Regex(it.replace(".", "[.]").replace("*", "[^/]*")) }
    kotlin.include { entry ->
        entry.isDirectory || !entry.file.startsWith(vintage) || listed.any { it.matches(entry.path) }
    }
    resources.srcDir(vintage.resolve("app/src/main/assets"))
    resources.srcDir(vintage.resolve("app/src/main/res/font"))
    resources.srcDir(vintage.resolve("plus/src/main/res/drawable-nodpi"))
}

// PPSSPP's own files (fonts, compatibility list, texts), as pspcore packs them for the phone app.
val pspSystem by tasks.registering(Zip::class) {
    archiveFileName = "psp-system.zip"
    destinationDirectory = layout.buildDirectory.dir("psp")
    from(vintage.resolve("engine/ppsspp/assets")) {
        include("compat.ini", "compatvr.ini", "langregion.ini", "knownfuncs.ini", "ppge_atlas.*", "flash0/**")
        include(listOf("en_US", "ja_JP", "fr_FR", "de_DE", "es_ES", "it_IT", "pt_PT", "ru_RU", "nl_NL", "ko_KR", "zh_TW", "zh_CN").map { "lang/$it.ini" })
        into("PPSSPP")
    }
}
sourceSets.main { resources.srcDir(files(layout.buildDirectory.dir("psp")).builtBy(pspSystem)) }

// This project's own companion packs (plus/<console>/*.zip at the top of the repository), so they are there without a download.
val ownPacks by tasks.registering(Sync::class) {
    into(layout.buildDirectory.dir("own-packs"))
    from(file("../../plus")) { include("*/*.zip"); eachFile { path = "packs/$name" }; includeEmptyDirs = false }
    doLast {
        val folder = destinationDir.resolve("packs")
        folder.resolve("list.txt").writeText(folder.list().orEmpty().filter { it.endsWith(".zip") }.sorted().joinToString("\n"))
    }
}
sourceSets.main { resources.srcDir(files(layout.buildDirectory.dir("own-packs")).builtBy(ownPacks)) }

dependencies {
    implementation(compose.desktop.currentOs)
    implementation("org.json:json:20231013")
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
    // Reads .mp3 files, for an achievement sound of the player's own (LGPL-2.1).
    implementation("com.googlecode.soundlibs:jlayer:1.0.1.4") { exclude("junit") }
}

compose.desktop.application {
    mainClass = "desktop.MainKt"
    // The native libraries: build/libraries/windows-x64 is packed into the program's app/resources.
    jvmArgs += "-Djava.library.path=\$APPDIR/resources"
    nativeDistributions {
        appResourcesRootDir = layout.buildDirectory.dir("libraries")
        modules("java.instrument", "jdk.unsupported", "jdk.crypto.ec", "jdk.charsets")
        targetFormats(TargetFormat.Exe)
        packageName = "Vintage Duo Plus"
        packageVersion = "${findProperty("programVersion") ?: "1.0.0"}"
        description = "Vintage Duo Plus"
        vendor = "Vintage Duo Plus"
        windows {
            iconFile = file("icon.ico")
            // For this user only, so it doesn't ask for an administrator.
            perUserInstall = true
            dirChooser = true
            menu = true
            shortcut = true
            // The same in every version: a newer one replaces the one installed.
            upgradeUuid = "5b7c1f0e-3c1b-4c43-9a0e-6f1f0a7d2c58"
        }
    }
}

tasks.register("printClasspath") {
    dependsOn("classes")
    val path = sourceSets.main.get().runtimeClasspath
    doLast { println("CP=" + path.asPath) }
}
