package com.mana.launcher

import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalInferenceCancellationTest {
    @Test
    fun concurrentAttachAndCancelInvokeNativeCancellationExactlyOnce() {
        repeat(500) {
            val cancellation = LocalInferenceCancellation()
            val calls = AtomicInteger()
            val start = CountDownLatch(1)
            val attach = Thread {
                start.await()
                cancellation.attach { calls.incrementAndGet() }
            }
            val cancel = Thread {
                start.await()
                cancellation.cancel()
            }

            attach.start()
            cancel.start()
            start.countDown()
            attach.join()
            cancel.join()
            cancellation.cancel()

            assertEquals(1, calls.get())
        }
    }

    @Test
    fun repeatedCancellationDoesNotInvokeNativeActionAgain() {
        val cancellation = LocalInferenceCancellation()
        val calls = AtomicInteger()
        cancellation.attach { calls.incrementAndGet() }

        cancellation.cancel()
        cancellation.cancel()

        assertEquals(1, calls.get())
    }
}
