package com.sinjunyoung.omega.esde

/** When a helpsystem, clock or systemstatus element shows: in the views, in the menu, both or never. */
enum class ComponentScope { SHARED, VIEW, MENU, NONE }

private fun scopeOf(value: String?): ComponentScope = when (value) {
    "view" -> ComponentScope.VIEW
    "menu" -> ComponentScope.MENU
    "none" -> ComponentScope.NONE
    else -> ComponentScope.SHARED
}

/** A help entry: the button (ES-DE's prompt name: "a", "up/down", "start"...) and what it does. */
data class HelpPrompt(val button: String, val label: String)

/** The background some overlay elements draw behind themselves. */
class OverlayBackground(
    val color: Long,
    val colorEnd: Long,
    val horizontal: Boolean,
    /** Left and right padding, px. */
    val paddingX: Vec2,
    /** Top and bottom padding, px. */
    val paddingY: Vec2,
    val cornerRadius: Float,
) {
    val visible: Boolean get() = color != 0L

    companion object {
        val None = OverlayBackground(0L, 0L, true, Vec2.Zero, Vec2.Zero, 0f)

        /** The background* properties of a helpsystem, clock or systemstatus element. */
        fun from(element: ThemeElement?, screenWidth: Float, screenHeight: Float, paddingNeedsColor: Boolean): OverlayBackground {
            element ?: return None
            val color = element.color("backgroundColor") ?: 0L
            if (paddingNeedsColor && color == 0L) {
                return None
            }
            return OverlayBackground(
                color = color,
                colorEnd = element.color("backgroundColorEnd") ?: color,
                horizontal = element.string("backgroundGradientType") != "vertical",
                paddingX = element.pair("backgroundHorizontalPadding")?.clamp(0f, 1f)?.let { Vec2(it.x * screenWidth, it.y * screenWidth) } ?: Vec2.Zero,
                paddingY = element.pair("backgroundVerticalPadding")?.clamp(0f, 1f)?.let { Vec2(it.x * screenHeight, it.y * screenHeight) } ?: Vec2.Zero,
                cornerRadius = (element.float("backgroundCornerRadius") ?: 0f).coerceIn(0f, 0.5f) * screenWidth,
            )
        }
    }
}

/**
 * A `<helpsystem>` as HelpComponent::applyTheme reads it, or its defaults when the view has none (Window's own help). Sizes
 * in px. The dimmed variants are for ES-DE's menus, which Omega doesn't draw over a theme, so they aren't read.
 */
