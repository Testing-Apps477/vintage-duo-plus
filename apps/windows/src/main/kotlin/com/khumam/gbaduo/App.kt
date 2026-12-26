package com.khumam.gbaduo

/** The texts the shared code asks for (res/values/strings.xml in the phone app). */
object R {
    object string {
        const val no_companion_pack = "No companion pack"
        const val companion_pack_unsupported =
            "%1\$s doesn't support this copy of the game (another region, revision or a patched ROM)."
        const val companion_pack_unsupported_hint = "Look in Packs for a version made for this ROM."
    }
}

object BuildConfig {
    const val DEBUG = false

    /** The GBA Duo base packs ask for, as in apps/vintage/app/build.gradle.kts. */
    const val VERSION_NAME = "1.0.5-vintage.5"
}
