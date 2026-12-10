package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.p2p.InternetSignalingRelay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

import com.example.p2p.UsernameClaimResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("OurCall", appName)
    }

    @Test
    fun `onboarding profile creation and relay startup do not crash without Play Services`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<PulseCallApp>()
        val profile = app.repository.createOrUpdateProfile("test_user_1")
        assertEquals("test_user_1", profile.username)
        assertNotNull(profile.publicKeyBase64)

        val relayScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val relay = InternetSignalingRelay(app, relayScope) { }
            assertFalse(relay.isAdmin.value)
            relay.startInbox(profile.deviceId)
            relay.stopAll()
        } finally {
            relayScope.cancel()
        }
    }

    @Test
    fun `username normalization and invalid claim validation`() = runBlocking {
        assertEquals("cozmo", InternetSignalingRelay.normalizeUsername("  @Cozmo  "))
        assertEquals("user_123", InternetSignalingRelay.normalizeUsername("User_123"))
        assertTrue(InternetSignalingRelay.isValidPairCode("54728"))
        assertFalse(InternetSignalingRelay.isValidPairCode("5472"))
        assertTrue(InternetSignalingRelay.isValidUsernameKey("@Cozmo"))
        assertFalse(InternetSignalingRelay.isValidUsernameKey("a!"))

        val app = ApplicationProvider.getApplicationContext<PulseCallApp>()
        val relayScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val relay = InternetSignalingRelay(app, relayScope) { }
            val result = relay.claimUsername("a!", "device-1")
            assertTrue(result is UsernameClaimResult.Error)
            assertFalse(relay.isAdmin.value)
            relay.stopAll()
        } finally {
            relayScope.cancel()
        }
    }

    @Test
    fun `admin access is strictly enabled for cozmo and hidden for normal users`() = runBlocking {
        assertTrue(InternetSignalingRelay.isAdminUsername("cozmo"))
        assertTrue(InternetSignalingRelay.isAdminUsername("Cozmo"))
        assertTrue(InternetSignalingRelay.isAdminUsername("@COZMO"))
        assertFalse(InternetSignalingRelay.isAdminUsername("alex"))
        assertFalse(InternetSignalingRelay.isAdminUsername("cozmo2"))

        val app = ApplicationProvider.getApplicationContext<PulseCallApp>()
        val relayScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val relay = InternetSignalingRelay(app, relayScope) { }
            relay.startIdentityObservation("alex", "dev-normal")
            assertFalse(relay.isAdmin.value)

            relay.startIdentityObservation("Cozmo", "dev-admin")
            assertTrue(relay.isAdmin.value)

            relay.startIdentityObservation("other_user", "dev-other")
            assertFalse(relay.isAdmin.value)
            relay.stopAll()
        } finally {
            relayScope.cancel()
        }
    }
}
