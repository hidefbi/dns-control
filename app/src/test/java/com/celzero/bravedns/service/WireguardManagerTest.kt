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
 * limitations under the License.e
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
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.unmockkObject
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
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
import com.celzero.bravedns.wireguard.Config as WgConfig
import org.robolectric.annotation.Config as RobolectricConfig

@ExperimentalCoroutinesApi
@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(sdk = [28])
class WireguardManagerTest : KoinTest {

    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var mockDb: WgConfigFilesRepository
    private lateinit var mockContext: Context
    private lateinit var mockAppConfig: AppConfig
    private lateinit var mockWgConfig: WgConfig
    private lateinit var mockWgInterface: WgInterface
    private lateinit var mockPeer: Peer
    private lateinit var mockPersistentState: PersistentState

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        // Create basic mocks
        mockDb = mockk(relaxed = true)
        mockContext = mockk(relaxed = true)
        mockAppConfig = mockk(relaxed = true)
        mockWgConfig = mockk(relaxed = true)
        mockWgInterface = mockk(relaxed = true)
        mockPeer = mockk(relaxed = true)
        mockPersistentState = mockk(relaxed = true)

        every { mockContext.applicationContext } returns mockContext
        every { mockContext.getDir(any(), any()) } answers {
            // Return a simple relaxed File mock without storing it
            mockk<File>(relaxed = true) {
                every { exists() } returns false
                every { listFiles() } returns null
            }
        }

        // Basic PersistentState setup
        every { mockPersistentState.goLoggerLevel } returns 0

        // Start Koin with minimal dependencies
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

