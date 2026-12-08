/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */
package app.morphe.patches.trenitalia.shared

import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

internal object Constants {
    val COMPATIBILITY_TRENITALIA = Compatibility(
        name = "Trenitalia",
        packageName = "com.lynxspa.prontotreno",
        targets = listOf(
            AppTarget(
                version = "13.800.0",
                minSdk = 24
            )
        )
    )
}
