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

import android.content.Context
import android.os.Looper
import androidx.lifecycle.MutableLiveData
import com.celzero.bravedns.R
import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.database.DnsCryptRelayEndpoint
import com.celzero.bravedns.ui.activity.AntiCensorshipActivity
import com.celzero.bravedns.data.BlockFreeDnsMode
import com.celzero.bravedns.util.Constants
import com.celzero.bravedns.util.Constants.Companion.INIT_TIME_MS
import com.celzero.bravedns.util.Constants.Companion.INVALID_PORT
import com.celzero.bravedns.util.FirebaseErrorReporting
import com.celzero.bravedns.util.InternetProtocol
import com.celzero.bravedns.util.ResourceRecordTypes
import com.celzero.bravedns.util.Themes
import com.celzero.bravedns.util.Utilities
import com.celzero.bravedns.util.Utilities.isAtleastR
import hu.autsoft.krate.SimpleKrate
import hu.autsoft.krate.booleanPref
import hu.autsoft.krate.default.withDefault
import hu.autsoft.krate.intPref
import hu.autsoft.krate.longPref
import hu.autsoft.krate.stringPref
import org.koin.core.component.KoinComponent

class PersistentState(context: Context) : SimpleKrate(context), KoinComponent {
    companion object {
        const val BRAVE_MODE = "brave_mode"
        const val BACKGROUND_MODE = "background_mode"
        const val LOCAL_BLOCK_LIST = "enable_local_list"
        const val LOCAL_BLOCK_LIST_STAMP = "local_block_list_stamp"
        const val LOCAL_BLOCK_LIST_UPDATE = "local_block_list_downloaded_time"
        const val PROXY_TYPE = "proxy_proxytype"
        const val NETWORK = "add_all_networks_to_vpn"
        const val NOTIFICATION_ACTION = "notification_action"
        const val DNS_CHANGE = "connected_dns_name"
        const val INTERNET_PROTOCOL = "internet_protocol"
        const val PROTOCOL_TRANSLATION = "protocol_translation"
        const val DEFAULT_DNS_SERVER = "default_dns_query"
        const val DNS_ALG = "dns_alg"
        const val APP_VERSION = "app_version"
        const val PRIVATE_IPS = "private_ips"
        const val RETHINK_IN_RETHINK = "route_rethink_in_rethink"
        const val PREVENT_DNS_LEAKS = "prevent_dns_leaks"
        const val CONNECTIVITY_CHECKS = "connectivity_check"
        const val NOTIFICATION_PERMISSION = "notification_permission_request"
        const val EXCLUDE_APPS_IN_PROXY = "exclude_apps_in_proxy"
        const val BIOMETRIC_AUTH = "biometric_authentication"
        const val ANTI_CENSORSHIP_TYPE = "dial_strategy"
        const val RETRY_STRATEGY = "retry_strategy"
        const val ENDPOINT_INDEPENDENCE = "endpoint_independence"
        const val TCP_KEEP_ALIVE = "tcp_keep_alive"
        const val NETWORK_ENGINE_EXPERIMENTAL = "network_engine_experimental"
        const val DIAL_TIMEOUT_SEC = "dial_timeout_sec"
        const val AUTO_DIALS_PARALLEL = "auto_dials_parallel"
        const val STALL_ON_NO_NETWORK = "fail_open_on_no_network"
        const val TUN_NETWORK_POLICY = "tun_network_handling_policy"
        const val USE_MAX_MTU = "use_max_mtu"
        const val SET_VPN_BUILDER_TO_METERED = "set_vpn_builder_to_metered"

        const val AUTO_PROXY_ENABLED = "auto_proxy_enabled"

        const val CUSTOM_LAN_MODE_IPS_CHANGED = "custom_lan_mode_ip_changed"



        // -1 = no override; other values = ProtoTranslationMode.id override
        const val ADV_SETTINGS_FORCE_PT_MODE_ID = "adv_setting_force_pt_mode_id"

        // Guided tour version bump this constant to re-show the tour after major UI changes.
        // Any stored version lower than this will cause the tour to re-trigger.
        // v2: added Rethink+ premium nav-item step (step 6) + fixed tour button text contrast.
        const val GUIDED_TOUR_CURRENT_VERSION = 2

        const val FLOOD_WIREGUARD = "flood_wireguard"

        const val SOCKET_BUFFER_SIZE_BYTES = "socket_buffer_size_bytes"

        const val INCLUDE_FILE_TRACE = "include_file_trace"

        const val GO_MAX_MEMORY = "go_max_memory"

        // SAF tree URI (content://...) of the directory chosen by the user to store
        // memory-profile heap dumps. Empty when the user hasn't picked a location yet.
        const val MEMORY_PROFILE_DIR_URI = "memory_profile_dir_uri"
    }

