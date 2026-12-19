package com.sinjunyoung.omega.ui.controls

import androidx.annotation.StringRes
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.core.WiiController
import com.sinjunyoung.omega.input.InputControl

data class ControlItem(val control: InputControl, val badge: String, @StringRes val caption: Int? = null)

data class ControlGroup(@StringRes val title: Int, val items: List<ControlItem>)

/**
 * The console's own buttons, for the on-screen pad: the same buttons and names as the key settings.
 * [sticks] is how many analog sticks it has (0, 1 or 2); [rightStick] names the second one.
 */
data class PadButtons(
    val face: List<ControlItem>,
    val shoulders: List<ControlItem>,
    val system: List<ControlItem>,
    val sticks: Int = 0,
    val rightStick: String = "R",
)

object ControlLayouts {
    fun padFor(system: GameSystem?, wii: WiiController = WiiController.DEFAULT): PadButtons =
        if (system == GameSystem.WII) {
            PadButtons(wiiFace(wii), wiiShoulders(wii), wiiSystemButtons(wii), wiiSticks(wii))
        } else {
            PadButtons(faceFor(system), shouldersFor(system), systemButtonsFor(system), sticksFor(system), rightStickFor(system))
        }

    private fun wiiSticks(wii: WiiController): Int = when (wii) {
        WiiController.CLASSIC_PRO -> 2
        WiiController.NUNCHUK -> 1
        WiiController.SIDEWAYS, WiiController.UPRIGHT -> 0
    }

    private fun sticksFor(system: GameSystem?): Int = when {
        system == null || !system.hasAnalogStick -> 0
        system == GameSystem.PSP || system == GameSystem.DC || system == GameSystem.NAOMI || system == GameSystem.NAOMI2 -> 1
        else -> 2
    }

    // Mupen64Plus-Next reads the C buttons from the right stick, Azahar the C-Stick, Dolphin the GameCube C-Stick.
    private fun rightStickFor(system: GameSystem?): String = when (system) {
        GameSystem.N64, GameSystem.N3DS, GameSystem.GC -> "C"
        else -> "R"
    }

    fun groupsFor(system: GameSystem?, wii: WiiController = WiiController.DEFAULT): List<ControlGroup> {
        val pad = padFor(system, wii)
        return listOfNotNull(
            ControlGroup(R.string.controls_group_direction, DIRECTIONS),
            pad.face.takeIf { it.isNotEmpty() }?.let { ControlGroup(R.string.controls_group_face, it) },
            pad.shoulders.takeIf { it.isNotEmpty() }?.let { ControlGroup(R.string.controls_group_shoulder, it) },
            ControlGroup(R.string.controls_group_system, pad.system),
            ControlGroup(R.string.controls_group_app, appItems(system)),
            ControlGroup(R.string.controls_group_hotkeys, HOTKEYS),
        )
    }

    private val HOTKEYS = listOf(
        ControlItem(InputControl.Hotkey, "HK", R.string.controls_hotkey_enable),
        ControlItem(InputControl.SaveState, "S", R.string.controls_hotkey_save),
        ControlItem(InputControl.LoadState, "L", R.string.controls_hotkey_load),
        ControlItem(InputControl.SlotPrevious, "◀", R.string.controls_hotkey_slot_previous),
        ControlItem(InputControl.SlotNext, "▶", R.string.controls_hotkey_slot_next),
        ControlItem(InputControl.FastForward, "»", R.string.controls_hotkey_fast_forward),
        ControlItem(InputControl.Quit, "⏻", R.string.controls_hotkey_quit),
    )

    private fun appItems(system: GameSystem?): List<ControlItem> = listOfNotNull(
        ControlItem(InputControl.Menu, "≡", R.string.controls_menu),
        if (system?.isDualScreen == true) ControlItem(InputControl.SwapScreens, "⇅", R.string.controls_swap_screens) else null,
    )

    private val DIRECTIONS = listOf(
        ControlItem(InputControl.Up, "↑"),
        ControlItem(InputControl.Down, "↓"),
        ControlItem(InputControl.Left, "←"),
        ControlItem(InputControl.Right, "→"),
    )

    private fun wiiFace(wii: WiiController): List<ControlItem> = when (wii) {
        WiiController.CLASSIC_PRO -> items(InputControl.A to "A", InputControl.B to "B", InputControl.X to "X", InputControl.Y to "Y")
        WiiController.NUNCHUK -> items(InputControl.A to "A", InputControl.B to "B", InputControl.X to "C", InputControl.Y to "Z")
        WiiController.SIDEWAYS -> items(InputControl.B to "1", InputControl.A to "2", InputControl.X to "A", InputControl.Y to "B")
        WiiController.UPRIGHT -> items(InputControl.A to "A", InputControl.B to "B", InputControl.X to "1", InputControl.Y to "2")
    }

