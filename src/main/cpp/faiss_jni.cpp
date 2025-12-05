#include "faiss_jni.h"
#include "index_wrapper.h"
#include "exception_handler.h"

#include <faiss/IndexFlat.h>
#include <faiss/IndexIVFFlat.h>
#include <faiss/IndexIVFPQ.h>
#include <faiss/IndexHNSW.h>
#include <faiss/IndexPQ.h>
#include <faiss/MetricType.h>

#include <memory>
#include <cstring>

using namespace faiss_jni;

// Macro to mark unused parameters
#define UNUSED(x) (void)(x)

// Helper function to convert Java metric type to FAISS metric type
static faiss::MetricType javaMetricToFaiss(jint metric) {
    switch (metric) {
        case 0: return faiss::METRIC_L2;
        case 1: return faiss::METRIC_INNER_PRODUCT;
        case 2: return faiss::METRIC_L1;
        case 3: return faiss::METRIC_Linf;
        default: return faiss::METRIC_L2;
    }
}

// Create IndexFlat
JNIEXPORT jlong JNICALL Java_io_github_faiss_core_FaissIndex_nativeCreateIndexFlat
  (JNIEnv *env, jobject obj, jint dimension, jint metricType) {
    return ExceptionHandler::handleExceptions(env, [&]() -> jlong {
        auto metric = javaMetricToFaiss(metricType);
        auto* index = new faiss::IndexFlat(dimension, metric);
        auto* wrapper = new IndexWrapper(index);
        return indexToHandle(wrapper);
    });
}

// Create IndexIVFFlat
JNIEXPORT jlong JNICALL Java_io_github_faiss_core_FaissIndex_nativeCreateIndexIVFFlat
  (JNIEnv *env, jobject obj, jint dimension, jint nlist, jint metricType) {
    return ExceptionHandler::handleExceptions(env, [&]() -> jlong {
        auto metric = javaMetricToFaiss(metricType);
        auto* quantizer = new faiss::IndexFlat(dimension, metric);
        auto* index = new faiss::IndexIVFFlat(quantizer, dimension, nlist, metric);
        index->own_fields = true;  // Index will delete quantizer
        auto* wrapper = new IndexWrapper(index);
        return indexToHandle(wrapper);
    });
}

// Create IndexIVFPQ
JNIEXPORT jlong JNICALL Java_io_github_faiss_core_FaissIndex_nativeCreateIndexIVFPQ
  (JNIEnv *env, jobject obj, jint dimension, jint nlist, jint M, jint nbits) {
    return ExceptionHandler::handleExceptions(env, [&]() -> jlong {
        auto* quantizer = new faiss::IndexFlat(dimension, faiss::METRIC_L2);
        auto* index = new faiss::IndexIVFPQ(quantizer, dimension, nlist, M, nbits);
        index->own_fields = true;
        auto* wrapper = new IndexWrapper(index);
        return indexToHandle(wrapper);
    });
}

// Create IndexHNSW
JNIEXPORT jlong JNICALL Java_io_github_faiss_core_FaissIndex_nativeCreateIndexHNSW
  (JNIEnv *env, jobject obj, jint dimension, jint M, jint metricType) {
    return ExceptionHandler::handleExceptions(env, [&]() -> jlong {
        auto metric = javaMetricToFaiss(metricType);
        auto* index = new faiss::IndexHNSWFlat(dimension, M, metric);
        auto* wrapper = new IndexWrapper(index);
        return indexToHandle(wrapper);
    });
}

// Create IndexPQ
JNIEXPORT jlong JNICALL Java_io_github_faiss_core_FaissIndex_nativeCreateIndexPQ
  (JNIEnv *env, jobject obj, jint dimension, jint M, jint nbits) {
    return ExceptionHandler::handleExceptions(env, [&]() -> jlong {
        auto* index = new faiss::IndexPQ(dimension, M, nbits);
        auto* wrapper = new IndexWrapper(index);
        return indexToHandle(wrapper);
    });
}

// Destroy index
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeDestroy
  (JNIEnv *env, jobject obj, jlong handle) {
    ExceptionHandler::handleExceptions(env, [&]() {
        auto* wrapper = handleToIndex(handle);
        delete wrapper;
        return 0;
    });
}

