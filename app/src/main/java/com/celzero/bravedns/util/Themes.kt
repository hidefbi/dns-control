/*
 * Copyright 2021 RethinkDNS and its authors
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
package com.celzero.bravedns.util

import android.view.Window
import androidx.core.view.WindowInsetsControllerCompat
import com.celzero.bravedns.R
import com.celzero.bravedns.util.Utilities.isAtleastQ

enum class Themes(val id: Int) {
    SYSTEM_DEFAULT(0),
    BLUE(10),
    SAND(11),
    OLIVE(12),
    PURE_BLACK(13);

    companion object {
        fun normalize(id: Int): Int {
            return when (id) {
                SYSTEM_DEFAULT.id, BLUE.id, SAND.id, OLIVE.id, PURE_BLACK.id -> id
                1, 4 -> BLUE.id
                2, 3, 5, 6 -> PURE_BLACK.id
                else -> SYSTEM_DEFAULT.id
            }
        }

        fun getCurrentTheme(isDarkThemeOn: Boolean, theme: Int): Int {
            return when (normalize(theme)) {
                BLUE.id -> if (isDarkThemeOn) R.style.AppThemeBlueDark else R.style.AppThemeBlueLight
                SAND.id -> if (isDarkThemeOn) R.style.AppThemeSandDark else R.style.AppThemeSandLight
                OLIVE.id -> if (isDarkThemeOn) R.style.AppThemeOliveDark else R.style.AppThemeOliveLight
                PURE_BLACK.id -> R.style.AppThemePureBlack
                else -> if (isDarkThemeOn) R.style.AppThemePureBlack else R.style.AppThemeBlueLight
            }
        }

        fun getBottomSheetCurrentTheme(isDarkThemeOn: Boolean, theme: Int): Int {
            return when (normalize(theme)) {
                BLUE.id -> if (isDarkThemeOn) R.style.BottomSheetBlueDark else R.style.BottomSheetBlueLight
                SAND.id -> if (isDarkThemeOn) R.style.BottomSheetSandDark else R.style.BottomSheetSandLight
                OLIVE.id -> if (isDarkThemeOn) R.style.BottomSheetOliveDark else R.style.BottomSheetOliveLight
                PURE_BLACK.id -> R.style.BottomSheetPureBlack
                else -> if (isDarkThemeOn) R.style.BottomSheetPureBlack else R.style.BottomSheetBlueLight
            }
        }

        fun isActivityLightTheme(isDarkThemeOn: Boolean, theme: Int): Boolean {
            return !isDarkThemeOn && normalize(theme) != PURE_BLACK.id
        }

        fun isBottomSheetLightTheme(isDarkThemeOn: Boolean, theme: Int): Boolean {
            return !isDarkThemeOn && normalize(theme) != PURE_BLACK.id
        }

        fun applyBottomSheetSystemBarAppearance(
            window: Window,
            isDarkThemeOn: Boolean,
            theme: Int
        ) {
            if (!isAtleastQ()) return
            val isLight = isBottomSheetLightTheme(isDarkThemeOn, theme)
            WindowInsetsControllerCompat(window, window.decorView).apply {
                isAppearanceLightStatusBars = isLight
                isAppearanceLightNavigationBars = isLight
            }
            window.isNavigationBarContrastEnforced = false
        }
    }
}
