package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import org.json.JSONObject

/** A single bounded codec for existing generation records. The changed-path list
 * is audit evidence; never discard it or rewrite existing sealed generations. */
internal object R420GenerationRecord {
    const val MAX_BYTES = 32L * 1024 * 1024
    private val previousName = Regex("""\.v3-previous-[0-9a-f-]{36}""")
    private val sha = Regex("[a-f0-9]{64}")
    private val owner = Regex("[A-Z0-9_:-]{1,100}")

    data class Header(val module:String,val previous:String,val previousDigest:String)

    fun read(file:File):Header {
        RecoveryPathAnchor.check(file)
        require(Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS)){
            "GENERATION_RECORD: kayıt normal dosya değil; geri alma korunuyor."
        }
        val size=file.length()
        require(size in 1..MAX_BYTES){
            "GENERATION_RECORD: latest.json boyutu $size bayt; sınır $MAX_BYTES bayt. Kayıt ve yedekler korundu."
        }
        // Bound the actual read as well as the initial file size. No unbounded readText().
        val bytes=file.inputStream().use{input->
            val output=java.io.ByteArrayOutputStream(minOf(size,1024L*1024).toInt())
            val buffer=ByteArray(65536);var total=0L
            while(true){
                val n=input.read(buffer);if(n<0)break
                total+=n;require(total<=MAX_BYTES){"GENERATION_RECORD: okuma boyutu sınırı aşıldı"}
                output.write(buffer,0,n)
            }
            require(total==size){"GENERATION_RECORD: kayıt okuma sırasında değişti"}
            output.toByteArray()
        }
        return decode(JSONObject(bytes.toString(Charsets.UTF_8)))
    }

    private fun decode(j:JSONObject):Header {
        require(j.getInt("schema")==1){"GENERATION_RECORD: geçersiz şema"}
        val result=Header(j.getString("module"),j.getString("previous"),j.getString("previousDigest"))
        require(owner.matches(result.module) && previousName.matches(result.previous) &&
            sha.matches(result.previousDigest)){"GENERATION_RECORD: geçersiz sahiplik/geri alma kimliği"}
        require(j.getJSONArray("changed").length()<=500000){"GENERATION_RECORD: değişiklik envanteri sınırı"}
        return result
    }

    fun write(file:File,record:JSONObject) {
        RecoveryPathAnchor.check(file)
        decode(record)
        val bytes=record.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size.toLong() in 1..MAX_BYTES){"GENERATION_RECORD: yeni kayıt boyutu sınırı; aktif ortam korunuyor"}
        file.writeBytes(bytes)
    }
}
