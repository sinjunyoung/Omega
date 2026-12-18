package com.sinjunyoung.omega.net

/**
 * A Samba (SMB) shared folder added as a library source.
 *
 * Games under it get a virtual path, `/omega-net/<id>/<path under folder>`: the library keys ROMs
 * by it and the cores open it, so names, extensions and neighbouring files (cue tracks, m3u discs)
 * read the same as a local folder.
 */
data class NetShare(
    val id: String,
    val host: String,
    val share: String,
    /** Folder inside the share, '/' separated, no leading or trailing slash; "" is the share root. */
    val folder: String,
    /** "" signs in as guest. */
    val user: String,
    val password: String,
    val domain: String,
) {
    val root: String get() = NetPaths.root(id)

    val label: String get() = "smb://$host/$share" + if (folder.isEmpty()) "" else "/$folder"

    val guest: Boolean get() = user.isEmpty()

    /** The path inside the share of [relative], a path under [folder]. */
    fun remotePath(relative: String): String = listOf(folder, relative.trim('/')).filter { it.isNotEmpty() }.joinToString("/")
}

object NetPaths {
    const val ROOT = "/omega-net"

    fun root(id: String): String = "$ROOT/$id"

    fun isNetwork(path: String): Boolean = path.startsWith("$ROOT/")

    /** The share id and the path under the share's folder ("" for its root), or null for a local path. */
    fun split(path: String): Pair<String, String>? {
        if (!isNetwork(path)) {
            return null
        }
        val rest = path.substring(ROOT.length + 1)
        val id = rest.substringBefore('/')
        if (id.isEmpty()) {
            return null
        }
        return id to rest.substringAfter('/', "").trim('/')
    }

    /** Folder as typed by the user ("\Roms\ps2\" or "/Roms/ps2") in [NetShare.folder]'s form. */
    fun normalizeFolder(folder: String): String =
        folder.replace('\\', '/').split('/').filter { it.isNotBlank() && it != "." }.joinToString("/")
}
