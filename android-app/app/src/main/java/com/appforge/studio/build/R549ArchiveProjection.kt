package com.appforge.studio.build

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission

/**
 * Fresh unpublished R540 candidate only. Retain exact pinned install archives
 * once in the existing shared store, never expose it as a writable guest bind.
 * The compact representation is sealed with its manifest. Restore independent
 * archive copies only into an already verified disposable build clone.
 * No GC, legacy mutation, hardlinks, production activation or network fallback.
 */
internal object R549ArchiveProjection {
    private const val MARKER=".r549-archive-projection-v1.tsv"
    private const val PREFIX="opt/appforge-device/cache/"
    private const val MAX=2L*1024*1024*1024
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val namePattern=Regex("[A-Za-z0-9_.-]{1,180}")
    internal data class Row(val name:String,val sha:String,val bytes:Long,val mode:String)
    internal data class Report(val files:Int,val logicalBytes:Long)
    private fun central(app:Context)=File(RecoveryPathAnchor.checkedAndroidPath(app.noBackupFilesDir),R70SharedArchives.DIRECTORY)
    private fun mode(file:File)=Files.getPosixFilePermissions(file.toPath(),nf).map{it.name}.sorted().joinToString(",")
    private fun permissions(value:String):Set<PosixFilePermission>{
        val parsed=value.split(',').map{PosixFilePermission.valueOf(it)}.toSet()
        require(parsed.map{it.name}.sorted().joinToString(",")==value)
        return parsed
    }
    private fun validName(name:String)=namePattern.matches(name) && name !in setOf(".","..") &&
        listOf(".zip",".tar.gz",".tar.xz",".tgz").any{name.endsWith(it)}
    private fun file(root:File,name:String):File{
        require(validName(name))
        return File(root,PREFIX+name).also{RecoveryPathAnchor.check(it)}
    }
    private fun source(central:File,row:Row):File{
        // Keep exactly the direct immutable pinned archive namespace; existing
        // legacy retained objects are not candidates for this representation.
        val f=File(central,row.sha+".archive")
        RecoveryPathAnchor.check(f)
        require(VerifiedArtifactCache.matches(f,row.sha,row.bytes,MAX)){"R549_ARCHIVE_SOURCE_INVALID"}
        return f
    }
    private fun encode(rows:List<Row>):String=rows.joinToString("\n",postfix="\n"){
        listOf(it.name,it.sha,it.bytes.toString(),it.mode).joinToString("\t")
    }
    internal fun read(root:File,pins:List<R70SharedArchives.Pin>):List<Row>{
        RecoveryPathAnchor.check(root)
        val marker=File(root,MARKER)
        RecoveryPathAnchor.check(marker)
        if(!Files.exists(marker.toPath(),nf))return emptyList()
        require(Files.isRegularFile(marker.toPath(),nf) && marker.length() in 1..65536)
        val raw=marker.readText(Charsets.UTF_8)
        val byName=pins.associateBy{it.name}
        val rows=raw.lineSequence().filter{it.isNotEmpty()}.map{line->
            val p=line.split('\t');require(p.size==4)
            val row=Row(p[0],p[1],p[2].toLong(),p[3])
            val pin=requireNotNull(byName[row.name])
            require(validName(row.name) && row.sha==pin.sha && row.sha.matches(Regex("[a-f0-9]{64}")) &&
                row.bytes in 1..MAX && (pin.bytes==null || pin.bytes==row.bytes))
            permissions(row.mode)
            row
        }.toList()
        require(rows.isNotEmpty() && rows.size<=64 && rows.map{it.name}==rows.map{it.name}.distinct().sorted() && raw==encode(rows))
        return rows
    }
    private fun checkAbsent(root:File,row:Row){
        val target=file(root,row.name)
        require(!Files.exists(target.toPath(),nf) && target.parentFile!!.isDirectory){"R549_ARCHIVE_PROJECTION_COLLISION"}
    }
    fun compactPreparing(app:Context,root:File,owner:OfflineModuleId,stage:R540MigrationStage,canceled:()->Unit):Report{
        val arch=requireNotNull(com.appforge.studio.terminal.LinuxArchitecture.fromAndroidAbis(android.os.Build.SUPPORTED_ABIS.toList()))
        val generation=R540PathStableGeneration.open(stage.checkedHome(app),owner,arch)
        require(root==generation.root)
        generation.requirePreparing()
        val protected=IsolatedModuleInstallerV3.protectedEvidencePaths(owner).flatMap{rel->
            val witness=File(root,rel).canonicalFile
            require(witness.toPath().startsWith(root.toPath()))
            listOf(rel,witness.relativeTo(root).invariantSeparatorsPath)
        }.toSet()
        return compact(root,central(app),R70SharedArchives.pins(app),protected,canceled)
    }
    internal fun compact(root:File,central:File,pins:List<R70SharedArchives.Pin>,protected:Set<String>,canceled:()->Unit={}):Report{
        RecoveryPathAnchor.check(root);RecoveryPathAnchor.check(central)
        val marker=File(root,MARKER)
        require(!Files.exists(marker.toPath(),nf))
        val rows=ArrayList<Row>()
        for(pin in pins.sortedBy{it.name}){
            canceled()
            if(!validName(pin.name) || PREFIX+pin.name in protected)continue
            val target=file(root,pin.name)
            if(!Files.isRegularFile(target.toPath(),nf))continue
            val size=target.length()
            if(size !in 1..MAX || (pin.bytes!=null && size!=pin.bytes))continue
            val row=Row(pin.name,pin.sha,size,mode(target))
            val shared=File(central,pin.sha+".archive")
            RecoveryPathAnchor.check(shared)
            if(!VerifiedArtifactCache.matches(shared,pin.sha,size,MAX) ||
                !VerifiedArtifactCache.matches(target,pin.sha,size,MAX) ||
                Files.isSameFile(shared.toPath(),target.toPath()))continue
            rows.add(row)
        }
        if(rows.isEmpty())return Report(0,0)
        require(rows.size<=64 && rows.map{it.name}.distinct().size==rows.size)
        // Durable manifest before removing any redundant copy. A crash leaves
        // PREPARING evidence protected, never an executable verified candidate.
        val tmp=Files.createTempFile(root.toPath(),".r549-projection-",".part").toFile()
        try{
            FileOutputStream(tmp).use{it.write(encode(rows).toByteArray(Charsets.UTF_8));it.fd.sync()}
            Files.move(tmp.toPath(),marker.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(root,true)
        }finally{Files.deleteIfExists(tmp.toPath())}
        for(row in rows){
            canceled()
            val shared=source(central,row)
            val target=file(root,row.name)
            require(VerifiedArtifactCache.matches(target,row.sha,row.bytes,MAX) &&
                mode(target)==row.mode && !Files.isSameFile(shared.toPath(),target.toPath()))
            Files.delete(target.toPath())
            RuntimeFileClone.sync(target.parentFile!!,true)
        }
        verify(root,central,pins,canceled)
        return Report(rows.size,rows.sumOf{it.bytes})
    }
    internal fun verify(root:File,central:File,pins:List<R70SharedArchives.Pin>,canceled:()->Unit={},
        objects:R553SharedVerificationSession?=null,counts:R607Counts?=null):List<Row>{
        val rows=read(root,pins)
        for(row in rows){
            canceled();checkAbsent(root,row)
            counts?.archive(row.sha)
            if(objects==null)source(central,row)
            else objects.verify(File(central,row.sha+".archive"),row.sha,row.bytes,"ARCHIVE_RAW",canceled){
                source(central,row)
            }
        }
        return rows
    }
    internal fun trial(app:Context,root:File,canceled:()->Unit,counts:R607Counts,objects:R553SharedVerificationSession?=null){
        verify(root,central(app),R70SharedArchives.pins(app),canceled,objects=objects,counts=counts)
    }
    fun verify(app:Context,root:File,canceled:()->Unit={}){
        verify(root,central(app),R70SharedArchives.pins(app),canceled)
    }
    internal fun verifyInSession(app:Context,root:File,canceled:()->Unit,objects:R553SharedVerificationSession){
        verify(root,central(app),R70SharedArchives.pins(app),canceled,objects)
    }
    internal fun restore(root:File,central:File,pins:List<R70SharedArchives.Pin>,canceled:()->Unit={}):Report{
        return restoreImpl(root,central,pins,canceled,false)
    }
    private fun restoreImpl(root:File,central:File,pins:List<R70SharedArchives.Pin>,canceled:()->Unit,trial:Boolean):Report{
        val rows=if(trial)read(root,pins) else verify(root,central,pins,canceled)
        for(row in rows){
            if(trial)checkAbsent(root,row)
            canceled()
            val target=file(root,row.name)
            require(target.parentFile!!.usableSpace>row.bytes+64L*1024*1024){"R549_ARCHIVE_RESTORE_SPACE"}
            val shared=source(central,row)
            // Scratch only, always independent. Existing clone cleanup handles
            // partial writes and the original compact root stays unchanged.
            RuntimeFileClone.copyScratch(shared.toPath(),target.toPath(),false)
            Files.setPosixFilePermissions(target.toPath(),permissions(row.mode))
            require(!Files.isSameFile(shared.toPath(),target.toPath()) &&
                VerifiedArtifactCache.matches(target,row.sha,row.bytes,MAX) && mode(target)==row.mode)
        }
        return Report(rows.size,rows.sumOf{it.bytes})
    }
    fun restoreDisposable(app:Context,root:File,canceled:()->Unit={}):Report=restoreTrial(app,root,canceled,false)
    internal fun restoreTrial(app:Context,root:File,canceled:()->Unit,trial:Boolean=true):Report{
        val cache=RecoveryPathAnchor.checkedAndroidPath(app.cacheDir)
        RecoveryPathAnchor.check(root)
        require(root.parentFile?.parentFile==cache && root.parentFile!!.name.startsWith("r78b-native-") && root.name=="rootfs")
        return restoreImpl(root,central(app),R70SharedArchives.pins(app),canceled,trial)
    }
}
