// The Windows JDK's jni_md.h, so a Linux JDK's jni.h can be used to build for Windows.
#pragma once
#define JNIEXPORT __declspec(dllexport)
#define JNIIMPORT __declspec(dllimport)
#define JNICALL __stdcall
typedef int jint;
typedef long long jlong;
typedef signed char jbyte;