    // when vpn is started by the user, this is set to true; set to false when user stops
    // the vpn. In case vpn crashes, this value remains true, which is expected.
    private var _vpnEnabled by booleanPref("enabled").withDefault<Boolean>(false)

    // OOBE (out-of-the-box experience) screens are shown if the user
    // launches the app for the very first time (after install or post clear-data)
    var firstTimeLaunch by booleanPref("is_first_time_launch").withDefault<Boolean>(true)

    var torBridgeEnabled by booleanPref("tor_bridge_enabled").withDefault<Boolean>(false)
    var torBridgeLines by stringPref("tor_bridge_lines").withDefault<String>("")

    var braveMode by intPref("brave_mode").withDefault<Int>(AppConfig.BraveMode.DNS_FIREWALL.mode)

    // the last-set app version; useful to detect an update where the current
    // app version is going to be greater than the one stored, and so, update flow
    // can be triggered accordingly, if any,
    var appVersion by intPref("app_version").withDefault<Int>(0)

    var numberOfLocalBlocklists by intPref("local_block_list_count").withDefault<Int>(0)

    private var _udpBlocked by
        booleanPref("block_udp_traffic_other_than_dns").withDefault<Boolean>(false)

    // user chosen blocklists stored custom dictionary indexed in base64
    var localBlocklistStamp by
        stringPref("local_block_list_stamp")
            .withDefault<String>("")

    private var _blockUnknownConnections by
        booleanPref("block_unknown_connections").withDefault<Boolean>(false)

    var blocklistEnabled by
        booleanPref("enable_local_list").withDefault<Boolean>(false)


    // the version (which is a unix timestamp) of the current on-device blocklist files
    var localBlocklistTimestamp by longPref("local_block_list_downloaded_time").withDefault<Long>(0)

    var httpProxyPort by intPref("http_proxy_port").withDefault<Int>(INVALID_PORT)

    var httpProxyHostAddress by
        stringPref("http_proxy_ipaddress").withDefault<String>("http://127.0.0.1:8118")

    // whether apps subject to the RethinkDNS VPN tunnel can bypass the tunnel on-demand
    // default: false
    var allowBypass by booleanPref("allow_bypass").withDefault<Boolean>(false)

    // user set among AppConfig.DnsType enum
    // defaults to DOH; the built-in quad9 doh resolver is connected on startup when no doh
    // resolver is selected yet (see AppConfig.migrateLegacyDnsToQuad9IfNeeded)
    var dnsType by
        intPref("dns_type")
            .withDefault<Int>(AppConfig.DnsType.DOH.type)

    var prefAutoStartBootUp by booleanPref("auto_start_on_boot").withDefault<Boolean>(true)

    private var _blockWhenDeviceLocked by booleanPref("screen_state").withDefault<Boolean>(false)

    private var _blockAppWhenBackground by
        booleanPref("background_mode").withDefault<Boolean>(false)

    var connectedDnsName by
        stringPref("connected_dns_name")
            .withDefault<String>(context.getString(R.string.default_dns_name))

    // the current light/dark theme; 0's the default which is "Set by System"
    private var themeId by intPref("app_theme").withDefault<Int>(0)

    var theme: Int
        get() = Themes.normalize(themeId)
        set(value) {
            themeId = value
        }

