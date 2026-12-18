package com.sinjunyoung.omega.net

import android.util.Log
import java.io.File
import java.io.IOException

/**
 * Local copies of network files that cannot be read in place: a folder game (EasyRPG, RGSS,
 * PC-98, an extracted Wii U or Vita title), whose core walks its folder, and box art images.
 */
object NetCache {
    private const val TAG = "OmegaSmb"

    /**
     * Copies the folder [root] of a game into [cacheRoot] and returns the local folder. Only the
     * game last copied is kept (folder games can be large), and copying the same game again only
     * fetches what changed on the server.
     */
    fun copyGame(root: SmbFile, cacheRoot: File, onProgress: (Long, Long) -> Unit = { _, _ -> }): File {
        val games = File(cacheRoot, "netgames")
        val target = File(File(games, root.share.id), root.relative.ifEmpty { "_" })
        val current = File(games, ".current")
        if (runCatching { current.readText() }.getOrNull() != target.path) {
            games.deleteRecursively()
            games.mkdirs()
            current.writeText(target.path)
        }
        val files = ArrayList<Pair<SmbFile, File>>()
        collect(root, target, files)
        val total = files.sumOf { it.first.length() }
        var done = 0L
        for ((source, local) in files) {
            if (local.isFile && local.length() == source.length() && local.lastModified() == source.lastModified()) {
                done += source.length()
                continue
            }
            copy(source, local)
            done += source.length()
            onProgress(done, total)
        }
        Log.i(TAG, "copied ${root.share.label}/${root.relative}: ${files.size} files, $total bytes")
        return target
    }

    /** The copy [copyFile] made of [file], if there is one (no network access). */
    fun cachedFile(file: SmbFile, cacheRoot: File, folder: String): File? = localFor(file, cacheRoot, folder).takeIf { it.isFile }

    private fun localFor(file: SmbFile, cacheRoot: File, folder: String): File =
        File(File(cacheRoot, folder), "${(file.path.hashCode().toLong() and 0xFFFFFFFFL).toString(16)}.${file.extension}")

    /** A local copy of one small file (a box art image), kept until the cache is cleared. */
    fun copyFile(file: SmbFile, cacheRoot: File, folder: String): File? = try {
        val local = localFor(file, cacheRoot, folder)
        if (!(local.isFile && local.length() == file.length())) {
            copy(file, local)
        }
        local
    } catch (e: Exception) {
        Log.w(TAG, "copy ${file.path}: ${e.message}")
        null
    }

    private fun collect(folder: SmbFile, target: File, into: MutableList<Pair<SmbFile, File>>) {
        val children = folder.listFiles() ?: throw IOException("cannot list ${folder.share.label}/${folder.relative}")
        for (child in children) {
            val local = File(target, child.name)
            if (child.isDirectory) {
                collect(child as SmbFile, local, into)
            } else {
                into += (child as SmbFile) to local
            }
        }
    }

    private fun copy(source: SmbFile, local: File) {
        local.parentFile?.mkdirs()
        val temporary = File(local.parentFile, "${local.name}.part")
        Smb.open(source.share, source.relative).use { remote ->
            temporary.outputStream().use { output ->
                val buffer = ByteArray(Smb.BLOCK_SIZE)
                var position = 0L
                while (true) {
                    val read = remote.read(position, buffer, 0, buffer.size)
                    if (read <= 0) {
                        break
                    }
                    output.write(buffer, 0, read)
                    position += read
                }
            }
        }
        if (!temporary.renameTo(local)) {
            local.delete()
            if (!temporary.renameTo(local)) {
                throw IOException("cannot write ${local.path}")
            }
        }
        local.setLastModified(source.lastModified())
    }
}
