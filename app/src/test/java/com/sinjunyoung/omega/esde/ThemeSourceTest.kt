package com.sinjunyoung.omega.esde

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

class ThemeSourceTest {
    @Test
    fun githubUrls() {
        val source = ThemeSource.parse("https://github.com/anthonycaccese/epic-noir-revisited-es-de.git")
        assertEquals(ThemeSource.GitHub("anthonycaccese", "epic-noir-revisited-es-de"), source)
        assertEquals("https://api.github.com/repos/anthonycaccese/epic-noir-revisited-es-de/commits?per_page=1", source!!.latestCommitUrl)
        assertEquals("https://github.com/anthonycaccese/epic-noir-revisited-es-de/archive/abc123.zip", source.archiveUrl("abc123"))
        assertEquals(ThemeSource.GitHub("a", "b"), ThemeSource.parse("https://github.com/a/b/"))
        assertNull(ThemeSource.parse("https://github.com/a"))
    }

    @Test
    fun gitlabUrls() {
        val source = ThemeSource.parse("https://gitlab.com/es-de/themes/linear-es-de.git")
        assertEquals(ThemeSource.GitLab("gitlab.com", "es-de/themes/linear-es-de"), source)
        assertEquals("https://gitlab.com/api/v4/projects/es-de%2Fthemes%2Flinear-es-de/repository/commits?per_page=1", source!!.latestCommitUrl)
        assertEquals("https://gitlab.com/api/v4/projects/es-de%2Fthemes%2Flinear-es-de/repository/archive.zip?sha=f00", source.archiveUrl("f00"))
        assertEquals("https://gitlab.com/api/v4/projects/es-de%2Fthemes%2Fthemes-list/repository/commits?per_page=1", ThemeSource.ThemesList.latestCommitUrl)
    }

    @Test
    fun otherHosts() {
        assertNull(ThemeSource.parse("https://codeberg.org/a/b.git"))
        assertNull(ThemeSource.parse("git@github.com:a/b.git"))
        assertNull(ThemeSource.parse("not a url"))
    }

    @Test
    fun installMarker() {
        val directory = Files.createTempDirectory("omega-theme").toFile()
        try {
            assertNull(ThemeInstall.read(directory))
            ThemeInstall("https://github.com/a/b.git", "deadbeef").write(directory)
            assertEquals(ThemeInstall("https://github.com/a/b.git", "deadbeef"), ThemeInstall.read(directory))
        } finally {
            directory.deleteRecursively()
        }
    }
}