    // user selected notification action type, ref: Constants#NOTIFICATION_ACTION_STOP
    var notificationActionType by intPref("notification_action").withDefault<Int>(0)

    var useMultipleNetworks by booleanPref("add_all_networks_to_vpn").withDefault<Boolean>(false)

    // ODoH relays as https URLs, one per line, and the relay used for ODoH targets
    var odohRelays by stringPref("odoh_relays").withDefault<String>("")
    var odohSelectedRelay by stringPref("odoh_selected_relay").withDefault<String>("")

    var proxyType by
        stringPref("proxy_proxytype").withDefault<String>(AppConfig.ProxyType.NONE.name)

    var proxyProvider by
        stringPref("proxy_proxyprovider").withDefault<String>(AppConfig.ProxyProvider.NONE.name)


    // whether to show "what's new" chip on the homescreen, usually
    // shown after a update and until the user dismisses it
    var showWhatsNewChip by booleanPref("show_whats_new_chip").withDefault<Boolean>(true)

    private var _disallowDnsBypass by booleanPref("disallow_dns_bypass").withDefault<Boolean>(false)

    // trap all packets on port 53 to be sent to a dns endpoint or just the packets sent to vpn's
    // dns-ip
    var preventDnsLeaks by booleanPref("prevent_dns_leaks").withDefault<Boolean>(true)

    private var _blockNewlyInstalledApp by booleanPref("block_new_app").withDefault<Boolean>(false)

    // user setting to use custom download manager or android's default download manager
    // default: true, i.e., use in-build download manager, as we see lot of failures with
    // android's download manager because of the blocking nature of the app
    var useCustomDownloadManager by
        booleanPref("use_custom_download_managet").withDefault<Boolean>(true)

    var customDownloaderLastGeneratedId by
        longPref("custom_downloader_last_generated_id").withDefault<Long>(0)

    var androidDownloadManagerIds by
        stringPref("android_download_manager_ids").withDefault<String>("")

    var newestLocalBlocklistTimestamp by
        longPref("local_blocklist_update_ts").withDefault<Long>(INIT_TIME_MS)


    // auto-check for blocklist update periodically (period set in WorkScheduler)
    var periodicallyCheckBlocklistUpdate by
        booleanPref("check_blocklist_update").withDefault<Boolean>(false)

    // days between blocklist update checks, as the job was last scheduled (0 = never)
    var blocklistCheckIntervalDays by
        intPref("blocklist_check_interval_days").withDefault<Int>(0)

    var internetProtocolType by
        intPref(INTERNET_PROTOCOL)
            .withDefault<Int>(InternetProtocol.IPv4.id)

    var protocolTranslationType by booleanPref(PROTOCOL_TRANSLATION).withDefault<Boolean>(false)

    var filterIpv4inIpv6 by booleanPref("filter_ip4_ipv6").withDefault<Boolean>(true)

    private var _blockHttpConnections by
        booleanPref("block_http_connections").withDefault<Boolean>(false)

    private var _blockMeteredConnections by
        booleanPref("block_metered_connections").withDefault<Boolean>(false)

    private var _universalLockdown by booleanPref("universal_lockdown").withDefault<Boolean>(false)

    var shouldRequestNotificationPermission by
        booleanPref("notification_permission_request").withDefault<Boolean>(true)

    var persistentNotification by booleanPref("persistent_notification").withDefault<Boolean>(false)

    // biometric authentication TODO: remove this
    var biometricAuth by booleanPref("biometric_authentication").withDefault<Boolean>(false)

    var biometricAuthType by intPref("biometric_authentication_type").withDefault<Int>(0)

    var enableDnsAlg by booleanPref("dns_alg").withDefault<Boolean>(false)

    // default dns url
    // was Constants.DEFAULT_DNS_LIST[1].url (the author-preset "Rethink" entry); that list is
    // now empty by design, so default to "" (no override / system DNS) instead of indexing
    // into an empty list, which would crash on first access.
    var defaultDnsUrl by stringPref("default_dns_query").withDefault<String>("")