class HelpSpec(
    val pos: Vec2,
    val origin: Vec2,
    val rotation: Float,
    val rotationOrigin: Vec2,
    val textColor: Long,
    val iconColor: Long,
    val fontPath: String?,
    /** The font size the row height comes from (its 'S' height x 1.25). */
    val fontSize: Float,
    /** The label font: smaller when entryRelativeScale is under 1. */
    val textFontSize: Float,
    /** Icons are the row height, divided by entryRelativeScale when that's 1 or more. */
    val iconScale: Float,
    val scope: ComponentScope,
    /** Help entries shown; empty for all. */
    val entries: List<String>,
    val iconFirst: Boolean,
    val entrySpacing: Float,
    val iconTextSpacing: Float,
    val letterCase: LetterCase,
    val background: OverlayBackground,
    val opacity: Float,
    /** customButtonIcon overrides by icon name (button_a_XBOX, dpad_updown...). */
    val customIcons: Map<String, String>,
) {
    fun shows(button: String): Boolean = entries.isEmpty() || button in entries

    /** HelpComponent::assignIcons for the default controller type (xbox): the icon name for a prompt's button. */
    fun iconName(button: String): String? = when (button) {
        "up/down" -> "dpad_updown"
        "up" -> "dpad_up"
        "down" -> "dpad_down"
        "left/right" -> "dpad_leftright"
        "up/down/left/right" -> "dpad_all"
        "thumbstickclick" -> "thumbstick_click"
        "l" -> "button_l"
        "r" -> "button_r"
        "lr" -> "button_lr"
        "lt" -> "button_lt"
        "rt" -> "button_rt"
        "ltrt" -> "button_ltrt"
        "a" -> "button_a_XBOX"
        "b" -> "button_b_XBOX"
        "x" -> "button_x_XBOX"
        "y" -> "button_y_XBOX"
        "back" -> "button_back_XBOX"
        "start" -> "button_start_XBOX"
        else -> null
    }

    /** The theme's icon for [button], else ES-DE's (help/<name>.svg under [builtins]). */
    fun iconPath(button: String, builtins: java.io.File): String? {
        val name = iconName(button) ?: return null
        // dpad_up and dpad_down have no customButtonIcon in ES-DE's list but are read the same way.
        customIcons[name]?.let { return it }
        return java.io.File(java.io.File(builtins, "help"), "$name.svg").path
    }

    companion object {
        /** HelpComponent's entry order, also the order Window::setHelpPrompts sorts by (last first). */
        val allowedEntries = listOf(
            "thumbstickclick", "lr", "ltrt", "up/down/left/right", "up/down", "up", "down", "left/right", "rt", "lt", "r", "l", "y", "x",
            "b", "a", "start", "back",
        )

        fun from(element: ThemeElement?, screenWidth: Float, screenHeight: Float): HelpSpec {
            val vertical = screenHeight > screenWidth
            val screenSize = if (vertical) screenWidth else screenHeight
            // HelpComponent's own font: 0.025 of the width on vertical screens, else FONT_SIZE_SMALL.
            val defaultFont = if (vertical) 0.025f * screenWidth else 0.035f * minOf(screenWidth, screenHeight)
            val relativeScale = element?.float("entryRelativeScale")?.coerceIn(0.2f, 3f) ?: 1f
            val fontSize = element?.float("fontSize")?.let { (screenSize * it).coerceIn(screenSize * 0.001f, screenSize * 1.5f) } ?: defaultFont
            val entries = element?.string("entries")?.let { value ->
                val listed = value.lowercase().split(',', ' ', '\t', '\n', '\r').filter { it.isNotEmpty() }
                if ("all" in listed) emptyList() else allowedEntries.filter { it in listed }
            }.orEmpty()
            val customIcons = element?.properties.orEmpty().entries
                .filter { it.key.startsWith("button_") && it.value is String }
                .associate { it.key.removePrefix("button_") to it.value as String }
            return HelpSpec(
                pos = element?.pair("pos")?.let { Vec2(it.x * screenWidth, it.y * screenHeight) }
                    ?: Vec2(screenWidth * 0.012f, screenHeight * (if (vertical) 0.975f else 0.9515f)),
                origin = element?.pair("origin") ?: Vec2.Zero,
                rotation = element?.float("rotation") ?: 0f,
                rotationOrigin = element?.pair("rotationOrigin")?.clamp(0f, 1f) ?: Vec2(0.5f, 0.5f),
                textColor = element?.color("textColor") ?: 0x777777FF,
                iconColor = element?.color("iconColor") ?: 0x777777FF,
                fontPath = element?.path("fontPath"),
                fontSize = fontSize,
                textFontSize = if (relativeScale < 1f) fontSize * relativeScale else fontSize,
                iconScale = if (relativeScale < 1f) 1f else 1f / relativeScale,
                scope = scopeOf(element?.string("scope")),
                entries = entries,
                iconFirst = element?.string("entryLayout") != "textFirst",
                entrySpacing = (element?.float("entrySpacing")?.coerceIn(0f, 0.04f) ?: 0.00833f) * screenWidth,
                iconTextSpacing = (element?.float("iconTextSpacing")?.coerceIn(0f, 0.04f) ?: 0.00416f) * screenWidth,
                letterCase = when (element?.string("letterCase")) {
                    "lowercase" -> LetterCase.LOWERCASE
                    "capitalize" -> LetterCase.CAPITALIZE
                    else -> LetterCase.UPPERCASE
                },
                background = OverlayBackground.from(element, screenWidth, screenHeight, paddingNeedsColor = false),
                opacity = element?.float("opacity")?.coerceIn(0.2f, 1f) ?: 1f,
                customIcons = customIcons,
            )
        }

        /**
         * Window::setHelpPrompts: one entry per button (the first wins), up/down and left/right with the same label joined
         * into up/down/left/right, then sorted in the fixed order.
         */
        fun arrange(prompts: List<HelpPrompt>): List<HelpPrompt> {
            val added = ArrayList<HelpPrompt>()
            val seenButtons = HashSet<String>()
            val seenLabels = HashMap<String, Int>()
            for (prompt in prompts) {
                if (!seenButtons.add(prompt.button)) {
                    continue
                }
                val index = seenLabels[prompt.label]
                if (index != null) {
                    val other = added[index].button
                    if ((prompt.button == "up/down" && other != "left/right") || (prompt.button == "left/right" && other != "up/down")) {
                        added[index] = added[index].copy(button = "up/down/left/right")
                    } else {
                        added += prompt
                    }
                } else {
                    seenLabels[prompt.label] = added.size
                    added += prompt
                }
            }
            return added.sortedByDescending { allowedEntries.indexOf(it.button).coerceAtLeast(0) }
        }
    }
}

