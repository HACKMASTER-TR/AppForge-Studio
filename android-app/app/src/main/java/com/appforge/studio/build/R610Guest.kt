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
            val limits="case \"\$workers\" in 1|2|3|4) ;; *) exit 64 ;; esac"
            fun serial(text:String):String{
                require(text.lines().count{it==limits}==1){"R613_EXPO_WORKERS_CHANGED"}
                return text.replace(limits,limits+"\nworkers=1")
            }
            patch("r545-expo-candidate-smoke.sh"){
                val native="/bin/sh /workspace/runtime/r545-expo-native-candidate.sh \"\$1\""
                require(it.trimEnd().endsWith("\n"+native)){"R613_EXPO_ENTRY_CHANGED"}
                // Reuse the final shell. Its existing absolute scratch cleanup trap stays installed.
                val smoke=serial(it).replace(native,". /workspace/runtime/r545-expo-native-candidate.sh")
                wrap(wrap(smoke,"npm ci --offline ","NPM"),"node node_modules/expo/bin/cli export ","METRO_HERMES")
            }
            patch("r545-expo-native-candidate.sh"){
                val command="if \"\$gradle\" \"\$@\" :app:assembleRelease :app:bundleRelease > \"\$log\" 2>&1; then"
                val failure="  grep -Ei 'R189_BUILD_TOOLS_MODULE="
                val lines=serial(it).lines()
                val at=lines.indexOfFirst{line->line.startsWith(failure)}
                require(lines.count{line->line==command}==1 && lines.count{line->line.startsWith(failure)}==1 &&
                    lines.getOrNull(at-1)=="else" && lines.getOrNull(at+1)=="  tail -n 30 \"\$log\"" &&
                    lines.getOrNull(at+2)=="  exit 1" && lines.getOrNull(at+3)=="fi"){"R613_EXPO_SCRIPT_CHANGED"}
                lines.mapIndexedNotNull{index,line->when {
                    line==command -> expoPolicy+"\n"+mark("GRADLE_BEGIN")+"\n"+line+
                        "\nprintf 'R613_GRADLE_RETURN=0\\n'\nprintf 'GRADLE_RC 0\\n' >> $stats || :\n"+mark("GRADLE_END")
                    // Capture status on the inherited pipe before any open, fork, grep or cleanup.
                    index==at -> "rc=\$?\nprintf 'R613_GRADLE_RETURN=%s\\n' \"\$rc\"\nexit \"\$rc\""
                    index==at+1 || index==at+2 -> null
                    else -> line
                }}.joinToString("\n")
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
    private const val expoPolicy="export JAVA_TOOL_OPTIONS='-XX:ActiveProcessorCount=2 -XX:CICompilerCount=2'\n"+
        "export CMAKE_BUILD_PARALLEL_LEVEL=1\n"+
        "set -- \"\$@\" --no-parallel --no-watch-fs -Pkotlin.compiler.execution.strategy=in-process "+
        "-Pkotlin.daemon.useFallbackStrategy=false -Pkotlin.incremental=false"

    // Host-side, bounded and independent of guest liveness. Never copy arbitrary compiler text.
    fun expoDetail(work:File):String{
        val path=File(work,"r545-expo-native-offline.log").toPath()
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))return "LOG=UNAVAILABLE"
        return try {
            java.nio.channels.FileChannel.open(path,java.nio.file.StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS).use{channel->
                val size=channel.size()
                val bytes=java.nio.ByteBuffer.allocate(minOf(size,65536L).toInt())
                channel.position(size-bytes.capacity())
                while(bytes.hasRemaining() && channel.read(bytes)>0) Unit
                val tail=String(bytes.array(),0,bytes.position(),Charsets.UTF_8)
                val task=Regex("(?m)^> Task (:[a-zA-Z0-9_.:-]{1,160})(?:\\s|$)").findAll(tail)
                    .lastOrNull()?.groupValues?.get(1)?:"UNKNOWN"
                val signal=when {
                    "unable to create native thread" in tail -> "THREAD_LIMIT"
                    "OutOfMemoryError" in tail -> "JVM_OOM"
                    "daemon disappeared" in tail.lowercase() -> "DAEMON_LOST"
                    "Cannot fork" in tail -> "FORK_FAILED"
                    "BUILD FAILED" in tail -> "BUILD_FAILED"
                    "BUILD SUCCESSFUL" in tail -> "BUILD_SUCCESSFUL"
                    else -> "UNKNOWN"
                }
                "LOG_BYTES=$size LAST_TASK=$task SIGNAL=$signal"
            }
        }catch(_:Exception){"LOG=UNAVAILABLE"}
    }
    fun report(work:File):String{
        val file=File(work,"r610-times")
        if(!Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS) || file.length() !in 1..8192)
            return "CHILD_CPU_MS=UNAVAILABLE"
        return parse(file.readLines())
    }
    fun firstFailure(matrix:String):String? {
        val row=matrix.lineSequence().firstOrNull{it.contains(" PROJECT=FAIL")} ?: return null
        val owner=row.substringBefore(' ').takeIf{v->OfflineModuleId.values().any{it.name==v}} ?: "UNKNOWN"
        val code=Regex("_EXIT_([0-9]{1,3})(?:_|$)").find(row)?.groupValues?.get(1)
            ?.toIntOrNull()?.takeIf{it in 1..255}
        return "OWNER="+owner+" EXIT="+(code?.toString()?:"UNAVAILABLE")
    }
    fun parse(lines:List<String>):String{
        val parts=mutableListOf<String>()
        for(name in listOf("NPM","METRO_HERMES","GRADLE")){
            val start=lines.singleOrNull{it.startsWith(name+"_BEGIN ")}?.substringAfter(' ')?.toLongOrNull()?:continue
            val end=lines.singleOrNull{it.startsWith(name+"_END ")}?.substringAfter(' ')?.toLongOrNull()?:continue
            if(end>=start && end-start<=3600000L)parts.add(name+"_MS="+(end-start))
        }
        if(lines.any{it.startsWith("GRADLE_BEGIN ")} && lines.none{it.startsWith("GRADLE_END ")})
            parts.add("GRADLE_END=NOT_OBSERVED")
        lines.singleOrNull{it.startsWith("GRADLE_RC ")}?.substringAfter(' ')?.toIntOrNull()
            ?.takeIf{it in 0..255}?.let{parts.add("GRADLE_RC="+it)}
        val times=lines.map{it.trim()}.filter{it.matches(Regex("[0-9]+m[0-9.]+s\\s+[0-9]+m[0-9.]+s"))}
        val ms=if(times.size==2)runCatching{
            times.last().split(Regex("\\s+")).sumOf{it.substringBefore('m').toLong()*60000L+
                (it.substringAfter('m').removeSuffix("s").toDouble()*1000).toLong()}
        }.getOrNull() else null
        parts.add("CHILD_CPU_MS="+(ms?.toString()?:"UNAVAILABLE"))
        return parts.joinToString(" ")
    }
}
