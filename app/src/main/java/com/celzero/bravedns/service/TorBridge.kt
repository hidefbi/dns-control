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

// Bridge lines as the user pastes them. Vanilla lines are "addr:port [fingerprint]".
// obfs4 and webtunnel lines start with the transport name and carry key=value options.
object TorBridge {

    const val OBFS4 = "obfs4"
    const val WEBTUNNEL = "webtunnel"

    // transport name -> pluggable transport binary packaged as a native lib
    val PT_LIBS: Map<String, String> =
        mapOf(OBFS4 to "libobfs4proxy.so", WEBTUNNEL to "libwebtunnel.so")

    private val TRANSPORTS = PT_LIBS.keys
    private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")
    private val IPV6 = Regex("""\[[0-9A-Fa-f:]+]""")
    private val FINGERPRINT = Regex("""[0-9A-Fa-f]{40}""")
    private val VALUE = Regex("""[A-Za-z0-9+/=_.:,?&%#~@-]+""")
    private val SPACES = Regex("""\s+""")

    data class Parsed(val valid: List<String>, val invalid: List<String>)

    fun parse(text: String): Parsed {
        val valid = mutableListOf<String>()
        val invalid = mutableListOf<String>()
        text.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .forEach { line ->
                val normalized = validate(line.removePrefix("Bridge ").removePrefix("bridge "))
                if (normalized != null) valid.add(normalized) else invalid.add(line)
            }
        return Parsed(valid, invalid)
    }

    // the lines tor should use right now; none when bridges are switched off
    fun activeLines(enabled: Boolean, text: String): List<String> {
        if (!enabled) return emptyList()
        return parse(text).valid
    }

    // pluggable transports the bridge lines need, e.g. {obfs4}
    fun transportsOf(lines: List<String>): Set<String> {
        return lines.mapNotNull { line ->
            line.substringBefore(' ').takeIf { it in TRANSPORTS }
        }.toSet()
    }

    private fun validate(line: String): String? {
        val tokens = line.split(SPACES)
        var i = 0
        val transport = if (tokens[0] in TRANSPORTS) tokens[i++] else null
        if (i >= tokens.size || !isAddress(tokens[i++])) return null

        var fingerprint: String? = null
        val options = mutableMapOf<String, String>()
        while (i < tokens.size) {
            val t = tokens[i++]
            if (t.contains('=')) {
                val key = t.substringBefore('=')
                val value = t.substringAfter('=')
                if (key.isEmpty() || value.isEmpty() || !VALUE.matches(value)) return null
                if (options.containsKey(key)) return null
                options[key] = value
            } else if (fingerprint == null && FINGERPRINT.matches(t)) {
                fingerprint = t
            } else {
                return null
            }
        }

        when (transport) {
            null -> if (options.isNotEmpty()) return null
            OBFS4 -> {
                if (fingerprint == null || options["cert"] == null) return null
                if (options.keys.any { it != "cert" && it != "iat-mode" }) return null
                val iat = options["iat-mode"]
                if (iat != null && iat !in setOf("0", "1", "2")) return null
            }
            WEBTUNNEL -> {
                if (fingerprint == null) return null
                val url = options["url"] ?: return null
                if (!url.startsWith("https://")) return null
                if (options.keys.any { it != "url" && it != "ver" }) return null
            }
        }
        return tokens.joinToString(" ")
    }

    private fun isAddress(s: String): Boolean {
        val idx = s.lastIndexOf(':')
        if (idx <= 0) return false
        val host = s.substring(0, idx)
        val port = s.substring(idx + 1).toIntOrNull() ?: return false
        if (port !in 1..65535) return false
        if (IPV6.matches(host)) return true
        return IPV4.matches(host) && host.split('.').all { it.toInt() in 0..255 }
    }
}
