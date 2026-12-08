/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */
package app.morphe.patches.trenitalia.layout.darkmode

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resourceLiteral
import com.android.tools.smali.dexlib2.Opcode

/**
 * HostActivity (the app's single activity) forces light mode with an inlined
 * `AppCompatDelegate.setDefaultNightMode(MODE_NIGHT_NO)`:
 *
 *   sget v2, AppCompatDelegate->sDefaultNightMode:I
 *   const/4 v3, 0x1                       # MODE_NIGHT_NO
 *   if-eq v2, v3, :skip
 *   sput v3, AppCompatDelegate->sDefaultNightMode:I
 *   sget-object v2, AppCompatDelegate->sActivityDelegatesLock   # then notifies every delegate
 *   monitor-enter v2
 */
internal object ForceLightModeFingerprint : Fingerprint(
    definingClass = "Lcom/ibm/android/_redesign/HostActivity;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
    filters = listOf(
        fieldAccess(opcode = Opcode.SGET, type = "I"),                                        // 0
        literal(1, location = MatchAfterImmediately()),                                       // 1: MODE_NIGHT_NO
        opcode(Opcode.IF_EQ, location = MatchAfterImmediately()),                             // 2
        fieldAccess(opcode = Opcode.SPUT, type = "I", location = MatchAfterImmediately()),    // 3: the store
        fieldAccess(opcode = Opcode.SGET_OBJECT, location = MatchAfterImmediately()),         // 4: register free to reuse
        opcode(Opcode.MONITOR_ENTER, location = MatchAfterImmediately()),                     // 5
    ),
)

/**
 * AppToolbar.setStyle picks the toolbar background (white for the light styles) and asks for dark
 * status bar icons on those styles:
 *
 *   const v5, @color/white
 *   invoke-virtual { v0, v5 }, Landroid/content/Context;->getColor(I)I
 *   ...
 *   invoke-interface { v0, v7 }, Ljava/util/Set;->contains(Ljava/lang/Object;)Z
 *   move-result v0
 *   invoke-virtual { v6, v0 }, AppToolbar;->setAppearanceLightStatusBars(Z)V
 */
internal object ToolbarStyleFingerprint : Fingerprint(
    definingClass = "Lcom/ibm/ui/other/AppToolbar;",
    name = "setStyle",
    returnType = "V",
    filters = listOf(
        resourceLiteral(ResourceType.COLOR, "white"),                                                       // 0
        methodCall(definingClass = "Landroid/content/Context;", name = "getColor", location = MatchAfterImmediately()),
        methodCall(definingClass = "Ljava/util/Set;", name = "contains"),
        opcode(Opcode.MOVE_RESULT, location = MatchAfterImmediately()),
        methodCall(definingClass = "this", name = "setAppearanceLightStatusBars", location = MatchAfterImmediately()), // 4
    ),
)

/**
 * AppButtonV2 draws its disabled state through a paint whose ColorMatrix blends 40% toward white
 * (rgb * 0.6 + 102). On a dark background that turns a red button pink.
 *
 *   invoke-direct { v1, v3 }, Landroid/graphics/ColorMatrixColorFilter;-><init>([F)V
 *   invoke-virtual { v10, v1 }, Landroid/graphics/Paint;->setColorFilter(...)
 *   iput-object v10, v5, AppButtonV2;->b:Landroid/graphics/Paint;
 */
internal object ButtonDisabledPaintFingerprint : Fingerprint(
    definingClass = "Lcom/ibm/ui/other/AppButtonV2;",
    name = "<init>",
    parameters = listOf("Landroid/content/Context;", "Landroid/util/AttributeSet;", "I"),
    filters = listOf(
        methodCall(definingClass = "Landroid/graphics/ColorMatrixColorFilter;", name = "<init>"),            // 0
        methodCall(definingClass = "Landroid/graphics/Paint;", name = "setColorFilter", location = MatchAfterImmediately()), // 1
        fieldAccess(opcode = Opcode.IPUT_OBJECT, type = "Landroid/graphics/Paint;", location = MatchAfterImmediately()),  // 2
    ),
)

/**
 * Logos of services without a train-category logo (bus, ferry...) are loaded by name and tinted
 * with a hardcoded black (or white on dark headers), so they vanish in night mode:
 *
 *   if-eqz p2, :black
 *   const/4 v3, -0x1
 *   goto :tint
 *   :black
 *   const/high16 v3, -0x1000000          # Color.BLACK
 *   :tint
 *   invoke-virtual { v2 }, Landroid/graphics/drawable/Drawable;->mutate()Landroid/graphics/drawable/Drawable;
 *   move-result-object v2
 *   invoke-virtual { v2, v3 }, Landroid/graphics/drawable/Drawable;->setTint(I)V
 */
internal object ServiceLogoTintFingerprint : Fingerprint(
    returnType = "Landroid/graphics/drawable/Drawable;",
    parameters = listOf("Landroid/content/Context;", "Ljava/lang/String;", "Z"),
    filters = listOf(
        literal(-0x1000000),                                                                                    // 0
        methodCall(definingClass = "Landroid/graphics/drawable/Drawable;", name = "mutate", location = MatchAfterImmediately()),
        opcode(Opcode.MOVE_RESULT_OBJECT, location = MatchAfterImmediately()),
        methodCall(definingClass = "Landroid/graphics/drawable/Drawable;", name = "setTint", location = MatchAfterImmediately()), // 3
    ),
)
