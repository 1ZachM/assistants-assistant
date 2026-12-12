package com.assistant.gemini.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineModelManagerTest {

    @Test
    fun parsesStandardAndStarContentRangeHeaders() {
        assertEquals(500L, OfflineModelManager.parseContentRangeTotalBytes("bytes 100-199/500"))
        assertEquals(3659530240L, OfflineModelManager.parseContentRangeTotalBytes("bytes 1048576-3659530239/3659530240"))
        assertEquals(3659530240L, OfflineModelManager.parseContentRangeTotalBytes("bytes */3659530240"))
        assertEquals(1234567L, OfflineModelManager.parseContentRangeTotalBytes("  BYTES 0-10/1234567  "))
    }

    @Test
    fun rejectsUnknownOrMalformedContentRangeHeaders() {
        assertNull(OfflineModelManager.parseContentRangeTotalBytes(null))
        assertNull(OfflineModelManager.parseContentRangeTotalBytes(""))
        assertNull(OfflineModelManager.parseContentRangeTotalBytes("bytes 0-100/*"))
        assertNull(OfflineModelManager.parseContentRangeTotalBytes("items 0-5/10"))
    }
}
