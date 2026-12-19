package com.appforge.studio
import com.appforge.studio.ai.LocalAiBackend
import com.appforge.studio.ai.LocalModelTiming
import org.junit.Assert.*
import org.junit.Test

class LocalModelTimingTest {
    @Test fun elapsedAndFirstChunkHaveSeparateBoundaries() {
        var now=10L
        val s=LocalModelTiming.Sample(LocalModelTiming.Kind.JSON,LocalAiBackend.CPU,300L){now}
        now=16L;s.part()
        now=30L;s.part()
        now=75L;s.finish()
        val report=LocalModelTiming.report()
        assertTrue(report.contains("FIRST_NONEMPTY_CHUNK_MS=6 STREAM_WALL_MS=65 NONEMPTY_CHUNKS=2"))
        assertTrue(report.contains("BACKEND=CPU MODEL_BYTES=300"))
    }
    @Test fun missingSampleDoesNotInventFirstChunk(){
        LocalModelTiming.Sample(LocalModelTiming.Kind.CHAT,null,null){100}.finish()
        assertTrue(LocalModelTiming.report().contains("MODEL_BYTES=N/A FIRST_NONEMPTY_CHUNK_MS=N/A"))
    }
}