/** A `<systemstatus>` (SystemStatusComponent::applyTheme), or its defaults. Sizes in px. */
class StatusSpec(
    val pos: Vec2,
    val origin: Vec2,
    val rotation: Float,
    val rotationOrigin: Vec2,
    val height: Float,
    val scope: ComponentScope,
    val fontPath: String?,
    val textSize: Float,
    val color: Long,
    val background: OverlayBackground,
    val entries: List<String>,
    val entrySpacing: Float,
    val opacity: Float,
    /** customIcon overrides by icon name without "icon_" (wifi, battery_low...). */
    val customIcons: Map<String, String>,
) {
    fun iconPath(name: String, builtins: java.io.File): String =
        customIcons[name] ?: java.io.File(java.io.File(builtins, "systemstatus"), "$name.svg").path

    companion object {
        val allowedEntries = listOf("bluetooth", "wifi", "cellular", "battery")

        fun from(element: ThemeElement?, screenWidth: Float, screenHeight: Float): StatusSpec {
            val scale = if (screenHeight > screenWidth) screenWidth else screenHeight
            val height = element?.float("height")?.let { Math.round((it * scale).coerceIn(0.01f * scale, 0.5f * scale)).toFloat() }
                ?: Math.round(0.035f * scale).toFloat()
            val textScale = element?.float("textRelativeScale")?.coerceIn(0.5f, 1f) ?: 0.9f
            val entries = element?.string("entries")?.let { value ->
                val listed = value.lowercase().split(',', ' ', '\t', '\n', '\r').filter { it.isNotEmpty() }
                if ("all" in listed) allowedEntries else allowedEntries.filter { it in listed }
            } ?: allowedEntries
            val customIcons = element?.properties.orEmpty().entries
                .filter { it.key.startsWith("icon_icon_") && it.value is String }
                .associate { it.key.removePrefix("icon_icon_") to it.value as String }
            return StatusSpec(
                pos = element?.pair("pos")?.let { Vec2(it.x * screenWidth, it.y * screenHeight) } ?: Vec2(0.982f * screenWidth, 0.016f * screenHeight),
                origin = element?.pair("origin") ?: Vec2(1f, 0f),
                rotation = element?.float("rotation") ?: 0f,
                rotationOrigin = element?.pair("rotationOrigin")?.clamp(0f, 1f) ?: Vec2(0.5f, 0.5f),
                height = height,
                scope = scopeOf(element?.string("scope")),
                fontPath = element?.path("fontPath"),
                textSize = height * textScale,
                color = element?.color("color") ?: 0xFFFFFFFF,
                background = OverlayBackground.from(element, screenWidth, screenHeight, paddingNeedsColor = true),
                entries = entries,
                entrySpacing = element?.float("entrySpacing")?.let { Math.round(it.coerceIn(0f, 0.04f) * screenWidth).toFloat() } ?: (0.005f * screenWidth),
                opacity = element?.float("opacity")?.coerceIn(0f, 1f) ?: 1f,
                customIcons = customIcons,
            )
        }

        /** SystemStatusComponent::updateGrid's battery icon for a capacity (0-100) or charging. */
        fun batteryIcon(capacity: Int, charging: Boolean): String = when {
            charging -> "battery_charging"
            capacity in 0..25 -> "battery_low"
            capacity in 26..60 -> "battery_medium"
            capacity in 61..90 -> "battery_high"
            else -> "battery_full"
        }
    }
}

