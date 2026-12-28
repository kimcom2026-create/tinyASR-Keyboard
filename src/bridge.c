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