    var enableDnsCache by booleanPref("dns_cache").withDefault<Boolean>(true)

    var privateIps by booleanPref("private_ips").withDefault<Boolean>(false)

    var biometricAuthTime by longPref("biometric_auth_time").withDefault<Long>(INIT_TIME_MS)

    // go logger level, default 8 -> none
    var goLoggerLevel by longPref("go_logger_level").withDefault<Long>(8)


    var routeRethinkInRethink by booleanPref("route_rethink_in_rethink").withDefault<Boolean>(true)

    // run xray-core together with the VPN; started before the tunnel, stopped with it
    var xrayEnabled by booleanPref("xray_enabled").withDefault<Boolean>(false)

    // the custom socks5 slot and proxy selection that xray replaced, kept until xray hands them back
    var xrayProxySnapshot by stringPref("xray_proxy_snapshot").withDefault<String>("")

    var connectivityChecks by
        booleanPref("connectivity_check").withDefault<Boolean>(Utilities.isPlayStoreFlavour())

    var proxyDns by booleanPref("proxy_dns").withDefault<Boolean>(true)

    var excludeAppsInProxy by booleanPref("exclude_apps_in_proxy").withDefault<Boolean>(true)

    var pingv4Ips by stringPref("ping_ipv4_ips").withDefault<String>(Constants.ip4probes.joinToString(","))

    var pingv6Ips by stringPref("ping_ipv6_ips").withDefault<String>(Constants.ip6probes.joinToString(","))

    var pingv4Url by stringPref("ping_ipv4_url").withDefault<String>(Constants.urlV4probes.joinToString(","))

    var pingv6Url by stringPref("ping_ipv6_url").withDefault<String>(Constants.urlV6probes.joinToString(","))


    // anti-censorship type (auto, split_tls, split_tcp, desync)
    var dialStrategy by intPref("dial_strategy").withDefault<Int>(AntiCensorshipActivity.DialStrategies.SPLIT_AUTO.mode)

    // retry strategy type (before split, after split, never)
    var retryStrategy by intPref("retry_strategy").withDefault<Int>(AntiCensorshipActivity.RetryStrategies.RETRY_AFTER_SPLIT.mode)

    // randomize listen port for advanced wireguard configuration, default false
    // restart of tunnel when wireguard is enabled is required to randomize the port to work properly
    // this is not a user facing option, but a developer option
    var randomizeListenPort by booleanPref("randomize_listen_port").withDefault<Boolean>(true)

    var endpointIndependence by booleanPref("endpoint_independence").withDefault<Boolean>(false)

    var tcpKeepAlive by booleanPref("tcp_keep_alive").withDefault<Boolean>(false)

    // enable split dns, default on Android R and above, as we can identify app which is sending dns
    var splitDns by booleanPref("split_dns").withDefault<Boolean>(isAtleastR())



    var nwEngExperimentalFeatures by booleanPref("network_engine_experimental").withDefault<Boolean>(false)

    var dialTimeoutSec by intPref("dial_timeout_sec").withDefault<Int>(0)

    var treatOnlyMobileNetworkAsMetered by booleanPref("treat_only_mobile_nw_as_metered").withDefault<Boolean>(false)

    var autoDialsParallel by booleanPref("auto_dials_parallel").withDefault<Boolean>(false)

    var appTriggerPackages by stringPref("app_trigger_packages").withDefault<String>("")

    var performAutoNetworkConnectivityChecks by booleanPref("perform_auto_network_connectivity_checks").withDefault<Boolean>(true)

    // TODO: add routes as normal but do not send fd to netstack
    // repopulateTrackedNetworks also fails open see isAnyNwValidated
    var stallOnNoNetwork by booleanPref("fail_open_on_no_network").withDefault<Boolean>(false)

    var newSettings by stringPref("new_settings").withDefault<String>("")
    var newSettingsSeen by stringPref("new_settings_seen").withDefault<String>("")
    var appUpdateTimeTs by longPref("app_update_time_ts").withDefault<Long>(INIT_TIME_MS)

