package com.appforge.studio.build

internal enum class R606Backend(val workers:Int){ JVM1(1), RUST1(1), RUST2(2), RUST4(4) }

internal class R606Profile(val backend:R606Backend,private val clock:()->Long=System::nanoTime){
    var counts=R607Counts()
    var objects:R553SharedVerificationSession?=null
    private var last=clock()
    private val phases=linkedMapOf<String,Long>()
    var hashNs=0L
    fun fileHash(action:()->String):String{
        val start=clock()
        val result=action()
        hashNs=Math.addExact(hashNs,clock()-start)
        return result
    }
    fun mark(name:String){
        val now=clock()
        require(!phases.containsKey(name))
        phases[name]=now-last
        last=now
    }
    fun report():String=phases.entries.joinToString(" "){it.key+"_MS="+it.value/1000000L}+
        " FILE_READ_SHA_WORKER_SUM_MS="+hashNs/1000000L

    companion object{
        fun order(owner:Int,round:Int):List<R606Backend>{
            require(owner>=0 && round in 1..2)
            val options=R606Backend.values().toList()
            val rotated=options.drop(owner%options.size)+options.take(owner%options.size)
            return if(round==1)rotated else rotated.reversed()
        }
    }
}