/** A `<clock>` (DateTimeComponent in clock mode), or its defaults. Sizes in px. */
class ClockSpec(
    val pos: Vec2,
    val size: Vec2?,
    val origin: Vec2,
    val rotation: Float,
    val rotationOrigin: Vec2,
    val scope: ComponentScope,
    val fontPath: String?,
    val fontSize: Float,
    val horizontalAlignment: HAlign,
    val verticalAlignment: VAlign,
    val color: Long,
    val background: OverlayBackground,
    val format: String,
    val opacity: Float,
) {
    companion object {
        fun from(element: ThemeElement?, screenWidth: Float, screenHeight: Float): ClockSpec {
            val vertical = screenHeight > screenWidth
            val screenSize = if (vertical) screenWidth else screenHeight
            val size = element?.pair("size")?.let { Vec2(it.x * screenWidth, it.y * screenHeight) }
            var fontSize = element?.float("fontSize")?.let { (screenSize * it).coerceIn(screenSize * 0.001f, screenSize * 1.5f) }
                ?: (0.035f * minOf(screenWidth, screenHeight))
            // The font may overflow the element's height by 100 %.
            if (size != null && size.y > 0f && fontSize > size.y * 2f) {
                fontSize = size.y * 2f
            }
            return ClockSpec(
                pos = element?.pair("pos")?.let { Vec2(it.x * screenWidth, it.y * screenHeight) } ?: Vec2(0.018f * screenWidth, 0.016f * screenHeight),
                size = size,
                origin = element?.pair("origin")?.clamp(0f, 1f) ?: Vec2.Zero,
                rotation = element?.float("rotation") ?: 0f,
                rotationOrigin = element?.pair("rotationOrigin")?.clamp(0f, 1f) ?: Vec2(0.5f, 0.5f),
                scope = scopeOf(element?.string("scope")),
                fontPath = element?.path("fontPath"),
                fontSize = fontSize,
                horizontalAlignment = when (element?.string("horizontalAlignment")) {
                    "center" -> HAlign.CENTER
                    "right" -> HAlign.RIGHT
                    else -> HAlign.LEFT
                },
                verticalAlignment = when (element?.string("verticalAlignment")) {
                    "top" -> VAlign.TOP
                    "bottom" -> VAlign.BOTTOM
                    else -> VAlign.CENTER
                },
                color = element?.color("color") ?: 0xFFFFFFFF,
                background = OverlayBackground.from(element, screenWidth, screenHeight, paddingNeedsColor = true),
                format = element?.string("format") ?: "%H:%M",
                opacity = element?.float("opacity")?.coerceIn(0f, 1f) ?: 1f,
            )
        }
    }
}

/** The helpsystem, clock and systemstatus elements of a view; each list has the defaults when the view defines none. */
class ViewOverlays(val help: List<HelpSpec>, val clocks: List<ClockSpec>, val statuses: List<StatusSpec>) {
    companion object {
        /** SystemView::populate / GamelistView: the elements of [view], or one default element of a kind the view lacks. */
        fun from(data: ThemeData, view: String, screenWidth: Float, screenHeight: Float): ViewOverlays {
            val elements = data.elements(view).values
            val help = elements.filter { it.type == "helpsystem" }.map { HelpSpec.from(it, screenWidth, screenHeight) }
                .ifEmpty { listOf(HelpSpec.from(null, screenWidth, screenHeight)) }
            val clocks = elements.filter { it.type == "clock" }.map { ClockSpec.from(it, screenWidth, screenHeight) }
                .ifEmpty { listOf(ClockSpec.from(null, screenWidth, screenHeight)) }
            val statuses = elements.filter { it.type == "systemstatus" }.map { StatusSpec.from(it, screenWidth, screenHeight) }
                .ifEmpty { listOf(StatusSpec.from(null, screenWidth, screenHeight)) }
            return ViewOverlays(help, clocks, statuses)
        }
    }
}