// Add vectors
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeAdd
  (JNIEnv *env, jobject obj, jlong handle, jfloatArray vectors, jint n) {
    ExceptionHandler::handleExceptions(env, [&]() {
        auto* wrapper = handleToIndex(handle);

        jfloat* vecData = env->GetFloatArrayElements(vectors, nullptr);
        if (!vecData) {
            ExceptionHandler::throwFaissException(env, "Failed to get vector data");
            return 0;
        }

        try {
            wrapper->add(vecData, n);
        } catch (...) {
            env->ReleaseFloatArrayElements(vectors, vecData, JNI_ABORT);
            throw;
        }

        env->ReleaseFloatArrayElements(vectors, vecData, JNI_ABORT);
        return 0;
    });
}

// Add vectors with IDs
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeAddWithIds
  (JNIEnv *env, jobject obj, jlong handle, jfloatArray vectors, jlongArray ids, jint n) {
    ExceptionHandler::handleExceptions(env, [&]() {
        auto* wrapper = handleToIndex(handle);

        jfloat* vecData = env->GetFloatArrayElements(vectors, nullptr);
        jlong* idData = env->GetLongArrayElements(ids, nullptr);

        if (!vecData || !idData) {
            if (vecData) env->ReleaseFloatArrayElements(vectors, vecData, JNI_ABORT);
            if (idData) env->ReleaseLongArrayElements(ids, idData, JNI_ABORT);
            ExceptionHandler::throwFaissException(env, "Failed to get data");
            return 0;
        }

        try {
            wrapper->addWithIds(vecData, idData, n);
        } catch (...) {
            env->ReleaseFloatArrayElements(vectors, vecData, JNI_ABORT);
            env->ReleaseLongArrayElements(ids, idData, JNI_ABORT);
            throw;
        }

        env->ReleaseFloatArrayElements(vectors, vecData, JNI_ABORT);
        env->ReleaseLongArrayElements(ids, idData, JNI_ABORT);
        return 0;
    });
}

// Search
JNIEXPORT jobject JNICALL Java_io_github_faiss_core_FaissIndex_nativeSearch
  (JNIEnv *env, jobject obj, jlong handle, jfloatArray queries, jint nq, jint k) {
    return ExceptionHandler::handleExceptions(env, [&]() -> jobject {
        auto* wrapper = handleToIndex(handle);

        jfloat* queryData = env->GetFloatArrayElements(queries, nullptr);
        if (!queryData) {
            ExceptionHandler::throwFaissException(env, "Failed to get query data");
            return nullptr;
        }

        // Allocate result arrays
        std::vector<float> distances(nq * k);
        std::vector<long> labels(nq * k);

        try {
            wrapper->search(queryData, nq, k, distances.data(), labels.data());
        } catch (...) {
            env->ReleaseFloatArrayElements(queries, queryData, JNI_ABORT);
            throw;
        }

        env->ReleaseFloatArrayElements(queries, queryData, JNI_ABORT);

        // Create Java arrays
        jlongArray javaIds = env->NewLongArray(nq * k);
        jfloatArray javaDistances = env->NewFloatArray(nq * k);

        env->SetLongArrayRegion(javaIds, 0, nq * k, labels.data());
        env->SetFloatArrayRegion(javaDistances, 0, nq * k, distances.data());

        // Create SearchResult object
        jclass resultClass = env->FindClass("io/github/faiss/core/SearchResult");
        jmethodID constructor = env->GetMethodID(resultClass, "<init>", "([J[FII)V");

        jobject result = env->NewObject(resultClass, constructor,
                                       javaIds, javaDistances, nq, k);

        env->DeleteLocalRef(javaIds);
        env->DeleteLocalRef(javaDistances);
        env->DeleteLocalRef(resultClass);

        return result;
    });
}

// Train
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeTrain
  (JNIEnv *env, jobject obj, jlong handle, jfloatArray vectors, jint n) {
    ExceptionHandler::handleExceptions(env, [&]() {
        auto* wrapper = handleToIndex(handle);

        jfloat* vecData = env->GetFloatArrayElements(vectors, nullptr);
        if (!vecData) {
            ExceptionHandler::throwFaissException(env, "Failed to get vector data");
            return 0;
        }

        try {
            wrapper->train(vecData, n);
        } catch (...) {
            env->ReleaseFloatArrayElements(vectors, vecData, JNI_ABORT);
            throw;
        }

        env->ReleaseFloatArrayElements(vectors, vecData, JNI_ABORT);
        return 0;
    });
}

