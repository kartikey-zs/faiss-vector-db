#ifndef FAISS_JNI_H
#define FAISS_JNI_H

#include <jni.h>

#ifdef __cplusplus
extern "C" {
#endif

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeCreateIndexFlat
 * Signature: (II)J
 */
JNIEXPORT jlong JNICALL Java_io_github_faiss_core_FaissIndex_nativeCreateIndexFlat
  (JNIEnv *, jobject, jint, jint);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeCreateIndexIVFFlat
 * Signature: (III)J
 */
JNIEXPORT jlong JNICALL Java_io_github_faiss_core_FaissIndex_nativeCreateIndexIVFFlat
  (JNIEnv *, jobject, jint, jint, jint);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeCreateIndexIVFPQ
 * Signature: (IIII)J
 */
JNIEXPORT jlong JNICALL Java_io_github_faiss_core_FaissIndex_nativeCreateIndexIVFPQ
  (JNIEnv *, jobject, jint, jint, jint, jint);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeCreateIndexHNSW
 * Signature: (III)J
 */
JNIEXPORT jlong JNICALL Java_io_github_faiss_core_FaissIndex_nativeCreateIndexHNSW
  (JNIEnv *, jobject, jint, jint, jint);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeCreateIndexPQ
 * Signature: (III)J
 */
JNIEXPORT jlong JNICALL Java_io_github_faiss_core_FaissIndex_nativeCreateIndexPQ
  (JNIEnv *, jobject, jint, jint, jint);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeDestroy
 * Signature: (J)V
 */
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeDestroy
  (JNIEnv *, jobject, jlong);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeAdd
 * Signature: (J[FI)V
 */
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeAdd
  (JNIEnv *, jobject, jlong, jfloatArray, jint);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeAddWithIds
 * Signature: (J[F[JI)V
 */
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeAddWithIds
  (JNIEnv *, jobject, jlong, jfloatArray, jlongArray, jint);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeSearch
 * Signature: (J[FII)Lio/github/faiss/core/SearchResult;
 */
JNIEXPORT jobject JNICALL Java_io_github_faiss_core_FaissIndex_nativeSearch
  (JNIEnv *, jobject, jlong, jfloatArray, jint, jint);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeTrain
 * Signature: (J[FI)V
 */
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeTrain
  (JNIEnv *, jobject, jlong, jfloatArray, jint);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeIsTrained
 * Signature: (J)Z
 */
JNIEXPORT jboolean JNICALL Java_io_github_faiss_core_FaissIndex_nativeIsTrained
  (JNIEnv *, jobject, jlong);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeGetNtotal
 * Signature: (J)J
 */
JNIEXPORT jlong JNICALL Java_io_github_faiss_core_FaissIndex_nativeGetNtotal
  (JNIEnv *, jobject, jlong);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeGetDimension
 * Signature: (J)I
 */
JNIEXPORT jint JNICALL Java_io_github_faiss_core_FaissIndex_nativeGetDimension
  (JNIEnv *, jobject, jlong);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeWrite
 * Signature: (JLjava/lang/String;)V
 */
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeWrite
  (JNIEnv *, jobject, jlong, jstring);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeRead
 * Signature: (Ljava/lang/String;)J
 */
JNIEXPORT jlong JNICALL Java_io_github_faiss_core_FaissIndex_nativeRead
  (JNIEnv *, jclass, jstring);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeSerialize
 * Signature: (J)[B
 */
JNIEXPORT jbyteArray JNICALL Java_io_github_faiss_core_FaissIndex_nativeSerialize
  (JNIEnv *, jobject, jlong);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeDeserialize
 * Signature: ([BI)J
 */
JNIEXPORT jlong JNICALL Java_io_github_faiss_core_FaissIndex_nativeDeserialize
  (JNIEnv *, jobject, jbyteArray, jint);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeSetNprobe
 * Signature: (JI)V
 */
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeSetNprobe
  (JNIEnv *, jobject, jlong, jint);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeSetEfSearch
 * Signature: (JI)V
 */
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeSetEfSearch
  (JNIEnv *, jobject, jlong, jint);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeSetEfConstruction
 * Signature: (JI)V
 */
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeSetEfConstruction
  (JNIEnv *, jobject, jlong, jint);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeReset
 * Signature: (J)V
 */
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeReset
  (JNIEnv *, jobject, jlong);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeReconstruct
 * Signature: (JJ)[F
 */
JNIEXPORT jfloatArray JNICALL Java_io_github_faiss_core_FaissIndex_nativeReconstruct
  (JNIEnv *, jobject, jlong, jlong);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeReconstructN
 * Signature: (JJJ)[F
 */
JNIEXPORT jfloatArray JNICALL Java_io_github_faiss_core_FaissIndex_nativeReconstructN
  (JNIEnv *, jobject, jlong, jlong, jlong);

/*
 * Class:     io_github_faiss_core_FaissIndex
 * Method:    nativeRemoveIds
 * Signature: (J[JI)I
 */
JNIEXPORT jint JNICALL Java_io_github_faiss_core_FaissIndex_nativeRemoveIds
  (JNIEnv *, jobject, jlong, jlongArray, jint);

#ifdef __cplusplus
}
#endif

#endif // FAISS_JNI_H
