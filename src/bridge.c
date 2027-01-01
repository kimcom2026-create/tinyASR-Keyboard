#include <jni.h>
extern int begin(const char*,int);
extern const jchar* feed(const jshort*,int,int,int*);
extern void cancel(void);
JNIEXPORT jboolean JNICALL Java_io_tiny_voice_Native_start(JNIEnv* e,jobject o,jstring dir,jint lang){
 const char* p=(*e)->GetStringUTFChars(e,dir,0);
 if(!p)return 0;
 int ok=begin(p,lang);(*e)->ReleaseStringUTFChars(e,dir,p);return ok;
}
JNIEXPORT jstring JNICALL Java_io_tiny_voice_Native_step(JNIEnv* e,jobject o,jshortArray data,jint n,jboolean end,jintArray meta){
 jshort samples[2048];jint info[3]={0};
 if(n<0||n>2048||n>(*e)->GetArrayLength(e,data)||(*e)->GetArrayLength(e,meta)<2)return 0;
 if(n)(*e)->GetShortArrayRegion(e,data,0,n,samples);
 const jchar* out=feed(samples,n,end,info);
 if(!out)return 0;
 (*e)->SetIntArrayRegion(e,meta,0,2,info+1);
 return (*e)->NewString(e,out,info[0]);
}
JNIEXPORT void JNICALL Java_io_tiny_voice_Native_close(JNIEnv* e,jobject o){cancel();}
extern const jchar* persian(const jchar*,int,int,const jchar*,int,int,int*);
JNIEXPORT jstring JNICALL Java_io_tiny_voice_Native_correct(JNIEnv* e,jobject o,jstring text,jint flags,jstring rules,jboolean end){
 const jchar* t=(*e)->GetStringChars(e,text,0);
 if(!t)return 0;
 const jchar* r=(*e)->GetStringChars(e,rules,0);
 int len=0;
 const jchar* result=r?persian(t,(*e)->GetStringLength(e,text),flags,r,(*e)->GetStringLength(e,rules),end,&len):0;
 if(r)(*e)->ReleaseStringChars(e,rules,r);
 (*e)->ReleaseStringChars(e,text,t);
 return result?(*e)->NewString(e,result,len):text;
}
extern const jchar* timed(const char*,int,const jshort*,unsigned long,int,int*);
JNIEXPORT jstring JNICALL Java_io_tiny_voice_Native_timed(JNIEnv* e,jobject o,jstring dir,jint lang,jshortArray a,jint n,jboolean end){
 if(n<0||n>(*e)->GetArrayLength(e,a))return 0;
 const char* p=dir?(*e)->GetStringUTFChars(e,dir,0):0;
 if(dir&&!p)return 0;
 jshort* x=(*e)->GetShortArrayElements(e,a,0);
 int len=0;
 const jchar* out=x?timed(p,lang,x,n,end,&len):0;
 if(x)(*e)->ReleaseShortArrayElements(e,a,x,JNI_ABORT);
 if(p)(*e)->ReleaseStringUTFChars(e,dir,p);
 return out?(*e)->NewString(e,out,len):0;
}
extern const jchar* segment(const char*,const jshort*,unsigned long,int*);
JNIEXPORT jstring JNICALL Java_io_tiny_voice_Native_segment(JNIEnv* e,jobject o,jstring spec,jshortArray a){
    const char* p=(*e)->GetStringUTFChars(e,spec,0);
    if(!p)return 0;
    jsize n=(*e)->GetArrayLength(e,a);
    jshort dummy=0;
    jshort* x=n?(*e)->GetShortArrayElements(e,a,0):&dummy;
    int len=0;
    const jchar* out=x?segment(p,x,n,&len):0;
    if(n&&x)(*e)->ReleaseShortArrayElements(e,a,x,JNI_ABORT);
    (*e)->ReleaseStringUTFChars(e,spec,p);
    return out?(*e)->NewString(e,out,len):0;
}
extern const jchar* translate(const char*,const jchar*,unsigned long,int*);
JNIEXPORT jstring JNICALL Java_io_tiny_voice_Native_translate(JNIEnv* e,jobject o,jstring spec,jstring text){
    const char* p=(*e)->GetStringUTFChars(e,spec,0);
    if(!p)return 0;
    const jchar* t=(*e)->GetStringChars(e,text,0);
    int len=0;
    const jchar* result=t?translate(p,t,(*e)->GetStringLength(e,text),&len):0;
    if(t)(*e)->ReleaseStringChars(e,text,t);
    (*e)->ReleaseStringUTFChars(e,spec,p);
    return result?(*e)->NewString(e,result,len):0;
}
