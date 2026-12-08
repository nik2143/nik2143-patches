/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */
package app.morphe.patches.trenitalia.layout.darkmode

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.resourceId
import app.morphe.patches.trenitalia.shared.Constants.COMPATIBILITY_TRENITALIA
import app.morphe.patcher.resourceLiteral
import app.morphe.patcher.util.matchAllMethodIndicesForEach
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import org.w3c.dom.Element

/*
 * Trenitalia's theme already extends Theme.MaterialComponents.DayNight, but:
 *  - HostActivity (the only activity) forces AppCompat's MODE_NIGHT_NO;
 *  - the app palette (res/values/colors.xml: app_background, app_base_text_and_icon, grey_*,
 *    secondary_*, ...) has no night variant;
 *  - the base fragment paints a screen's root white in code when its layout set no background.
 * This patch:
 *  1. switches the night mode to MODE_NIGHT_FOLLOW_SYSTEM and the base fragment's fallback to
 *     @color/app_background (bytecode);
 *  2. adds night values for the palette to res/values-night/colors.xml, and a night copy of the
 *     bottom-sheet theme on the dark Theme.Design.BottomSheetDialog;
 *  3. rewrites the layouts, shape drawables and color state lists that use plain white as a
 *     background or plain black for text/icons, so they follow the palette. White and black
 *     themselves are left alone: they are also used for text on red/teal buttons.
 * Vector icons and colors set in code (other than the fragment fallback) are not touched.
 */

/** Theme of the app's bottom sheets (Theme.Design.Light.BottomSheetDialog in every mode). */
private const val SHEET_THEME = "AppBottomSheetDialogTheme"

/** The app's activity theme (Theme.MaterialComponents.DayNight.NoActionBar). */
private const val APP_THEME = "TrenitaliaTheme"

private const val SURFACE = "#FF1C1D20"

/** Night values for the app's own colors. Light value in the comment. */
private val nightColors = mapOf(
    // Base tokens.
    "app_base_text_and_icon" to "#FFECECEC",            // black
    "app_base_grey_text_and_icon" to "#FFC8C8C8",       // #474747
    "app_avatar_icon_tint" to "#FFECECEC",              // black
    "app_avatar_background_icon" to "#FF2C2F33",        // grey_ultra_light
    "app_button_others_text_and_icon" to "#FFECECEC",   // black
    "app_button_outlined_border_focused" to "#FFECECEC",// black
    "app_button_outlined_inside_pressed" to "#FF2A2C30",// #ebebeb
    "app_button_disable_overlay" to "#99000000",        // white
    "app_button_v2_overlay_dark" to "#29FFFFFF",        // black_100
    "app_icon_button_border_focused" to "#FFC8C8C8",    // #474747
    "app_input_field_input_text" to "#FFECECEC",        // black
    "app_chip_background_base" to SURFACE,              // white
    "app_segment_item_background" to SURFACE,           // white
    "app_segment_background" to "#FF2C2F33",            // grey_ultra_light
    "app_tab_item_background_base" to SURFACE,          // white

    // Greys: backgrounds get darker, text and borders lighter.
    "grey_ultra_light" to SURFACE,                      // #f3f4f6  section backgrounds
    "grey_lighter" to "#FF2E3136",                      // #e5e7eb  dividers, borders
    "grey_line" to "#FF2E3136",                         // #e3e6ed
    "grey_light" to "#FF4A505A",                        // #b5bcc8  borders
    "grey_base" to "#FF8B929C",                         // #9ca3af  hints
    "grey_dark" to "#FFC3C8D0",                         // #4b5563  secondary text
    "grey_text" to "#FFAAB0BA",                         // #636a77
    "grey_80" to "#FF3A3C40",                           // #cccccc
    "grey_ecopass_background" to SURFACE,               // #f2f3f7
    "grey_transparent" to "#1AFFFFFF",                  // #1a000000
    "inactive_indicator" to "#FF55585D",                // #cbcaca
    "black_50" to "#14FFFFFF",                          // #14000000 dividers/overlays
    "black_100" to "#29FFFFFF",                         // #29000000
    "time_picker_grey_transparent" to "#11FFFFFF",      // #11000000

    // Brand teal: lifted so it reads as text on dark, yet still carries white text in headers.
    "secondary_base" to "#FF267A77",                    // #005150
    "secondary_dark" to "#FF3A8A87",                    // #1f393c  text, and selected pills under white text
    "green_secondary_gradient_1" to "#FF1F393C",        // keep the header gradient as it was
    "secondary_light" to "#FF4F9C9A",                   // #337473
    "secondary_lighter" to "#FF5F8F8E",                 // #80a8a7
    "secondary_medium_light" to "#FF24403F",            // #c6dbdc
    "secondary_ultra_light" to "#FF16302F",             // #e1eded  tinted backgrounds
    "secondary_lightest" to "#FF181C1C",                // #f7f9f9
    "ancillary_image_seat_background" to "#FF1F2A2A",   // #e6f0f0

    // Brand red: only the pale tints change.
    "primary_lighter" to "#FF8A3A48",                   // #f08c9b
    "primary_medium_light" to "#FF5A2630",              // #ffbfc9
    "primary_ultra_light" to "#FF3A1A1F",               // #fadadf

    // Status palettes: pale backgrounds darken, dark text lightens.
    "info_base" to "#FF5B8DE0",
    "info_dark" to "#FFA9C4F0",
    "info_lighter" to "#FF1E3358",
    "info_ultra_light" to "#FF15233A",
    "error_red_dark" to "#FFFF9E9B",
    "error_red_lighter" to "#FF5A2423",
    "error_red_ultra_light" to "#FF3B1A1A",
    "success_green_dark" to "#FF9AD794",
    "success_green_lighter" to "#FF224A25",
    "success_green_ultra_light" to "#FF16301A",
    "warning_yellow_dark" to "#FFF6C163",
    "warning_yellow_lighter" to "#FF5A451A",
    "warning_yellow_ultra_light" to "#FF3A2E12",
    "label_base" to "#FFD65AA3",
    "label_dark" to "#FFF0A6D2",
    "label_lighter" to "#FF55223F",
    "label_ultra_light" to "#FF36182A",

    // Loyalty (CartaFRECCIA) card backgrounds.
    "reserved_carousel_base" to "#FF1E2021",
    "reserved_carousel_gold" to "#FF3A3324",
    "reserved_carousel_platinum" to "#FF2F2F2E",
    "reserved_carousel_silver" to "#FF2A2A29",
    "reserved_carousel_undefined_x_go" to "#FF2C3320",
)

