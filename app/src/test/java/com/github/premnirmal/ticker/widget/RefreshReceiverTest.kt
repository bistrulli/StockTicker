package com.github.premnirmal.ticker.widget

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.github.premnirmal.ticker.AppPreferences
import com.github.premnirmal.ticker.FakePreferenceStore
import com.github.premnirmal.ticker.TestApplication
import com.github.premnirmal.ticker.components.AppClock
import com.github.premnirmal.ticker.model.AlarmScheduler
import com.github.premnirmal.ticker.model.FetchEventLogger
import com.github.premnirmal.ticker.model.FetchResult
import com.github.premnirmal.ticker.model.RefreshWorker
import com.github.premnirmal.ticker.model.StocksProvider
import com.github.premnirmal.ticker.network.StocksApi
import com.github.premnirmal.ticker.network.data.Quote
import com.github.premnirmal.ticker.repo.StocksStorage
import com.nhaarman.mockitokotlin2.any
import com.nhaarman.mockitokotlin2.doAnswer
import com.nhaarman.mockitokotlin2.mock
import com.nhaarman.mockitokotlin2.never
import com.nhaarman.mockitokotlin2.timeout
import com.nhaarman.mockitokotlin2.verifyBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowNetworkInfo
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Runs the refresh chain (alarm, network check, next alarm) while Android takes the network away from
 * the app, as it does when the screen is off, and gives it back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApplication::class, sdk = [33])
class RefreshReceiverTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
    private val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))

    private var chartWidget = true
    private var elapsedMs = 10_000_000L
    private val bootMs = LocalDateTime.of(2026, 12, 30, 11, 0) // A Wednesday, within the update time.
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() - elapsedMs
    private val clock = mock<AppClock> {
        on { currentTimeMillis() } doAnswer { bootMs + elapsedMs }
        on { elapsedRealtime() } doAnswer { elapsedMs }
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val api = mock<StocksApi> {
        onBlocking { getStocks(any()) } doAnswer { FetchResult.success(listOf(Quote(symbol = "VWCE.MI"))) }
    }

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val storage = mock<StocksStorage> {
            on { readTickers() } doAnswer { setOf("VWCE.MI") }
            onBlocking { readQuotes() } doAnswer { listOf(Quote(symbol = "VWCE.MI")) }
        }
        val widgets = mock<WidgetDataProvider> { on { hasChartWidget() } doAnswer { chartWidget } }
        val preferences = context.getSharedPreferences("RefreshReceiverTest", Context.MODE_PRIVATE)
        // Keeps the provider from fetching as soon as it is created.
        preferences.edit().putLong("LAST_FETCHED", bootMs + elapsedMs).commit()
        val appPreferences = AppPreferences(FakePreferenceStore())
        val scheduler = AlarmScheduler(context, appPreferences, clock, preferences, WorkManager.getInstance(context))
        val logger = mock<FetchEventLogger>()
        val provider = StocksProvider(
            context, api, preferences, clock, appPreferences, widgets, scheduler, logger, storage, scope
        )
        startKoin {
            modules(
                module {
                    single { provider }
                    single { scheduler }
                    single { logger }
                    single { scope }
                }
            )
        }
    }

    @After fun tearDown() {
        stopKoin()
        ShadowAlarmManager.reset()
    }

    @Suppress("DEPRECATION")
    private fun setNetworkAvailable(available: Boolean) {
        val shadow = shadowOf(connectivityManager)
        shadow.setDefaultNetworkActive(available)
        if (!available) {
            shadow.setActiveNetworkInfo(null)
            return
        }
        shadow.setActiveNetworkInfo(
            ShadowNetworkInfo.newInstance(
                NetworkInfo.DetailedState.CONNECTED,
                ConnectivityManager.TYPE_WIFI,
                0,
                true,
                NetworkInfo.State.CONNECTED
            )
        )
        val capabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        shadow.setNetworkCapabilities(connectivityManager.activeNetwork, capabilities)
    }

    /** Delivers the alarm, runs [meanwhile] while it is being handled, and returns the seconds to the next one. */
    private fun fireAlarm(networkWaitMs: Long = 0L, meanwhile: suspend () -> Unit = {}): Long {
        val receiver = RefreshReceiver(networkWaitMs)
        context.registerReceiver(receiver, IntentFilter(ACTION), Context.RECEIVER_EXPORTED)
        context.sendBroadcast(Intent(ACTION))
        shadowOf(Looper.getMainLooper()).idle()
        context.unregisterReceiver(receiver)
        runBlocking {
            meanwhile()
            scope.coroutineContext.job.children.toList<Job>().joinAll()
        }
        val delayMs = checkNotNull(alarms.peekNextScheduledAlarm()).triggerAtMs - elapsedMs
        elapsedMs += delayMs
        return delayMs / 1000
    }

    private fun pendingWork(): WorkInfo =
        WorkManager.getInstance(context).getWorkInfosByTag(RefreshWorker.TAG).get().single { !it.state.isFinished }

    @Test fun aNetworkThatComesBackWhileWaitingIsUsedAtOnce() {
        setNetworkAvailable(false)

        val nextAlarm = fireAlarm(networkWaitMs = 10_000L) {
            delay(300)
            verifyBlocking(api, never()) { getStocks(any()) }
            setNetworkAvailable(true)
        }

        verifyBlocking(api) { getStocks(any()) }
        assertEquals(60L, nextAlarm)
    }

    @Test fun aChartIsNeverLeftWaitingForMoreThanAMinute() {
        setNetworkAvailable(false)

        val nextAlarms = List(8) { fireAlarm() }

        verifyBlocking(api, never()) { getStocks(any()) }
        assertEquals(listOf(30L) + List(7) { 60L }, nextAlarms)
    }

    @Test fun aChartIsRefreshedAsSoonAsAndroidGivesTheNetworkBack() {
        setNetworkAvailable(false)
        repeat(8) { fireAlarm() }
        verifyBlocking(api, never()) { getStocks(any()) }

        setNetworkAvailable(true)
        // Stands for Android noticing the network. No alarm goes off, and a delayed worker would not run yet.
        checkNotNull(WorkManagerTestInitHelper.getTestDriver(context)).setAllConstraintsMet(pendingWork().id)

        verifyBlocking(api, timeout(5_000)) { getStocks(any()) }
    }

    @Test fun otherLayoutsKeepWaitingLongerAndLonger() {
        chartWidget = false
        setNetworkAvailable(false)

        val nextAlarms = List(7) { fireAlarm() }

        assertEquals(listOf(30L, 60L, 120L, 240L, 480L, 600L, 600L), nextAlarms)
        assertEquals(600_000L, pendingWork().initialDelayMillis)
    }

    @Test fun theWorkerAlsoWaitsForTheNetwork() {
        setNetworkAvailable(false)
        val worker = TestListenableWorkerBuilder<RefreshWorker>(context).build()

        val result = runBlocking {
            val work = async(Dispatchers.IO) { worker.doWork() }
            delay(300)
            setNetworkAvailable(true)
            work.await()
        }

        assertEquals(ListenableWorker.Result.success(), result)
        verifyBlocking(api) { getStocks(any()) }
    }

    private companion object {
        const val ACTION = "RefreshReceiverTest"
    }
}
