/*
 * Copyright 2023 RethinkDNS and its authors
 * Modifications Copyright 2026 hidefbi
 *
 * Copyright © 2017-2023 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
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
package com.celzero.bravedns.wireguard

import com.celzero.firestack.backend.Backend
import com.celzero.firestack.backend.WgKey

class KeyPair @JvmOverloads constructor(key: WgKey = Backend.newWgPrivateKey()) {
    private val privateKey: WgKey
    private val publicKey: WgKey
    init {
        this.privateKey = key
        publicKey = key.mult()
    }

    fun getPrivateKey(): WgKey {
        return privateKey
    }

    fun getPublicKey(): WgKey {
        return publicKey
    }
}
