/*
 * Copyright 2026 hidefbi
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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TorBridgeTest {

    private val vanilla = "192.0.2.10:9001 0123456789ABCDEF0123456789ABCDEF01234567"
    private val obfs4 =
        "obfs4 192.0.2.20:443 ABCDEF0123456789ABCDEF0123456789ABCDEF01 " +
            "cert=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA iat-mode=0"
    private val webtunnel =
        "webtunnel 192.0.2.30:443 0123456789ABCDEF0123456789ABCDEF01234567 " +
            "url=https://example.org/abc ver=0.0.1"

    @Test
    fun validLinesAreAccepted() {
        val parsed = TorBridge.parse(listOf(vanilla, obfs4, webtunnel).joinToString("\n"))
        assertEquals(listOf(vanilla, obfs4, webtunnel), parsed.valid)
        assertTrue(parsed.invalid.isEmpty())
    }

    @Test
    fun bridgePrefixCommentsAndBlankLinesAreHandled() {
        val text = "# my bridges\n\nBridge $vanilla\n   \n"
        val parsed = TorBridge.parse(text)
        assertEquals(listOf(vanilla), parsed.valid)
        assertTrue(parsed.invalid.isEmpty())
    }

    @Test
    fun badLinesAreRejected() {
        val bad =
            listOf(
                "192.0.2.10:0 0123456789ABCDEF0123456789ABCDEF01234567", // port out of range
                "192.0.2.10:70000", // port out of range
                "300.0.2.10:9001", // bad ipv4 octet
                "192.0.2.10:9001 0123", // short fingerprint
                "obfs4 192.0.2.20:443 ABCDEF0123456789ABCDEF0123456789ABCDEF01", // no cert
                "obfs4 192.0.2.20:443 ABCDEF0123456789ABCDEF0123456789ABCDEF01 cert=abc iat-mode=9",
                "webtunnel 192.0.2.30:443 0123456789ABCDEF0123456789ABCDEF01234567 url=http://x",
                "webtunnel 192.0.2.30:443 0123456789ABCDEF0123456789ABCDEF01234567", // no url
                "192.0.2.10:9001 foo=bar", // vanilla takes no options
                "snowflake 192.0.2.10:9001", // unsupported transport
                "not a bridge"
            )
        val parsed = TorBridge.parse(bad.joinToString("\n"))
        assertTrue(parsed.valid.isEmpty())
        assertEquals(bad, parsed.invalid)
    }

    @Test
    fun transportsAreListedForPluggableLinesOnly() {
        val lines = listOf(vanilla, obfs4, webtunnel)
        assertEquals(setOf("obfs4", "webtunnel"), TorBridge.transportsOf(lines))
        assertEquals(emptySet<String>(), TorBridge.transportsOf(listOf(vanilla)))
    }

    @Test
    fun activeLinesAreEmptyWhenSwitchedOff() {
        assertEquals(emptyList<String>(), TorBridge.activeLines(false, vanilla))
        assertEquals(listOf(vanilla), TorBridge.activeLines(true, vanilla))
    }
}
