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

import android.content.Context
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.database.WgConfigFilesImmutable
import com.celzero.bravedns.database.WgConfigFilesRepository
import com.celzero.bravedns.database.WgHopMapRepository
import com.celzero.bravedns.service.ProxyManager.ID_WG_BASE
import com.celzero.bravedns.wireguard.Peer
import com.celzero.bravedns.wireguard.WgInterface
import com.celzero.firestack.backend.Backend
import io.mockk.Runs
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet
import com.celzero.bravedns.wireguard.Config as WgConfig
import org.robolectric.annotation.Config as RobolectricConfig

@ExperimentalCoroutinesApi
@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(sdk = [28])
class WireguardManagerTest : KoinTest {

    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    companion object {
        private val mockDb: WgConfigFilesRepository = mockk(relaxed = true)
        private val mockContext: Context = mockk(relaxed = true)
        private val mockAppConfig: AppConfig = mockk(relaxed = true)
        private val mockWgInterface: WgInterface = mockk(relaxed = true)
        private val mockPeer: Peer = mockk(relaxed = true)
        private val mockPersistentState: PersistentState = mockk(relaxed = true)
    }

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        clearMocks(mockDb, mockContext, mockAppConfig, mockWgInterface, mockPeer, mockPersistentState)

        every { mockContext.applicationContext } returns mockContext
        every { mockContext.getDir(any(), any()) } answers {
            mockk<File>(relaxed = true) {
                every { exists() } returns false
                every { listFiles() } returns null
            }
        }
        every { mockPersistentState.goLoggerLevel } returns 0

        startKoin {
            modules(module {
                single<PersistentState> { mockPersistentState }
                single { mockDb }
                single { mockContext }
                single { mockAppConfig }
                single { mockk<WgHopMapRepository>(relaxed = true) }
            })
        }

        coEvery { mockDb.getLastAddedConfigId() } returns 0
        coEvery { mockDb.getWgConfigs() } returns emptyList()
        coEvery { mockDb.getWarpSecWarpConfig() } returns emptyList()
        coEvery { mockDb.update(any()) } just Runs
        coEvery { mockDb.disableConfig(any()) } just Runs
        coEvery { mockDb.delete(any()) } just Runs
        coEvery { mockDb.insert(any()) } returns 1L
        every { mockAppConfig.addProxy(any(), any()) } just Runs
        every { mockAppConfig.removeProxy(any(), any()) } just Runs

        clearWireguardManagerState()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        stopKoin()
        unmockkAll()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> stateField(name: String): T {
        val field = WireguardManager::class.java.getDeclaredField(name)
        field.isAccessible = true
        return field.get(WireguardManager) as T
    }

    private fun clearWireguardManagerState() {
        stateField<CopyOnWriteArraySet<WgConfigFilesImmutable>>("mappings").clear()
        stateField<CopyOnWriteArraySet<WgConfig>>("configs").clear()
        WireguardManager::class.java.getDeclaredField("lastAddedConfigId").apply {
            isAccessible = true
            set(WireguardManager, 0)
        }
    }

    private fun createMockWgConfigFilesImmutable(
        id: Int = 1,
        name: String = "TestConfig",
        isActive: Boolean = false,
        isCatchAll: Boolean = false,
        isLockdown: Boolean = false,
        oneWireGuard: Boolean = false,
        useOnlyOnMetered: Boolean = false
    ): WgConfigFilesImmutable {
        return WgConfigFilesImmutable(
            id = id,
            name = name,
            configPath = "/test/path",
            serverResponse = "test-response",
            isActive = isActive,
            isCatchAll = isCatchAll,
            isLockdown = isLockdown,
            oneWireGuard = oneWireGuard,
            useOnlyOnMetered = useOnlyOnMetered,
            isDeletable = true
        )
    }