private val WHITE = setOf("@color/white", "@color/white_900", "@android:color/white", "#ffffffff", "#ffffff", "#fff")
private val BLACK = setOf("@color/black", "@color/black_900", "@android:color/black", "#ff000000", "#000000", "#000")

/**
 * Dark colors baked into the app's one-color vector icons, and the theme color each becomes. The
 * theme colors keep the stock value in light mode and get a light value from values-night.
 * Icons that also use any other opaque color (illustrations, logos) are left alone.
 */
private val ICON_COLORS = mapOf(
    "#ff000000" to "@color/app_base_text_and_icon",
    "#ff010101" to "@color/app_base_text_and_icon", // train category logos
    "#ff010000" to "@color/app_base_text_and_icon",
    "#ff202121" to "@color/app_base_text_and_icon",
    "#ff2c2c2c" to "@color/app_base_text_and_icon", // bell, three dots
    "#ff343330" to "@color/app_base_text_and_icon",
    "#ff4b5563" to "@color/grey_dark",              // clock, copy, info
    "#ff1f393c" to "@color/secondary_dark",         // ic_facility_*
    "#ff005150" to "@color/secondary_base",
    "#ff091c38" to "@color/info_dark",
)

/** Library icons are tinted by their widgets: leave their fills alone. */
private val LIBRARY_ICON = Regex("^(abc_|mtrl_|m3_|material_|design_|btn_|com_facebook|googleg|avd_|[\$]).*")

/** `#rgb`, `#rrggbb`, `#argb`, `#aarrggbb` (any case) as `#aarrggbb`; other values lowercased. */
private fun normalizeColor(value: String): String {
    val v = value.trim().lowercase()
    if (!v.startsWith("#")) return v
    val hex = v.substring(1)
    return "#" + when (hex.length) {
        3 -> "ff" + hex.map { "$it$it" }.joinToString("")
        4 -> hex.map { "$it$it" }.joinToString("")
        6 -> "ff$hex"
        else -> hex
    }
}

/** Layout attributes that paint a background: plain white → the app background. */
private val BACKGROUND_ATTRS = setOf("background", "cardBackgroundColor")

