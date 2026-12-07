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
package com.celzero.bravedns.ui.fragment

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.celzero.bravedns.service.DomainRulesManager
import com.celzero.bravedns.service.IpRulesManager
import com.celzero.bravedns.util.Utilities.removeLeadingAndTrailingDots
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object RulesImportHelper {

    private const val MAX_IMPORT_ENTRIES = 10_000

    private const val MAX_LINE_LENGTH = 4_096

    enum class ImportType { IP, DOMAIN }

    data class ParsedFile(
        val fileName: String,
        val valid: List<String>,
        val invalidCount: Int
    )

    data class ImportSummary(
        val imported: Int,
        val duplicates: Int,
        val invalid: Int
    )

    // Public API

    suspend fun parseFile(
        context: Context,
        uri: Uri,
        importType: ImportType
    ): ParsedFile? = withContext(Dispatchers.IO) {
        val fileName = resolveFileName(context, uri)

        val valid = mutableListOf<String>()
        var invalidCount = 0

        val stream = try {
            context.contentResolver.openInputStream(uri)
        } catch (_: Exception) {
            return@withContext null
        } ?: return@withContext null

        try {
            // Stream the file line-by-line with useLines so the whole file is never held in
            // memory. Each line is validated immediately; only bounded valid entries are
            // retained, and over-long lines are rejected without being buffered.
            stream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                val iterator = lines.iterator()
                while (iterator.hasNext()) {
                    val rawLine = iterator.next()
                    if (rawLine.length > MAX_LINE_LENGTH) {
                        invalidCount++
                        continue
                    }
                    val line = rawLine.trim()

                    // Skip blank lines and comment lines (lines starting with '#')
                    if (line.isEmpty() || line.startsWith("#")) continue

                    when (importType) {
                        ImportType.IP -> {
                            // Use the same parsing path as manual entry: getIpNetPort returns null
                            // for the IPAddress component when the string is not a valid IP/CIDR.
                            val (ip, port) = IpRulesManager.getIpNetPort(line)
                            // splitHostPort returns a non-empty first element when a host:port
                            // separator was found.  When an explicit port is present, reject
                            // non-numeric or out-of-range (0-65535) port strings.
                            val hp = IpRulesManager.splitHostPort(line)
                            val explicitPortOk = hp.first.isEmpty() ||
                                (hp.second.toIntOrNull() != null && port in 0..65535)
                            if (ip != null && explicitPortOk) {
                                if (valid.size >= MAX_IMPORT_ENTRIES) return@useLines
                                valid.add(line)
                            } else {
                                invalidCount++
                            }
                        }

                        ImportType.DOMAIN -> {
                            // extractHost normalises URLs (strips schema, removes www. prefix) and
                            // returns null for formats we don't support (e.g. wildcards with schema).
                            val host = DomainRulesManager.extractHost(line)
                            if (host != null && isAcceptableDomain(host)) {
                                if (valid.size >= MAX_IMPORT_ENTRIES) return@useLines
                                // Same normalisation as the manual add path (CustomDomainFragment):
                                // trailing dots removed, repeated leading dots reduced to one.
                                valid.add(removeLeadingAndTrailingDots(host))
                            } else {
                                invalidCount++
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
            return@withContext null
        }

        ParsedFile(fileName, valid.toList(), invalidCount)
    }

    suspend fun importRules(
        entries: List<String>,
        importType: ImportType,
        uid: Int,
        ipStatus: IpRulesManager.IpRuleStatus = IpRulesManager.IpRuleStatus.BLOCK,
        domainStatus: DomainRulesManager.Status = DomainRulesManager.Status.BLOCK
    ): ImportSummary = withContext(Dispatchers.IO) {
        var imported = 0
        var duplicates = 0
        var invalid = 0

        for (entry in entries) {
            when (importType) {
                ImportType.IP -> {
                    val (ip, port) = IpRulesManager.getIpNetPort(entry)
                    if (ip == null) {
                        // Guard: should not happen since entries were pre-validated in parseFile,
                        // but a defensive check prevents any crash from malformed state.
                        invalid++
                        continue
                    }
                    // isIpRuleExists normalises the IP the same way addIpRule does, so the
                    // DB lookup reliably detects duplicates regardless of CIDR notation.
                    if (IpRulesManager.isIpRuleExists(uid, ip, port)) {
                        duplicates++
                    } else {
                        IpRulesManager.addIpRule(uid, ip, port, ipStatus, proxyId = "", proxyCC = "")
                        imported++
                    }
                }

                ImportType.DOMAIN -> {
                    // Entries arriving here are already extracted hosts from parseFile,
                    // so a leading "*." reliably identifies wildcards.
                    val type = if (entry.startsWith("*.")) {
                        DomainRulesManager.DomainType.WILDCARD
                    } else {
                        DomainRulesManager.DomainType.DOMAIN
                    }
                    // getObj queries by (uid, domain) primary key — null means no existing rule.
                    if (DomainRulesManager.getObj(uid, entry) != null) {
                        duplicates++
                    } else {
                        DomainRulesManager.addDomainRule(entry, domainStatus, type, uid)
                        imported++
                    }
                }
            }
        }

        ImportSummary(imported, duplicates, invalid)
    }

    // Internal helpers

    private fun isAcceptableDomain(host: String): Boolean {
        return if (host.startsWith("*.")) {
            DomainRulesManager.isWildCardEntry(host)
        } else {
            DomainRulesManager.isValidDomain(host)
        }
    }

    private fun resolveFileName(context: Context, uri: Uri): String {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && nameIndex >= 0) cursor.getString(nameIndex) else null
            } ?: uri.lastPathSegment ?: "unknown"
        } catch (_: Exception) {
            uri.lastPathSegment ?: "unknown"
        }
    }
}