    private fun wiiShoulders(wii: WiiController): List<ControlItem> = when (wii) {
        WiiController.CLASSIC_PRO -> items(InputControl.L to "L", InputControl.R to "R", InputControl.L2 to "ZL", InputControl.R2 to "ZR")
        WiiController.NUNCHUK -> listOf(
            ControlItem(InputControl.R2, "≋", R.string.wii_shake_remote),
            ControlItem(InputControl.L2, "≋", R.string.wii_shake_nunchuk),
        )
        WiiController.SIDEWAYS, WiiController.UPRIGHT -> listOf(ControlItem(InputControl.R2, "≋", R.string.wii_shake_remote))
    }

    private fun wiiSystemButtons(wii: WiiController): List<ControlItem> = when (wii) {
        WiiController.NUNCHUK -> items(
            InputControl.R to "+",
            InputControl.L to "−",
            InputControl.Start to "1",
            InputControl.Select to "2",
            InputControl.R3 to "HOME",
        )
        else -> items(InputControl.Start to "+", InputControl.Select to "−", InputControl.R3 to "HOME")
    }

    private fun items(vararg pairs: Pair<InputControl, String>): List<ControlItem> = pairs.map { ControlItem(it.first, it.second) }

    private fun faceFor(system: GameSystem?): List<ControlItem> = when (system) {
        GameSystem.NES, GameSystem.GB, GameSystem.GBC, GameSystem.GBA, GameSystem.MSX, GameSystem.WS, GameSystem.WSC -> items(InputControl.A to "A", InputControl.B to "B")
        GameSystem.N64 -> items(InputControl.B to "A", InputControl.Y to "B")
        // Genesis Plus GX and PicoDrive: Button 1 on the RetroPad's B, Button 2 on A (as the Mega Drive's B and C).
        GameSystem.SMS, GameSystem.GG -> items(InputControl.B to "1", InputControl.A to "2")
        GameSystem.GENESIS, GameSystem.SEGACD -> items(
            InputControl.Y to "A",
            InputControl.B to "B",
            InputControl.A to "C",
            InputControl.L to "X",
            InputControl.X to "Y",
            InputControl.R to "Z",
        )
        // Beetle Saturn and Yabause; YabaSanshiro reads C and Z the other way round and is swapped by its CoreProfile.
        GameSystem.SATURN -> items(
            InputControl.B to "A",
            InputControl.A to "B",
            InputControl.R to "C",
            InputControl.Y to "X",
            InputControl.X to "Y",
            InputControl.L to "Z",
        )
        GameSystem.PS1, GameSystem.PS2, GameSystem.PS3, GameSystem.PSP, GameSystem.VITA -> items(InputControl.B to "✕", InputControl.A to "○", InputControl.Y to "□", InputControl.X to "△")
        // hakuX and Xenia (libretro_hid.cc) both read A from the RetroPad's B, B from A, X from Y and Y from X.
        GameSystem.XBOX, GameSystem.XBOX360 -> items(InputControl.B to "A", InputControl.A to "B", InputControl.Y to "X", InputControl.X to "Y")
        // Beetle NeoPop and RACE both read the console's A from the RetroPad's B and its B from the RetroPad's A.
        GameSystem.NGP, GameSystem.NGPC -> items(InputControl.B to "A", InputControl.A to "B")
        // Beetle PCE Fast and Geargrafx: I and II on the RetroPad's A and B (III to VI of the six-button pad on Y, X, L, R).
        GameSystem.PCE, GameSystem.PCECD -> items(InputControl.A to "I", InputControl.B to "II")
        GameSystem.ARCADE, GameSystem.NAOMI, GameSystem.NAOMI2 -> items(
            InputControl.B to "1",
            InputControl.A to "2",
            InputControl.Y to "3",
            InputControl.X to "4",
            InputControl.L to "5",
            InputControl.R to "6",
        )
        else -> items(InputControl.A to "A", InputControl.B to "B", InputControl.X to "X", InputControl.Y to "Y")
    }