/** Layout attributes that color text or icons: plain black → the base text color. */
private val FOREGROUND_ATTRS = setOf("textColor", "tint", "iconTint", "drawableTint")

/**
 * Smali that leaves 0 in ${'$'}TEMP when ${'$'}VIEW's configuration is in night mode, non-zero otherwise:
 * (uiMode & UI_MODE_NIGHT_MASK) ^ UI_MODE_NIGHT_YES.
 */
private const val NIGHT_CHECK_INTO_TEMP = """
    invoke-virtual { ${'$'}VIEW }, Landroid/view/View;->getResources()Landroid/content/res/Resources;
    move-result-object ${'$'}TEMP
    invoke-virtual { ${'$'}TEMP }, Landroid/content/res/Resources;->getConfiguration()Landroid/content/res/Configuration;
    move-result-object ${'$'}TEMP
    iget ${'$'}TEMP, ${'$'}TEMP, Landroid/content/res/Configuration;->uiMode:I
    and-int/lit8 ${'$'}TEMP, ${'$'}TEMP, 0x30
    xor-int/lit8 ${'$'}TEMP, ${'$'}TEMP, 0x20
"""

/**
 * Points a one-color dark vector icon at the theme color in [ICON_COLORS]. Returns 1 if the icon was
 * changed, 0 if it uses a color outside the map (so it is an illustration or a logo).
 */
private fun recolorIcon(root: Element): Int {
    val paints = root.getElementsByTagName("*").let { list -> (0 until list.length).map { list.item(it) as Element } }
        .plus(root)
        .flatMap { element ->
            val attributes = element.attributes
            (0 until attributes.length).map { attributes.item(it) }
                .filter { it.nodeName.substringAfter(':') in setOf("fillColor", "strokeColor") }
        }
    // Fully transparent paints (#00xxxxxx) draw nothing.
    val visible = paints.filterNot { normalizeColor(it.nodeValue).let { c -> c.length == 9 && c.startsWith("#00") } }
    if (visible.isEmpty() || visible.any { normalizeColor(it.nodeValue) !in ICON_COLORS }) return 0
    visible.forEach { it.nodeValue = ICON_COLORS.getValue(normalizeColor(it.nodeValue)) }
    return 1
}

/** Day: grey_lighter. Night: the page background. For thick MaterialDivider section bands. */
private const val SECTION_BAND = "morphe_section_band"

/**
 * A MaterialDivider drawn as a band between sections (cart blocks…): dividerThickness of a margin
 * dimen or at least 4dp. Thinner dividers are lines and keep grey_lighter.
 */
private fun Element.isSectionBand(): Boolean {
    if (!tagName.endsWith("MaterialDivider")) return false
    val attributes = attributes
    val thickness = (0 until attributes.length).map { attributes.item(it) }
        .firstOrNull { it.nodeName.substringAfter(':') == "dividerThickness" }?.nodeValue ?: return false
    if (thickness.startsWith("@dimen/activity_margin")) return true
    return thickness.removeSuffix("dp").toFloatOrNull()?.let { it >= 4f } ?: false
}

/**
 * The seat map (Scelta posto) draws seats, tables and the wagon mini map as multi-color vectors in
 * the light palette, which the one-color icon pass leaves alone. In these drawables each light
 * color becomes a theme color: the same value by day, a dark tone at night. The teal selected seat
 * and the #9ca3af seat outlines read on both and stay.
 */
private val SEAT_MAP_DRAWABLES = setOf(
    "ic_seat_available", "ic_seat_checked", "ic_seat_unavailable", "ic_seat_row",
    "ic_table", "ic_single_table", "ic_meeting_table",
    "ic_head_train_seat_map", "ic_tail_train_seat_map",
    "ic_wagon_mini_seat_map", "ic_selected_wagon_mini_seat_map",
)

/** Light color in the seat map → (theme color name, night value). */
private val SEAT_MAP_COLORS = mapOf(
    "#ffffffff" to ("morphe_seatmap_body" to "#FF2A2D32"),     // free seat, train head/tail
    "#fff9fafa" to ("morphe_seatmap_mini_seat" to "#FF2A2D32"), // mini map seats
    "#fff3f4f6" to ("morphe_seatmap_table" to "#FF24272B"),
    "#ffe5e7eb" to ("morphe_seatmap_line" to "#FF3A3E45"),      // table and mini map outlines
    "#ffe3e3e3" to ("morphe_seatmap_line_head" to "#FF3A3E45"),
    "#ffb5bcc8" to ("morphe_seatmap_taken" to "#FF4B5563"),     // taken seat
    "#ff4b5563" to ("morphe_seatmap_taken_line" to "#FF6B7280"),
)

