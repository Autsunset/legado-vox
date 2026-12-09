package io.legado.app.base

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import io.legado.app.data.local.preferences.LocalPreferencesKeys
import io.legado.app.data.repository.SettingsRepository
import io.legado.app.help.config.AppConfigStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import splitties.init.injectAsAppCtx

private const val TEST_CHANNEL_ID = "test_channel"
private const val TEST_NOTIFICATION_ID = 1

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class BaseServiceForegroundNotificationTest {

    private lateinit var application: Application
    private lateinit var notificationManager: NotificationManager

    @Before
    fun setUp() {
        application = RuntimeEnvironment.getApplication()
        application.injectAsAppCtx()
        AppConfigStore.init(application)
        // 跳过 BaseService 首次启动时的通知/后台权限申请
        AppConfigStore.putBoolean(LocalPreferencesKeys.PERMISSION_CHECKED.name, true)
        notificationManager = application.getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(
            NotificationChannel(TEST_CHANNEL_ID, "test", NotificationManager.IMPORTANCE_LOW)
        )
        stopKoin()
        startKoin {
            modules(module {
                single { SettingsRepository() }
            })
        }
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun refreshWhileForegroundOnlyUpdatesNotificationContent() {
        val initial = createNotification("starting")
        RefreshableService.initialNotification = initial
        val service = Robolectric.buildService(RefreshableService::class.java).create().get()

        assertSame(initial, shadowOf(service).lastForegroundNotification)

        service.publish(createNotification("192.168.1.10:1122"))

        assertSame(initial, shadowOf(service).lastForegroundNotification)
        val posted = shadowOf(notificationManager).getNotification(TEST_NOTIFICATION_ID)
        assertEquals(
            "192.168.1.10:1122",
            posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        )
        assertFalse(shadowOf(service).isStoppedBySelf)
    }

    private fun createNotification(text: CharSequence): Notification =
        Notification.Builder(application, TEST_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("web service")
            .setContentText(text)
            .build()

    class RefreshableService : BaseService() {

        override fun startForegroundNotification() {
            postForegroundNotification(TEST_NOTIFICATION_ID, initialNotification)
        }

        fun publish(notification: Notification) {
            postForegroundNotification(TEST_NOTIFICATION_ID, notification)
        }

        companion object {
            lateinit var initialNotification: Notification
        }
    }
}
