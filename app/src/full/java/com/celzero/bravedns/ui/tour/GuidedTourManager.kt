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

import com.celzero.bravedns.R
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.ui.tour.GuidedTourManager.resetForDebug
import com.celzero.bravedns.ui.tour.GuidedTourManager.shouldShowTour

object GuidedTourManager {

    private val HOME_STEPS_RAW = listOf(
        TourStep(
            targetViewId   = R.id.fhs_dns_on_off_btn,
            titleRes       = R.string.tour_step_vpn_title,
            descRes        = R.string.tour_step_vpn_desc,
            tooltipSide    = TooltipSide.ABOVE,
            spotlightShape = SpotlightShape.ROUNDED_RECT,
        ),
        TourStep(
            targetViewId   = R.id.fhs_card_dns_ll,
            titleRes       = R.string.tour_step_dns_title,
            descRes        = R.string.tour_step_dns_desc,
            tooltipSide    = TooltipSide.BELOW,
            spotlightShape = SpotlightShape.ROUNDED_RECT,
        ),
        TourStep(
            targetViewId   = R.id.fhs_card_firewall_ll,
            titleRes       = R.string.tour_step_firewall_title,
            descRes        = R.string.tour_step_firewall_desc,
            tooltipSide    = TooltipSide.BELOW,
            spotlightShape = SpotlightShape.ROUNDED_RECT,
        ),
        TourStep(
            targetViewId   = R.id.fhs_card_proxy_ll,
            titleRes       = R.string.tour_step_proxy_title,
            descRes        = R.string.tour_step_proxy_desc,
            tooltipSide    = TooltipSide.AUTO,
            spotlightShape = SpotlightShape.ROUNDED_RECT,
        ),
    )

    fun homeScreenSteps(): List<TourStep> {
        val total = HOME_STEPS_RAW.size
        return HOME_STEPS_RAW.mapIndexed { i, step ->
            step.copy(index = i, total = total)
        }
    }

    fun shouldShowTour(state: PersistentState): Boolean {
        if (!state.guidedTourCompleted) return true
        return state.guidedTourVersion < PersistentState.GUIDED_TOUR_CURRENT_VERSION
    }

    fun markCompleted(state: PersistentState) {
        state.guidedTourCompleted = true
        state.guidedTourVersion   = PersistentState.GUIDED_TOUR_CURRENT_VERSION
    }

    fun resetForDebug(state: PersistentState) {
        state.guidedTourCompleted = false
        state.guidedTourVersion   = 0
    }
}

