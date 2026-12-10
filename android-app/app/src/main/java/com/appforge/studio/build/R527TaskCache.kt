package com.appforge.studio.build

import java.io.*
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Optional local Gradle task-output cache, never a dependency seed or release authority.
 * One last-successful slot per eligible engine. Guest sees only a disposable copy.
 * Exact source scope is intentional for the first candidate; changed-source incremental
 * cache reuse is not enabled until separate acceptance. */
internal object R527TaskCache {
    internal const val LIMIT = 64L * 1024 * 1024
    private const val MAX_ENTRIES = 512
    private const val MAGIC = "APPFORGE-R527-1"
    private val key = Regex("[a-f0-9]{32,64}")
    private val sha = Regex("[a-f0-9]{64}")
    private val nofollow = LinkOption.NOFOLLOW_LINKS
    val engines = setOf("expo","node-web","python-android","android-gradle","android-ndk")

    data class Session(val slot: File, val scope: String, val directory: File)
    private fun transfer(input: InputStream, output: OutputStream, length: Long,
                         buffer: ByteArray, canceled: () -> Unit): String {
        val digest = MessageDigest.getInstance("SHA-256")
        var left = length
        while (left > 0) {
            canceled()
            val n = input.read(buffer,0,minOf(left,buffer.size.toLong()).toInt())
            require(n > 0) { "R527_CACHE_TRUNCATED" }
            output.write(buffer,0,n)
            digest.update(buffer,0,n)
            left -= n
        }
        return R525Digest.hex(digest.digest())
    }

    internal fun restore(session: Session, canceled: () -> Unit = {}): String {
        RecoveryPathAnchor.check(session.directory)
        require(session.directory.isDirectory && session.directory.listFiles()?.isEmpty() == true)
        RecoveryPathAnchor.check(session.slot)
        require(sha.matches(session.scope))
        if (!Files.exists(session.slot.toPath(),nofollow)) return "MISS"
        val created = mutableListOf<File>()
        return try {
            require(Files.isRegularFile(session.slot.toPath(),nofollow))
            require(session.slot.length() in 1..(LIMIT+128*1024))
            DataInputStream(BufferedInputStream(Files.newInputStream(session.slot.toPath(),nofollow))).use { input ->
                require(input.readUTF()==MAGIC)
                if(input.readUTF()!=session.scope) return "SCOPE_MISS"
                val count=input.readInt()
                require(count in 1..MAX_ENTRIES)
                val buffer=ByteArray(128*1024)
                val seen=hashSetOf<String>()
                var total=0L
                repeat(count) {
                    canceled()
                    val name=input.readUTF()
                    val expected=input.readUTF()
                    val length=input.readLong()
                    require(key.matches(name) && seen.add(name) && sha.matches(expected))
                    require(length in 1..(LIMIT-total))
                    val file=File(session.directory,name)
                    RecoveryPathAnchor.check(file)
                    require(!Files.exists(file.toPath(),nofollow))
                    require(session.directory.usableSpace > length+32L*1024*1024)
                    Files.newOutputStream(file.toPath(),java.nio.file.StandardOpenOption.CREATE_NEW,
                        java.nio.file.StandardOpenOption.WRITE).use { output ->
                        created.add(file)
                        require(transfer(input,output,length,buffer,canceled)==expected)
                    }
                    total+=length
                }
                require(input.read()==-1)
                "HIT FILES=$count BYTES=$total"
            }
        } catch (e: Exception) {
            created.forEach { Files.deleteIfExists(it.toPath()) }
            if(e is java.util.concurrent.CancellationException)throw e
            canceled()
            "INVALID"
        }
    }

