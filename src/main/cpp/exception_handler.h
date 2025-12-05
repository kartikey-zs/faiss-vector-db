#ifndef FAISS_JNI_EXCEPTION_HANDLER_H
#define FAISS_JNI_EXCEPTION_HANDLER_H

#include <jni.h>
#include <string>
#include <stdexcept>

namespace faiss_jni {

/**
 * Exception handling utilities for JNI.
 */
class ExceptionHandler {
public:
    /**
     * Throw a Java exception from C++.
     */
    static void throwJavaException(JNIEnv* env, const char* exceptionClass,
                                   const std::string& message);

    /**
     * Throw FaissException.
     */
    static void throwFaissException(JNIEnv* env, const std::string& message);

    /**
     * Throw IndexException.
     */
    static void throwIndexException(JNIEnv* env, const std::string& message);

    /**
     * Throw DimensionException.
     */
    static void throwDimensionException(JNIEnv* env, const std::string& message);

    /**
     * Throw NotTrainedException.
     */
    static void throwNotTrainedException(JNIEnv* env, const std::string& message);

    /**
     * Handle C++ exceptions and convert to Java exceptions.
     */
    template<typename Func>
    static auto handleExceptions(JNIEnv* env, Func&& func) -> decltype(func()) {
        try {
            return func();
        } catch (const std::bad_alloc& e) {
            throwJavaException(env, "java/lang/OutOfMemoryError", e.what());
        } catch (const std::invalid_argument& e) {
            throwJavaException(env, "java/lang/IllegalArgumentException", e.what());
        } catch (const std::runtime_error& e) {
            throwFaissException(env, e.what());
        } catch (const std::exception& e) {
            throwFaissException(env, std::string("Unknown error: ") + e.what());
        } catch (...) {
            throwFaissException(env, "Unknown C++ exception");
        }
        return decltype(func())();
    }
};

} // namespace faiss_jni

#endif // FAISS_JNI_EXCEPTION_HANDLER_H
