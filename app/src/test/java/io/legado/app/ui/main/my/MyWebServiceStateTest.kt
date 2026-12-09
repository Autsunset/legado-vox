package io.legado.app.ui.main.my

import android.app.Application
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import io.legado.app.constant.EventBus
import io.legado.app.service.WebService
import io.legado.app.utils.eventBus.FlowEventBus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class MyWebServiceStateTest {
    private val viewModels = ViewModelStore()

    @After
    fun tearDown() {
        viewModels.clear()
        FlowEventBus.with<String>(EventBus.WEB_SERVICE).resetReplayCache()
        WebService.isRun = false
        WebService.hostAddress = ""
    }

    @Test
    fun stoppedServiceDoesNotBecomeRunningFromAReplayedAddress() {
        WebService.isRun = false
        WebService.hostAddress = "http://127.0.0.1:1122"
        FlowEventBus.with<String>(EventBus.WEB_SERVICE).tryEmit(WebService.hostAddress)
        val model = MyViewModel(RuntimeEnvironment.getApplication())
        viewModels.put("my", model)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(model.uiState.value.isWebServiceRun)
        assertEquals("", model.uiState.value.webServiceAddress)
    }

    @Test
    fun runningServiceKeepsCurrentAddressWhenOldEventIsReplayed() {
        WebService.isRun = true
        WebService.hostAddress = "http://127.0.0.1:1133"
        FlowEventBus.with<String>(EventBus.WEB_SERVICE).tryEmit("http://127.0.0.1:1122")
        val model = MyViewModel(RuntimeEnvironment.getApplication())
        viewModels.put("my", model)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(model.uiState.value.isWebServiceRun)
        assertEquals(WebService.hostAddress, model.uiState.value.webServiceAddress)
    }
}
