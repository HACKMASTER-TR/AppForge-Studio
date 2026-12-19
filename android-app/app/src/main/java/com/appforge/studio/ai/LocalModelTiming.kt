package com.appforge.studio.ai

import android.os.SystemClock

/** No text, model path, user ID or credentials. Latest inference in this process only. */
internal object LocalModelTiming {
    enum class Kind { CHAT, JSON }
    @Volatile private var last:String?=null
    fun report()=last ?: "LOCAL_AI_LAST=N/A"
    class Sample(private val kind:Kind, private val backend:LocalAiBackend?, private val size:Long?,
                 private val clock:()->Long = {SystemClock.elapsedRealtime()}) {
        private val start=clock()
        private var first:Long?=null
        private var parts=0
        fun part(){
            if(first==null)first=clock()
            parts++
        }
        fun finish(){
            val elapsed=clock()-start
            val firstMs=first?.minus(start)?.takeIf{it in 0..elapsed}
            last="LOCAL_AI_LAST=$kind SCOPE=PROCESS_LAST_COMPLETED_STREAM BACKEND="+(backend?.name?:"N/A")+
                " MODEL_BYTES="+(size?.takeIf{it>0}?:"N/A")+
                " FIRST_NONEMPTY_CHUNK_MS="+(firstMs?:"N/A")+
                " STREAM_WALL_MS="+(elapsed.takeIf{it>=0}?:"N/A")+" NONEMPTY_CHUNKS=$parts"
        }
    }
}
