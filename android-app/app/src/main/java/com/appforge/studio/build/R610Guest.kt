package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Instrument only the copied, fixed fixture scripts. The shell waits for its
 * own children. POSIX times excludes detached/unreaped daemons and host CPU. */
internal object R610Guest {
    private const val stats="/workspace/r610-times"
    private fun mark(name:String)="(printf '$name '; date +%s%3N) >> $stats || :"
    fun prepare(work:File,id:OfflineModuleId,wasm:ByteArray?=null){
        fun patch(name:String,edit:(String)->String){
            val file=File(work,"runtime/$name")
            require(Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS) && file.length() in 1L..1000000L)
            file.writeText(edit(file.readText()))
        }
        fun wrap(text:String,prefix:String,label:String):String{
            var found=0
            val result=text.lines().joinToString("\n"){line->
                if(line.trimStart().startsWith(prefix)){
                    found++
                    mark(label+"_BEGIN")+"\n"+line+"\n"+mark(label+"_END")
                }else line
            }
            require(found==1){"R610_PHASE_"+label}
            return result
        }
        if(id==OfflineModuleId.EXPO_REACT_NATIVE){
            patch("r545-expo-candidate-smoke.sh"){
                wrap(wrap(it,"npm ci --offline ","NPM"),"node node_modules/expo/bin/cli export ","METRO_HERMES")
            }
            patch("r545-expo-native-candidate.sh"){
                wrap(it,"if \"\$gradle\" \"\$@\" :app:assembleRelease ","GRADLE")
            }
        }
        if(id==OfflineModuleId.ANDROID_CORE || id==OfflineModuleId.PYTHON_ANDROID){
            patch("prepare-offline-pack.sh"){
                val begin="    if \"\$GRADLE\" \"\$@\""
                val end="      tail -80 \"\$gw_log\""
                require(it.contains(begin) && it.contains(end))
                it.replace(begin,mark("GRADLE_BEGIN")+"\n"+begin).replace(end,mark("GRADLE_END")+"\n"+end)
            }
        }
        if(id==OfflineModuleId.NODE_WEB){
            val data=requireNotNull(wasm)
            require(data.size in 1..65536)
            val binary=File(work,"r610.wasm")
            require(binary.createNewFile())
            binary.writeBytes(data)
            val script=File(work,"r610.cjs")
            require(script.createNewFile())
            script.writeText("""
                const fs=require('fs');
                const bytes=fs.readFileSync('/workspace/r610.wasm');
                const mod=new WebAssembly.Module(bytes);
                if(WebAssembly.Module.imports(mod).length!==0)throw Error('imports');
                const instance=new WebAssembly.Instance(mod,{});
                if(instance.exports.answer()!==42)throw Error('answer');
                console.log('R610_WASM_ANSWER=42');
            """.trimIndent())
            patch("r88-project-matrix.sh"){
                val pin="     echo R539_PINNED_NPM=PASS"
                require(it.contains(pin))
                it.replace(pin,pin+"\n     \"\$node\" /workspace/r610.cjs")
            }
        }
        val wrapper=File(work,"r610-run.sh")
        require(wrapper.createNewFile())
        wrapper.writeText("export LC_ALL=C\n/bin/sh /workspace/runtime/r88-project-matrix.sh \"\$1\"\n"+
            "rc=\$?\ntimes >> $stats || :\nexit \"\$rc\"\n")
    }
    fun report(work:File):String{
        val file=File(work,"r610-times")
        if(!Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS) || file.length() !in 1..8192)
            return "CHILD_CPU_MS=UNAVAILABLE"
        return parse(file.readLines())
    }
    fun parse(lines:List<String>):String{
        val parts=mutableListOf<String>()
        for(name in listOf("NPM","METRO_HERMES","GRADLE")){
            val start=lines.singleOrNull{it.startsWith(name+"_BEGIN ")}?.substringAfter(' ')?.toLongOrNull()?:continue
            val end=lines.singleOrNull{it.startsWith(name+"_END ")}?.substringAfter(' ')?.toLongOrNull()?:continue
            if(end>=start && end-start<=3600000L)parts.add(name+"_MS="+(end-start))
        }
        val times=lines.map{it.trim()}.filter{it.matches(Regex("[0-9]+m[0-9.]+s\\s+[0-9]+m[0-9.]+s"))}
        val ms=if(times.size==2)runCatching{
            times.last().split(Regex("\\s+")).sumOf{it.substringBefore('m').toLong()*60000L+
                (it.substringAfter('m').removeSuffix("s").toDouble()*1000).toLong()}
        }.getOrNull() else null
        parts.add("CHILD_CPU_MS="+(ms?.toString()?:"UNAVAILABLE"))
        return parts.joinToString(" ")
    }
}