/** Swaps the seat-map colors in a seat-map vector for their theme colors; returns how many. */
private fun recolorSeatMap(root: Element): Int {
    var count = 0
    val elements = root.getElementsByTagName("*").let { list -> (0 until list.length).map { list.item(it) as Element } } + root
    elements.forEach { element ->
        val attributes = element.attributes
        for (i in 0 until attributes.length) {
            val attribute = attributes.item(i)
            if (attribute.nodeName.substringAfter(':') !in setOf("fillColor", "strokeColor")) continue
            val (name, _) = SEAT_MAP_COLORS[normalizeColor(attribute.nodeValue)] ?: continue
            attribute.nodeValue = "@color/$name"
            count++
        }
    }
    return count
}

private val LAYOUT_DRAWABLE_OR_COLOR = Regex("^res/(layout|drawable|color)[^/]*/[^/]+\\.xml$")

private val BACKGROUND_SETTERS = setOf(
    "setBackgroundColor",
    // Rounded card backgrounds built in code (the ticket cards in the search results).
    "Landroid/graphics/drawable/GradientDrawable;->setColor",
)
private val FOREGROUND_SETTERS = setOf("setTextColor", "setHintTextColor", "setLinkTextColor", "setTint", "setColorFilter", "valueOf")

/**
 * True when the color resource loaded at [index] (`const vX, @color/...`) goes straight into
 * `getColor` and, within a few instructions, its result is passed to one of [setters].
 */
private fun MutableMethod.feedsColorInto(index: Int, setters: Set<String>): Boolean {
    val list = instructions
    val literalRegister = (list[index] as? OneRegisterInstruction)?.registerA ?: return false
    // The id may be loaded well before use (R8 hoists constants), so follow the register until it
    // is overwritten, and check every getColor that reads it.
    for (i in index + 1 until minOf(index + 40, list.size)) {
        val instruction = list[i]
        val getColor = instruction as? FiveRegisterInstruction
        val ref = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        if (getColor != null && ref?.name == "getColor" && literalRegister in getColor.argumentRegisters()) {
            val moveResult = list.getOrNull(i + 1)
            if (moveResult?.opcode == Opcode.MOVE_RESULT &&
                resultReaches((moveResult as OneRegisterInstruction).registerA, i + 2, setters)
            ) return true
            continue
        }
        if (instruction.opcode.setsRegister() &&
            (instruction as? OneRegisterInstruction)?.registerA == literalRegister
        ) return false
    }
    return false
}

/** True when [color] is passed to one of [setters] within 10 instructions from [start]. */
private fun MutableMethod.resultReaches(color: Int, start: Int, setters: Set<String>): Boolean {
    val list = instructions
    for (i in start until minOf(start + 10, list.size)) {
        val call = list[i] as? FiveRegisterInstruction ?: continue
        val ref = (call as? ReferenceInstruction)?.reference as? MethodReference ?: continue
        val named = ref.name in setters || "${ref.definingClass}->${ref.name}" in setters
        if (named && color in call.argumentRegisters(call.opcode == Opcode.INVOKE_STATIC)) return true
    }
    return false
}

/** The registers of an invoke, without the receiver unless [isStatic]. */
private fun FiveRegisterInstruction.argumentRegisters(isStatic: Boolean = false): List<Int> =
    listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount).drop(if (isStatic) 0 else 1)

private fun MutableMethod.swapColorLiteral(index: Int, id: Long) {
    val register = getInstruction<OneRegisterInstruction>(index).registerA
    replaceInstruction(index, "const v$register, $id")
}

/**
 * HostActivity.onCreate forces MODE_NIGHT_NO: store MODE_NIGHT_FOLLOW_SYSTEM right after it.
 * AppToolbar asks for dark status bar icons and AppButtonV2 whitens disabled buttons: both only
 * outside night mode. Code-set white backgrounds and black text follow the theme.
 */
