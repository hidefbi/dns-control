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
package com.celzero.bravedns.service

import com.celzero.bravedns.database.EventDao
import com.celzero.bravedns.database.EventSource
import com.celzero.bravedns.database.EventType
import com.celzero.bravedns.database.Severity

class EventLogger(private val eventDao: EventDao) {
    fun log(type: EventType, severity: Severity = Severity.LOW, message: String, source: EventSource, userAction: Boolean = false, details: String? = null) = Unit
    fun logLow(type: EventType, message: String, source: EventSource, userAction: Boolean = false, details: String? = null) = Unit
    fun logMedium(type: EventType, message: String, source: EventSource, userAction: Boolean = false, details: String? = null) = Unit
    fun logHigh(type: EventType, message: String, source: EventSource, userAction: Boolean = false, details: String? = null) = Unit
}
