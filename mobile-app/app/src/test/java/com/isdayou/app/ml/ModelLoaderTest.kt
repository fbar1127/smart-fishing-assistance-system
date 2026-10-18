package com.isdayou.app.ml

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ModelLoaderTest {

    private val executor = Executors.newSingleThreadExecutor()
    private val scope = CoroutineScope(Job())

    @After
    fun tearDown() { executor.shutdownNow() }

    private fun <T : Any> loader(create: () -> T) = ModelLoader(scope, executor.asCoroutineDispatcher(), create)

    private fun settled(l: ModelLoader<*>): ModelState<*> = runBlocking {
        withTimeout(5_000) { l.state.first { it !is ModelState.Loading } }
    }

    @Test
    fun startsLoadingThenReady() {
        val gate = CountDownLatch(1)
        val l = loader { gate.await(5, TimeUnit.SECONDS); "model" }
        l.load()
        assertEquals(ModelState.Loading, l.state.value)
        gate.countDown()
        assertEquals(ModelState.Ready("model"), settled(l))
    }

    @Test
    fun failureGivesMessageAndRetryLoadsAgain() {
        val calls = AtomicInteger()
        val l = loader { if (calls.incrementAndGet() == 1) error("model file missing") else "model" }
        l.load()
        assertEquals(ModelState.Failed("model file missing"), settled(l))
        l.load()   // "Try again"
        assertEquals(ModelState.Ready("model"), settled(l))
        assertEquals(2, calls.get())
    }

    @Test
    fun neverRunsTwoLoadsAtOnceOrReloadsWhenReady() {
        val calls = AtomicInteger()
        val gate = CountDownLatch(1)
        val l = loader { calls.incrementAndGet(); gate.await(5, TimeUnit.SECONDS); "model" }
        repeat(5) { l.load() }   // e.g. Activity recreated while loading
        gate.countDown()
        assertEquals(ModelState.Ready("model"), settled(l))
        l.load()
        assertEquals(1, calls.get())
    }
}