private val darkModeBytecodePatch = bytecodePatch {
    execute {
        ToolbarStyleFingerprint.let {
            // Dark status bar icons only when not in night mode. (Its white background is handled by
            // the generic pass below, which must run after this fingerprint has matched.)
            val lightBarsCall = it.instructionMatches[4]
            val result = it.method.getInstruction<FiveRegisterInstruction>(lightBarsCall.index).registerD
            val toolbar = it.method.getInstruction<FiveRegisterInstruction>(lightBarsCall.index).registerC
            val whiteIndex = it.instructionMatches[0].index
            // The register that loaded @color/white is only a getColor argument: free here.
            val temp = it.method.getInstruction<OneRegisterInstruction>(whiteIndex).registerA
            it.method.addInstructionsWithLabels(
                lightBarsCall.index,
                """
                    if-eqz v$result, :keep
                    $NIGHT_CHECK_INTO_TEMP
                    if-nez v$temp, :keep
                    const/4 v$result, 0x0
                """.replace("\$VIEW", "v$toolbar").replace("\$TEMP", "v$temp"),
                ExternalLabel("keep", it.method.getInstruction(lightBarsCall.index)),
            )
        }

        ButtonDisabledPaintFingerprint.let {
            // In night mode, replace the disabled paint's whitening filter with rgb * 0.6.
            val filterInit = it.method.getInstruction<FiveRegisterInstruction>(it.instructionMatches[0].index)
            val store = it.instructionMatches[2]
            val storeInstruction = it.method.getInstruction<TwoRegisterInstruction>(store.index)
            val filter = filterInit.registerC   // the old filter, already stored in the paint
            val array = filterInit.registerD    // the matrix array, no longer needed
            val spare = storeInstruction.registerA // the paint, already stored in the field
            val owner = storeInstruction.registerB
            val insertAt = store.index + 1
            it.method.addInstructionsWithLabels(
                insertAt,
                """
                    ${NIGHT_CHECK_INTO_TEMP.replace("\$VIEW", "v$owner").replace("\$TEMP", "v$filter")}
                    if-nez v$filter, :day
                    new-instance v$filter, Landroid/graphics/LightingColorFilter;
                    const v$array, -0x666667
                    const/4 v$spare, 0x0
                    invoke-direct { v$filter, v$array, v$spare }, Landroid/graphics/LightingColorFilter;-><init>(II)V
                    iget-object v$array, v$owner, ${store.fieldReference!!}
                    invoke-virtual { v$array, v$filter }, Landroid/graphics/Paint;->setColorFilter(Landroid/graphics/ColorFilter;)Landroid/graphics/ColorFilter;
                """,
                ExternalLabel("day", it.method.getInstruction(insertAt)),
            )
        }

        // Colors the app sets from code: @color/white painted as a background becomes the app
        // background, @color/black used for text or icons becomes the base text color. White used
        // for text (on red/teal buttons) is left alone.
        val appBackground = resourceId(ResourceType.COLOR, "app_background")
        val baseText = resourceId(ResourceType.COLOR, "app_base_text_and_icon")
        var swapped = 0
        resourceLiteral(ResourceType.COLOR, "white").matchAllMethodIndicesForEach(false) { index ->
            if (feedsColorInto(index, BACKGROUND_SETTERS)) {
                swapColorLiteral(index, appBackground)
                swapped++
            }
        }
        listOf("black", "black_900").forEach { black ->
            resourceLiteral(ResourceType.COLOR, black).matchAllMethodIndicesForEach(false) { index ->
                if (feedsColorInto(index, FOREGROUND_SETTERS)) {
                    swapColorLiteral(index, baseText)
                    swapped++
                }
            }
        }
        println("Dark mode: $swapped colors set from code switched to theme colors")

        ServiceLogoTintFingerprint.let {
            // In night mode, tint the bus/ferry logos with the night text color instead of black.
            // The method has no View at that point, so the night check reads the system
            // configuration, which the app follows (MODE_NIGHT_FOLLOW_SYSTEM).
            val index = it.instructionMatches[0].index
            val color = it.method.getInstruction<OneRegisterInstruction>(index).registerA
            if (color > 15) throw PatchException("Service logo tint register v$color is not 4-bit")
            val night = nightColors.getValue("app_base_text_and_icon").removePrefix("#").toLong(16).toInt()
            val tint = it.method.getInstruction(index + 1)
            it.method.replaceInstruction(
                index,
                "invoke-static { }, Landroid/content/res/Resources;->getSystem()Landroid/content/res/Resources;",
            )
            it.method.addInstructionsWithLabels(
                index + 1,
                """
                    move-result-object v$color
                    invoke-virtual { v$color }, Landroid/content/res/Resources;->getConfiguration()Landroid/content/res/Configuration;
                    move-result-object v$color
                    iget v$color, v$color, Landroid/content/res/Configuration;->uiMode:I
                    and-int/lit8 v$color, v$color, 0x30
                    xor-int/lit8 v$color, v$color, 0x20
                    if-nez v$color, :day
                    const v$color, $night
                    goto :tint
                    :day
                    const/high16 v$color, -0x1000000
                """,
                ExternalLabel("tint", tint),
            )
        }

        ForceLightModeFingerprint.let {
            val nightModeField = it.instructionMatches[3].fieldReference!!
            val sgetIndex = it.instructionMatches[4].index
            // The sget-object overwrites this register, so it's free right before it.
            val free = it.method.getInstruction<OneRegisterInstruction>(sgetIndex).registerA
            it.method.addInstructions(
                sgetIndex,
                """
                    const/4 v$free, -0x1
                    sput v$free, $nightModeField
                """,
            )
        }
    }
}