    // 0 - auto, 1 - relaxed, 2 - aggressive, 3 - fixed
    var vpnBuilderPolicy by intPref("tun_network_handling_policy").withDefault<Int>(0)

    // Block-free DNS: stored as "TYPE::url" e.g. "DOH::https://dns.google/dns-query"
    // Empty string means no block-free DNS configured
    var blockFreeDns by stringPref("block_free_dns").withDefault<String>("")

    // DNS bypass mode for block-free DNS: 1=fallback, 2=global, 3=auto
    // Default is FALLBACK on Android < 11 (API < 30), AUTO on Android 11+
    var blockFreeDnsMode by intPref("block_free_dns_mode").withDefault<Int>(
        if (isAtleastR()) BlockFreeDnsMode.AUTO.mode
        else BlockFreeDnsMode.FALLBACK.mode)

    var firebaseErrorReportingEnabled by booleanPref("firebase_error_reporting").withDefault<Boolean>(false)

    var firebaseUserToken by stringPref("firebase_user_token").withDefault("")
    var firebaseUserTokenTimestamp by longPref("firebase_user_token_timestamp").withDefault(0L)

    // Name of the last tombstone file that was successfully reported to Firebase Crashlytics.
    // Used on app restart to skip files already uploaded and to decide which files to delete.
    var lastReportedTombstoneFile by stringPref("last_reported_tombstone_file").withDefault("")

    var memoryProfileDirUri by stringPref(MEMORY_PROFILE_DIR_URI).withDefault("")

    var useMaxMtu by booleanPref("use_max_mtu").withDefault<Boolean>(false)

    var setVpnBuilderToMetered by booleanPref("set_vpn_builder_to_metered").withDefault<Boolean>(false)

    var wgGlobalLockdown by booleanPref("wg_global_lockdown").withDefault<Boolean>(false)

    var smartPersistentKeepalive by booleanPref("smart_persistent_keepalive").withDefault<Boolean>(false)

    // true once the encrypted wireguard config files have been migrated to plain files
    var wireguardPlainFileMigrationDone by booleanPref("wg_plain_file_migration_done").withDefault<Boolean>(false)


    var appTestMode by booleanPref("app_test_mode").withDefault<Boolean>(false)

    // -1 = no override; any other value is a ProtoTranslationMode.id to force in DEBUG mode
    var advSettingForcePTModeId by intPref("adv_setting_force_pt_mode_id").withDefault<Int>(-1)

    var floodWireGuard by booleanPref("flood_wireguard").withDefault(false)

    var socketBufferSizeBytes by intPref("socket_buffer_size_bytes").withDefault<Int>(524288)

    var includeFileTrace by booleanPref(INCLUDE_FILE_TRACE).withDefault<Boolean>(false)

    var orbotConnectionStatus: MutableLiveData<Boolean> = MutableLiveData()
    var vpnEnabledLiveData: MutableLiveData<Boolean> = MutableLiveData()
    var universalRulesCount: MutableLiveData<Int> = MutableLiveData()
    private val proxyStatus: MutableLiveData<Int> = MutableLiveData()

    data class DnsCryptRelayDetails(val relay: DnsCryptRelayEndpoint, val added: Boolean)

    var dnsCryptRelays: MutableLiveData<DnsCryptRelayDetails> = MutableLiveData()

    fun setVpnEnabled(isOn: Boolean) {
        vpnEnabledLiveData.postValue(isOn)
        _vpnEnabled = isOn
    }

    fun getVpnEnabled(): Boolean {
        return _vpnEnabled
    }

    private fun setUniversalRulesCount() {
        val list =
            listOf(
                _blockHttpConnections,
                _blockMeteredConnections,
                _universalLockdown,
                _blockNewlyInstalledApp,
                _disallowDnsBypass,
                _udpBlocked,
                _blockUnknownConnections,
                _blockAppWhenBackground,
                _blockWhenDeviceLocked
            )
        universalRulesCount.postValue(list.count { it })
    }

