/*
 * Copyright 2024 RethinkDNS and its authors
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
package com.celzero.bravedns.ui.tour

import androidx.annotation.IdRes
import androidx.annotation.StringRes

data class TourStep(
    @param:IdRes val targetViewId: Int,
    @param:StringRes val titleRes: Int,
    @param:StringRes val descRes: Int,
    val tooltipSide: TooltipSide = TooltipSide.AUTO,
    val spotlightShape: SpotlightShape = SpotlightShape.ROUNDED_RECT,
    val isPremium: Boolean = false,
    val index: Int = 0,
    val total: Int = 1,
) {
    val isLastStep: Boolean get() = index == total - 1

    val position: Int get() = index + 1
}

enum class TooltipSide {
    ABOVE,
    BELOW,
    AUTO,
}

enum class SpotlightShape {
    ROUNDED_RECT,
    CIRCLE,
}