    private fun setupMockConfig(id: Int = 1, name: String = "TestConfig"): WgConfig {
        val config = mockk<WgConfig>(relaxed = true)
        every { config.getId() } returns id
        every { config.getName() } returns name
        every { config.getInterface() } returns mockWgInterface
        every { config.getPeers() } returns mutableListOf(mockPeer)
        return config
    }

    private fun addConfig(
        files: WgConfigFilesImmutable,
        config: WgConfig = setupMockConfig(files.id, files.name)
    ) {
        stateField<CopyOnWriteArraySet<WgConfigFilesImmutable>>("mappings").add(files)
        stateField<CopyOnWriteArraySet<WgConfig>>("configs").add(config)
    }

    private fun possibleIds(
        proxyIds: Set<String>,
        usesMobileNw: Boolean,
        defaultProxy: String = ""
    ): List<String> {
        mockkObject(ProxyManager)
        try {
            every { ProxyManager.getProxyIdsForApp(any<Int>()) } returns proxyIds
            return runBlocking {
                WireguardManager.getAllPossibleConfigIdsForApp(
                    100, "1.1.1.1", 80, "", usesMobileNw, defaultProxy
                )
            }
        } finally {
            unmockkObject(ProxyManager)
        }
    }

    private fun assertCatchAllEligibility(metered: Boolean, mobile: Boolean, eligible: Boolean) {
        addConfig(
            createMockWgConfigFilesImmutable(1, isActive = true, isCatchAll = true, useOnlyOnMetered = metered)
        )
        val ids = possibleIds(emptySet(), mobile)
        assertEquals(eligible, ids.contains("${ID_WG_BASE}1"))
    }

    @Test
    fun `getAllMappings returns empty list when no configs are loaded`() {
        assertTrue(WireguardManager.getAllMappings().isEmpty())
    }

    @Test
    fun `getAllMappings returns every added mapping`() {
        val config1 = createMockWgConfigFilesImmutable(1, "Config1")
        val config2 = createMockWgConfigFilesImmutable(2, "Config2")
        addConfig(config1)
        addConfig(config2)

        val result = WireguardManager.getAllMappings()

        assertEquals(2, result.size)
        assertTrue(result.contains(config1))
        assertTrue(result.contains(config2))
    }

    @Test
    fun `getAllMappings returns a snapshot unaffected by later additions`() {
        addConfig(createMockWgConfigFilesImmutable(1, "Config1"))
        val snapshot = WireguardManager.getAllMappings()

        addConfig(createMockWgConfigFilesImmutable(2, "Config2"))

        assertEquals(1, snapshot.size)
        assertEquals(2, WireguardManager.getAllMappings().size)
    }

    @Test
    fun `getNumberOfMappings counts added mappings`() {
        assertEquals(0, WireguardManager.getNumberOfMappings())

        addConfig(createMockWgConfigFilesImmutable(1))

        assertEquals(1, WireguardManager.getNumberOfMappings())
    }

    @Test
    fun `getConfigById returns the matching config`() {
        val config = setupMockConfig(1, "TestConfig")
        addConfig(createMockWgConfigFilesImmutable(1), config)

        assertEquals(config, WireguardManager.getConfigById(1))
    }

    @Test
    fun `getConfigById returns null for unknown id`() {
        assertNull(WireguardManager.getConfigById(999))
    }

    @Test
    fun `getConfigFilesById returns the matching mapping`() {
        val files = createMockWgConfigFilesImmutable(1, "TestConfig", isActive = true)
        addConfig(files)

        val result = WireguardManager.getConfigFilesById(1)

        assertNotNull(result)
        assertEquals(files, result)
        assertEquals("TestConfig", result!!.name)
        assertTrue(result.isActive)
    }

    @Test
    fun `getConfigFilesById returns null for unknown id`() {
        assertNull(WireguardManager.getConfigFilesById(999))
    }