// Is trained
JNIEXPORT jboolean JNICALL Java_io_github_faiss_core_FaissIndex_nativeIsTrained
  (JNIEnv *env, jobject obj, jlong handle) {
    return ExceptionHandler::handleExceptions(env, [&]() -> jboolean {
        auto* wrapper = handleToIndex(handle);
        return wrapper->isTrained() ? JNI_TRUE : JNI_FALSE;
    });
}

// Get ntotal
JNIEXPORT jlong JNICALL Java_io_github_faiss_core_FaissIndex_nativeGetNtotal
  (JNIEnv *env, jobject obj, jlong handle) {
    return ExceptionHandler::handleExceptions(env, [&]() -> jlong {
        auto* wrapper = handleToIndex(handle);
        return wrapper->getNtotal();
    });
}

// Get dimension
JNIEXPORT jint JNICALL Java_io_github_faiss_core_FaissIndex_nativeGetDimension
  (JNIEnv *env, jobject obj, jlong handle) {
    return ExceptionHandler::handleExceptions(env, [&]() -> jint {
        auto* wrapper = handleToIndex(handle);
        return wrapper->getDimension();
    });
}

// Write to file
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeWrite
  (JNIEnv *env, jobject obj, jlong handle, jstring filename) {
    ExceptionHandler::handleExceptions(env, [&]() {
        auto* wrapper = handleToIndex(handle);

        const char* filenameStr = env->GetStringUTFChars(filename, nullptr);
        if (!filenameStr) {
            ExceptionHandler::throwFaissException(env, "Failed to get filename");
            return 0;
        }

        try {
            wrapper->write(std::string(filenameStr));
        } catch (...) {
            env->ReleaseStringUTFChars(filename, filenameStr);
            throw;
        }

        env->ReleaseStringUTFChars(filename, filenameStr);
        return 0;
    });
}

// Read from file
JNIEXPORT jlong JNICALL Java_io_github_faiss_core_FaissIndex_nativeRead
  (JNIEnv *env, jclass clazz, jstring filename) {
    return ExceptionHandler::handleExceptions(env, [&]() -> jlong {
        const char* filenameStr = env->GetStringUTFChars(filename, nullptr);
        if (!filenameStr) {
            ExceptionHandler::throwFaissException(env, "Failed to get filename");
            return 0L;
        }

        jlong result;
        try {
            auto wrapper = IndexWrapper::read(std::string(filenameStr));
            result = indexToHandle(wrapper.release());
        } catch (...) {
            env->ReleaseStringUTFChars(filename, filenameStr);
            throw;
        }

        env->ReleaseStringUTFChars(filename, filenameStr);
        return result;
    });
}

// Serialize
JNIEXPORT jbyteArray JNICALL Java_io_github_faiss_core_FaissIndex_nativeSerialize
  (JNIEnv *env, jobject obj, jlong handle) {
    return ExceptionHandler::handleExceptions(env, [&]() -> jbyteArray {
        auto* wrapper = handleToIndex(handle);
        auto data = wrapper->serialize();

        jbyteArray result = env->NewByteArray(data.size());
        env->SetByteArrayRegion(result, 0, data.size(),
                               reinterpret_cast<const jbyte*>(data.data()));
        return result;
    });
}

// Deserialize
JNIEXPORT jlong JNICALL Java_io_github_faiss_core_FaissIndex_nativeDeserialize
  (JNIEnv *env, jobject obj, jbyteArray data, jint length) {
    return ExceptionHandler::handleExceptions(env, [&]() -> jlong {
        jbyte* dataPtr = env->GetByteArrayElements(data, nullptr);
        if (!dataPtr) {
            ExceptionHandler::throwFaissException(env, "Failed to get data");
            return 0L;
        }

        jlong result;
        try {
            auto wrapper = IndexWrapper::deserialize(
                reinterpret_cast<const uint8_t*>(dataPtr), length);
            result = indexToHandle(wrapper.release());
        } catch (...) {
            env->ReleaseByteArrayElements(data, dataPtr, JNI_ABORT);
            throw;
        }

        env->ReleaseByteArrayElements(data, dataPtr, JNI_ABORT);
        return result;
    });
}

