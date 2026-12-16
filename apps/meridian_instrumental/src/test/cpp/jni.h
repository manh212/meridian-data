#pragma once
#include <cstdint>
#include <vector>
#include <algorithm>
#define JNIEXPORT
#define JNICALL
#define JNI_TRUE true
#define JNI_FALSE false
#define JNI_ABORT 0
using jboolean=bool; using jshort=int16_t;using jint=int32_t; using jclass=void*;using jlong=int64_t;using jdouble=double;using jfloat=float;using jsize=int;using jstring=const char*;using jshortArray=std::vector<jshort>*;using jintArray=std::vector<jint>*;
struct JNIEnv{
template<class T>int GetArrayLength(T* a){return a->size();}
void GetShortArrayRegion(jshortArray a,int f,int n,jshort* o){std::copy_n(a->data()+f,n,o);}
jshort* GetShortArrayElements(jshortArray a,void*){return a->data();}
jint* GetIntArrayElements(jintArray a,void*){return a->data();}
void ReleaseShortArrayElements(jshortArray,jshort*,int){}
void ReleaseIntArrayElements(jintArray,jint*,int){}
const char* GetStringUTFChars(jstring s,void*){return s;}
void ReleaseStringUTFChars(jstring,const char*){}
};
