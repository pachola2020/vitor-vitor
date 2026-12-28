package com.duascontas.pokeidle
import org.junit.Assert.*
import org.junit.Test
class StartupQueueTest {
    @Test fun selectedFirstAndNoOverlappingStarts() {
        val q=StartupQueue()
        assertEquals(3,q.take(3))
        assertNull(q.take(4))
        assertFalse(q.finish(1))
        assertNull(q.take(1))
        assertTrue(q.finish(3))
        assertEquals(4,q.take(4))
        assertTrue(q.finish(4))
        assertEquals(1,q.take(3))
        assertTrue(q.finish(1))
        assertEquals(2,q.take(3))
        assertTrue(q.finish(2))
        assertNull(q.take(1))
    }
    @Test fun staleReadyCannotReleaseNextWorkerAndHuntOptional() {
        val q=StartupQueue()
        assertEquals(1,q.take(1))
        assertTrue(q.finish(1))
        assertEquals(9,q.take(9))
        assertFalse(q.finish(1))
        assertNull(q.take(2))
        assertTrue(q.finish(9))
        assertEquals(2,q.take(2))
    }
}
