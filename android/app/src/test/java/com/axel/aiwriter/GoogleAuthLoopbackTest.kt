package com.axel.aiwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class GoogleAuthLoopbackTest {

    @Test
    fun speculativeIdleSocketDoesNotBlockRealOAuthCallback() {
        val capturedRef = AtomicReference<GoogleAuth.LoopbackCapture?>(null)
        val latch = CountDownLatch(1)
        val server = GoogleAuth.LoopbackCallbackServer("state_ok_123") { capture ->
            capturedRef.set(capture)
            latch.countDown()
        }

        try {
            // Simulate Chrome opening an idle speculative preconnect socket before the real callback
            Socket("127.0.0.1", server.port).use { idleSocket ->
                idleSocket.soTimeout = 3000

                val responseText = Socket("127.0.0.1", server.port).use { realSocket ->
                    realSocket.soTimeout = 3000
                    realSocket.getOutputStream().apply {
                        write(
                            ("GET /oauth/callback?state=state_ok_123&code=code_abc HTTP/1.1\r\n" +
                                "Host: 127.0.0.1\r\nConnection: close\r\n\r\n")
                                .toByteArray(Charsets.US_ASCII)
                        )
                        flush()
                    }
                    BufferedReader(InputStreamReader(realSocket.getInputStream(), Charsets.UTF_8)).readText()
                }

                assertTrue(latch.await(2, TimeUnit.SECONDS))
                val captured = capturedRef.get()
                assertNotNull(captured)
                assertEquals("code_abc", captured!!.code)
                assertFalse(captured.stateError)
                assertTrue(responseText.contains("200 OK"))
                assertTrue(responseText.contains("axel-writer://oauth-callback"))
                assertTrue(responseText.contains("intent://oauth-callback"))
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun faviconRequestDoesNotConsumeServerAndStateMismatchIsRejected() {
        val capturedRef = AtomicReference<GoogleAuth.LoopbackCapture?>(null)
        val latch = CountDownLatch(1)
        val server = GoogleAuth.LoopbackCallbackServer("expected_state_99") { capture ->
            capturedRef.set(capture)
            latch.countDown()
        }

        try {
            val faviconResponse = Socket("127.0.0.1", server.port).use { sock ->
                sock.soTimeout = 3000
                sock.getOutputStream().apply {
                    write("GET /favicon.ico HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    flush()
                }
                BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8)).readText()
            }
            assertTrue(faviconResponse.contains("404"))
            assertEquals(null, capturedRef.get())

            val callbackResponse = Socket("127.0.0.1", server.port).use { sock ->
                sock.soTimeout = 3000
                sock.getOutputStream().apply {
                    write(
                        ("GET /oauth/callback?state=expected_state_99&code=good_code HTTP/1.1\r\n" +
                            "Host: 127.0.0.1\r\n\r\n").toByteArray(Charsets.US_ASCII)
                    )
                    flush()
                }
                BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8)).readText()
            }
            assertTrue(callbackResponse.contains("200 OK"))
            assertTrue(latch.await(2, TimeUnit.SECONDS))
            assertEquals("good_code", capturedRef.get()?.code)
        } finally {
            server.close()
        }

        val mismatchRef = AtomicReference<GoogleAuth.LoopbackCapture?>(null)
        val mismatchLatch = CountDownLatch(1)
        val mismatchServer = GoogleAuth.LoopbackCallbackServer("expected_state_abc") { capture ->
            mismatchRef.set(capture)
            mismatchLatch.countDown()
        }
        try {
            val mismatchResponse = Socket("127.0.0.1", mismatchServer.port).use { sock ->
                sock.soTimeout = 3000
                sock.getOutputStream().apply {
                    write(
                        ("GET /oauth/callback?state=wrong_state&code=evil HTTP/1.1\r\n" +
                            "Host: 127.0.0.1\r\n\r\n").toByteArray(Charsets.US_ASCII)
                    )
                    flush()
                }
                BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8)).readText()
            }
            assertTrue(mismatchResponse.contains("400"))
            assertTrue(mismatchLatch.await(2, TimeUnit.SECONDS))
            assertTrue(mismatchRef.get()?.stateError == true)
        } finally {
            mismatchServer.close()
        }
    }
}
