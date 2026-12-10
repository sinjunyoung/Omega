package com.sinjunyoung.omega.game

import android.graphics.Bitmap
import com.sinjunyoung.omega.core.CapturedFrame
import com.sinjunyoung.omega.library.RomEntry
import java.io.File
import java.security.MessageDigest

data class StateSlot(
    val index: Int,
    val stateFile: File,
    val thumbnailFile: File,
) {
    val isAuto: Boolean get() = index == AUTO_SLOT
    val exists: Boolean get() = stateFile.isFile
    val savedAt: Long get() = stateFile.lastModified()

    companion object {
        const val AUTO_SLOT = 0
    }
}

class StateStore(root: File, rom: RomEntry) {
    private val directory = File(File(root, rom.system.name), digest(rom.key))

    fun slots(): List<StateSlot> = (0..SLOT_COUNT).map(::slot)

    fun slot(index: Int): StateSlot = StateSlot(
        index = index,
        stateFile = File(directory, "${name(index)}.state"),
        thumbnailFile = File(directory, "${name(index)}.png"),
    )

    fun write(slot: StateSlot, data: ByteArray, frame: CapturedFrame?) {
        directory.mkdirs()
        val temporary = File(directory, "${slot.stateFile.name}.tmp")
        temporary.writeBytes(data)
        if (!temporary.renameTo(slot.stateFile)) {
            slot.stateFile.delete()
            temporary.renameTo(slot.stateFile)
        }
        if (frame == null) {
            slot.thumbnailFile.delete()
            return
        }
        slot.thumbnailFile.outputStream().use { frame.toBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun read(slot: StateSlot): ByteArray? = slot.stateFile.takeIf { it.isFile }?.readBytes()

    fun delete(slot: StateSlot) {
        slot.stateFile.delete()
        slot.thumbnailFile.delete()
    }

    private fun name(index: Int): String = if (index == StateSlot.AUTO_SLOT) "auto" else "slot$index"

    companion object {
        const val SLOT_COUNT = 9

        private fun digest(value: String): String = MessageDigest.getInstance("SHA-1")
            .digest(value.toByteArray())
            .take(8)
            .joinToString("") { "%02x".format(it) }
    }
}
