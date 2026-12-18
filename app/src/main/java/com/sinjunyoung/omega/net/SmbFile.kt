package com.sinjunyoung.omega.net

import android.util.Log
import java.io.File
import java.io.FileFilter
import java.io.FilenameFilter

/**
 * A file or folder on an added share, at its virtual path (`/omega-net/<id>/...`), so the scanner,
 * the classifier and the probes walk a share with the same File code as a local folder.
 *
 * What a listing returned (folder or file, size, time) is kept with each child, so walking a share
 * costs one SMB request per folder and not one per file. A file made by path alone asks the server
 * once, on first use.
 */
class SmbFile private constructor(
    val share: NetShare,
    /** Path under the share's folder; "" for the source's root. */
    val relative: String,
    private var entry: NetEntry?,
    private var looked: Boolean,
) : File(join(share.root, relative)) {

    private fun entry(): NetEntry? {
        if (!looked) {
            entry = try {
                Smb.stat(share, relative)
            } catch (e: Exception) {
                Log.w(TAG, "stat ${share.label}/$relative: ${e.message}")
                null
            }
            looked = true
        }
        return entry
    }

    fun child(name: String): SmbFile = SmbFile(share, join(relative, name), null, false)

    override fun exists(): Boolean = entry() != null

    override fun isFile(): Boolean = entry()?.directory == false

    override fun isDirectory(): Boolean = entry()?.directory == true

    override fun length(): Long = entry()?.length ?: 0L

    override fun lastModified(): Long = entry()?.modified ?: 0L

    override fun canRead(): Boolean = exists()

    override fun canWrite(): Boolean = false

    override fun isHidden(): Boolean = name.startsWith(".")

    override fun list(): Array<String>? = listFiles()?.map { it.name }?.toTypedArray()

    override fun listFiles(): Array<File>? = try {
        val started = System.currentTimeMillis()
        Smb.list(share, relative).map<NetEntry, File> { SmbFile(share, join(relative, it.name), it, true) }.toTypedArray().also {
            Log.i(TAG, "list ${share.label}/$relative: ${it.size} entries in ${System.currentTimeMillis() - started} ms")
        }
    } catch (e: Exception) {
        Log.w(TAG, "list ${share.label}/$relative: ${e.message}")
        null
    }

    override fun listFiles(filter: FileFilter?): Array<File>? = listFiles()?.filter { filter == null || filter.accept(it) }?.toTypedArray()

    override fun listFiles(filter: FilenameFilter?): Array<File>? = listFiles()?.filter { filter == null || filter.accept(this, it.name) }?.toTypedArray()

    override fun getParentFile(): File? =
        if (relative.isEmpty()) File(NetPaths.ROOT) else SmbFile(share, relative.substringBeforeLast('/', ""), null, false)

    override fun getAbsoluteFile(): File = this

    override fun getCanonicalFile(): File = this

    override fun getCanonicalPath(): String = path

    override fun delete(): Boolean = false

    override fun mkdir(): Boolean = false

    override fun mkdirs(): Boolean = false

    override fun renameTo(dest: File): Boolean = false

    companion object {
        private const val TAG = "OmegaSmb"

        fun of(share: NetShare, relative: String): SmbFile = SmbFile(share, relative.trim('/'), null, false)

        /** The file at a virtual path, or null when the path is local or its share was removed. */
        fun at(path: String): SmbFile? {
            val (id, relative) = NetPaths.split(path) ?: return null
            val share = Smb.shareOf(id) ?: return null
            return of(share, relative)
        }

        private fun join(base: String, name: String): String = if (base.isEmpty()) name else if (name.isEmpty()) base else "$base/$name"
    }
}
