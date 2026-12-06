/*
 * Copyright 2020 RethinkDNS and its authors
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
package com.celzero.bravedns.service

class VpnState(requested: Boolean, on: Boolean, connectionState: BraveVPNService.State?) {

    var activationRequested = false

    var on = false

    var connectionState: BraveVPNService.State? = null

    init {
        this.activationRequested = requested
        this.on = on
        this.connectionState = connectionState
    }
}
