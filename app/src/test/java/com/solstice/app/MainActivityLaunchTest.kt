package com.solstice.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.solstice.app.data.cloud.FirebaseSafeRuntime
import com.solstice.app.data.cloud.SolsticeCloudRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies Solstice cold-starts cleanly on Android when FirebaseApp is unavailable
 * (exact scenario of CI/GitHub Actions APKs built without app/google-services.json).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainActivityLaunchTest {

    @After
    fun tearDown() {
        FirebaseSafeRuntime.forceUnavailableForTest = false
    }

    @Test
    fun `MainActivity cold starts without crash when FirebaseApp is unavailable`() {
        FirebaseSafeRuntime.forceUnavailableForTest = true
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        val activity = controller.create().start().resume().get()

        assertNotNull("MainActivity must create and resume cleanly without FirebaseApp", activity)
        assertFalse("MainActivity must not finish immediately on launch", activity.isFinishing)
        controller.pause().stop().destroy()
    }

    @Test
    fun `SolsticeCloudRepository degrades safely when FirebaseApp is unavailable`() = runBlocking {
        FirebaseSafeRuntime.forceUnavailableForTest = true
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SolsticeCloudRepository(context)

        withTimeout(3_000L) {
            assertNull(repo.observeUserProfile("test_uid").first())
            assertTrue(repo.observeCompanionStates("test_uid").first().isEmpty())
            assertTrue(repo.observeAdminTraces().first().isEmpty())

            val initResult = repo.ensureUserProfileInitialized("test_uid", "User", "User")
            assertTrue(initResult.isFailure)
        }
    }
}