    private fun shouldersFor(system: GameSystem?): List<ControlItem> = when (system) {
        GameSystem.NES, GameSystem.GB, GameSystem.GBC, GameSystem.GENESIS, GameSystem.SEGACD, GameSystem.ARCADE, GameSystem.NAOMI, GameSystem.NAOMI2, GameSystem.WII, GameSystem.PC98, GameSystem.EASYRPG, GameSystem.MSX, GameSystem.NGP, GameSystem.NGPC, GameSystem.PCE, GameSystem.PCECD, GameSystem.SMS, GameSystem.GG -> emptyList()
        // Saturn L and R are the RetroPad's L2 and R2 in every Saturn core; L and R are Z and C (see faceFor).
        GameSystem.SATURN -> items(InputControl.L2 to "L", InputControl.R2 to "R")
        GameSystem.DC -> items(InputControl.L2 to "LT", InputControl.R2 to "RT")
        GameSystem.GC -> items(InputControl.L2 to "L", InputControl.R2 to "R", InputControl.R to "Z")
        GameSystem.SNES, GameSystem.GBA, GameSystem.NDS, GameSystem.PSP, GameSystem.RGSS -> items(InputControl.L to "L", InputControl.R to "R")
        GameSystem.N3DS -> items(InputControl.L to "L", InputControl.R to "R", InputControl.L2 to "ZL", InputControl.R2 to "ZR")
        GameSystem.WIIU -> items(
            InputControl.L to "L",
            InputControl.R to "R",
            InputControl.L2 to "ZL",
            InputControl.R2 to "ZR",
            InputControl.L3 to "L3",
            InputControl.R3 to "R3",
        )
        GameSystem.N64 -> items(InputControl.L to "L", InputControl.R to "R", InputControl.L2 to "Z")
        // Beetle Cygne puts the Y pad (Y1 up, Y2 right, Y3 down, Y4 left) on R2, R, L2 and L; the D-pad is the X pad.
        GameSystem.WS, GameSystem.WSC -> items(
            InputControl.L to "Y4",
            InputControl.R to "Y2",
            InputControl.L2 to "Y3",
            InputControl.R2 to "Y1",
        )
        GameSystem.VITA -> items(InputControl.L to "L", InputControl.R to "R", InputControl.L2 to "REAR")
        GameSystem.XBOX -> items(
            InputControl.L to "WH",
            InputControl.R to "BK",
            InputControl.L2 to "LT",
            InputControl.R2 to "RT",
            InputControl.L3 to "LS",
            InputControl.R3 to "RS",
        )
        GameSystem.XBOX360 -> items(
            InputControl.L to "LB",
            InputControl.R to "RB",
            InputControl.L2 to "LT",
            InputControl.R2 to "RT",
            InputControl.L3 to "LS",
            InputControl.R3 to "RS",
        )
        GameSystem.PS1, GameSystem.PS2, GameSystem.PS3 -> items(
            InputControl.L to "L1",
            InputControl.R to "R1",
            InputControl.L2 to "L2",
            InputControl.R2 to "R2",
            InputControl.L3 to "L3",
            InputControl.R3 to "R3",
        )
        null -> items(
            InputControl.L to "L",
            InputControl.R to "R",
            InputControl.L2 to "L2",
            InputControl.R2 to "R2",
            InputControl.L3 to "L3",
            InputControl.R3 to "R3",
        )
    }

    private fun systemButtonsFor(system: GameSystem?): List<ControlItem> = when (system) {
        GameSystem.N64 -> items(InputControl.Start to "START")
        GameSystem.SMS -> items(InputControl.Start to "PAUSE")
        GameSystem.GG -> items(InputControl.Start to "START")
        GameSystem.GENESIS, GameSystem.SEGACD -> items(InputControl.Start to "START", InputControl.Select to "MODE")
        GameSystem.ARCADE, GameSystem.NAOMI, GameSystem.NAOMI2 -> items(InputControl.Start to "START", InputControl.Select to "COIN")
        GameSystem.SATURN, GameSystem.DC, GameSystem.GC -> items(InputControl.Start to "START")
        GameSystem.XBOX, GameSystem.XBOX360 -> items(InputControl.Start to "START", InputControl.Select to "BACK")
        GameSystem.WIIU -> items(InputControl.Start to "+", InputControl.Select to "−")
        GameSystem.MSX -> items(InputControl.Select to "KEYBOARD")
        GameSystem.WS, GameSystem.WSC -> items(InputControl.Start to "START", InputControl.Select to "ROTATE")
        GameSystem.NGP, GameSystem.NGPC -> items(InputControl.Start to "OPTION")
        GameSystem.PCE, GameSystem.PCECD -> items(InputControl.Start to "RUN", InputControl.Select to "SELECT")
        else -> items(InputControl.Start to "START", InputControl.Select to "SELECT")
    }
}
