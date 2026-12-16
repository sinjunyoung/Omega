package com.sinjunyoung.omega.game

import android.graphics.Bitmap
import com.sinjunyoung.omega.core.CapturedFrame
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.core.SavedState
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

class StateStore(root: File, rom: RomEntry, coreId: String) {
    private val directory = directory(root, rom, coreId).also { target ->
        val legacy = File(File(root, rom.system.name), digest(rom.key))
        if (!target.exists() && legacy.isDirectory && LEGACY_CORES[rom.system] == coreId) {
            target.parentFile?.mkdirs()
            legacy.renameTo(target)
        }
    }

    fun slots(): List<StateSlot> = (0..SLOT_COUNT).map(::slot)

    fun slot(index: Int): StateSlot = StateSlot(
        index = index,
        stateFile = File(directory, "${name(index)}.state"),
        thumbnailFile = File(directory, "${name(index)}.png"),
    )

    fun write(slot: StateSlot, state: SavedState, frame: CapturedFrame?): Boolean {
        directory.mkdirs()
        val temporary = File(directory, "${slot.stateFile.name}.tmp")
        if (!state.writeTo(temporary)) {
            temporary.delete()
            return false
        }
        if (!temporary.renameTo(slot.stateFile)) {
            slot.stateFile.delete()
            temporary.renameTo(slot.stateFile)
        }
        if (frame == null) {
            slot.thumbnailFile.delete()
            return true
        }
        slot.thumbnailFile.outputStream().use { frame.toBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        return true
    }

    fun delete(slot: StateSlot) {
        slot.stateFile.delete()
        slot.thumbnailFile.delete()
    }

    private fun name(index: Int): String = if (index == StateSlot.AUTO_SLOT) "auto" else "slot$index"

    companion object {
        const val SLOT_COUNT = 9

        fun directory(root: File, rom: RomEntry, coreId: String): File = File(File(File(root, rom.system.name), coreId), digest(rom.key))

        fun directories(root: File, rom: RomEntry): Map<String, File> =
            File(root, rom.system.name).listFiles()
                ?.filter { it.isDirectory }
                ?.associate { it.name to File(it, digest(rom.key)) }
                ?.filterValues { it.isDirectory }
                .orEmpty()

        private val LEGACY_CORES = mapOf(
            GameSystem.NES to "fceumm",
            GameSystem.SNES to "snes9x",
            GameSystem.GB to "sameboy-gb",
            GameSystem.GBC to "sameboy-gbc",
            GameSystem.GBA to "mgba",
            GameSystem.N64 to "mupen64plus-next",
            GameSystem.GENESIS to "genesis-plus-gx",
            GameSystem.PS1 to "swanstation",
            GameSystem.NDS to "melonds",
            GameSystem.PSP to "ppsspp",
            GameSystem.ARCADE to "fbneo",
        )

        private fun digest(value: String): String = MessageDigest.getInstance("SHA-1")
            .digest(value.toByteArray())
            .take(8)
            .joinToString("") { "%02x".format(it) }
    }
}
