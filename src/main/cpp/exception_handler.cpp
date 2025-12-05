#include "exception_handler.h"

namespace faiss_jni {

void ExceptionHandler::throwJavaException(JNIEnv* env, const char* exceptionClass,
                                         const std::string& message) {
    jclass clazz = env->FindClass(exceptionClass);
    if (clazz != nullptr) {
        env->ThrowNew(clazz, message.c_str());
        env->DeleteLocalRef(clazz);
    }
}

void ExceptionHandler::throwFaissException(JNIEnv* env, const std::string& message) {
    throwJavaException(env, "io/github/faiss/core/FaissException", message);
}

void ExceptionHandler::throwIndexException(JNIEnv* env, const std::string& message) {
    throwJavaException(env, "io/github/faiss/core/FaissException$IndexException", message);
}

void ExceptionHandler::throwDimensionException(JNIEnv* env, const std::string& message) {
    throwJavaException(env, "io/github/faiss/core/FaissException$DimensionException", message);
}

void ExceptionHandler::throwNotTrainedException(JNIEnv* env, const std::string& message) {
    throwJavaException(env, "io/github/faiss/core/FaissException$NotTrainedException", message);
}

} // namespace faiss_jni
