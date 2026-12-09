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
package com.celzero.bravedns.ui.activity

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import com.celzero.bravedns.util.Constants.Companion.INVALID_UID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPackageManager

/**
 * Unit tests for AppInfoActivity that run without requiring a device or emulator.
 * These tests use Robolectric for Android framework mocking.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28]) // Target Android API 28
class AppInfoActivityUnitTest {

    private lateinit var context: Context
    private lateinit var shadowPackageManager: ShadowPackageManager
    private val testTag = "AppInfoActivityUnitTest"

    @Before
    fun setUp() {
        
        context = RuntimeEnvironment.getApplication()
        
        shadowPackageManager = shadowOf(context.packageManager)

        // Set up test package info using Robolectric shadows
        val mockPackageInfo = PackageInfo().apply {
            packageName = "com.test.package"
            applicationInfo = ApplicationInfo().apply {
                uid = 12345
                packageName = "com.test.package"
            }
        }

        // Add the package info to the shadow package manager
        shadowPackageManager.installPackage(mockPackageInfo)
        
    }

    @Test
    fun testIntentCreationWithValidUid() {
        
        val testUid = 12345
        
        val intent = Intent(context, AppInfoActivity::class.java).apply {
            putExtra(AppInfoActivity.INTENT_UID, testUid)
        }
        

        assertEquals("Intent should contain correct UID", testUid, intent.getIntExtra(AppInfoActivity.INTENT_UID, INVALID_UID))
        assertEquals("Intent should target AppInfoActivity", AppInfoActivity::class.java.name, intent.component?.className)
        
    }

    @Test
    fun testIntentCreationWithInvalidUid() {
        
        val intent = Intent(context, AppInfoActivity::class.java).apply {
            putExtra(AppInfoActivity.INTENT_UID, INVALID_UID)
        }
        
        val extractedUid = intent.getIntExtra(AppInfoActivity.INTENT_UID, 0)

        assertEquals("Intent should contain invalid UID", INVALID_UID, extractedUid)
        
    }

    @Test
    fun testIntentCreationWithoutUid() {
        
        val intent = Intent(context, AppInfoActivity::class.java)
        
        val extractedUid = intent.getIntExtra(AppInfoActivity.INTENT_UID, INVALID_UID)

        assertEquals("Intent without UID should return default value", INVALID_UID, extractedUid)
        
    }

    @Test
    fun testIntentWithUidExtra() {

        val testUid = 12345
        val intent = Intent(context, AppInfoActivity::class.java).apply {
            putExtra(AppInfoActivity.INTENT_UID, testUid)
        }

        val extractedUid = intent.getIntExtra(AppInfoActivity.INTENT_UID, INVALID_UID)
        assertEquals("UID should match", testUid, extractedUid)

    }

    @Test
    fun testEdgeCaseUidValues() {
        
        val edgeCaseUids = listOf(
            -1,                    // Negative UID
            0,                     // Zero UID
            1,                     // Minimum valid UID
            1000,                  // System UID
            10000,                 // First user app UID
            Integer.MAX_VALUE,     // Maximum integer value
            INVALID_UID           // Defined invalid UID constant
        )
        

        edgeCaseUids.forEach { uid ->
            
            val intent = Intent(context, AppInfoActivity::class.java).apply {
                putExtra(AppInfoActivity.INTENT_UID, uid)
            }

            val extractedUid = intent.getIntExtra(AppInfoActivity.INTENT_UID, -999)

            assertEquals("UID $uid should be preserved in intent", uid, extractedUid)
        }
        
    }

    @Test
    fun testIntentComponentResolution() {
        
        val intent = Intent(context, AppInfoActivity::class.java)
        
        val component = intent.component

        assertNotNull("Intent component should not be null", component)
        assertEquals("Package name should match context", context.packageName, component?.packageName)
        assertEquals("Class name should match AppInfoActivity", AppInfoActivity::class.java.name, component?.className)
        
    }

    @Test
    fun testIntentFlags() {
        
        val intent = Intent(context, AppInfoActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        
        val flags = intent.flags

        assertTrue("Intent should have NEW_TASK flag", flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue("Intent should have CLEAR_TOP flag", flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
        
    }

    @Test
    fun testIntentDataIntegrity() {
        
        val testUid = 54321
        
        val intent = Intent(context, AppInfoActivity::class.java).apply {
            putExtra(AppInfoActivity.INTENT_UID, testUid)
        }

        // Simulate intent being passed through system
        val bundle = intent.extras

        assertNotNull("Intent extras should not be null", bundle)

        val extractedUid = bundle?.getInt(AppInfoActivity.INTENT_UID, INVALID_UID)
        
        assertEquals("UID should remain intact through bundle operations", testUid, extractedUid)
        
    }

    @Test
    fun testMultipleIntentCreation() {
        
        val uids = listOf(1001, 1002, 1003, 1004, 1005)
        val intents = mutableListOf<Intent>()
        

        uids.forEach { uid ->
            val intent = Intent(context, AppInfoActivity::class.java).apply {
                putExtra(AppInfoActivity.INTENT_UID, uid)
            }
            intents.add(intent)
        }
        

        assertEquals("Should create correct number of intents", uids.size, intents.size)

        intents.forEachIndexed { index, intent ->
            val extractedUid = intent.getIntExtra(AppInfoActivity.INTENT_UID, INVALID_UID)
            assertEquals("Intent $index should have correct UID", uids[index], extractedUid)
        }
        
    }

    @Test
    fun testIntentSerialization() {
        
        val testUid = 99999
        
        val originalIntent = Intent(context, AppInfoActivity::class.java).apply {
            putExtra(AppInfoActivity.INTENT_UID, testUid)
            putExtra("test_string", "test_value")
            putExtra("test_boolean", true)
        }
        

        // Simulate intent serialization/deserialization through bundle
        val bundle = originalIntent.extras
        
        val recreatedIntent = Intent(context, AppInfoActivity::class.java).apply {
            if (bundle != null) {
                putExtras(bundle)
            }
        }
        
        
        val recreatedUid = recreatedIntent.getIntExtra(AppInfoActivity.INTENT_UID, INVALID_UID)
        val recreatedString = recreatedIntent.getStringExtra("test_string")
        val recreatedBoolean = recreatedIntent.getBooleanExtra("test_boolean", false)
        

        assertEquals("UID should survive serialization", testUid, recreatedUid)
        assertEquals("String extra should survive serialization", "test_value", recreatedString)
        assertEquals("Boolean extra should survive serialization", true, recreatedBoolean)
        
    }

    @Test
    fun testConstantValues() {
        

        assertNotNull("INTENT_UID constant should be defined", AppInfoActivity.INTENT_UID)

        assertTrue("INTENT_UID should be a non-empty string", AppInfoActivity.INTENT_UID.isNotEmpty())
        
    }

    @Test
    fun testInvalidUidConstant() {
        
        
        val intent = Intent(context, AppInfoActivity::class.java).apply {
            putExtra(AppInfoActivity.INTENT_UID, INVALID_UID)
        }
        
        val extractedUid = intent.getIntExtra(AppInfoActivity.INTENT_UID, -999)
        
        assertEquals("INVALID_UID should be preserved", INVALID_UID, extractedUid)
        assertTrue("INVALID_UID should be a negative value or zero", INVALID_UID <= 0)
        
    }

    @Test
    fun testPerformanceWithLargeDataSets() {
        
        val intentCount = 1000
        
        val startTime = System.currentTimeMillis()

        // Create 1000 intents to test performance
        repeat(intentCount) { index ->
            val uid = index + 10000
            val intent = Intent(context, AppInfoActivity::class.java).apply {
                putExtra(AppInfoActivity.INTENT_UID, uid)
                putExtra("index", index)
            }

            val extractedUid = intent.getIntExtra(AppInfoActivity.INTENT_UID, INVALID_UID)
            assertEquals("Intent should have correct UID", uid, extractedUid)
            
            if (index % 200 == 0) {
            }
        }

        val endTime = System.currentTimeMillis()
        val duration = endTime - startTime
        

        assertTrue("Intent creation should be fast (< 1 second for 1000 intents)", duration < 1000)
        
    }

    @Test
    fun testMemoryEfficiency() {
        
        val initialMemory = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()
        
        val intents = mutableListOf<Intent>()
        val intentCount = 100


        // Create many intents and measure memory usage
        repeat(intentCount) { index ->
            val intent = Intent(context, AppInfoActivity::class.java).apply {
                putExtra(AppInfoActivity.INTENT_UID, index + 20000)
                putExtra("large_data", "x".repeat(1000)) // 1KB string per intent
            }
            intents.add(intent)

            if (index % 20 == 0) {
            }
        }

        val finalMemory = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()
        val memoryIncrease = finalMemory - initialMemory


        // Memory increase should be reasonable (less than 10MB for 100 intents with 1KB each)
        assertTrue("Memory usage should be reasonable", memoryIncrease < 10 * 1024 * 1024)

        intents.clear()
        System.gc()

    }

    @Test
    fun testRobolectricPackageManagerIntegration() {

        // Test that we can properly interact with Robolectric's package manager
        val packageManager = context.packageManager

        assertNotNull("Package manager should not be null", packageManager)

        try {
            val packageInfo = packageManager.getPackageInfo("com.test.package", 0)


            assertNotNull("Package info should be available", packageInfo)
            assertEquals("Package name should match", "com.test.package", packageInfo.packageName)
            assertNotNull("Application info should be available", packageInfo.applicationInfo)
            assertEquals("UID should match", 12345, packageInfo.applicationInfo?.uid)

        } catch (e: PackageManager.NameNotFoundException) {
            fail("Test package should be available in shadow package manager")
        }

    }

    @Test
    fun testContextPackageNameAccess() {

        val packageName = context.packageName

        assertNotNull("Context package name should not be null", packageName)
        assertTrue("Context package name should not be empty", packageName.isNotEmpty())

        // Create intent and verify component resolution works
        val intent = Intent(context, AppInfoActivity::class.java)
        val component = intent.component


        assertNotNull("Intent component should be resolvable", component)

    }
}
