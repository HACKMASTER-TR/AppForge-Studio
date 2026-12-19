#include <jni.h>
#include <stdint.h>
#include <stddef.h>

extern int32_t r605b_scan(const uint8_t*, size_t, uint32_t, uint8_t*, size_t);
extern void r605b_reset(void);
extern void r605b_cancel(void);

JNIEXPORT jstring JNICALL Java_com_appforge_studio_build_R605BRust_nativeInventory(
    JNIEnv* env, jobject self, jbyteArray path, jint workers) {
    (void)self;
    if (!path || (workers != 1 && workers != 2 && workers != 4 && workers != 8))
        return (*env)->NewStringUTF(env, "ERROR");
    jsize len=(*env)->GetArrayLength(env,path);
    if (len<=0 || len>4096) return (*env)->NewStringUTF(env,"ERROR");
    uint8_t input[4096], output[160];
    (*env)->GetByteArrayRegion(env,path,0,len,(jbyte*)input);
    if ((*env)->ExceptionCheck(env)) return NULL;
    if (r605b_scan(input,(size_t)len,(uint32_t)workers,output,sizeof(output))!=0)
        return (*env)->NewStringUTF(env,"ERROR");
    return (*env)->NewStringUTF(env,(const char*)output);
}
JNIEXPORT void JNICALL Java_com_appforge_studio_build_R605BRust_nativeReset(JNIEnv* env,jobject self) {
    (void)env;(void)self;r605b_reset();
}
JNIEXPORT void JNICALL Java_com_appforge_studio_build_R605BRust_nativeCancel(JNIEnv* env,jobject self) {
    (void)env;(void)self;r605b_cancel();
}

extern uint8_t* r605c_scan_wire(const uint8_t*,size_t,uint32_t,size_t*);
extern void r605c_release_wire(uint8_t*,size_t);
JNIEXPORT jbyteArray JNICALL Java_com_appforge_studio_build_R605BRust_nativeInventoryWire(
    JNIEnv* env,jobject self,jbyteArray path,jint workers) {
    (void)self;
    if (!path || (workers!=1 && workers!=2 && workers!=4 && workers!=8)) return NULL;
    jsize len=(*env)->GetArrayLength(env,path);
    if (len<=0 || len>4096) return NULL;
    uint8_t input[4096];
    (*env)->GetByteArrayRegion(env,path,0,len,(jbyte*)input);
    if ((*env)->ExceptionCheck(env)) return NULL;
    size_t bytes=0;
    uint8_t* data=r605c_scan_wire(input,(size_t)len,(uint32_t)workers,&bytes);
    if (!data) return NULL;
    jbyteArray result=NULL;
    if (bytes>=8 && bytes<=64u*1024u*1024u) {
        result=(*env)->NewByteArray(env,(jsize)bytes);
        if (result) (*env)->SetByteArrayRegion(env,result,0,(jsize)bytes,(const jbyte*)data);
    }
    r605c_release_wire(data,bytes);
    return result;
}

// Borrow the bounded Rust output only during the synchronous decoder call.
// Do not return a native pointer to the caller. Release even on Java exceptions.
JNIEXPORT jboolean JNICALL Java_com_appforge_studio_build_R605BRust_nativeVisit(
    JNIEnv* env,jobject self,jbyteArray path,jint workers,jobject sink) {
    (void)self;
    if (!sink || !path || (workers!=1 && workers!=2 && workers!=4)) return JNI_FALSE;
    jsize len=(*env)->GetArrayLength(env,path);
    if (len<=0 || len>4096) return JNI_FALSE;
    jclass cls=(*env)->GetObjectClass(env,sink);
    if (!cls) return JNI_FALSE;
    jmethodID accept=(*env)->GetMethodID(env,cls,"accept","(Ljava/lang/Object;)V");
    if (!accept) return JNI_FALSE;
    uint8_t input[4096];
    (*env)->GetByteArrayRegion(env,path,0,len,(jbyte*)input);
    if ((*env)->ExceptionCheck(env)) return JNI_FALSE;
    size_t bytes=0;
    uint8_t* data=r605c_scan_wire(input,(size_t)len,(uint32_t)workers,&bytes);
    if (!data) return JNI_FALSE;
    jboolean ok=JNI_FALSE;
    if (bytes>=20 && bytes<=64u*1024u*1024u) {
        jobject buf=(*env)->NewDirectByteBuffer(env,data,(jlong)bytes);
        if (buf && !(*env)->ExceptionCheck(env)) {
            (*env)->CallVoidMethod(env,sink,accept,buf);
            ok=!(*env)->ExceptionCheck(env);
        }
    }
    r605c_release_wire(data,bytes);
    return ok;
}
