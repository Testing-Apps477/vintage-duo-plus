package com.khumam.gbaduo.update

import com.khumam.gbaduo.BuildConfig
import com.khumam.gbaduo.library.artwork.Http
import org.json.JSONArray
import org.json.JSONException
import java.io.IOException

/**
 * The fork's own update channel. Every app's release workflow builds with -PupdateRepo=<owner/repo>,
 * -PupdateBuild=<build number> and -PupdateTagPrefix=<prefix>, and tags each release <prefix><build number>
 * (for example snes-ss-full-104), so a build knows where newer builds are published and which number it is.
 * The apps share one repository, so a build looks through its recent releases for its own tag prefix
 * instead of trusting GitHub's single "latest" release.
 * Builds made any other way have no channel, and Settings > About shows no update button.
 */
object ForkUpdates {

    val enabled: Boolean get() = BuildConfig.UPDATE_REPO.isNotBlank() && BuildConfig.UPDATE_BUILD > 0

    fun releasesUrl(repo: String = BuildConfig.UPDATE_REPO) = "https://api.github.com/repos/$repo/releases?per_page=100"

    /** The build number at the end of a release tag such as snes-ss-full-12, or null. */
    fun buildOf(tag: String): Int? = TRAILING_NUMBER.find(tag.trim())?.value?.toIntOrNull()

    /**
     * Looks up this app's newest release among the repository's releases (tags starting with [tagPrefix]).
     * A newer one comes back with its version set to its build number. Blocking; call off the main thread.
     */
    fun check(
        http: Http,
        installed: Int = BuildConfig.UPDATE_BUILD,
        url: String = releasesUrl(),
        tagPrefix: String = BuildConfig.UPDATE_TAG_PREFIX,
    ): UpdateCheck {
        val response = try {
            http.get(url, mapOf("Accept" to "application/vnd.github+json"))
        } catch (e: IOException) {
            return UpdateCheck.Failed(e.message)
        }
        if (response.code != 200) return UpdateCheck.Failed("HTTP ${response.code}")
        val releases = try {
            JSONArray(response.body.toString(Charsets.UTF_8))
        } catch (e: JSONException) {
            return UpdateCheck.Failed("Unreadable release list")
        }
        val newest = (0 until releases.length())
            .mapNotNull { releases.optJSONObject(it) }
            .filter { it.optString("tag_name").trim().startsWith(tagPrefix) }
            .mapNotNull { o -> AppRelease.parse(o.toString())?.let { r -> buildOf(r.version)?.let { it to r } } }
            .maxByOrNull { it.first }
            ?: return UpdateCheck.UpToDate
        val (build, release) = newest
        return if (build > installed) UpdateCheck.Available(release.copy(version = build.toString())) else UpdateCheck.UpToDate
    }

    private val TRAILING_NUMBER = Regex("""\d+$""")
}
