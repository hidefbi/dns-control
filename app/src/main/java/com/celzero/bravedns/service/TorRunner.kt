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

import android.content.Context
import androidx.lifecycle.MutableLiveData
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_PROXY
import java.io.File
import java.util.concurrent.TimeUnit

// Runs the tor binary packaged as libtor.so and exposes its local SOCKS5 port.
// The log output is only read for bootstrap progress and is never kept.
class TorRunner(private val context: Context) {

    companion object {
        private const val BINARY_NAME = "libtor.so"
        private const val DIR_NAME = "tor"
        private const val TORRC_NAME = "torrc"
        private const val STOP_GRACE_MS = 3000L
        private val BOOTSTRAP = Regex("Bootstrapped (\\d{1,3})%")

        const val SOCKET_NAME = "tor.sock"

        fun socketFile(context: Context): File = File(File(context.filesDir, DIR_NAME), SOCKET_NAME)

        @Volatile private var process: Process? = null

        // last bootstrap percent seen from the running tor, 0 when not running
        @Volatile var bootstrapPercent: Int = 0

        // same value as bootstrapPercent, observed by the home screen
        val bootstrapState = MutableLiveData<Int>(0)

        fun isRunning(): Boolean = process?.isAlive == true

        fun parseBootstrap(line: String): Int? {
            val pct = BOOTSTRAP.find(line)?.groupValues?.get(1)?.toIntOrNull() ?: return null
            return pct.takeIf { it in 0..100 }
        }

        fun torrc(
            dataDir: String,
            bridges: List<String> = emptyList(),
            transports: Map<String, String> = emptyMap()
        ): String {
            val base =
                listOf(
                    "SocksPort unix:$dataDir/$SOCKET_NAME",
                    "DataDirectory $dataDir",
                    "ClientOnly 1",
                    "Schedulers KISTLite,Vanilla",
                    "AvoidDiskWrites 1",
                    "SafeLogging 1",
                    "Log notice stdout"
                )
            val bridgeLines =
                if (bridges.isEmpty()) {
                    emptyList()
                } else {
                    listOf("UseBridges 1") +
                        transports.map { (name, path) -> "ClientTransportPlugin $name exec $path" } +
                        bridges.map { "Bridge $it" }
                }
            return (base + bridgeLines).joinToString(separator = "\n", postfix = "\n")
        }
    }

    @Volatile var onBootstrap: ((Int) -> Unit)? = null
    @Volatile var onUnexpectedExit: ((Int) -> Unit)? = null

    private val dir: File by lazy { File(context.filesDir, DIR_NAME).apply { mkdirs() } }
    private val binary: File
        get() = File(context.applicationInfo.nativeLibraryDir, BINARY_NAME)

    // pluggable transport binaries that exist in this build, by transport name
    private fun transportBinaries(): Map<String, String> {
        val libDir = context.applicationInfo.nativeLibraryDir
        return TorBridge.PT_LIBS.mapNotNull { (name, lib) ->
            val f = File(libDir, lib)
            if (f.exists() && f.canExecute()) name to f.absolutePath else null
        }.toMap()
    }

    @Synchronized
    fun start(bridges: List<String> = emptyList()): Result<Unit> {
        if (isRunning()) return Result.success(Unit)
        if (!binary.exists() || !binary.canExecute()) {
            return Result.failure(IllegalStateException("tor binary not found"))
        }
        val used = TorBridge.transportsOf(bridges)
        val transports = transportBinaries()
        val missing = used - transports.keys
        if (missing.isNotEmpty()) {
            return Result.failure(
                IllegalStateException("no pluggable transport in this build: ${missing.joinToString()}")
            )
        }
        bootstrapPercent = 0
        bootstrapState.postValue(0)
        return try {
            File(dir, SOCKET_NAME).delete()
            val rc = File(dir, TORRC_NAME)
            rc.writeText(torrc(dir.absolutePath, bridges, transports.filterKeys { it in used }))
            val started =
                ProcessBuilder(binary.absolutePath, "-f", rc.absolutePath)
                    .directory(dir)
                    .redirectErrorStream(true)
                    .start()
            process = started
            readOutput(started)
            watchExit(started)
            Logger.i(LOG_TAG_PROXY, "tor started")
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    @Synchronized
    fun stop() {
        val proc = process ?: return
        process = null
        bootstrapPercent = 0
        bootstrapState.postValue(0)
        proc.destroy()
        Thread {
                if (!proc.waitFor(STOP_GRACE_MS, TimeUnit.MILLISECONDS)) proc.destroyForcibly()
            }
            .apply {
                isDaemon = true
                start()
            }
    }

    private fun readOutput(proc: Process) {
        Thread {
                try {
                    proc.inputStream.bufferedReader().forEachLine { line ->
                        parseBootstrap(line)?.let {
                            bootstrapPercent = it
                            bootstrapState.postValue(it)
                            onBootstrap?.invoke(it)
                        }
                    }
                } catch (e: Exception) {
                    // the stream closes with the process
                }
            }
            .apply {
                isDaemon = true
                start()
            }
    }

    private fun watchExit(proc: Process) {
        Thread {
                val code =
                    try {
                        proc.waitFor()
                    } catch (e: InterruptedException) {
                        -1
                    }
                var unexpected = false
                synchronized(this@TorRunner) {
                    if (process === proc) {
                        process = null
                        bootstrapPercent = 0
                        bootstrapState.postValue(0)
                        unexpected = true
                    }
                }
                if (unexpected) onUnexpectedExit?.invoke(code)
            }
            .apply {
                isDaemon = true
                start()
            }
    }
}
