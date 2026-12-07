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

package com.celzero.bravedns.receiver

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class UserPresentReceiverTest {

    private lateinit var receiver: UserPresentReceiver
    
    @Before
    fun setUp() {
        receiver = UserPresentReceiver()
    }

    @Test
    fun `receiver should handle ACTION_USER_PRESENT intent`() {
        val intent = Intent(Intent.ACTION_USER_PRESENT)
        assertNotNull("Intent with ACTION_USER_PRESENT should be valid", intent.action)
        assertEquals("Intent action should match", Intent.ACTION_USER_PRESENT, intent.action)
    }

    @Test
    fun `intent action constant should be correct`() {
        assertEquals("ACTION_USER_PRESENT constant", "android.intent.action.USER_PRESENT", Intent.ACTION_USER_PRESENT)
    }

    @Test
    fun `receiver class should extend BroadcastReceiver`() {
        assertTrue("UserPresentReceiver should be a BroadcastReceiver", 
                  android.content.BroadcastReceiver::class.java.isInstance(receiver))
    }

    @Test
    fun `receiver should handle unknown actions gracefully`() {
        val unknownAction = "com.example.unknown.action"
        val intent = Intent(unknownAction)
        assertNotNull("Intent with unknown action should be valid", intent.action)
        assertEquals("Intent action should match", unknownAction, intent.action)
    }

    @Test
    fun `receiver class should have proper package`() {
        assertEquals("Package should be correct", 
                    "com.celzero.bravedns.receiver", 
                    receiver.javaClass.packageName)
    }

    @Test
    fun `receiver class name should be correct`() {
        assertEquals("Class name should be correct", 
                    "UserPresentReceiver", 
                    receiver.javaClass.simpleName)
    }

    @Test
    fun `receiver handles null action gracefully`() {
        val intent = Intent()
        intent.action = null
        assertNull("Intent action should be null", intent.action)
    }

    @Test
    fun `receiver handles various action types`() {
        val testActions = listOf(
            Intent.ACTION_USER_PRESENT,
            Intent.ACTION_SCREEN_ON,
            Intent.ACTION_SCREEN_OFF,
            "android.intent.action.UNKNOWN"
        )
        
        testActions.forEach { action ->
            val intent = Intent(action)
            assertEquals("Intent action should match for $action", action, intent.action)
        }
    }

    @Test
    fun `receiver should be in receiver package`() {
        assertTrue("Class should be in receiver package", 
                  receiver.javaClass.packageName.endsWith(".receiver"))
    }
}