    @Test
    fun `isAnyWgActive is true when an active config exists`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true))

        assertTrue(WireguardManager.isAnyWgActive())
    }

    @Test
    fun `isAnyWgActive is false when all configs are inactive`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = false))

        assertFalse(WireguardManager.isAnyWgActive())
    }

    @Test
    fun `getActiveWgCount counts only active configs`() {
        assertEquals(0, WireguardManager.getActiveWgCount())

        addConfig(createMockWgConfigFilesImmutable(1, isActive = true))
        addConfig(createMockWgConfigFilesImmutable(2, isActive = true))
        addConfig(createMockWgConfigFilesImmutable(3, isActive = false))

        assertEquals(2, WireguardManager.getActiveWgCount())
    }

    @Test
    fun `isAdvancedWgActive is true for an active non OneWireGuard config`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true, oneWireGuard = false))

        assertTrue(WireguardManager.isAdvancedWgActive())
    }

    @Test
    fun `isAdvancedWgActive ignores an active OneWireGuard config`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true, oneWireGuard = true))

        assertFalse(WireguardManager.isAdvancedWgActive())
    }

    @Test
    fun `isAdvancedWgActive ignores inactive advanced configs`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = false, oneWireGuard = false))

        assertFalse(WireguardManager.isAdvancedWgActive())
    }

    @Test
    fun `oneWireGuardEnabled is true for an active OneWireGuard config`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true, oneWireGuard = true))

        assertTrue(WireguardManager.oneWireGuardEnabled())
    }

    @Test
    fun `oneWireGuardEnabled is false for an inactive OneWireGuard config`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = false, oneWireGuard = true))

        assertFalse(WireguardManager.oneWireGuardEnabled())
    }

    @Test
    fun `isAnyOtherOneWgEnabled detects another active OneWireGuard config`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true, oneWireGuard = true))
        addConfig(createMockWgConfigFilesImmutable(2, isActive = false, oneWireGuard = true))
        addConfig(createMockWgConfigFilesImmutable(3, isActive = true, oneWireGuard = false))

        assertTrue(WireguardManager.isAnyOtherOneWgEnabled(3))
    }

    @Test
    fun `isAnyOtherOneWgEnabled ignores the config itself`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true, oneWireGuard = true))

        assertFalse(WireguardManager.isAnyOtherOneWgEnabled(1))
    }

    @Test
    fun `getActiveConfigs returns only active configs with mappings`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true), setupMockConfig(1, "Active1"))
        addConfig(createMockWgConfigFilesImmutable(2, isActive = true), setupMockConfig(2, "Active2"))
        addConfig(createMockWgConfigFilesImmutable(3, isActive = false), setupMockConfig(3, "Inactive"))

        val result = WireguardManager.getActiveConfigs()

        assertEquals(2, result.size)
        assertEquals("Active1", result[0].getName())
        assertEquals("Active2", result[1].getName())
    }

    @Test
    fun `getActiveConfigs returns empty when configs have no mappings`() {
        stateField<CopyOnWriteArraySet<WgConfig>>("configs").add(setupMockConfig(1))

        assertTrue(WireguardManager.getActiveConfigs().isEmpty())
    }

    @Test
    fun `isConfigActive reflects the mapping state for a prefixed id`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true))
        addConfig(createMockWgConfigFilesImmutable(2, isActive = false))

        assertTrue(WireguardManager.isConfigActive("${ID_WG_BASE}1"))
        assertFalse(WireguardManager.isConfigActive("${ID_WG_BASE}2"))
    }

    @Test
    fun `isConfigActive returns false for malformed or unknown ids`() {
        val ids = listOf(
            "invalid-format",
            "${ID_WG_BASE}abc",
            "",
            "1",
            "${ID_WG_BASE}${Long.MAX_VALUE}",
            "${ID_WG_BASE}999999999"
        )

        ids.forEach { assertFalse("id: $it", WireguardManager.isConfigActive(it)) }
    }

    @Test
    fun `canEnableProxy delegates to AppConfig when enabled`() {
        every { mockAppConfig.canEnableProxy() } returns true

        assertTrue(WireguardManager.canEnableProxy())
    }

    @Test
    fun `canEnableProxy delegates to AppConfig when disabled`() {
        every { mockAppConfig.canEnableProxy() } returns false

        assertFalse(WireguardManager.canEnableProxy())
    }

    @Test
    fun `isValidConfig accepts registered ids including zero`() {
        addConfig(createMockWgConfigFilesImmutable(0))
        addConfig(createMockWgConfigFilesImmutable(1))
        addConfig(createMockWgConfigFilesImmutable(100))

        assertTrue(WireguardManager.isValidConfig(0))
        assertTrue(WireguardManager.isValidConfig(1))
        assertTrue(WireguardManager.isValidConfig(100))
    }

    @Test
    fun `isValidConfig rejects unknown negative and oversized ids`() {
        assertFalse(WireguardManager.isValidConfig(999))
        assertFalse(WireguardManager.isValidConfig(-1))
        assertFalse(WireguardManager.isValidConfig(Integer.MAX_VALUE))
    }

    @Test
    fun `getConfigName returns the registered name`() {
        addConfig(createMockWgConfigFilesImmutable(1, "TestConfigName"))

        assertEquals("TestConfigName", WireguardManager.getConfigName(1))
    }

    @Test
    fun `getConfigName returns empty string for unknown id`() {
        assertEquals("", WireguardManager.getConfigName(999))
    }

    @Test
    fun `getConfigName preserves empty, special and very long names`() {
        val names = listOf("", "Test-Config_123!@#", "A".repeat(1000))

        names.forEachIndexed { index, name ->
            val id = index + 1
            addConfig(createMockWgConfigFilesImmutable(id, name))
            assertEquals(name, WireguardManager.getConfigName(id))
        }
    }

    @Test
    fun `getPeers returns empty for unknown id or config without peers`() {
        addConfig(createMockWgConfigFilesImmutable(1), setupMockConfig(1).also {
            every { it.getPeers() } returns mutableListOf()
        })

        assertTrue(WireguardManager.getPeers(1).isEmpty())
        assertTrue(WireguardManager.getPeers(999).isEmpty())
    }

    @Test
    fun `getPeers returns all peers of a config`() {
        val peer1 = mockk<Peer>(relaxed = true)
        val peer2 = mockk<Peer>(relaxed = true)
        val config = setupMockConfig(1)
        every { config.getPeers() } returns mutableListOf(peer1, peer2)
        addConfig(createMockWgConfigFilesImmutable(1), config)

        val result = WireguardManager.getPeers(1)

        assertEquals(2, result.size)
        assertTrue(result.contains(peer1))
        assertTrue(result.contains(peer2))
    }

    @Test
    fun `getPeers propagates exceptions thrown by the config`() {
        val config = setupMockConfig(1)
        every { config.getPeers() } throws RuntimeException("Peer access error")
        addConfig(createMockWgConfigFilesImmutable(1), config)

        assertThrows(RuntimeException::class.java) { WireguardManager.getPeers(1) }
    }

    @Test
    fun `canDisableConfig allows a non catch-all lockdown config`() {
        val config = createMockWgConfigFilesImmutable(1, isLockdown = true, isCatchAll = false)

        assertTrue(WireguardManager.canDisableConfig(config))
    }

    @Test
    fun `canDisableConfig blocks a catch-all config even when lockdown`() {
        val config = createMockWgConfigFilesImmutable(1, isCatchAll = true, isLockdown = true)

        assertFalse(WireguardManager.canDisableConfig(config))
    }

    @Test
    fun `canDisableAllActiveConfigs ignores inactive catch-all and non catch-all actives`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true, isCatchAll = false))
        addConfig(createMockWgConfigFilesImmutable(2, isActive = false, isCatchAll = true))
        addConfig(createMockWgConfigFilesImmutable(3, isActive = true, isLockdown = true))

        assertTrue(WireguardManager.canDisableAllActiveConfigs())
    }

    @Test
    fun `canDisableAllActiveConfigs is false when an active catch-all exists`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true, isCatchAll = true))

        assertFalse(WireguardManager.canDisableAllActiveConfigs())
    }

    @Test
    fun `load returns registered config count without refreshing when configs exist`() {
        addConfig(createMockWgConfigFilesImmutable(1))

        val result = runBlocking { WireguardManager.load(false) }

        assertEquals(1, result)
    }

    @Test
    fun `load with forceRefresh reloads mappings from db and keeps registered configs`() {
        addConfig(createMockWgConfigFilesImmutable(1))

        val result = runBlocking { WireguardManager.load(true) }

        assertEquals(1, result)
        assertEquals(0, WireguardManager.getNumberOfMappings())
    }

    @Test
    fun `enableConfig activates the mapping and registers the proxy`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = false))

        runBlocking { WireguardManager.enableConfig(createMockWgConfigFilesImmutable(1)) }

        verify(timeout = 2000) {
            mockAppConfig.addProxy(AppConfig.ProxyType.WIREGUARD, AppConfig.ProxyProvider.WIREGUARD)
        }
        assertTrue(WireguardManager.getConfigFilesById(1)!!.isActive)
    }

    @Test
    fun `enableConfig ignores unknown configs`() {
        runBlocking { WireguardManager.enableConfig(createMockWgConfigFilesImmutable(999)) }

        assertNull(WireguardManager.getConfigFilesById(999))
        assertEquals(0, WireguardManager.getNumberOfMappings())
    }

    @Test
    fun `disableConfig deactivates the mapping`() {
        val active = createMockWgConfigFilesImmutable(1, isActive = true)
        addConfig(active)

        WireguardManager.disableConfig(active)

        assertFalse(WireguardManager.getConfigFilesById(1)!!.isActive)
        assertFalse(WireguardManager.isAnyWgActive())
    }

    @Test
    fun `disableConfig ignores unknown configs`() {
        WireguardManager.disableConfig(createMockWgConfigFilesImmutable(999))

        assertEquals(0, WireguardManager.getNumberOfMappings())
    }

    @Test
    fun `disableAllActiveConfigs deactivates active configs and keeps inactive ones`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true))
        addConfig(createMockWgConfigFilesImmutable(2, isActive = true))
        addConfig(createMockWgConfigFilesImmutable(3, isActive = false))

        runBlocking { WireguardManager.disableAllActiveConfigs() }

        assertEquals(0, WireguardManager.getActiveWgCount())
        assertEquals(3, WireguardManager.getNumberOfMappings())
    }

    @Test
    fun `mixed state reports consistent counts and flags`() {
        addConfig(createMockWgConfigFilesImmutable(1, "Config1", isActive = true), setupMockConfig(1, "Config1"))
        addConfig(createMockWgConfigFilesImmutable(2, "Config2", isActive = true, isCatchAll = true), setupMockConfig(2, "Config2"))
        addConfig(createMockWgConfigFilesImmutable(3, "Config3", isActive = true, oneWireGuard = true), setupMockConfig(3, "Config3"))
        addConfig(createMockWgConfigFilesImmutable(4, "Config4", isActive = false), setupMockConfig(4, "Config4"))

        assertEquals(4, WireguardManager.getNumberOfMappings())
        assertEquals(3, WireguardManager.getActiveWgCount())
        assertTrue(WireguardManager.isAnyWgActive())
        assertTrue(WireguardManager.isAdvancedWgActive())
        assertTrue(WireguardManager.oneWireGuardEnabled())
        assertFalse(WireguardManager.canDisableAllActiveConfigs())
        assertEquals(3, WireguardManager.getActiveConfigs().size)
    }

    @Test
    fun `boundary ids resolve names and active state for ten configs`() {
        for (i in 1..10) {
            addConfig(
                createMockWgConfigFilesImmutable(
                    i, "Config$i",
                    isActive = i % 2 == 0,
                    isCatchAll = i == 10,
                    oneWireGuard = i == 1
                )
            )
        }

        assertEquals(10, WireguardManager.getNumberOfMappings())
        assertEquals(5, WireguardManager.getActiveWgCount())
        assertFalse(WireguardManager.oneWireGuardEnabled())
        for (i in 1..10) {
            assertTrue("Config $i should be valid", WireguardManager.isValidConfig(i))
            assertEquals("Config$i", WireguardManager.getConfigName(i))
            assertEquals(i % 2 == 0, WireguardManager.isConfigActive("${ID_WG_BASE}$i"))
        }
    }

    @Test
    fun `counts stay correct for one hundred configs`() {
        for (i in 1..100) {
            addConfig(createMockWgConfigFilesImmutable(i, "Config$i", isActive = i % 3 == 0))
        }

        assertEquals(100, WireguardManager.getNumberOfMappings())
        assertEquals(33, WireguardManager.getActiveWgCount())
        assertEquals(100, WireguardManager.getAllMappings().size)
        assertTrue(WireguardManager.isAnyWgActive())
    }

    @Test
    fun `catch-all metered-only config is eligible on mobile data`() {
        assertCatchAllEligibility(metered = true, mobile = true, eligible = true)
    }

    @Test
    fun `catch-all unmetered config is eligible on mobile data`() {
        assertCatchAllEligibility(metered = false, mobile = true, eligible = true)
    }

    @Test
    fun `catch-all unmetered config is eligible on wifi`() {
        assertCatchAllEligibility(metered = false, mobile = false, eligible = true)
    }

    @Test
    fun `catch-all metered-only config is not eligible on wifi`() {
        assertCatchAllEligibility(metered = true, mobile = false, eligible = false)
    }

    @Test
    fun `lockdown config returns only its id when eligible`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true, isLockdown = true, useOnlyOnMetered = false))

        val ids = possibleIds(setOf("${ID_WG_BASE}1"), usesMobileNw = false)

        assertEquals(listOf("${ID_WG_BASE}1"), ids)
    }

    @Test
    fun `lockdown config returns only block when not eligible`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true, isLockdown = true, useOnlyOnMetered = true))

        val ids = possibleIds(setOf("${ID_WG_BASE}1"), usesMobileNw = false)

        assertEquals(listOf(Backend.Block), ids)
    }

    @Test
    fun `active app-specific config is returned when eligible`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true, useOnlyOnMetered = false))

        val ids = possibleIds(setOf("${ID_WG_BASE}1"), usesMobileNw = false)

        assertTrue(ids.contains("${ID_WG_BASE}1"))
        assertFalse(ids.contains(Backend.Block))
    }

    @Test
    fun `active app-specific metered-only config is returned on mobile data`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true, useOnlyOnMetered = true))

        val ids = possibleIds(setOf("${ID_WG_BASE}1"), usesMobileNw = true)

        assertTrue(ids.contains("${ID_WG_BASE}1"))
    }

    @Test
    fun `active app-specific metered-only config is skipped on wifi`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true, useOnlyOnMetered = true))

        val ids = possibleIds(setOf("${ID_WG_BASE}1"), usesMobileNw = false)

        assertFalse(ids.contains("${ID_WG_BASE}1"))
    }

    @Test
    fun `inactive app-specific config is skipped`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = false, useOnlyOnMetered = false))

        val ids = possibleIds(setOf("${ID_WG_BASE}1"), usesMobileNw = false)

        assertFalse(ids.contains("${ID_WG_BASE}1"))
    }

    @Test
    fun `no matching config returns the default proxy`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true, isCatchAll = true, useOnlyOnMetered = true))

        val ids = possibleIds(emptySet(), usesMobileNw = false, defaultProxy = "fallback-proxy")

        assertEquals(listOf("fallback-proxy"), ids)
    }

    @Test
    fun `no matching config and no default returns empty list`() {
        addConfig(createMockWgConfigFilesImmutable(1, isActive = true, isCatchAll = true, useOnlyOnMetered = true))

        assertTrue(possibleIds(emptySet(), usesMobileNw = false).isEmpty())
    }
}