@Suppress("unused")
val darkModePatch = resourcePatch(
    name = "Dark mode",
    description = "Adds a dark theme that follows the system dark mode setting.",
) {
    compatibleWith(COMPATIBILITY_TRENITALIA)
    dependsOn(darkModeBytecodePatch)

    val background by stringOption(
        key = "background",
        default = "#FF121212",
        values = mapOf(
            "Dark grey" to "#FF121212",
            "Black (AMOLED)" to "#FF000000",
        ),
        title = "Background",
        description = "Main background color in dark mode, as #AARRGGBB.",
        required = true,
    ) { it?.matches(Regex("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")) == true }

    execute {
        // 1. Night palette.
        // Thick section bands get their own color: grey_lighter by day (as before), the page
        // background at night, where any grey band (grey_lighter is right for 1dp lines) stood
        // out as a stray bar. The gap between sections stays.
        val dayColors = mapOf(SECTION_BAND to "@color/grey_lighter") +
            SEAT_MAP_COLORS.map { (day, theme) -> theme.first to day.uppercase() }
        document("res/values/colors.xml").use { doc ->
            dayColors.forEach { (name, value) ->
                doc.documentElement.appendChild(
                    doc.createElement("color").also {
                        it.setAttribute("name", name)
                        it.textContent = value
                    },
                )
            }
        }
        val palette = nightColors + (SECTION_BAND to "@color/app_background") +
            SEAT_MAP_COLORS.values.toMap() + mapOf(
            "app_background" to background!!,
            // AppCard passes a style id where CardView expects a style attribute, so CardView finds
            // no card color and falls back to cardview_light_background (white, as the page) or,
            // on a dark theme, cardview_dark_background (#424242): e.g. the date picker cards and
            // the cart's total bar, whose inner row is app_background. Keep cards on the page.
            "cardview_dark_background" to "@color/app_background",
        )
        document("res/values-night/colors.xml").use { doc ->
            val resources = doc.documentElement
            val existing = resources.getElementsByTagName("color").let { list ->
                (0 until list.length).map { list.item(it) as Element }.associateBy { it.getAttribute("name") }
            }
            palette.forEach { (name, value) ->
                val color = existing[name] ?: doc.createElement("color").also {
                    it.setAttribute("name", name)
                    resources.appendChild(it)
                }
                color.textContent = value
            }
        }

        // 1b. Night copies of two themes (the day versions are left as they are):
        //   - AppBottomSheetDialogTheme (every bottom sheet) extends the light-only
        //     Theme.Design.Light.BottomSheetDialog: cards in sheets stayed white under night text.
        //     The copy uses the dark parent, and keeps cards (?android:colorBackgroundFloating,
        //     #424242 on the dark parent) on the sheet background, as they are by day.
        //   - TrenitaliaTheme: Material's dark elevation overlay lightens elevated cards, e.g. the
        //     total bar at the bottom of the purchase pages, whose inner row is app_background.
        //     By day cards are plain white on white, so the overlay is turned off and the
        //     surface is the page background.
        val themes = mapOf(
            SHEET_THEME to ("@style/Theme.Design.BottomSheetDialog" to
                mapOf("android:colorBackgroundFloating" to "@color/app_background")),
            APP_THEME to (null to mapOf(
                "elevationOverlayEnabled" to "false",
                "colorSurface" to "@color/app_background", // #121212 otherwise, also with AMOLED
            )),
        )
        val dayThemes = document("res/values/styles.xml").use { doc ->
            val styles = doc.documentElement.getElementsByTagName("style")
            themes.keys.associateWith { name ->
                val style = (0 until styles.length).map { styles.item(it) as Element }
                    .firstOrNull { it.getAttribute("name") == name }
                    ?: throw PatchException("$name not found")
                val items = style.getElementsByTagName("item").let { list ->
                    (0 until list.length).map { list.item(it) as Element }
                        .map { it.getAttribute("name") to it.textContent }
                }
                style.getAttribute("parent") to items
            }
        }
        document("res/values-night/styles.xml").use { doc ->
            val resources = doc.documentElement
            val styles = resources.getElementsByTagName("style")
            (0 until styles.length).map { styles.item(it) as Element }
                .filter { it.getAttribute("name") in themes }
                .forEach { resources.removeChild(it) }
            themes.forEach { (name, change) ->
                val (dayParent, dayItems) = dayThemes.getValue(name)
                val (nightParent, extraItems) = change
                resources.appendChild(
                    doc.createElement("style").apply {
                        setAttribute("name", name)
                        setAttribute("parent", nightParent ?: dayParent)
                        (dayItems.toMap() + extraItems).forEach { (item, value) ->
                            appendChild(doc.createElement("item").also {
                                it.setAttribute("name", item)
                                it.textContent = value
                            })
                        }
                    },
                )
            }
        }

        // 2. Plain white backgrounds and plain black foregrounds in layouts, shape drawables and
        //    color state lists (e.g. the bottom navigation icon tint).
        var rewritten = 0
        var iconsRecolored = 0
        var seatMapColors = 0
        listDecodableFiles().filter(LAYOUT_DRAWABLE_OR_COLOR::matches).forEach { path ->
            // Only parse (and so re-encode) files that can contain a match.
            val text = get(path).readText().lowercase()
            val iconCandidate = path.startsWith("res/drawable") && "<vector" in text &&
                !LIBRARY_ICON.matches(path.substringAfterLast('/')) &&
                ICON_COLORS.keys.any { it in text || "#${it.substring(3)}" in text }
            val bandCandidate = path.startsWith("res/layout") && "dividerthickness" in text
            val seatMap = path.startsWith("res/drawable") &&
                path.substringAfterLast('/').substringBefore('.') in SEAT_MAP_DRAWABLES
            if (WHITE.none { it in text } && BLACK.none { it in text } && !iconCandidate && !bandCandidate && !seatMap) return@forEach
            document(path).use { doc ->
                val root = doc.documentElement
                if (root.tagName == "vector") {
                    if (seatMap) seatMapColors += recolorSeatMap(root)
                    else if (iconCandidate) iconsRecolored += recolorIcon(root)
                    return@use
                }
                if (root.tagName == "animated-vector") return@use
                val isLayout = path.startsWith("res/layout")
                val isColorList = path.startsWith("res/color")
                val elements = root.getElementsByTagName("*").let { list ->
                    listOf(root) + (0 until list.length).map { list.item(it) as Element }
                }
                elements.forEach { element ->
                    val attributes = element.attributes
                    for (i in 0 until attributes.length) {
                        val attribute = attributes.item(i)
                        val name = attribute.nodeName.substringAfter(':')
                        val value = attribute.nodeValue.lowercase()
                        val replacement = when {
                            isLayout && name in BACKGROUND_ATTRS && value in WHITE -> "@color/app_background"
                            isLayout && name in FOREGROUND_ATTRS && value in BLACK -> "@color/app_base_text_and_icon"
                            isColorList && element.tagName == "item" && name == "color" && value in BLACK -> "@color/app_base_text_and_icon"
                            !isLayout && !isColorList && element.tagName == "solid" && name == "color" && value in WHITE -> "@color/app_background"
                            isLayout && name == "dividerColor" && value == "@color/grey_lighter" && element.isSectionBand() -> "@color/$SECTION_BAND"
                            else -> null
                        } ?: continue
                        attribute.nodeValue = replacement
                        rewritten++
                    }
                }
            }
        }
        println(
            "Dark mode: ${palette.size} night colors, $rewritten white/black references rewritten, " +
                "$iconsRecolored icons recolored, $seatMapColors seat-map colors",
        )
    }
}
