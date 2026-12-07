/*
 * Copyright 2025 RethinkDNS and its authors
 * Modifications Copyright 2026 hidefbi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.celzero.bravedns.ui

import android.content.Context
import android.content.res.Configuration
import android.content.res.Configuration.UI_MODE_NIGHT_YES
import android.os.Bundle
import androidx.annotation.LayoutRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import com.celzero.bravedns.R
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.util.Themes
import com.celzero.bravedns.util.Utilities
import com.celzero.bravedns.util.Utilities.isAtleastQ
import org.koin.android.ext.android.inject

abstract class BaseActivity(@LayoutRes contentLayoutId: Int = 0) :
    AppCompatActivity(contentLayoutId) {

    private val persistentState: PersistentState by inject()

    private fun Context.isDarkThemeOn(): Boolean =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == UI_MODE_NIGHT_YES

    private fun isLightThemeActive(): Boolean {
        val resolvedTheme = Themes.getCurrentTheme(isDarkThemeOn(), persistentState.theme)
        return resolvedTheme == R.style.AppThemeWhite || resolvedTheme == R.style.AppThemeWhitePlus
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Alpha overlay must be applied after the subclass sets the user theme and before
        // AppCompatActivity.onCreate() inflates the views.
        if (Utilities.isAlphaBuild()) {
            applyAlphaThemeOverlay()
        }
        super.onCreate(savedInstanceState)
        // Android 15 (API 35) enforces edge-to-edge — the system no longer draws a scrim
        // behind the status bar, so the app must declare whether icons should be dark or
        // light; without this the icons default to white and are invisible on light surfaces.
        applyStatusBarAppearance()
    }

    private fun applyStatusBarAppearance() {
        if (!isAtleastQ()) return
        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars =
            isLightThemeActive()
    }

    private fun applyAlphaThemeOverlay() {
        val overlayRes = if (isLightThemeActive()) {
            R.style.ThemeOverlay_App_AlphaLight
        } else {
            R.style.ThemeOverlay_App_AlphaDark
        }
        theme.applyStyle(overlayRes, true)
    }
}
