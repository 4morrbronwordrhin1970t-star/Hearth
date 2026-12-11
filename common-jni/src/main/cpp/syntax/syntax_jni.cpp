#include "syntax_model.h"
#include <jni.h>
#include <exception>
namespace {
std::string bytes(JNIEnv* env,jbyteArray a,size_t max){
    if(!a)throw std::invalid_argument("Missing UDPipe input");
    const auto n=env->GetArrayLength(a);
    if(n<1 || static_cast<size_t>(n)>max)throw std::invalid_argument("UDPipe input exceeds limit");
    std::string out(static_cast<size_t>(n),'\0');
    env->GetByteArrayRegion(a,0,n,reinterpret_cast<jbyte*>(out.data()));
    if(env->ExceptionCheck())throw std::runtime_error("Cannot read UDPipe input");
    return out;
}
void fail(JNIEnv* env,const char* message){
    if(env->ExceptionCheck())return;
    const std::string text(message);
    auto data=env->NewByteArray(static_cast<jsize>(text.size()));
    if(!data)return;
    env->SetByteArrayRegion(data,0,static_cast<jsize>(text.size()),reinterpret_cast<const jbyte*>(text.data()));
    if(env->ExceptionCheck())return;
    auto str=env->FindClass("java/lang/String");
    if(!str)return;
    auto ctor=env->GetMethodID(str,"<init>","([BLjava/lang/String;)V");
    if(!ctor)return;
    auto encoding=env->NewStringUTF("UTF-8");
    if(!encoding)return;
    auto description=env->NewObject(str,ctor,data,encoding);
    if(!description)return;
    auto ex=env->FindClass("java/lang/IllegalStateException");
    if(!ex)return;
    auto excCtor=env->GetMethodID(ex,"<init>","(Ljava/lang/String;)V");
    if(!excCtor)return;
    auto exception=static_cast<jthrowable>(env->NewObject(ex,excCtor,description));
    if(exception)env->Throw(exception);
}
}
extern "C" JNIEXPORT jint JNICALL Java_com_sal7one_common_1jni_syntax_UdpipeNative_protocolVersion(JNIEnv*,jobject){return 1;}
extern "C" JNIEXPORT jbyteArray JNICALL Java_com_sal7one_common_1jni_syntax_UdpipeNative_analyze(JNIEnv* env,jobject,jbyteArray path,jbyteArray text){
    try{
        const auto result=hearth::syntax::analyze(bytes(env,path,8192),bytes(env,text,4096));
        auto out=env->NewByteArray(static_cast<jsize>(result.size()));
        if(out)env->SetByteArrayRegion(out,0,static_cast<jsize>(result.size()),reinterpret_cast<const jbyte*>(result.data()));
        return out;
    }catch(const std::exception& e){fail(env,e.what());return nullptr;}
    catch(...){fail(env,"Unknown UDPipe native error");return nullptr;}
}

