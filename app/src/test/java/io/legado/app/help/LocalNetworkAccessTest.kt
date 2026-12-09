package io.legado.app.help

import io.legado.app.help.http.LocalNetworkBlockedNotifier
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException

class LocalNetworkAccessTest {

    @Test
    fun `private addresses and local DNS names require local network access`() {
        listOf(
            "192.168.0.5:8080",
            "https://10.0.0.4/v1/models",
            "http://172.31.255.255",
            "http://169.254.1.2/",
            "http://100.64.10.20:1122/",
            "http://[fc00::1]:1122/",
            "http://[febf::1]/",
            "nas.LOCAL.:5006/path",
        ).forEach { address -> assertTrue(address, address.targetsLocalNetwork()) }
    }

    @Test
    fun `public and loopback addresses do not require local network access`() {
        listOf(
            "https://api.example.com/192.168.0.1",
            "https://nas.local@example.com/",
            "https://nas.local.example.com",
            "http://172.32.0.1/",
            "http://100.128.0.1/",
            "http://127.0.0.1:8080/",
            "http://localhost:8080/",
            "http://[::1]/",
            "http://[fec0::1]/",
            "https://192.168.0.256/",
            "",
        ).forEach { address -> assertFalse(address, address.targetsLocalNetwork()) }
    }

    @Test
    fun `only connection errors for an unauthorized local destination prompt for permission`() {
        val timeout = SocketTimeoutException()
        assertTrue(LocalNetworkBlockedNotifier.shouldReport("nas.local", timeout, false))
        assertTrue(LocalNetworkBlockedNotifier.shouldReport("192.168.1.5", ConnectException(), false))
        assertFalse(LocalNetworkBlockedNotifier.shouldReport("192.168.1.5", timeout, true))
        assertFalse(LocalNetworkBlockedNotifier.shouldReport("192.168.1.5", IOException(), false))
        assertFalse(LocalNetworkBlockedNotifier.shouldReport("api.example.com", timeout, false))
        assertFalse(LocalNetworkBlockedNotifier.shouldReport("::1", timeout, false))
    }
}
