package com.sinjunyoung.omega.esde

import java.io.File
import java.net.URI
import java.net.URLEncoder

/**
 * Where a theme downloader entry is kept: ES-DE clones each `url` of themes.json with libgit2; Omega has no git, so it asks
 * the host's API for the default branch's newest commit and downloads that commit as a zip archive.
 */
sealed class ThemeSource {
    /** Newest commit on the default branch: a JSON array whose first entry has the commit id ([commitIdKey]). */
    abstract val latestCommitUrl: String

    abstract val commitIdKey: String

    abstract fun archiveUrl(commit: String): String

    data class GitHub(val owner: String, val repo: String) : ThemeSource() {
        override val latestCommitUrl: String get() = "https://api.github.com/repos/$owner/$repo/commits?per_page=1"
        override val commitIdKey: String get() = "sha"

        override fun archiveUrl(commit: String): String = "https://github.com/$owner/$repo/archive/$commit.zip"
    }

    data class GitLab(val host: String, val path: String) : ThemeSource() {
        private val id: String get() = URLEncoder.encode(path, "UTF-8")
        override val latestCommitUrl: String get() = "https://$host/api/v4/projects/$id/repository/commits?per_page=1"
        override val commitIdKey: String get() = "id"

        override fun archiveUrl(commit: String): String = "https://$host/api/v4/projects/$id/repository/archive.zip?sha=$commit"
    }

    companion object {
        /** ES-DE's themes list repository (GuiThemeDownloader::updateThemesList). */
        val ThemesList: ThemeSource = GitLab("gitlab.com", "es-de/themes/themes-list")

        /** A repository URL as themes.json gives it ("https://github.com/owner/repo.git"); null for a host Omega can't use. */
        fun parse(url: String): ThemeSource? {
            val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
            if (uri.scheme != "https" && uri.scheme != "http") {
                return null
            }
            val host = uri.host?.lowercase() ?: return null
            val segments = uri.path.orEmpty().trim('/').removeSuffix(".git").split('/').filter { it.isNotEmpty() }
            return when {
                host == "github.com" || host == "www.github.com" -> if (segments.size == 2) GitHub(segments[0], segments[1]) else null
                host == "gitlab.com" || host.startsWith("gitlab.") -> if (segments.size >= 2) GitLab(host, segments.joinToString("/")) else null
                else -> null
            }
        }
    }
}

/** What the downloader put in a theme's folder: the repository and the commit, so an update knows whether there's anything new. */
data class ThemeInstall(val url: String, val commit: String) {
    fun write(directory: File) {
        File(directory, FILE).writeText("url=$url\ncommit=$commit\n")
    }

    companion object {
        /** Kept in the theme's folder; a folder without it was put there by hand (ES-DE's manually downloaded themes). */
        const val FILE = ".omega-download"

        fun read(directory: File): ThemeInstall? {
            val file = File(directory, FILE)
            if (!file.isFile) {
                return null
            }
            val values = file.readLines().mapNotNull { line ->
                val at = line.indexOf('=')
                if (at <= 0) null else line.substring(0, at) to line.substring(at + 1)
            }.toMap()
            val url = values["url"] ?: return null
            val commit = values["commit"]?.takeIf { it.isNotEmpty() } ?: return null
            return ThemeInstall(url, commit)
        }
    }
}
