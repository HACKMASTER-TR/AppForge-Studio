package com.appforge.studio.build

import com.appforge.studio.terminal.LinuxArchitecture
import com.appforge.studio.terminal.R540TermuxLaunchContract
import java.io.File
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Path-stable candidate installation session, never production dispatch.
 * Hold the candidate family lease from PREPARING through all guest commands
 * and verification. A failed or interrupted command cannot produce a receipt.
 * No acquisition, legacy fallback, activation, or root relocation here.
 */
internal class R540PathStableInstallSession private constructor(
    private val preparation:R540PathStableGeneration.Preparing,
    private val native:R540TermuxLaunchContract.VerifiedNative,
    private val temp:File,
    private val runner:(ProcessBuilder,Long)->Result
):AutoCloseable {
    internal data class Result(val exitCode:Int,val output:String)
    val root:File get()=preparation.root
    private var failed=false
    private var closed=false
    private var complete=false

    @Synchronized fun execute(command:List<String>,timeoutSeconds:Long,workspace:File?=null):Result{
        check(!closed&&!complete&&!failed){"R540_STABLE_SESSION_INACTIVE"}
        try{
            require(timeoutSeconds in 1..1800)
            val builder=if(command==listOf("--version")){
                require(workspace==null)
                R540TermuxLaunchContract.versionBuilder(native,root,temp)
            }else R540TermuxLaunchContract.guestBuilder(native,root,temp,File(temp,"shm"),workspace,command)
            val result=runner(builder,timeoutSeconds)
            if(result.exitCode!=0)failed=true
            return result
        }catch(e:Throwable){failed=true;throw e}
    }

    /** Module acceptance must check actual outputs and the clean installed root. */
    @Synchronized fun finish(verify:(File)->Unit,canceled:()->Unit={}):String{
        check(!closed&&!complete&&!failed){"R540_STABLE_SESSION_INACTIVE"}
        try{
            val digest=preparation.complete(verify={candidate->
                verify(candidate)
                check(!failed){"R540_STABLE_COMMAND_FAILED"}
            },canceled=canceled)
            complete=true
            return digest
        }catch(e:Throwable){failed=true;throw e}
    }

    @Synchronized override fun close(){
        if(!closed){closed=true;preparation.close()}
    }

    companion object{
        fun begin(stage:File,owner:OfflineModuleId,arch:LinuxArchitecture,
            native:R540TermuxLaunchContract.VerifiedNative,temp:File,userApproved:Boolean,
            baselineVerified:(File)->Boolean,
            runner:(ProcessBuilder,Long)->Result=::runProcess):R540PathStableInstallSession{
            check(userApproved){"R540_STABLE_EXPLICIT_CONSENT_REQUIRED"}
            require(arch==LinuxArchitecture.ARM64){"R540_TERMUX_ARM64_ONLY"}
            val root=R540PathStableGeneration.open(stage,owner,arch).root
            RecoveryPathAnchor.check(temp)
            RecoveryPathAnchor.check(File(temp,"shm"))
            require(Files.isDirectory(temp.toPath(),LinkOption.NOFOLLOW_LINKS) &&
                Files.isDirectory(File(temp,"shm").toPath(),LinkOption.NOFOLLOW_LINKS))
            require(!temp.toPath().startsWith(stage.parentFile!!.toPath()) &&
                !stage.parentFile!!.toPath().startsWith(temp.toPath())){"R540_STABLE_TEMP_OVERLAP"}
            val preparation=R540PathStableGeneration.begin(stage,owner,arch,baselineVerified)
            try{
                require(preparation.root==root)
                RecoveryPathAnchor.check(File(root,".l2s"))
                require(Files.isDirectory(File(root,".l2s").toPath(),LinkOption.NOFOLLOW_LINKS))
                return R540PathStableInstallSession(preparation,native,temp,runner)
            }catch(e:Throwable){preparation.close();throw e}
        }

        private fun runProcess(builder:ProcessBuilder,seconds:Long):Result{
            val process=builder.start()
            val output=ByteArrayOutputStream()
            val error=AtomicReference<Throwable?>(null)
            val reader=Thread{
                try{
                    process.inputStream.use{stream->
                        val buffer=ByteArray(8192)
                        while(true){
                            val n=stream.read(buffer)
                            if(n<0)break
                            synchronized(output){
                                output.write(buffer,0,n)
                                if(output.size()>262144){
                                    val bytes=output.toByteArray()
                                    output.reset()
                                    output.write(bytes,bytes.size-131072,131072)
                                }
                            }
                        }
                    }
                }catch(e:Throwable){error.set(e)}
            }.apply{isDaemon=true;start()}
            try{
                process.outputStream.close()
                val done=process.waitFor(seconds,TimeUnit.SECONDS)
                if(!done){
                    process.destroyForcibly()
                    check(process.waitFor(10,TimeUnit.SECONDS)){"R540_STABLE_PROCESS_STILL_RUNNING"}
                }
                reader.join(10000)
                check(!reader.isAlive){"R540_STABLE_OUTPUT_NOT_DRAINED"}
                error.get()?.let{throw IllegalStateException("R540_STABLE_OUTPUT_FAILED",it)}
                return Result(if(done)process.exitValue() else 124,synchronized(output){output.toString("UTF-8")})
            }finally{
                if(process.isAlive){
                    process.destroyForcibly()
                    process.waitFor(10,TimeUnit.SECONDS)
                }
                process.inputStream.close()
            }
        }
    }
}
