package com.sinjunyoung.omega.storage

import android.content.Context
import android.util.Log
import com.sinjunyoung.omega.home.PlayStatsStore
import com.sinjunyoung.omega.library.RomMetadataStore
import java.io.File
import java.io.IOException

object StorageMigration {
    private const val TAG = "OmegaStorage"
    private const val DATA = "data"

    fun pending(context: Context): Boolean =
        UserStorage.isExternal(context) && UserStorage.MOVED.any { hasFiles(File(context.filesDir, it)) }

    @Synchronized
    fun run(context: Context) {
        val target = UserStorage.root(context)
        if (target == context.filesDir) {
            return
        }
        val started = System.currentTimeMillis()
        var moved = 0
        var failed = 0
        // library.db and plays.db are moved closed (a connection left open would go on writing the deleted file in the
        // app's storage), and open in the new place at the next call
        val data = File(target, DATA)
        RomMetadataStore.moving(data) {
            PlayStatsStore.moving(data) {
                for (name in UserStorage.MOVED) {
                    val source = File(context.filesDir, name)
                    if (!source.exists()) continue
                    val result = move(source, File(target, name))
                    moved += result.first
                    failed += result.second
                }
            }
        }
        Log.i(TAG, "moved $moved files to ${target.path}, $failed failed (${System.currentTimeMillis() - started} ms)")
    }

    private fun move(source: File, target: File): Pair<Int, Int> {
        if (source.isDirectory) {
            var moved = 0
            var failed = 0
            target.mkdirs()
            source.listFiles()?.forEach { child ->
                val result = move(child, File(target, child.name))
                moved += result.first
                failed += result.second
            }
            source.delete()
            return moved to failed
        }
        return try {
            if (!target.exists() || source.lastModified() > target.lastModified()) {
                copy(source, target)
            }
            if (!source.delete()) {
                throw IOException("cannot delete ${source.path}")
            }
            1 to 0
        } catch (e: Exception) {
            Log.w(TAG, "move failed: ${source.path} -> ${target.path}", e)
            0 to 1
        }
    }

    private fun copy(source: File, target: File) {
        if (source.renameTo(target)) {
            return
        }
        val temporary = File(target.parentFile, "${target.name}.moving")
        source.copyTo(temporary, overwrite = true)
        temporary.setLastModified(source.lastModified())
        if (target.exists() && !target.delete() || !temporary.renameTo(target)) {
            temporary.delete()
            throw IOException("cannot replace ${target.path}")
        }
    }

    private fun hasFiles(directory: File): Boolean =
        directory.walkTopDown().any { it.isFile }
}
