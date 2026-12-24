package com.hyperstream.downloadmanager.core

import org.junit.Assert.assertEquals
import org.junit.Test

class YtDlpSpeedParserTest {
    @Test
    fun parsesIecMegabytesPerSecond() {
        assertEquals(2_621_440L, YtDlpEngineManager.parseSpeedBytesPerSecond("[download] 12.0% at 2.50MiB/s ETA 00:10"))
    }

    @Test
    fun parsesSiKilobytesPerSecond() {
        assertEquals(1_500_000L, YtDlpEngineManager.parseSpeedBytesPerSecond("[download] at 1500kB/s"))
    }

    @Test
    fun returnsZeroWhenSpeedIsUnavailable() {
        assertEquals(0L, YtDlpEngineManager.parseSpeedBytesPerSecond("[download] 12.0% ETA 00:10"))
    }
}
