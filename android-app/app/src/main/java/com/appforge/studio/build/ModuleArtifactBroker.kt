package com.appforge.studio.build

import java.io.File
import java.net.*
import java.nio.file.*
import kotlinx.coroutines.*

/** Pinned archive requests contain no host paths. The native cache survives staging rollback. */
internal class ModuleArtifactBroker(private val workspace:File,private val cache:File,private val module:OfflineModuleId,private val operation:String,private val progress:(ModuleProgress)->Unit,private val open:(URL)->HttpURLConnection={RedirectConnection(it)},private val stopRequested:()->Boolean={false},private val sharedPinnedCache:File?=null) {
    @Volatile var transferring=false;private set
    @Volatile var networkBlocked=false;private set
    companion object {
        internal fun allowed(url:URL):Boolean {
            if(url.protocol!="https" || url.userInfo!=null || url.ref!=null || url.query!=null || url.port !in setOf(-1,443))return false
            return when(url.host.lowercase()) {
                "dl.google.com"->url.path.startsWith("/android/repository/")
                // Snapshot URLs are provenance only; no live request is permitted.
                "packages.appforgecloud.com"->Regex("/v9/objects/sha256/([a-f0-9]{2})/([a-f0-9]{64})").matchEntire(url.path)?.let{it.groupValues[2].startsWith(it.groupValues[1])}==true
                "nodejs.org"->url.path.startsWith("/dist/")
                "services.gradle.org","downloads.gradle.org"->url.path.startsWith("/distributions/")
                "github.com"->listOf("/adoptium/temurin17-binaries/releases/download/","/Commit451/android-arm-build-tools/releases/download/","/gradle/gradle-distributions/releases/download/").any{url.path.startsWith(it)}
                else->false
            }
        }
        private fun redirectAllowed(url:URL)=allowed(url) || url.protocol=="https" && url.userInfo==null && url.ref==null && url.port in setOf(-1,443) && url.host=="release-assets.githubusercontent.com"
        internal class RedirectConnection(address:URL,private val opener:(URL)->HttpURLConnection={DownloadNetwork.open(it)}):HttpURLConnection(address) {
            private var actual:HttpURLConnection?=null
            private fun response():HttpURLConnection {
                actual?.let{return it}
                var destination=url
                repeat(8) {
                    require(if(it==0)allowed(destination) else redirectAllowed(destination)){"Arşiv yönlendirme kaynağı izinli değil."}
                    val connection=opener(destination)
                    connection.instanceFollowRedirects=false;connection.connectTimeout=connectTimeout;connection.readTimeout=readTimeout
                    requestProperties.forEach{(key,values)->values.forEach{connection.addRequestProperty(key,it)}}
                    val status=connection.responseCode
                    if(status in setOf(301,302,303,307,308)) {
                        val location=connection.getHeaderField("Location")?:error("Yönlendirme konumu yok")
                        destination=URL(destination,location);connection.disconnect();DownloadNetwork.release(connection)
                    } else {actual=connection;return connection}
                }
                error("Arşiv yönlendirme sınırı")
            }
            override fun getResponseCode()=response().responseCode
            override fun getHeaderField(name:String?)=response().getHeaderField(name)
            override fun getContentLengthLong()=response().contentLengthLong
            override fun getInputStream()=response().inputStream
            override fun connect(){response()}
            override fun disconnect(){actual?.let{it.disconnect();DownloadNetwork.release(it)}}
            override fun usingProxy()=actual?.usingProxy()?:false
        }
    }
    suspend fun serve() {
        val directory=File(workspace,"native-downloads");require(directory.canonicalFile.toPath().startsWith(workspace.canonicalFile.toPath()));directory.mkdirs()
        while(currentCoroutineContext().isActive) {
            for(request in directory.listFiles().orEmpty().filter{it.name.matches(Regex("[a-f0-9]{64}\\.request"))}) {
                currentCoroutineContext().ensureActive()
                require(!Files.isSymbolicLink(request.toPath()) && request.length()<=4096)
                val id=request.name.removeSuffix(".request")
                try {
                    val fields=request.readText().trimEnd('\n').split('\t');require(fields.size in 2..3)
                    val url=URL(fields[0]);require(allowed(url));val sha=fields[1];require(sha.matches(Regex("[a-f0-9]{64}")))
                    transferring=true
                    val component=url.path.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._+-]"),"_").take(150)
                    progress(ModuleProgress(module,operation,ModulePhase.VERIFYING,detail="Yerel arşiv doğrulanıyor • $component"))
                    val job=currentCoroutineContext()[Job]!!
                    val isR2=url.host=="packages.appforgecloud.com"
                    // A common transport object is not install authorization. Validate R2 request before store creation.
                    if(isR2)require(url.toString()==V9SignedR2CandidateDownload.urlForSha(sha) && fields.size==3 && fields[2].toLong() in 1..V9R2ObjectTransfer.MAX_BYTES)
                    val target=R75HostBrokerArchives.target(sharedPinnedCache,sha,isR2) ?: if(!isR2 && sharedPinnedCache!=null)
                        R70SharedArchives.objectFile(sharedPinnedCache,sha)
                    else File(cache,"$sha.archive")
                    if(isR2) {
                        require(url.toString()==V9SignedR2CandidateDownload.urlForSha(sha) && fields.size==3)
                        val expectedBytes=fields[2].toLong()
                        val hit=VerifiedArtifactCache.reuse(target,sha,expectedBytes,V9R2ObjectTransfer.MAX_BYTES)
                        var gets=0L;var received=0L
                        V9R2ObjectTransfer.quarantineDamaged(target,sha,expectedBytes,true)
                        V9R2ObjectTransfer.download(target,sha,expectedBytes,canceled={!job.isActive || stopRequested()},open={url->MeasuredDownloadConnection(open(url),onResponse={gets++}){received+=it}},
                            progress={done,total->progress(ModuleProgress(module,operation,if(hit)ModulePhase.PREPARING else ModulePhase.DOWNLOADING,done,total,
                                detail=if(hit)"ÖNBELLEKTEN KULLANILDI ✓ • Ağdan 0 bayt" else "R2 • $component • SHA-256 doğrulaması bekleniyor",
                                networkGetCount=gets,networkBytes=received,cacheHit=hit))})
                    } else VerifiedModuleDownload.download(url.toString(),sha,target,module,operation,canceled={!job.isActive || stopRequested()},open=open,progress={progress(it.copy(detail="Doğrulanmış native aktarım • $component • "+it.detail))},maxBytes=2L*1024*1024*1024,expectedBytes=fields.getOrNull(2)?.toLong())
                    job.ensureActive();require(directory.usableSpace>target.length()+64L*1024*1024){"Arşiv aktarımı için boş alan yetersiz."}
                    val result=File(directory,"$id.archive");require(!Files.isSymbolicLink(result.toPath()))
                    val part=File(directory,"$id.archive.part");require(!Files.isSymbolicLink(part.toPath()))
                    target.inputStream().use{input->java.io.FileOutputStream(part).use{output->val buffer=ByteArray(65536);while(true){job.ensureActive();val n=input.read(buffer);if(n<0)break;output.write(buffer,0,n)};output.fd.sync()}}
                    require(VerifiedModuleDownload.sha(part)==sha)
                    Files.move(part.toPath(),result.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
                    progress(ModuleProgress(module,operation,ModulePhase.PREPARING,detail="Doğrulanmış native arşiv • $component • aktarım bitti; kurulum sürüyor."))
                    val done=File(directory,"$id.ok");require(!Files.isSymbolicLink(done.toPath()));done.writeText("SHA256_VERIFIED")
                }catch(e:CancellationException){
                    if(!currentCoroutineContext().isActive || (!stopRequested() && e !is DownloadNetwork.PolicyBlocked))throw e
                    if(e is DownloadNetwork.PolicyBlocked){networkBlocked=true;progress(ModuleProgress(module,operation,ModulePhase.WAITING_CONNECTION,errorCode="NETWORK_POLICY",detail="Ağ politikası bekleniyor; kısmi dosya korunur."))}
                    // Abort only the archive acquisition. The shell receives a normal failure and unwinds itself.
                    val error=File(directory,"$id.error");require(!Files.isSymbolicLink(error.toPath()))
                    error.writeText("Arşiv aktarımı kullanıcı tarafından durduruldu; kısmi dosya korunur.")
                }
                catch(e:Exception){val error=File(directory,"$id.error");require(!Files.isSymbolicLink(error.toPath()));error.writeText("Doğrulanmış arşiv aktarılamadı: "+(e.message?:e.javaClass.simpleName).take(200))}
                finally{transferring=false;Files.deleteIfExists(request.toPath())}
            }
            delay(100)
        }
    }
}