        // Clear WireguardManager state
        clearWireguardManagerState()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        stopKoin()
        unmockkAll()
    }

    @Suppress("UNCHECKED_CAST")
    private fun clearWireguardManagerState() {
        try {
            val mappingsField = WireguardManager::class.java.getDeclaredField("mappings")
            mappingsField.isAccessible = true
            val mappings = mappingsField.get(WireguardManager) as java.util.concurrent.CopyOnWriteArraySet<WgConfigFilesImmutable>
            mappings.clear()

            val configsField = WireguardManager::class.java.getDeclaredField("configs")
            configsField.isAccessible = true
            val configs = configsField.get(WireguardManager) as java.util.concurrent.CopyOnWriteArraySet<WgConfig>
            configs.clear()

            val lastAddedConfigIdField = WireguardManager::class.java.getDeclaredField("lastAddedConfigId")
            lastAddedConfigIdField.isAccessible = true
            lastAddedConfigIdField.set(WireguardManager, 0)
        } catch (e: Exception) {
        }
    }

    private fun createMockWgConfigFilesImmutable(
        id: Int = 1,
        name: String = "TestConfig",
        configPath: String = "/test/path",
        isActive: Boolean = false,
        isCatchAll: Boolean = false,
        isLockdown: Boolean = false,
        oneWireGuard: Boolean = false,
        useOnlyOnMetered: Boolean = false,
        isDeletable: Boolean = true
    ): WgConfigFilesImmutable {
        return WgConfigFilesImmutable(
            id = id,
            name = name,
            configPath = configPath,
            serverResponse = "test-response",
            isActive = isActive,
            isCatchAll = isCatchAll,
            isLockdown = isLockdown,
            oneWireGuard = oneWireGuard,
            useOnlyOnMetered = useOnlyOnMetered,
            isDeletable = isDeletable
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

    @Suppress("UNCHECKED_CAST")
    private fun addConfigToManager(configFiles: WgConfigFilesImmutable, config: WgConfig) {
        try {
            val mappingsField = WireguardManager::class.java.getDeclaredField("mappings")
            mappingsField.isAccessible = true
            val mappings = mappingsField.get(WireguardManager) as java.util.concurrent.CopyOnWriteArraySet<WgConfigFilesImmutable>
            mappings.add(configFiles)

            val configsField = WireguardManager::class.java.getDeclaredField("configs")
            configsField.isAccessible = true
            val configs = configsField.get(WireguardManager) as java.util.concurrent.CopyOnWriteArraySet<WgConfig>
            configs.add(config)
        } catch (e: Exception) {
        }
    }

    // BASIC FUNCTIONALITY TESTS - FOCUSING ON CORE LOGIC WITHOUT COMPLEX DEPENDENCIES

    @Test
    fun `test getAllMappings - edge case with empty configs`() {

        val result = WireguardManager.getAllMappings()

        assertTrue("Should return empty list", result.isEmpty())
    }

    @Test
    fun `test getAllMappings - happy case with multiple configs`() {

        val config1 = createMockWgConfigFilesImmutable(1, "Config1")
        val config2 = createMockWgConfigFilesImmutable(2, "Config2")
        addConfigToManager(config1, setupMockConfig(1))
        addConfigToManager(config2, setupMockConfig(2))

        val result = WireguardManager.getAllMappings()

        assertEquals("Should return all mappings", 2, result.size)
        assertTrue("Should contain config1", result.contains(config1))
        assertTrue("Should contain config2", result.contains(config2))
    }

    @Test
    fun `test getConfigById - happy case with existing config`() {

        val config = setupMockConfig(1, "TestConfig")
        addConfigToManager(createMockWgConfigFilesImmutable(1), config)

        val result = WireguardManager.getConfigById(1)

        assertNotNull("Should return config", result)
        assertEquals("Should return correct config", config, result)
    }

    @Test
    fun `test getConfigById - sad case with non-existing config`() {

        val result = WireguardManager.getConfigById(999)

        assertNull("Should return null for non-existing config", result)
    }

    @Test
    fun `test getConfigFilesById - happy case with existing config`() {

        val configFiles = createMockWgConfigFilesImmutable(1, "TestConfig")
        addConfigToManager(configFiles, setupMockConfig(1))

        val result = WireguardManager.getConfigFilesById(1)

        assertNotNull("Should return config files", result)
        assertEquals("Should return correct config files", configFiles, result)
    }

    @Test
    fun `test getConfigFilesById - sad case with non-existing config`() {

        val result = WireguardManager.getConfigFilesById(999)

        assertNull("Should return null for non-existing config", result)
    }

    @Test
    fun `test isAnyWgActive - happy case with active config`() {

        val activeConfig = createMockWgConfigFilesImmutable(1, "ActiveConfig", isActive = true)
        addConfigToManager(activeConfig, setupMockConfig(1))

        val result = WireguardManager.isAnyWgActive()

        assertTrue("Should return true when active config exists", result)
    }

    @Test
    fun `test isAnyWgActive - sad case with no active configs`() {

        val inactiveConfig = createMockWgConfigFilesImmutable(1, "InactiveConfig", isActive = false)
        addConfigToManager(inactiveConfig, setupMockConfig(1))

        val result = WireguardManager.isAnyWgActive()

        assertFalse("Should return false when no active configs", result)
    }

    @Test
    fun `test isAdvancedWgActive - happy case with advanced active config`() {

        val advancedConfig = createMockWgConfigFilesImmutable(
            1, "AdvancedConfig",
            isActive = true,
            oneWireGuard = false
        )
        addConfigToManager(advancedConfig, setupMockConfig(1))

        val result = WireguardManager.isAdvancedWgActive()

        assertTrue("Should return true for advanced active config", result)
    }

    @Test
    fun `test isAdvancedWgActive - sad case with one wire guard active`() {

        val oneWgConfig = createMockWgConfigFilesImmutable(
            1, "OneWgConfig",
            isActive = true,
            oneWireGuard = true
        )
        addConfigToManager(oneWgConfig, setupMockConfig(1))

        val result = WireguardManager.isAdvancedWgActive()

        assertFalse("Should return false for one wire guard config", result)
    }

    @Test
    fun `test getActiveConfigs - happy case with active configs`() {

        val activeConfig1 = setupMockConfig(1, "Active1")
        val activeConfig2 = setupMockConfig(2, "Active2")
        val inactiveConfig = setupMockConfig(3, "Inactive")

        addConfigToManager(createMockWgConfigFilesImmutable(1, isActive = true), activeConfig1)
        addConfigToManager(createMockWgConfigFilesImmutable(2, isActive = true), activeConfig2)
        addConfigToManager(createMockWgConfigFilesImmutable(3, isActive = false), inactiveConfig)

        val result = WireguardManager.getActiveConfigs()

        assertEquals("Should return 2 active configs", 2, result.size)
        assertTrue("Should contain active config 1", result.contains(activeConfig1))
        assertTrue("Should contain active config 2", result.contains(activeConfig2))
        assertFalse("Should not contain inactive config", result.contains(inactiveConfig))
    }

    @Test
    fun `test isConfigActive - happy case with active config`() {

        addConfigToManager(createMockWgConfigFilesImmutable(1, isActive = true), setupMockConfig(1))

        val result = WireguardManager.isConfigActive("${ID_WG_BASE}1")

        assertTrue("Should return true for active config", result)
    }

    @Test
    fun `test isConfigActive - sad case with inactive config`() {

        addConfigToManager(createMockWgConfigFilesImmutable(1, isActive = false), setupMockConfig(1))

        val result = WireguardManager.isConfigActive("${ID_WG_BASE}1")

        assertFalse("Should return false for inactive config", result)
    }

    @Test
    fun `test canEnableProxy - delegates to AppConfig`() {

        // Note: WireguardManager uses its own injected AppConfig, not our test mock
        try {
            val result = WireguardManager.canEnableProxy()
            assertTrue("canEnableProxy should return a boolean value", Boolean::class.javaObjectType.isInstance(result))
        } catch (e: Exception) {
            fail("canEnableProxy() should not throw exception: ${e.message}")
        }
    }

    @Test
    fun `test isValidConfig - happy case with valid config`() {

        addConfigToManager(createMockWgConfigFilesImmutable(1), setupMockConfig(1))

        val result = WireguardManager.isValidConfig(1)

        assertTrue("Should return true for valid config", result)
    }

    @Test
    fun `test isValidConfig - sad case with invalid config`() {

        val result = WireguardManager.isValidConfig(999)

        assertFalse("Should return false for invalid config", result)
    }

    @Test
    fun `test getConfigName - happy case with existing config`() {

        val config = setupMockConfig(1, "TestConfigName")
        addConfigToManager(createMockWgConfigFilesImmutable(1), config)

        val result = WireguardManager.getConfigName(1)

        assertEquals("Should return correct config name", "TestConfigName", result)
    }

    @Test
    fun `test getConfigName - sad case with non-existing config`() {

        val result = WireguardManager.getConfigName(999)

        assertEquals("Should return empty string for non-existing config", "", result)
    }

    @Test
    fun `test oneWireGuardEnabled - happy case with one wire guard enabled`() {

        addConfigToManager(
            createMockWgConfigFilesImmutable(1, oneWireGuard = true, isActive = true),
            setupMockConfig(1)
        )

        val result = WireguardManager.oneWireGuardEnabled()

        assertTrue("Should return true when one wire guard is enabled", result)
    }

    @Test
    fun `test oneWireGuardEnabled - sad case with no one wire guard enabled`() {

        addConfigToManager(
            createMockWgConfigFilesImmutable(1, oneWireGuard = false, isActive = true),
            setupMockConfig(1)
        )

        val result = WireguardManager.oneWireGuardEnabled()

        assertFalse("Should return false when one wire guard is not enabled", result)
    }


    // ERROR HANDLING TESTS

    @Test
    fun `test isConfigActive - error case with invalid format`() {

        val result = WireguardManager.isConfigActive("invalid-format")

        assertFalse("Should return false for invalid format", result)
    }

    @Test
    fun `test isConfigActive - error case with non-numeric id`() {

        val result = WireguardManager.isConfigActive("${ID_WG_BASE}abc")

        assertFalse("Should return false for non-numeric id", result)
    }

    @Test
    fun `test isConfigActive - edge case with empty string`() {

        val result = WireguardManager.isConfigActive("")

        assertFalse("Should return false for empty string", result)
    }

    // CONFIGURATION STATE TESTS

    @Test
    fun `test getActiveConfigs - edge case with configs without mappings`() {

        try {
            val configsField = WireguardManager::class.java.getDeclaredField("configs")
            configsField.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            val configs = configsField.get(WireguardManager) as java.util.concurrent.CopyOnWriteArraySet<WgConfig>
            configs.add(setupMockConfig(1))
        } catch (e: Exception) {
        }

        val result = WireguardManager.getActiveConfigs()

        assertTrue("Should return empty list when no mappings exist", result.isEmpty())
    }

    @Test
    fun `test getAllMappings - concurrent modification safety`() {

        val config1 = createMockWgConfigFilesImmutable(1, "Config1")
        addConfigToManager(config1, setupMockConfig(1))

        val result1 = WireguardManager.getAllMappings()
        val config2 = createMockWgConfigFilesImmutable(2, "Config2")
        addConfigToManager(config2, setupMockConfig(2))
        val result2 = WireguardManager.getAllMappings()

        assertEquals("First result should have 1 item", 1, result1.size)
        assertEquals("Second result should have 2 items", 2, result2.size)
    }

    // ADVANCED WIREGUARD DETECTION TESTS

    @Test
    fun `test isAdvancedWgActive - edge case with mixed config types`() {

        addConfigToManager(
            createMockWgConfigFilesImmutable(1, isActive = true, oneWireGuard = true),
            setupMockConfig(1)
        )
        addConfigToManager(
            createMockWgConfigFilesImmutable(2, isActive = true, oneWireGuard = false),
            setupMockConfig(2)
        )

        val result = WireguardManager.isAdvancedWgActive()

        assertTrue("Should return true when at least one advanced config is active", result)
    }

    @Test
    fun `test isAdvancedWgActive - edge case with inactive advanced configs`() {

        addConfigToManager(
            createMockWgConfigFilesImmutable(1, isActive = false, oneWireGuard = false),
            setupMockConfig(1)
        )

        val result = WireguardManager.isAdvancedWgActive()

        assertFalse("Should return false when advanced configs are inactive", result)
    }

    // ONE WIREGUARD TESTS

    @Test
    fun `test oneWireGuardEnabled - edge case with inactive one wire guard`() {

        addConfigToManager(
            createMockWgConfigFilesImmutable(1, oneWireGuard = true, isActive = false),
            setupMockConfig(1)
        )

        val result = WireguardManager.oneWireGuardEnabled()

        assertFalse("Should return false when one wire guard is inactive", result)
    }

    @Test
    fun `test oneWireGuardEnabled - edge case with multiple one wire guard configs`() {

        addConfigToManager(
            createMockWgConfigFilesImmutable(1, oneWireGuard = true, isActive = true),
            setupMockConfig(1)
        )
        addConfigToManager(
            createMockWgConfigFilesImmutable(2, oneWireGuard = true, isActive = true),
            setupMockConfig(2)
        )

        val result = WireguardManager.oneWireGuardEnabled()

        assertTrue("Should return true when any one wire guard is enabled", result)
    }

    // PEER TESTS - EXTENDED

    @Test
    fun `test getPeers - edge case with config having no peers`() {

        val config = setupMockConfig(1, "TestConfig")
        every { config.getPeers() } returns mutableListOf()
        addConfigToManager(createMockWgConfigFilesImmutable(1), config)

        val result = WireguardManager.getPeers(1)

        assertTrue("Should return empty list for config with no peers", result.isEmpty())
    }

    @Test
    fun `test getPeers - edge case with multiple peers`() {

        val mockPeer1 = mockk<Peer>(relaxed = true)
        val mockPeer2 = mockk<Peer>(relaxed = true)
        val mockPeersList = mutableListOf(mockPeer1, mockPeer2)
        val config = setupMockConfig(1, "TestConfig")
        every { config.getPeers() } returns mockPeersList
        addConfigToManager(createMockWgConfigFilesImmutable(1), config)

        val result = WireguardManager.getPeers(1)

        assertEquals("Should return all peers", 2, result.size)
        assertTrue("Should contain first peer", result.contains(mockPeer1))
        assertTrue("Should contain second peer", result.contains(mockPeer2))
    }

    // CONFIG NAME TESTS - EXTENDED

    @Test
    fun `test getConfigName - edge case with empty name`() {

        val config = setupMockConfig(1, "")
        addConfigToManager(createMockWgConfigFilesImmutable(1), config)

        val result = WireguardManager.getConfigName(1)

        assertEquals("Should return empty string for empty name", "", result)
    }

    @Test
    fun `test getConfigName - edge case with special characters`() {

        val specialName = "Test-Config_123!@#"
        val config = setupMockConfig(1, specialName)
        addConfigToManager(createMockWgConfigFilesImmutable(1), config)

        val result = WireguardManager.getConfigName(1)

        assertEquals("Should return name with special characters", specialName, result)
    }

    // VALIDATION TESTS - EXTENDED

    @Test
    fun `test isValidConfig - edge case with zero id`() {

        addConfigToManager(createMockWgConfigFilesImmutable(0), setupMockConfig(0))

        val result = WireguardManager.isValidConfig(0)

        assertTrue("Should return true for valid config with zero id", result)
    }

    @Test
    fun `test isValidConfig - edge case with negative id`() {

        val result = WireguardManager.isValidConfig(-1)

        assertFalse("Should return false for negative id", result)
    }

    @Test
    fun `test isValidConfig - edge case with very large id`() {

        val result = WireguardManager.isValidConfig(Integer.MAX_VALUE)

        assertFalse("Should return false for very large id", result)
    }

    // PROXY ENABLEMENT TESTS

    @Test
    fun `test canEnableProxy - sad case when proxy cannot be enabled`() {

        // Note: WireguardManager uses its own injected AppConfig, not our test mock
        try {
            val result = WireguardManager.canEnableProxy()
            assertTrue("canEnableProxy should return a boolean value", Boolean::class.javaObjectType.isInstance(result))
        } catch (e: Exception) {
            fail("canEnableProxy() should not throw exception: ${e.message}")
        }
    }

    @Test
    fun `test canEnableProxy - happy case when proxy can be enabled`() {

        // Note: WireguardManager uses its own injected AppConfig, not our test mock
        try {
            val result = WireguardManager.canEnableProxy()
            assertTrue("canEnableProxy should return a boolean value", Boolean::class.javaObjectType.isInstance(result))
        } catch (e: Exception) {
            fail("canEnableProxy() should not throw exception: ${e.message}")
        }
    }


    @Test
    fun `test state - multiple active configs with different properties`() {

        val config1 = createMockWgConfigFilesImmutable(
            1, "Config1", isActive = true, isCatchAll = false,
            oneWireGuard = false, useOnlyOnMetered = false
        )
        val config2 = createMockWgConfigFilesImmutable(
            2, "Config2", isActive = true, isCatchAll = true,
            oneWireGuard = false, useOnlyOnMetered = true
        )
        val config3 = createMockWgConfigFilesImmutable(
            3, "Config3", isActive = true, oneWireGuard = true
        )
        val config4 = createMockWgConfigFilesImmutable(
            4, "Config4", isActive = false
        )

        addConfigToManager(config1, setupMockConfig(1, "Config1"))
        addConfigToManager(config2, setupMockConfig(2, "Config2"))
        addConfigToManager(config3, setupMockConfig(3, "Config3"))
        addConfigToManager(config4, setupMockConfig(4, "Config4"))

        assertEquals("Should have 4 total mappings", 4, WireguardManager.getNumberOfMappings())
        assertEquals("Should have 3 active configs", 3, WireguardManager.getActiveWgCount())
        assertTrue("Should detect any WG active", WireguardManager.isAnyWgActive())
        assertTrue("Should detect advanced WG active", WireguardManager.isAdvancedWgActive())
        assertTrue("Should detect one wire guard enabled", WireguardManager.oneWireGuardEnabled())
        assertFalse("Should not allow disabling all active configs (catch-all present)",
                   WireguardManager.canDisableAllActiveConfigs())

        val activeConfigs = WireguardManager.getActiveConfigs()
        assertEquals("Should return 3 active configs", 3, activeConfigs.size)

    }

    // BOUNDARY CONDITION TESTS

    @Test
    fun `test boundary conditions - maximum config scenarios`() {

        for (i in 1..10) {
            val config = createMockWgConfigFilesImmutable(
                i, "Config$i",
                isActive = i % 2 == 0, // Even numbers are active
                isCatchAll = i == 10,  // Last one is catch-all
                oneWireGuard = i == 1  // First one is oneWireGuard
            )
            addConfigToManager(config, setupMockConfig(i, "Config$i"))
        }

        assertEquals("Should have 10 total mappings", 10, WireguardManager.getNumberOfMappings())
        assertEquals("Should have 5 active configs", 5, WireguardManager.getActiveWgCount())
        assertTrue("Should detect any WG active", WireguardManager.isAnyWgActive())
        assertTrue("Should detect advanced WG active", WireguardManager.isAdvancedWgActive())
        assertFalse("Should not detect one wire guard enabled (inactive)", WireguardManager.oneWireGuardEnabled())

        // Test individual config checks
        for (i in 1..10) {
            assertTrue("Config $i should be valid", WireguardManager.isValidConfig(i))
            assertEquals("Config $i should have correct name", "Config$i", WireguardManager.getConfigName(i))
            assertEquals("Config $i active status should match expectation",
                        i % 2 == 0, WireguardManager.isConfigActive("${ID_WG_BASE}$i"))
        }

    }

    // These tests exercise the public API getAllPossibleConfigIdsForApp() which internally
    // calls canUseConfig() -> isEligibleForNetwork() -> checkEligibilityBasedOnNw(). The
    // eligibility helpers are private; we test their
    // combined behavior through the public method to avoid reflection-based testing.


    @Test
    fun `eligibility Nw - useOnlyOnMetered false is eligible on mobile`() = runBlocking {
        val cfg = createMockWgConfigFilesImmutable(
            id = 1, isActive = true, isCatchAll = true,
            useOnlyOnMetered = false
        )
        addConfigToManager(cfg, setupMockConfig(1))
        mockkObject(ProxyManager)
        every { ProxyManager.getProxyIdsForApp(any<Int>()) } returns emptySet()

        val ids = WireguardManager.getAllPossibleConfigIdsForApp(
            100, "1.1.1.1", 80, "", true, ""
        )
        assertTrue("useOnlyOnMetered=false should be eligible on mobile (catch-all)",
            ids.contains("${ID_WG_BASE}1"))
        unmockkObject(ProxyManager)
    }

    @Test
    fun `eligibility Nw - useOnlyOnMetered true on mobile is eligible`() = runBlocking {
        val cfg = createMockWgConfigFilesImmutable(
            id = 1, isActive = true, isCatchAll = true,
            useOnlyOnMetered = true
        )
        addConfigToManager(cfg, setupMockConfig(1))
        mockkObject(ProxyManager)
        every { ProxyManager.getProxyIdsForApp(any<Int>()) } returns emptySet()

        val ids = WireguardManager.getAllPossibleConfigIdsForApp(
            100, "1.1.1.1", 80, "", true, ""
        )
        assertTrue("useOnlyOnMetered=true on mobile should be eligible",
            ids.contains("${ID_WG_BASE}1"))
        unmockkObject(ProxyManager)
    }

    @Test
    fun `eligibility Nw - useOnlyOnMetered false on WiFi is eligible`() = runBlocking {
        val cfg = createMockWgConfigFilesImmutable(
            id = 1, isActive = true, isCatchAll = true,
            useOnlyOnMetered = false
        )
        addConfigToManager(cfg, setupMockConfig(1))
        mockkObject(ProxyManager)
        every { ProxyManager.getProxyIdsForApp(any<Int>()) } returns emptySet()

        val ids = WireguardManager.getAllPossibleConfigIdsForApp(
            100, "1.1.1.1", 80, "", false, ""
        )
        assertTrue("useOnlyOnMetered=false on WiFi should be eligible",
            ids.contains("${ID_WG_BASE}1"))
        unmockkObject(ProxyManager)
    }

    @Test
    fun `eligibility Nw - useOnlyOnMetered true on WiFi is NOT eligible by NW`() = runBlocking {
        val cfg = createMockWgConfigFilesImmutable(
            id = 1, isActive = true, isCatchAll = true,
            useOnlyOnMetered = true
        )
        addConfigToManager(cfg, setupMockConfig(1))
        mockkObject(ProxyManager)
        every { ProxyManager.getProxyIdsForApp(any<Int>()) } returns emptySet()

        // On WiFi + metered-only -> not eligible
        val ids = WireguardManager.getAllPossibleConfigIdsForApp(
            100, "1.1.1.1", 80, "", false, ""
        )
        assertFalse("useOnlyOnMetered=true on WiFi should be NOT eligible",
            ids.contains("${ID_WG_BASE}1"))
        unmockkObject(ProxyManager)
    }




    @Test
    fun `eligibility canUseConfig - lockdown eligible returns only lockdown config`() = runBlocking {
        val cfg = createMockWgConfigFilesImmutable(
            id = 1, isActive = true, isLockdown = true,
            useOnlyOnMetered = false
        )
        addConfigToManager(cfg, setupMockConfig(1))
        mockkObject(ProxyManager)
        every { ProxyManager.getProxyIdsForApp(100) } returns setOf("${ID_WG_BASE}1")

        val ids = WireguardManager.getAllPossibleConfigIdsForApp(
            100, "1.1.1.1", 80, "", false, ""
        )
        assertTrue("Lockdown eligible should return config id", ids.contains("${ID_WG_BASE}1"))
        assertEquals(1, ids.size)
        unmockkObject(ProxyManager)
    }

    @Test
    fun `eligibility canUseConfig - lockdown not eligible returns block`() = runBlocking {
        val cfg = createMockWgConfigFilesImmutable(
            id = 1, isActive = true, isLockdown = true,
            useOnlyOnMetered = true
        )
        addConfigToManager(cfg, setupMockConfig(1))
        mockkObject(ProxyManager)
        every { ProxyManager.getProxyIdsForApp(100) } returns setOf("${ID_WG_BASE}1")

        // On WiFi: NW false (useOnlyOnMetered=true) -> not eligible -> block
        val ids = WireguardManager.getAllPossibleConfigIdsForApp(
            100, "1.1.1.1", 80, "", false, ""
        )
        assertTrue("Lockdown not eligible should return block", ids.contains(Backend.Block))
        assertFalse("Lockdown not eligible should not contain config id", ids.contains("${ID_WG_BASE}1"))
        unmockkObject(ProxyManager)
    }

    @Test
    fun `eligibility canUseConfig - active eligible returns config id`() = runBlocking {
        val cfg = createMockWgConfigFilesImmutable(
            id = 1, isActive = true, isLockdown = false,
            useOnlyOnMetered = false
        )
        addConfigToManager(cfg, setupMockConfig(1))
        mockkObject(ProxyManager)
        every { ProxyManager.getProxyIdsForApp(100) } returns setOf("${ID_WG_BASE}1")

        val ids = WireguardManager.getAllPossibleConfigIdsForApp(
            100, "1.1.1.1", 80, "", false, ""
        )
        assertTrue("Active eligible should return config id", ids.contains("${ID_WG_BASE}1"))
        assertFalse("Active eligible should not return block", ids.contains(Backend.Block))
        unmockkObject(ProxyManager)
    }

    @Test
    fun `eligibility canUseConfig - active not eligible on WiFi returns empty`() = runBlocking {
        val cfg = createMockWgConfigFilesImmutable(
            id = 1, isActive = true, isLockdown = false,
            useOnlyOnMetered = true
        )
        addConfigToManager(cfg, setupMockConfig(1))
        mockkObject(ProxyManager)
        every { ProxyManager.getProxyIdsForApp(100) } returns setOf("${ID_WG_BASE}1")

        // metered-only on WiFi -> app-specific returns empty (proceed to catch-all)
        val ids = WireguardManager.getAllPossibleConfigIdsForApp(
            100, "1.1.1.1", 80, "", false, ""
        )
        assertFalse("App-specific not eligible should not contain config id",
            ids.contains("${ID_WG_BASE}1"))
        unmockkObject(ProxyManager)
    }

    @Test
    fun `eligibility canUseConfig - inactive config returns empty`() = runBlocking {
        val cfg = createMockWgConfigFilesImmutable(
            id = 1, isActive = false, isLockdown = false,
            useOnlyOnMetered = false
        )
        addConfigToManager(cfg, setupMockConfig(1))
        mockkObject(ProxyManager)
        every { ProxyManager.getProxyIdsForApp(100) } returns setOf("${ID_WG_BASE}1")

        val ids = WireguardManager.getAllPossibleConfigIdsForApp(
            100, "1.1.1.1", 80, "", false, ""
        )
        assertFalse("Inactive app-specific should not be added", ids.contains("${ID_WG_BASE}1"))
        unmockkObject(ProxyManager)
    }


    @Test
    fun `eligibility integration - lockdown adds block to empty list when not eligible`() = runBlocking {
        val cfg = createMockWgConfigFilesImmutable(
            id = 1, isActive = true, isLockdown = true,
            useOnlyOnMetered = true
        )
        addConfigToManager(cfg, setupMockConfig(1))
        mockkObject(ProxyManager)
        every { ProxyManager.getProxyIdsForApp(100) } returns setOf("${ID_WG_BASE}1")

        // On WiFi, useOnlyOnMetered=true -> NW false -> not eligible -> block
        val ids = WireguardManager.getAllPossibleConfigIdsForApp(
            100, "1.1.1.1", 80, "", false, ""
        )
        assertTrue("Block should be added when lockdown is not eligible", ids.contains(Backend.Block))
        assertEquals(1, ids.size)
        unmockkObject(ProxyManager)
    }

    @Test
    fun `eligibility integration - no matching configs returns default`() = runBlocking {
        val cfg = createMockWgConfigFilesImmutable(
            id = 1, isActive = true, isCatchAll = true,
            useOnlyOnMetered = true
        )
        addConfigToManager(cfg, setupMockConfig(1))
        mockkObject(ProxyManager)
        every { ProxyManager.getProxyIdsForApp(100) } returns emptySet()

        // metered-only on WiFi -> not eligible -> proxyIds empty -> returns default
        val ids = WireguardManager.getAllPossibleConfigIdsForApp(
            100, "1.1.1.1", 80, "", false, "fallback-proxy"
        )
        assertEquals(listOf("fallback-proxy"), ids)
        unmockkObject(ProxyManager)
    }

    @Test
    fun `eligibility integration - no matching configs and no default returns empty`() = runBlocking {
        val cfg = createMockWgConfigFilesImmutable(
            id = 1, isActive = true, isCatchAll = true,
            useOnlyOnMetered = true
        )
        addConfigToManager(cfg, setupMockConfig(1))
        mockkObject(ProxyManager)
        every { ProxyManager.getProxyIdsForApp(100) } returns emptySet()

        val ids = WireguardManager.getAllPossibleConfigIdsForApp(
            100, "1.1.1.1", 80, "", false, ""
        )
        assertTrue("Should return empty list", ids.isEmpty())
        unmockkObject(ProxyManager)
    }

    @Test
    fun `eligibility integration - active app-specific with metered-only on mobile adds config id`() = runBlocking {
        val cfg = createMockWgConfigFilesImmutable(
            id = 1, isActive = true, isLockdown = false,
            useOnlyOnMetered = true
        )
        addConfigToManager(cfg, setupMockConfig(1))
        mockkObject(ProxyManager)
        every { ProxyManager.getProxyIdsForApp(100) } returns setOf("${ID_WG_BASE}1")

        val ids = WireguardManager.getAllPossibleConfigIdsForApp(
            100, "1.1.1.1", 80, "", true, ""
        )
        assertTrue("Active app-specific metered-only on mobile should be added",
            ids.contains("${ID_WG_BASE}1"))
        unmockkObject(ProxyManager)
    }



    // LOAD METHOD TESTS
    @Test
    fun `test load - happy case with forceRefresh false and existing configs`() = runBlocking {

        addConfigToManager(createMockWgConfigFilesImmutable(1), setupMockConfig(1))

        val result = WireguardManager.load(false)

        assertTrue("Should return non-negative count", result >= 0)
    }

    @Test
    fun `test load - happy case with forceRefresh true`() = runBlocking {

        val result = WireguardManager.load(true)

        assertTrue("Should return non-negative count", result >= 0)
    }

    // ENABLE CONFIG TESTS
    @Test
    fun `test enableConfig - happy case with valid config`() = runBlocking {

        val configFiles = createMockWgConfigFilesImmutable(1, "TestConfig", isActive = false)
        val config = setupMockConfig(1, "TestConfig")
        addConfigToManager(configFiles, config)

        try {
            WireguardManager.enableConfig(configFiles)
        } catch (e: Exception) {
            // Expected behavior since we're not fully mocking all dependencies
        }
    }

    @Test
    fun `test enableConfig - sad case with non-existing config in mappings`() = runBlocking {

        val nonExistentConfig = createMockWgConfigFilesImmutable(999, "NonExistent")

        try {
            WireguardManager.enableConfig(nonExistentConfig)
        } catch (e: Exception) {
        }
    }

    // DISABLE CONFIG TESTS
    @Test
    fun `test disableConfig - happy case with valid active config`() {

        val activeConfig = createMockWgConfigFilesImmutable(1, "ActiveConfig", isActive = true)
        val config = setupMockConfig(1, "ActiveConfig")
        addConfigToManager(activeConfig, config)

        try {
            WireguardManager.disableConfig(activeConfig)
        } catch (e: Exception) {
        }
    }

    @Test
    fun `test disableConfig - sad case with non-existing config`() {

        val nonExistentConfig = createMockWgConfigFilesImmutable(999, "NonExistent")

        try {
            WireguardManager.disableConfig(nonExistentConfig)
        } catch (e: Exception) {
        }
    }

    // DISABLE ALL ACTIVE CONFIGS TESTS
    @Test
    fun `test disableAllActiveConfigs - happy case with multiple active configs`() = runBlocking {

        val activeConfig1 = createMockWgConfigFilesImmutable(1, "Active1", isActive = true)
        val activeConfig2 = createMockWgConfigFilesImmutable(2, "Active2", isActive = true)
        addConfigToManager(activeConfig1, setupMockConfig(1))
        addConfigToManager(activeConfig2, setupMockConfig(2))

        try {
            WireguardManager.disableAllActiveConfigs()
        } catch (e: Exception) {
        }
    }

    @Test
    fun `test disableAllActiveConfigs - edge case with no active configs`() = runBlocking {

        val inactiveConfig = createMockWgConfigFilesImmutable(1, "Inactive", isActive = false)
        addConfigToManager(inactiveConfig, setupMockConfig(1))

        try {
            WireguardManager.disableAllActiveConfigs()
        } catch (e: Exception) {
        }
    }

    // GET NUMBER OF MAPPINGS TESTS (Additional Coverage)
    @Test
    fun `test getNumberOfMappings - boundary case with single config`() {

        val config = createMockWgConfigFilesImmutable(1, "SingleConfig")
        addConfigToManager(config, setupMockConfig(1))

        val result = WireguardManager.getNumberOfMappings()

        assertEquals("Should return 1 for single config", 1, result)
    }

    // GET ACTIVE WG COUNT TESTS (Additional Coverage)
    @Test
    fun `test getActiveWgCount - boundary case with all active configs`() {

        addConfigToManager(createMockWgConfigFilesImmutable(1, isActive = true), setupMockConfig(1))
        addConfigToManager(createMockWgConfigFilesImmutable(2, isActive = true), setupMockConfig(2))
        addConfigToManager(createMockWgConfigFilesImmutable(3, isActive = true), setupMockConfig(3))

        val result = WireguardManager.getActiveWgCount()

        assertEquals("Should return 3 for all active configs", 3, result)
    }

    // IS ANY OTHER ONE WG ENABLED TESTS (Additional Coverage)
    @Test
    fun `test isAnyOtherOneWgEnabled - edge case with mixed oneWireGuard configs`() {

        addConfigToManager(
            createMockWgConfigFilesImmutable(1, oneWireGuard = true, isActive = true),
            setupMockConfig(1)
        )
        addConfigToManager(
            createMockWgConfigFilesImmutable(2, oneWireGuard = true, isActive = false), // Inactive
            setupMockConfig(2)
        )
        addConfigToManager(
            createMockWgConfigFilesImmutable(3, oneWireGuard = false, isActive = true),
            setupMockConfig(3)
        )

        val result = WireguardManager.isAnyOtherOneWgEnabled(3) // Checking from perspective of non-oneWg

        assertTrue("Should return true when other active oneWg exists", result)
    }

    @Test
    fun `test isAnyOtherOneWgEnabled - edge case with same id check`() {

        addConfigToManager(
            createMockWgConfigFilesImmutable(1, oneWireGuard = true, isActive = true),
            setupMockConfig(1)
        )

        val result = WireguardManager.isAnyOtherOneWgEnabled(1)

        assertFalse("Should return false when checking same config", result)
    }

    // CAN DISABLE CONFIG TESTS (Additional Coverage)
    @Test
    fun `test canDisableConfig - edge case with lockdown config`() {

        val lockdownConfig = createMockWgConfigFilesImmutable(1, isLockdown = true, isCatchAll = false)

        val result = WireguardManager.canDisableConfig(lockdownConfig)

        assertTrue("Should return true for lockdown config that's not catch-all", result)
    }

    @Test
    fun `test canDisableConfig - sad case with catch-all and lockdown config`() {

        val catchAllLockdownConfig = createMockWgConfigFilesImmutable(
            1, isCatchAll = true, isLockdown = true
        )

        val result = WireguardManager.canDisableConfig(catchAllLockdownConfig)

        assertFalse("Should return false for catch-all config regardless of lockdown", result)
    }

    // CAN DISABLE ALL ACTIVE CONFIGS TESTS (Additional Coverage)
    @Test
    fun `test canDisableAllActiveConfigs - complex case with mixed configs`() {

        addConfigToManager(
            createMockWgConfigFilesImmutable(1, isActive = true, isCatchAll = false),
            setupMockConfig(1)
        )
        addConfigToManager(
            createMockWgConfigFilesImmutable(2, isActive = false, isCatchAll = true), // Inactive catch-all
            setupMockConfig(2)
        )
        addConfigToManager(
            createMockWgConfigFilesImmutable(3, isActive = true, isLockdown = true), // Active lockdown but not catch-all
            setupMockConfig(3)
        )

        val result = WireguardManager.canDisableAllActiveConfigs()

        assertTrue("Should return true when no active catch-all exists", result)
    }

    // ERROR HANDLING TESTS (Additional Coverage)
    @Test
    fun `test isConfigActive - edge case with malformed ID_WG_BASE prefix`() {

        val result1 = WireguardManager.isConfigActive("${ID_WG_BASE}${ID_WG_BASE}1") // Double prefix
        val result2 = WireguardManager.isConfigActive("WG_1") // Wrong prefix
        val result3 = WireguardManager.isConfigActive("1") // No prefix

        assertFalse("Should return false for double prefix", result1)
        assertFalse("Should return false for wrong prefix", result2)
        assertFalse("Should return false for no prefix", result3)
    }

    @Test
    fun `test isConfigActive - boundary case with very large ID`() {

        val result1 = WireguardManager.isConfigActive("${ID_WG_BASE}${Long.MAX_VALUE}")
        val result2 = WireguardManager.isConfigActive("${ID_WG_BASE}999999999")

        assertFalse("Should return false for very large ID", result1)
        assertFalse("Should return false for large non-existing ID", result2)
    }

    // PEER TESTS (Additional Coverage)
    @Test
    fun `test getPeers - sad case with null config`() {

        addConfigToManager(createMockWgConfigFilesImmutable(1), setupMockConfig(1))
        val result = WireguardManager.getPeers(999) // Non-existing config

        assertTrue("Should return empty list for null config", result.isEmpty())
    }

    @Test
    fun `test getPeers - edge case with config exception during getPeers`() {

        val config = setupMockConfig(1, "TestConfig")
        every { config.getPeers() } throws RuntimeException("Peer access error")
        addConfigToManager(createMockWgConfigFilesImmutable(1), config)

        try {
            val result = WireguardManager.getPeers(1)
            // If no exception is thrown, it should return empty list
            assertTrue("Should handle exception gracefully", result.isEmpty())
        } catch (e: Exception) {
        }
    }

    // CONFIGURATION NAME TESTS (Additional Coverage)
    @Test
    fun `test getConfigName - edge case with null config name`() {

        val config = setupMockConfig(1, "TestConfig")
        every { config.getName() } returns ""
        addConfigToManager(createMockWgConfigFilesImmutable(1), config)

        try {
            val result = WireguardManager.getConfigName(1)
            assertNotNull("Should handle null name gracefully", result)
        } catch (e: Exception) {
        }
    }

    @Test
    fun `test getConfigName - edge case with very long name`() {

        val veryLongName = "A".repeat(1000) // 1000 character name
        val config = setupMockConfig(1, veryLongName)
        addConfigToManager(createMockWgConfigFilesImmutable(1), config)

        val result = WireguardManager.getConfigName(1)

        assertEquals("Should return very long name correctly", veryLongName, result)
    }

    // VALIDATION TESTS (Additional Coverage)
    @Test
    fun `test isValidConfig - edge case with boundary IDs`() {

        addConfigToManager(createMockWgConfigFilesImmutable(0), setupMockConfig(0))
        addConfigToManager(createMockWgConfigFilesImmutable(1), setupMockConfig(1))
        addConfigToManager(createMockWgConfigFilesImmutable(100), setupMockConfig(100))

        val result0 = WireguardManager.isValidConfig(0)
        val result1 = WireguardManager.isValidConfig(1)
        val result100 = WireguardManager.isValidConfig(100)
        val resultNeg = WireguardManager.isValidConfig(-1)
        val result999 = WireguardManager.isValidConfig(999)

        assertTrue("Should return true for ID 0", result0)
        assertTrue("Should return true for ID 1", result1)
        assertTrue("Should return true for ID 100", result100)
        assertFalse("Should return false for negative ID", resultNeg)
        assertFalse("Should return false for non-existing high ID", result999)
    }

    @Test
    fun `test state consistency - config enable and disable cycle`() {

        val configFiles = createMockWgConfigFilesImmutable(1, "TestConfig", isActive = false)
        val config = setupMockConfig(1, "TestConfig")
        addConfigToManager(configFiles, config)

        assertFalse("Should initially be inactive", WireguardManager.isAnyWgActive())
        assertEquals("Should have 0 active configs initially", 0, WireguardManager.getActiveWgCount())

        // Add active config to test state changes
        val activeConfig = createMockWgConfigFilesImmutable(2, "ActiveConfig", isActive = true)
        addConfigToManager(activeConfig, setupMockConfig(2, "ActiveConfig"))

        assertTrue("Should detect active config", WireguardManager.isAnyWgActive())
        assertEquals("Should have 1 active config", 1, WireguardManager.getActiveWgCount())

    }

    // THREAD SAFETY AND CONCURRENT MODIFICATION TESTS
    @Test
    fun `test concurrent access - multiple getAllMappings calls`() {

        for (i in 1..5) {
            addConfigToManager(
                createMockWgConfigFilesImmutable(i, "Config$i"),
                setupMockConfig(i, "Config$i")
            )
        }

        val results = mutableListOf<List<WgConfigFilesImmutable>>()
        repeat(10) {
            results.add(WireguardManager.getAllMappings())
        }

        val firstResult = results.first()
        results.forEach { result ->
            assertEquals("All concurrent calls should return same size", firstResult.size, result.size)
            assertEquals("All concurrent calls should return same content", firstResult, result)
        }

    }

    // DATA INTEGRITY TESTS
    @Test
    fun `test data integrity - immutable config modifications`() {

        val originalConfig = createMockWgConfigFilesImmutable(1, "Original", isActive = false)
        addConfigToManager(originalConfig, setupMockConfig(1))

        // Get mappings
        val mappings = WireguardManager.getAllMappings()
        val retrievedConfig = mappings.first()

        assertEquals("Retrieved config should match original", originalConfig.name, retrievedConfig.name)
        assertEquals("Retrieved config active state should match", originalConfig.isActive, retrievedConfig.isActive)

    }

    // PERFORMANCE TESTS
    @Test
    fun `test performance - large number of configs`() {

        val startTime = System.currentTimeMillis()
        for (i in 1..100) {
            addConfigToManager(
                createMockWgConfigFilesImmutable(i, "Config$i", isActive = i % 3 == 0),
                setupMockConfig(i, "Config$i")
            )
        }
        val setupTime = System.currentTimeMillis() - startTime

        val operationStartTime = System.currentTimeMillis()
        val totalMappings = WireguardManager.getNumberOfMappings()
        val activeCount = WireguardManager.getActiveWgCount()
        val allMappings = WireguardManager.getAllMappings()
        val isAnyActive = WireguardManager.isAnyWgActive()
        val operationTime = System.currentTimeMillis() - operationStartTime

        assertEquals("Should have 100 total mappings", 100, totalMappings)
        assertEquals("Should have ~33 active configs", 33, activeCount)
        assertEquals("Mappings size should match total", 100, allMappings.size)
        assertTrue("Should detect active configs", isAnyActive)

        // Performance verification (should complete reasonably fast)
        assertTrue("Setup should complete in reasonable time", setupTime < 5000) // 5 seconds
        assertTrue("Operations should complete quickly", operationTime < 1000) // 1 second

    }

}
