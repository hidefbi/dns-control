/*
 * Copyright 2021 RethinkDNS and its authors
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
package com.celzero.bravedns.customdownloader

import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_OKHTTP
import com.celzero.bravedns.RethinkDnsApplication.Companion.DEBUG
import com.celzero.bravedns.util.Constants
import com.celzero.bravedns.util.Daemons
import com.celzero.bravedns.util.Utilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit

class RetrofitManager {

    init {
        // enable the OkHttp's logging only in debug mode for testing
        if (DEBUG) OkHttpDebugLogging.enableHttp2()
        if (DEBUG) OkHttpDebugLogging.enableTaskRunner()
    }

    companion object {
        private const val CONNECT_TIMEOUT_MINUTES = 1L
        private const val READ_TIMEOUT_MINUTES = 20L
        private const val WRITE_TIMEOUT_MINUTES = 5L

        // Single-thread dispatcher dedicated to fire-and-forget log I/O so that
        // log writes never block OkHttp's network threads.
        private val logScope = CoroutineScope(Daemons.make("RayIdLogger"))

        /** Captures Cloudflare's cf-ray header for request tracing. */
        val rayIdInterceptor = Interceptor { chain ->
            val request = chain.request()
            val reqTime = System.currentTimeMillis()

            // Log request line asynchronously
            logScope.launch {
                val ts = Utilities.convertLongToTime(reqTime, Constants.TIME_FORMAT_4)
                val msg = "$ts --> ${request.method} ${request.url}"
                Logger.d(LOG_OKHTTP, msg)
                Logger.wireLog(msg)
            }

            val response = chain.proceed(request)
            val respTime = System.currentTimeMillis()

            try {
                val cfRay = response.header("cf-ray")

                logScope.launch {
                    val ts = Utilities.convertLongToTime(respTime, Constants.TIME_FORMAT_4)
                    val prefix = "$ts <-- ${response.code} ${request.method} ${request.url}"
                    val msg = if (cfRay != null) "$prefix | cf-ray: $cfRay" else "$prefix | no-ray"
                    Logger.d(LOG_OKHTTP, msg)
                    Logger.wireLog(msg)
                }
            } catch (e: Exception) {
                Logger.e(LOG_OKHTTP, "err extracting ray-id from response: ${e.message}", e)
            }
            response
        }

        fun getBlocklistBaseBuilder(): Retrofit.Builder {
            return Retrofit.Builder()
                .baseUrl(Constants.DOWNLOAD_BASE_URL + "/")
                .client(okHttpClient())
        }

        fun okHttpClient(): OkHttpClient {
            val b = OkHttpClient.Builder()
            b.connectTimeout(CONNECT_TIMEOUT_MINUTES, TimeUnit.MINUTES)
            b.readTimeout(READ_TIMEOUT_MINUTES, TimeUnit.MINUTES)
            b.writeTimeout(WRITE_TIMEOUT_MINUTES, TimeUnit.MINUTES)
            b.retryOnConnectionFailure(true)
            // routes blocklist downloads through built-in tor, only while tor is enabled
            TorRoute.applyTo(b)
            // Always active: captures cf-ray header; never logs
            // request headers (cid / did / sessionToken stay out of logs).
            b.addInterceptor(rayIdInterceptor)
            return b.build()
        }
    }
}