    /** Only after normal Gradle output verification AND packed original postcheck. */
    internal fun publish(session: Session, canceled: () -> Unit = {}): String {
        RecoveryPathAnchor.check(session.directory)
        RecoveryPathAnchor.check(session.slot)
        require(sha.matches(session.scope))
        val candidates=requireNotNull(session.directory.listFiles())
        require(candidates.size <= 4096)
        val selected=mutableListOf<File>()
        var total=0L
        for (f in candidates.sortedByDescending { it.lastModified() }) {
            canceled()
            if (!key.matches(f.name) || !Files.isRegularFile(f.toPath(),nofollow)) continue
            if(selected.size>=MAX_ENTRIES) break
            val n=f.length()
            if(n !in 1..(LIMIT-total))continue
            selected.add(f)
            total+=n
        }
        if(selected.isEmpty())return "EMPTY"
        val parent=requireNotNull(session.slot.parentFile)
        require(parent.isDirectory || parent.mkdirs())
        RecoveryPathAnchor.check(parent)
        require(parent.usableSpace>total+32L*1024*1024)
        return RuntimeMutationLock.acquire(parent).use {
        val temp=File(parent,"."+session.slot.name+".part")
        RecoveryPathAnchor.check(temp)
        if(Files.exists(temp.toPath(),nofollow)) {
            require(Files.isRegularFile(temp.toPath(),nofollow))
            Files.delete(temp.toPath())
        }
        try {
            val hasher=R525Digest.FileHasher()
            val buffer=ByteArray(128*1024)
            require(temp.createNewFile())
            FileOutputStream(temp).use { raw ->
                DataOutputStream(BufferedOutputStream(raw)).use { out ->
                    out.writeUTF(MAGIC);out.writeUTF(session.scope);out.writeInt(selected.size)
                    var written=0L
                    for(f in selected) {
                        canceled()
                        RecoveryPathAnchor.check(f)
                        require(Files.isRegularFile(f.toPath(),nofollow))
                        val n=f.length()
                        require(n in 1..(LIMIT-written))
                        written+=n
                        val digest=hasher.sha(f,canceled)
                        out.writeUTF(f.name);out.writeUTF(digest);out.writeLong(n)
                        BufferedInputStream(Files.newInputStream(f.toPath(),nofollow),128*1024).use { input ->
                            require(transfer(input,out,n,buffer,canceled)==digest && input.read()==-1)
                        }
                    }
                    out.flush();raw.fd.sync()
                }
            }
            require(temp.length() in 1..(LIMIT+128*1024))
            canceled()
            Files.move(temp.toPath(),session.slot.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            "STORED FILES="+selected.size+" BYTES="+total
        } finally { Files.deleteIfExists(temp.toPath()) }
        }
    }

    internal fun prepare(privateRoot: File, workspace: File, engine: String,
                         scope: String, canceled: () -> Unit = {}): Pair<Session,String> {
        require(engine in engines && sha.matches(scope))
        val root=RecoveryPathAnchor.checkedAndroidPath(privateRoot)
        val safeWorkspace=RecoveryPathAnchor.checkedAndroidPath(workspace)
        val directory=File(safeWorkspace,"r527-gradle-cache")
        RecoveryPathAnchor.check(directory)
        require(directory.mkdir())
        val slot=File(root,"r527-task-cache-v1/$engine.bin")
        val session=Session(slot,scope,directory)
        val status=restore(session,canceled)
        File(safeWorkspace,"r527-cache.init.gradle").apply {
            RecoveryPathAnchor.check(this)
            Files.write(toPath(), INIT.toByteArray(Charsets.UTF_8), java.nio.file.StandardOpenOption.CREATE_NEW)
        }
        return session to status
    }

    /** Bounded independent slots for diagnostic candidates; never seed legacy builds. */
    internal fun prepareCandidate(privateRoot:File,workspace:File,engine:String,scope:String,
                                  canceled:()->Unit={}):Pair<Session,String> {
        val root=File(RecoveryPathAnchor.checkedAndroidPath(privateRoot),"r544-candidate-cache-v1")
        RecoveryPathAnchor.check(root)
        return prepare(root,workspace,engine,scope,canceled)
    }

    internal fun prepareNative(privateRoot: File, workspace: File, scope: String,
                               canceled: () -> Unit = {}): Pair<Session,String> {
        require(sha.matches(scope))
        val root=RecoveryPathAnchor.checkedAndroidPath(privateRoot)
        val safeWorkspace=RecoveryPathAnchor.checkedAndroidPath(workspace)
        val directory=File(safeWorkspace,"r528-native-cache")
        RecoveryPathAnchor.check(directory)
        require(directory.mkdir())
        val session=Session(File(root,"r527-task-cache-v1/expo-native.bin"),scope,directory)
        return session to restore(session,canceled)
    }

    /** Independent native-object slot; never shares a legacy Expo cache. */
    internal fun prepareCandidateNative(privateRoot:File,workspace:File,scope:String,
                                        canceled:()->Unit={}):Pair<Session,String> {
        val root=File(RecoveryPathAnchor.checkedAndroidPath(privateRoot),"r544-candidate-cache-v1")
        RecoveryPathAnchor.check(root)
        return prepareNative(root,workspace,scope,canceled)
    }

    internal val INIT = """
        gradle.settingsEvaluated { settings ->
            settings.buildCache.local.directory = new File('/workspace/r527-gradle-cache')
            settings.buildCache.local.enabled = true
            settings.buildCache.local.push = true
            if (settings.buildCache.remote != null) {
                settings.buildCache.remote.enabled = false
                settings.buildCache.remote.push = false
            }
        }
    """.trimIndent()
}