// Set nprobe (for IVF indexes)
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeSetNprobe
  (JNIEnv *env, jobject obj, jlong handle, jint nprobe) {
    ExceptionHandler::handleExceptions(env, [&]() {
        auto* wrapper = handleToIndex(handle);
        auto* index = wrapper->getIndex();

        // Try to cast to IVF index
        auto* ivf = dynamic_cast<faiss::IndexIVF*>(index);
        if (ivf) {
            ivf->nprobe = nprobe;
        }
        return 0;
    });
}

// Set efSearch (for HNSW indexes)
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeSetEfSearch
  (JNIEnv *env, jobject obj, jlong handle, jint efSearch) {
    ExceptionHandler::handleExceptions(env, [&]() {
        auto* wrapper = handleToIndex(handle);
        auto* index = wrapper->getIndex();

        auto* hnsw = dynamic_cast<faiss::IndexHNSW*>(index);
        if (hnsw) {
            hnsw->hnsw.efSearch = efSearch;
        }
        return 0;
    });
}

// Set efConstruction (for HNSW indexes)
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeSetEfConstruction
  (JNIEnv *env, jobject obj, jlong handle, jint efConstruction) {
    UNUSED(obj);
    ExceptionHandler::handleExceptions(env, [&]() {
        auto* wrapper = handleToIndex(handle);
        auto* index = wrapper->getIndex();

        auto* hnsw = dynamic_cast<faiss::IndexHNSW*>(index);
        if (hnsw) {
            hnsw->hnsw.efConstruction = efConstruction;
        }
        return 0;
    });
}

// Reset index
JNIEXPORT void JNICALL Java_io_github_faiss_core_FaissIndex_nativeReset
  (JNIEnv *env, jobject obj, jlong handle) {
    UNUSED(obj);
    ExceptionHandler::handleExceptions(env, [&]() {
        auto* wrapper = handleToIndex(handle);
        auto* index = wrapper->getIndex();
        index->reset();
        return 0;
    });
}

// Reconstruct vector by ID
JNIEXPORT jfloatArray JNICALL Java_io_github_faiss_core_FaissIndex_nativeReconstruct
  (JNIEnv *env, jobject obj, jlong handle, jlong id) {
    UNUSED(obj);
    return ExceptionHandler::handleExceptions(env, [&]() -> jfloatArray {
        auto* wrapper = handleToIndex(handle);
        auto* index = wrapper->getIndex();
        int dimension = index->d;

        std::vector<float> vector(dimension);
        index->reconstruct(id, vector.data());

        jfloatArray result = env->NewFloatArray(dimension);
        env->SetFloatArrayRegion(result, 0, dimension, vector.data());
        return result;
    });
}

// Reconstruct N consecutive vectors
JNIEXPORT jfloatArray JNICALL Java_io_github_faiss_core_FaissIndex_nativeReconstructN
  (JNIEnv *env, jobject obj, jlong handle, jlong id0, jlong n) {
    UNUSED(obj);
    return ExceptionHandler::handleExceptions(env, [&]() -> jfloatArray {
        auto* wrapper = handleToIndex(handle);
        auto* index = wrapper->getIndex();
        int dimension = index->d;

        std::vector<float> vectors(n * dimension);
        index->reconstruct_n(id0, n, vectors.data());

        jfloatArray result = env->NewFloatArray(n * dimension);
        env->SetFloatArrayRegion(result, 0, n * dimension, vectors.data());
        return result;
    });
}

// Remove IDs from index
JNIEXPORT jint JNICALL Java_io_github_faiss_core_FaissIndex_nativeRemoveIds
  (JNIEnv *env, jobject obj, jlong handle, jlongArray ids, jint n) {
    UNUSED(obj);
    return ExceptionHandler::handleExceptions(env, [&]() -> jint {
        auto* wrapper = handleToIndex(handle);
        auto* index = wrapper->getIndex();

        jlong* idData = env->GetLongArrayElements(ids, nullptr);
        if (!idData) {
            ExceptionHandler::throwFaissException(env, "Failed to get ID data");
            return 0;
        }

        // Convert long* to idx_t*
        std::vector<faiss::idx_t> faiss_ids(n);
        for (int i = 0; i < n; i++) {
            faiss_ids[i] = static_cast<faiss::idx_t>(idData[i]);
        }

        env->ReleaseLongArrayElements(ids, idData, JNI_ABORT);

        // Create selector
        faiss::IDSelectorBatch selector(n, faiss_ids.data());
        size_t removed = index->remove_ids(selector);

        return static_cast<jint>(removed);
    });
}
