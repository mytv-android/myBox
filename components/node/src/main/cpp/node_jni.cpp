#include <jni.h>
#include <cstdlib>
#include <cstring>
#include "node.h"

// libuv 要求 argv 在连续内存里（对齐 nodejs-mobile 官方 native-gradle 样例）。
extern "C" jint JNICALL
Java_com_github_mytv_box_component_node_NodeJni_start(JNIEnv *env, jclass, jobjectArray arguments) {
    jsize count = env->GetArrayLength(arguments);

    int bytes = 1;
    for (jsize i = 0; i < count; i++) {
        auto value = (jstring) env->GetObjectArrayElement(arguments, i);
        const char *chars = env->GetStringUTFChars(value, nullptr);
        bytes += static_cast<int>(strlen(chars)) + 1;
        env->ReleaseStringUTFChars(value, chars);
        env->DeleteLocalRef(value);
    }

    auto *buffer = static_cast<char *>(calloc(static_cast<size_t>(bytes), sizeof(char)));
    if (buffer == nullptr) return -1;

    char **argv = static_cast<char **>(calloc(static_cast<size_t>(count) + 1, sizeof(char *)));
    if (argv == nullptr) {
        free(buffer);
        return -1;
    }

    char *cursor = buffer;
    for (jsize i = 0; i < count; i++) {
        auto value = (jstring) env->GetObjectArrayElement(arguments, i);
        const char *chars = env->GetStringUTFChars(value, nullptr);
        size_t length = strlen(chars);
        memcpy(cursor, chars, length);
        argv[i] = cursor;
        cursor += length + 1;
        env->ReleaseStringUTFChars(value, chars);
        env->DeleteLocalRef(value);
    }

    jint code = static_cast<jint>(node::Start(static_cast<int>(count), argv));
    free(argv);
    free(buffer);
    return code;
}
