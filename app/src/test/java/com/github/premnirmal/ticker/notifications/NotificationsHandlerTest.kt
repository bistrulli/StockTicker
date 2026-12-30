package com.github.premnirmal.ticker.notifications

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import com.github.premnirmal.ticker.AppPreferences
import com.github.premnirmal.ticker.FakePreferenceStore
import com.github.premnirmal.ticker.TestApplication
import com.github.premnirmal.ticker.components.AppClock
import com.github.premnirmal.ticker.model.FetchState
import com.github.premnirmal.ticker.model.StocksProvider
import com.github.premnirmal.ticker.network.data.Properties
import com.github.premnirmal.ticker.network.data.Quote
import com.github.premnirmal.ticker.repo.StocksStorage
import com.nhaarman.mockitokotlin2.doReturn
import com.nhaarman.mockitokotlin2.mock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.verifyNoInteractions
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApplication::class, sdk = [33])
class NotificationsHandlerTest {

    @Test
    fun alertAfterPermissionGrantedPostInitializeCreatesChannelGroup() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = app.getSystemService(NotificationManager::class.java)
        val fetches = MutableStateFlow<FetchState>(FetchState.NotFetched)
        val provider = mock<StocksProvider> {
            on { fetchState } doReturn fetches
            on { portfolio } doReturn MutableStateFlow(listOf(Quote(symbol = "AAPL", changeInPercent = 10f)))
        }
        val preferences = AppPreferences(FakePreferenceStore()).apply {
            setNotificationAlerts(true)
            setUpdateDays((1..7).toSet())
        }
        val scope = CoroutineScope(UnconfinedTestDispatcher())
        val handler = NotificationsHandler(
            app,
            provider,
            mock(),
            mock(),
            preferences,
            AppClock.AppClockImpl,
            scope
        )

        handler.initialize()
        assertNull(manager.getNotificationChannelGroup(NotificationsHandler.CHANNEL_GROUP_ID_ALERTS))

        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        fetches.value = FetchState.Success(1L)

        assertNotNull(manager.getNotificationChannelGroup(NotificationsHandler.CHANNEL_GROUP_ID_ALERTS))
        assertNotNull(manager.getNotificationChannel("${NotificationsHandler.CHANNEL_GROUP_ID_ALERTS}.AAPL"))
        scope.cancel()
    }

    @Test
    fun percentAlertNotifiesOncePerSessionAndStaysSet() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
        val fetches = MutableStateFlow<FetchState>(FetchState.NotFetched)
        val quotes = MutableStateFlow<List<Quote>>(emptyList())
        val provider = mock<StocksProvider> {
            on { fetchState } doReturn fetches
            on { portfolio } doReturn quotes
        }
        val storage = mock<StocksStorage>()
        val preferences = AppPreferences(FakePreferenceStore()).apply {
            setNotificationAlerts(true)
            setUpdateDays((1..7).toSet())
        }
        val scope = CoroutineScope(UnconfinedTestDispatcher())
        NotificationsHandler(app, provider, storage, mock(), preferences, AppClock.AppClockImpl, scope).initialize()
        val alerts = Properties("AAPL", alertAbovePercent = 2f, alertBelowPercent = 3f)
        var fetchTime = 0L

        fun refresh(change: Float, previousClose: Float): Int {
            quotes.value = listOf(
                Quote(symbol = "AAPL", changeInPercent = change, properties = alerts).apply { this.previousClose = previousClose }
            )
            fetches.value = FetchState.Success(++fetchTime)
            return notifications.size()
        }

        assertEquals("below the threshold", 0, refresh(change = 1.9f, previousClose = 100f))
        assertEquals("threshold reached", 1, refresh(change = 2.1f, previousClose = 100f))
        assertEquals("still above it", 1, refresh(change = 4f, previousClose = 100f))
        assertEquals("dips and comes back", 1, refresh(change = 1f, previousClose = 100f))
        assertEquals("dips and comes back", 1, refresh(change = 2.5f, previousClose = 100f))
        assertEquals("opposite alert, same session", 2, refresh(change = -3f, previousClose = 100f))
        assertEquals("next session, no user action", 3, refresh(change = 2f, previousClose = 97f))
        alerts.alertAbovePercent = 5f
        assertEquals("edited alert, not reached", 3, refresh(change = 4f, previousClose = 97f))
        assertEquals("edited alert, same session", 4, refresh(change = 5f, previousClose = 97f))

        assertEquals(5f, alerts.alertAbovePercent)
        assertEquals(3f, alerts.alertBelowPercent)
        verifyNoInteractions(storage)
        scope.cancel()
    }
}
