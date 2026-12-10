package com.appforge.studio.build

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class R543Ndk30AdmissionTest {
    private val baseSha="a".repeat(64)
    private fun key(sha:String)="objects/sha256/"+sha.substring(0,2)+"/"+sha
    private fun base()=V9ReleaseCandidatePolicy.VerifiedCandidate(2026101801L,
        R543Ndk30Admission.ubuntu.map{(sha,size)->key(sha) to V9ReleaseCandidatePolicy.ObjectRecord(sha,size,"deb")}.toMap())
    private fun extension():JSONObject=JSONObject().put("schema","appforge.ndk30.extension.v1")
        .put("channel","candidate").put("sequence",R543Ndk30Admission.SEQUENCE)
        .put("baseManifestSha256",baseSha).put("baseSequence",2026101801L)
        .put("module","RUST_ANDROID_NDK").put("ndkSha256",R543Ndk30Admission.NDK_SHA)
        .put("ndkBytes",R543Ndk30Admission.NDK_BYTES).put("activation","NO")
        .put("objects",JSONArray().apply{
            R543Ndk30Admission.llvm.forEach{(sha,size)->put(JSONObject().put("sha256",sha)
                .put("bytes",size).put("kind","deb").put("key",key(sha)))}
        })
    private fun review(obj:JSONObject,original:V9ReleaseCandidatePolicy.VerifiedCandidate=base())=
        R543Ndk30Admission.reviewVerified(original,baseSha,obj.toString().toByteArray())
    @Test fun exactExtensionRequiresAll15Pins(){
        assertEquals(15,review(extension()).packages.size)
    }
    @Test fun rejectsWrongBaseAndActivation(){
        assertThrows(IllegalArgumentException::class.java){review(extension().put("baseManifestSha256","b".repeat(64)))}
        assertThrows(IllegalArgumentException::class.java){review(extension().put("activation","YES"))}
    }
    @Test fun rejectsMissingBaseObject(){
        assertThrows(IllegalArgumentException::class.java){review(extension(),base().copy(objects=emptyMap()))}
    }
    @Test fun rejectsChangedSizeAndDuplicate(){
        val wrong=extension()
        wrong.getJSONArray("objects").getJSONObject(0).put("bytes",1L)
        assertThrows(IllegalArgumentException::class.java){review(wrong)}
        val dup=extension()
        val rows=dup.getJSONArray("objects")
        rows.put(1,rows.getJSONObject(0))
        assertThrows(IllegalArgumentException::class.java){review(dup)}
    }
    @Test fun rejectsUnsignedInputs(){
        assertThrows(Exception::class.java){
            R543Ndk30Admission.verify(byteArrayOf(1),ByteArray(64),extension().toString().toByteArray(),ByteArray(64),0)
        }
    }
}
