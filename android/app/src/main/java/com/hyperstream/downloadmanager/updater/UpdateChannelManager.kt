package com.hyperstream.downloadmanager.updater

/** Offline update policy: the app never queries a code-hosting service or repository. */
enum class UpdateChannel(val id: String, val displayName: String) {
    STABLE("stable", "Stable Release"),
    NIGHTLY_BUGFIX("nightly", "Bug-Fix / Nightly Channel")
}

data class GithubReleaseDto(
    val tagName: String,
    val name: String = "",
    val prerelease: Boolean,
    val upstreamCommit: String = "",
    val apkDownloadUrl: String,
    val releaseNotes: String = "",
    val sizeBytes: Long = 0L,
    val publishedAt: String = "",
    val sha256: String = ""
)

sealed class UpdateCheckResult {
    object Idle : UpdateCheckResult()
    object Checking : UpdateCheckResult()
    data class UpdateAvailable(val version: String, val tagName: String, val releaseName: String, val apkUrl: String, val releaseNotes: String, val sizeBytes: Long, val isPrerelease: Boolean, val sha256: String = "") : UpdateCheckResult()
    data class UpToDate(val currentVersion: String, val checkedAt: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object UpdateChannelManager {
    suspend fun checkForUpdates(
        currentVersion: String = com.hyperstream.downloadmanager.BuildConfig.VERSION_NAME,
        channel: UpdateChannel = UpdateChannel.STABLE,
        currentUpstreamCommit: String = com.hyperstream.downloadmanager.BuildConfig.UPSTREAM_COMMIT
    ): UpdateCheckResult = UpdateCheckResult.Error(
        "Automatic online updates are disabled. Contact Muhammadbh904@gmail.com for updates."
    )

    fun isUpdateAvailable(currentVersion: String, currentUpstreamSha: String, release: GithubReleaseDto, channel: UpdateChannel): Boolean = when (channel) {
        UpdateChannel.STABLE -> !release.prerelease && compareSemver(release.tagName.removePrefix("v"), currentVersion.removePrefix("v")) > 0
        UpdateChannel.NIGHTLY_BUGFIX -> release.upstreamCommit.trim().lowercase().let { it.isNotEmpty() && it != currentUpstreamSha.trim().lowercase() }
    }

    fun compareSemver(a: String, b: String): Int {
        val partsA = a.split('.', '-').mapNotNull { it.toIntOrNull() }
        val partsB = b.split('.', '-').mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val va = partsA.getOrElse(i) { 0 }
            val vb = partsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}