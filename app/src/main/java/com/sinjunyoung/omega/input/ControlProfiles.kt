package com.sinjunyoung.omega.input

import android.content.Context
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.library.RomEntry

enum class ControlOrigin {
    Auto,
    Global,
    Platform,
    Game,
}

sealed interface ControlScope {
    val origin: ControlOrigin
    val storageKey: String
    val system: GameSystem?

    data object Global : ControlScope {
        override val origin = ControlOrigin.Global
        override val storageKey = "global"
        override val system: GameSystem? = null
    }

    data class Platform(override val system: GameSystem) : ControlScope {
        override val origin = ControlOrigin.Platform
        override val storageKey: String get() = "system_${system.name}"
    }

    data class Game(override val system: GameSystem, val romKey: String) : ControlScope {
        override val origin = ControlOrigin.Game
        override val storageKey: String get() = "game_$romKey"
    }

    companion object {
        fun chainFor(rom: RomEntry): List<ControlScope> = listOf(Game(rom.system, rom.key), Platform(rom.system), Global)

        fun chainFor(system: GameSystem): List<ControlScope> = listOf(Platform(system), Global)
    }
}

data class ResolvedControl(val inputs: List<PhysicalInput>, val origin: ControlOrigin)

class ControlProfiles(context: Context) {
    private val preferences = context.getSharedPreferences("omega_controls", Context.MODE_PRIVATE)

    fun overrides(scope: ControlScope): Map<InputControl, PhysicalInput?> {
        val stored = preferences.getString(scope.storageKey, null) ?: return emptyMap()
        val result = linkedMapOf<InputControl, PhysicalInput?>()
        for (entry in stored.split(SEPARATOR)) {
            val name = entry.substringBefore('=', "")
            val control = InputControl.of(name) ?: continue
            val value = entry.substringAfter('=', "")
            if (value == NONE) {
                result[control] = null
            } else {
                PhysicalInput.parse(value)?.let { result[control] = it }
            }
        }
        return result
    }

    fun bind(scope: ControlScope, control: InputControl, input: PhysicalInput?) {
        val updated = overrides(scope).toMutableMap()
        if (input != null) {
            updated.entries.removeAll { it.key != control && it.value == input }
        }
        updated[control] = input
        save(scope, updated)
    }

    fun clear(scope: ControlScope, control: InputControl) {
        save(scope, overrides(scope) - control)
    }

    fun reset(scope: ControlScope) {
        preferences.edit().remove(scope.storageKey).apply()
    }

    fun resolve(scope: ControlScope): Map<InputControl, ResolvedControl> {
        val table = InputBindings.automatic(scope.system).mapValues { ResolvedControl(it.value, ControlOrigin.Auto) }.toMutableMap()
        for (layer in layersFor(scope)) {
            for ((control, input) in overrides(layer)) {
                if (input != null) {
                    for (other in table.keys.toList()) {
                        val resolved = table.getValue(other)
                        if (input in resolved.inputs) {
                            table[other] = resolved.copy(inputs = resolved.inputs - input)
                        }
                    }
                }
                table[control] = ResolvedControl(listOfNotNull(input), layer.origin)
            }
        }
        return InputControl.entries.associateWith { table[it] ?: ResolvedControl(emptyList(), ControlOrigin.Auto) }
    }

    fun bindings(rom: RomEntry): InputBindings =
        InputBindings(resolve(ControlScope.Game(rom.system, rom.key)).mapValues { it.value.inputs })

    private fun layersFor(scope: ControlScope): List<ControlScope> = when (scope) {
        ControlScope.Global -> listOf(ControlScope.Global)
        is ControlScope.Platform -> listOf(ControlScope.Global, scope)
        is ControlScope.Game -> listOf(ControlScope.Global, ControlScope.Platform(scope.system), scope)
    }

    private fun save(scope: ControlScope, values: Map<InputControl, PhysicalInput?>) {
        if (values.isEmpty()) {
            reset(scope)
            return
        }
        val encoded = values.entries.joinToString(SEPARATOR) { (control, input) -> "${control.name}=${input?.id ?: NONE}" }
        preferences.edit().putString(scope.storageKey, encoded).apply()
    }

    private companion object {
        const val SEPARATOR = ","
        const val NONE = "-"
    }
}
