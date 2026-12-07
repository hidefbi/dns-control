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
package com.celzero.bravedns.database

enum class EventType {
    VPN_START,
    VPN_STOP,
    VPN_RESTART,
    VPN_ERROR,
    VPN_AUTOSTART,

    TUN_ERROR,
    TUN_ESTABLISHED,
    TUN_CLOSED,
    TUN_UPDATE,

    DNS_QUERY,
    DNS_FAIL,
    DNS_BLOCKED,
    DNS_SERVER_CHANGE,

    FW_RULE_ADDED,
    FW_RULE_REMOVED,
    FW_RULE_MODIFIED,
    FW_BLOCK,
    FW_ALLOW,

    APP_REFRESH,

    PROXY_CONNECT,
    PROXY_ERROR,
    PROXY_SWITCH,
    PROXY_REFRESH,

    UI_TOGGLE,
    UI_NAVIGATION,
    UI_SETTING_CHANGED,

    SYSTEM_EVENT,
    WORKER_TASK
}

