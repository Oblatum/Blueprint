package dev.jahir.blueprint.data.requests

import org.junit.Assert.assertEquals
import org.junit.Test

class SendIconRequestDedupTest {

    @Test
    fun deduplicateRequestNameAvoidsNaturalSuffixCollision() {
        val used = HashSet<String>()
        assertEquals("foo", deduplicateRequestName("foo", used))
        assertEquals("foo_1", deduplicateRequestName("foo", used))
        // A third entry naturally named "foo_1" must NOT collide with the generated "foo_1"
        assertEquals("foo_1_1", deduplicateRequestName("foo_1", used))
        // Case-insensitive collision is also avoided
        assertEquals("FOO_2", deduplicateRequestName("FOO", used))
    }

    @Test
    fun deduplicateRequestFileNamePreservesExtension() {
        val used = HashSet<String>()
        assertEquals("com.demo.app.png", deduplicateRequestFileName("com.demo.app.png", used))
        assertEquals("com.demo.app_1.png", deduplicateRequestFileName("com.demo.app.png", used))
        assertEquals("com.demo.app_1_1.png", deduplicateRequestFileName("com.demo.app_1.png", used))
    }
}