    fun getUniversalRulesCount(): Int {
        if (universalRulesCount.value == null) setUniversalRulesCount()
        return universalRulesCount.value ?: 0
    }

    fun setBlockHttpConnections(b: Boolean) {
        _blockHttpConnections = b
        setUniversalRulesCount()
    }

    fun getBlockHttpConnections(): Boolean {
        return _blockHttpConnections
    }

    fun setBlockMeteredConnections(b: Boolean) {
        _blockMeteredConnections = b
        setUniversalRulesCount()
    }

    fun getBlockMeteredConnections(): Boolean {
        return _blockMeteredConnections
    }

    fun setUniversalLockdown(b: Boolean) {
        _universalLockdown = b
        setUniversalRulesCount()
    }

    fun getUniversalLockdown(): Boolean {
        return _universalLockdown
    }

    fun setBlockNewlyInstalledApp(b: Boolean) {
        _blockNewlyInstalledApp = b
        setUniversalRulesCount()
    }

    fun getBlockNewlyInstalledApp(): Boolean {
        return _blockNewlyInstalledApp
    }

    fun setDisallowDnsBypass(b: Boolean) {
        _disallowDnsBypass = b
        setUniversalRulesCount()
    }

    fun getDisallowDnsBypass(): Boolean {
        return _disallowDnsBypass
    }

    fun setUdpBlocked(b: Boolean) {
        _udpBlocked = b
        setUniversalRulesCount()
    }

    fun getUdpBlocked(): Boolean {
        return _udpBlocked
    }

    fun setBlockUnknownConnections(b: Boolean) {
        _blockUnknownConnections = b
        setUniversalRulesCount()
    }

    fun getBlockUnknownConnections(): Boolean {
        return _blockUnknownConnections
    }

    fun setBlockAppWhenBackground(b: Boolean) {
        _blockAppWhenBackground = b
        setUniversalRulesCount()
    }

    fun getBlockAppWhenBackground(): Boolean {
        return _blockAppWhenBackground
    }

    fun setBlockWhenDeviceLocked(b: Boolean) {
        _blockWhenDeviceLocked = b
        setUniversalRulesCount()
    }

    fun getBlockWhenDeviceLocked(): Boolean {
        return _blockWhenDeviceLocked
    }

    fun getProxyStatus(): MutableLiveData<Int> {
        return updateProxyStatus()
    }

