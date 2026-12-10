package com.appforge.studio.build

import com.appforge.studio.security.V9ReleaseSignatureVerifier
import org.json.JSONObject
import java.security.MessageDigest

/** Separate, strictly scoped NDK30 extension. No change to legacy V9 policy.
 * The same pinned release signer must authorize the exact extension bytes.
 * This verifier is not yet connected to an installer or active selection.
 */
internal object R543Ndk30Admission {
    const val SEQUENCE=2026121001L
    const val NDK_SHA="753611f410d002cfcd3f3dc2ef49aad532089d3180b436c060a90bf0fcb64df2"
    const val NDK_BYTES=738633529L
    internal val llvm=mapOf(
        "062cc8ce33ac7843e2f2003e81cbd910b15d253b1945120f213ab2b5a9c4ce8d" to 173210L,
        "541f4219ebe67121bc27d73a080d3edf3e941cd2a9d285bbac259757f3b55e11" to 800352L,
        "b109f02d127e51a8a02a208984eadff5533bf7990e480e208cf71804a7e78384" to 13619016L,
        "0e168b04880555f98dfdecb7f1c2b8902273af27c9c18de5cab11433ed513caa" to 8020426L,
        "2bc992694becabaae59598eaaae5f3a88235b800606eeecb915da0cf4de3632e" to 29617544L,
        "15ec5a962446f904076c18b2d0b9f7fd3439f21248e4c30a12e00d34f37062cf" to 1516864L,
        "ef774ba71917b8380320b5f79497646d50a3e1512bb73d13cbff38b15b82ea5d" to 1306198L
    )
    internal val ubuntu=mapOf(
        "cdf9ff601244e64482584d9d9b98aa54a573c081ab5956227c737307196c1ce3" to 40970L,
        "cf642fec16d86517e0e715520c3a7cdaee650e7ae8a4993f82d0e1e7a5883efb" to 97526L,
        "5b191f79ad985a9a653dbba45214619f729f9178a9bdf92f7c68db06c50d070b" to 61884L,
        "48f93acf50dcf237a8d58ce366730a28438ce52d3f06d7a2a88b51261dd791f7" to 10806898L,
        "2f58fd7de725efd0dbebe9d4442049fdacd7c2e8242f4288a13a688d50507245" to 125976L,
        "f84a05ac45a6884109b6527e911081a38263b89e042fc94a338cf975f61a330c" to 750976L,
        "a80d5bb7f41abae8cf3bd822672f732bd91eef8f2fabdadec3beab02acd1ca01" to 735876L,
        "e55ab3b4fb7b6edc4a628e28ec13f8780b08abe427d33ae148f030d8586d0e9a" to 61898L
    )
    private fun sha(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString(""){"%02x".format(it.toInt() and 255)}
    data class Plan(val sequence:Long,val packages:Map<String,Long>)
    fun verify(base:ByteArray,baseSignature:ByteArray,extension:ByteArray,
        signature:ByteArray,persistedFloor:Long):Plan {
        V9ReleaseCandidatePolicy.requireProductionDisabled()
        val original=V9ReleaseCandidatePolicy.verify(base,baseSignature,2026101801L)
        V9ReleaseSignatureVerifier.verifyPinned(extension,signature)
        V9ReleaseSignatureVerifier.requireNoRollback(persistedFloor,SEQUENCE)
        return reviewVerified(original,sha(base),extension)
    }
    // Only callable after signature checks by verify(); internal for negative tests.
    internal fun reviewVerified(original:V9ReleaseCandidatePolicy.VerifiedCandidate,baseSha:String,
        extension:ByteArray):Plan {
        require(original.sequence==2026101801L && baseSha.matches(Regex("[a-f0-9]{64}")))
        require(extension.size in 1..32768)
        val text=extension.toString(Charsets.UTF_8)
        require(text.toByteArray(Charsets.UTF_8).contentEquals(extension))
        val obj=JSONObject(text)
        require(obj.keys().asSequence().toSet()==setOf("schema","channel","sequence","baseManifestSha256","baseSequence","module","ndkSha256","ndkBytes","objects","activation"))
        require(obj.getString("schema")=="appforge.ndk30.extension.v1" &&
            obj.getString("channel")=="candidate" && obj.getString("module")=="RUST_ANDROID_NDK" &&
            obj.get("sequence") is Number && obj.getLong("sequence")==SEQUENCE &&
            obj.get("baseSequence") is Number && obj.getLong("baseSequence")==original.sequence &&
            obj.getString("baseManifestSha256")==baseSha &&
            obj.getString("ndkSha256")==NDK_SHA && obj.get("ndkBytes") is Number &&
            obj.getLong("ndkBytes")==NDK_BYTES && obj.getString("activation")=="NO")
        for((hash,size) in ubuntu) {
            val key="objects/sha256/"+hash.substring(0,2)+"/"+hash
            val record=requireNotNull(original.objects[key])
            require(record.sha256==hash && record.bytes==size && record.kind=="deb")
        }
        val rows=obj.getJSONArray("objects")
        require(rows.length()==llvm.size)
        val actual=linkedMapOf<String,Long>()
        for(i in 0 until rows.length()) {
            val row=rows.getJSONObject(i)
            require(row.keys().asSequence().toSet()==setOf("sha256","bytes","kind","key"))
            val hash=row.getString("sha256")
            require(hash in llvm && row.get("bytes") is Number && row.getLong("bytes")==llvm[hash] &&
                row.getString("kind")=="deb" && row.getString("key")=="objects/sha256/"+hash.substring(0,2)+"/"+hash)
            require(actual.put(hash,row.getLong("bytes"))==null)
        }
        require(actual==llvm)
        return Plan(SEQUENCE,llvm+ubuntu)
    }
}
