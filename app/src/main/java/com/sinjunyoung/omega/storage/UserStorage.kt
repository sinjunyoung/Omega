package com.sinjunyoung.omega.storage

import android.content.Context
import android.os.Environment
import com.sinjunyoung.omega.library.StorageAccess
import java.io.File

object UserStorage {
    const val FOLDER = "Omega"
    val MOVED = listOf("saves", "states", "system", "data")

    fun external(): File = File(Environment.getExternalStorageDirectory(), FOLDER)

    fun root(context: Context): File {
        if (StorageAccess.granted(context)) {
            val target = external()
            if ((target.isDirectory || target.mkdirs()) && target.canWrite()) {
                return target
            }
        }
        return context.filesDir
    }

    fun isExternal(context: Context): Boolean = root(context) != context.filesDir
}