    fun updateProxyStatus(): MutableLiveData<Int> {
        var status =
            when (AppConfig.ProxyProvider.getProxyProvider(proxyProvider)) {
                AppConfig.ProxyProvider.WIREGUARD -> {
                    R.string.lbl_wireguard
                }
                AppConfig.ProxyProvider.ORBOT -> {
                    R.string.orbot
                }
                AppConfig.ProxyProvider.TCP -> {
                    R.string.orbot_socks5
                }
                AppConfig.ProxyProvider.TOR -> {
                    R.string.lbl_builtin_tor
                }
                AppConfig.ProxyProvider.CUSTOM -> {
                    val type = AppConfig.ProxyType.of(proxyType)
                    when (type) {
                        AppConfig.ProxyType.SOCKS5 -> {
                            R.string.lbl_socks5
                        }
                        AppConfig.ProxyType.HTTP -> {
                            R.string.lbl_http
                        }
                        else -> {
                            R.string.lbl_http_socks5
                        }
                    }
                }
                else -> {
                    -1
                }
            }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            proxyStatus.value = status
        } else {
            proxyStatus.postValue(status)
        }
        return proxyStatus
    }

    fun enableStabilityDependentSettings(): Boolean {
        if (Utilities.isFdroidFlavour()) {
            return false
        }

        if (!firebaseErrorReportingEnabled) {
            firebaseErrorReportingEnabled = true
            FirebaseErrorReporting.setEnabled(firebaseErrorReportingEnabled)
            return true
        }

        return false
    }

    // Allowed DNS record types (stored as comma-separated enum names)
    // Default: A, AAAA, CNAME, HTTPS, SVCB, IPSECKEY
    internal var allowedDnsRecordTypesString by stringPref("allowed_dns_record_types")
        .withDefault(setOf(
            ResourceRecordTypes.A.name,
            ResourceRecordTypes.AAAA.name,
            ResourceRecordTypes.CNAME.name,
            ResourceRecordTypes.HTTPS.name,
            ResourceRecordTypes.SVCB.name,
            ResourceRecordTypes.IPSECKEY.name
        ).joinToString(","))

    // Auto mode for DNS record types - when enabled, all record types are allowed
    // Default: true (Auto mode ON)
    var dnsRecordTypesAutoMode by booleanPref("dns_record_types_auto_mode")
        .withDefault(true)

    fun getAllowedDnsRecordTypes(): Set<String> {
        if (dnsRecordTypesAutoMode) {
            return ResourceRecordTypes.entries
                .filter { it != ResourceRecordTypes.UNKNOWN }
                .map { it.name }
                .toSet()
        }

        val value = allowedDnsRecordTypesString
        return if (value.isEmpty()) {
            emptySet()
        } else {
            value.split(",").filter { it.isNotEmpty() }.toSet()
        }
    }

    fun setAllowedDnsRecordTypes(types: Set<String>) {
        allowedDnsRecordTypesString = types.joinToString(",")
    }

    fun getAllowedDnsRecordTypesAsEnum(): Set<ResourceRecordTypes> {
        return getAllowedDnsRecordTypes().mapNotNull { name ->
            try {
                ResourceRecordTypes.valueOf(name)
            } catch (_: IllegalArgumentException) {
                null
            }
        }.toSet()
    }

    // Anti-censor: true when DialStrategies.TCP_PROXY and RetryStrategies.Retry is set to NEVER
    var autoProxyEnabled by booleanPref(AUTO_PROXY_ENABLED).withDefault<Boolean>(false)

    // Custom LAN IP configuration mode: 0 = AUTO (default), 1 = MANUAL
    var customLanIpMode by booleanPref("custom_lan_ip_mode").withDefault<Boolean>(false)

    // Custom LAN IPs. Store IP and prefix together as a single value (e.g., "10.111.222.1/24").
    // Empty string means: use defaults.
    var customLanGatewayIpv4 by stringPref("custom_lan_gateway_ipv4").withDefault<String>("10.111.222.1/24")
    var customLanGatewayIpv6 by stringPref("custom_lan_gateway_ipv6").withDefault<String>("fd66:f83a:c650::1/120")

    var customLanRouterIpv4 by stringPref("custom_lan_router_ipv4").withDefault<String>("10.111.222.2/32")
    var customLanRouterIpv6 by stringPref("custom_lan_router_ipv6").withDefault<String>("fd66:f83a:c650::2/128")

    var customLanDnsIpv4 by stringPref("custom_lan_dns_ipv4").withDefault<String>("10.111.222.3/32")
    var customLanDnsIpv6 by stringPref("custom_lan_dns_ipv6").withDefault<String>("fd66:f83a:c650::3/128")

    var customModeOrIpChanged by booleanPref("custom_lan_mode_ip_changed").withDefault<Boolean>(false)








    // timestamp of the last successful /g/device registration call.
    var deviceRegistrationTimestamp by longPref("device_registration_timestamp").withDefault<Long>(0L)

    var guidedTourCompleted by booleanPref("guided_tour_completed").withDefault<Boolean>(false)

    var guidedTourVersion by intPref("guided_tour_version").withDefault<Int>(0)

    // maximum memory the go engine can consume in bytes (ideally value*1024*1024)
    var goMaxMemory by longPref(GO_MAX_MEMORY).withDefault<Long>(-1L)

    var blockDnsForUnknownApp by booleanPref("block_dns_for_unknown_app").withDefault<Boolean>(false)

    var showRethinkBlockNotification by booleanPref("show_rethink_block_notification").withDefault<Boolean>(true)
}
