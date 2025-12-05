#ifndef FAISS_JNI_INDEX_WRAPPER_H
#define FAISS_JNI_INDEX_WRAPPER_H

#include <jni.h>
#include <memory>
#include <mutex>
#include <vector>    // ← Add this (for std::vector<uint8_t>)
#include <string>    // ← Add this (for std::string)
#include <cstdint>   // ← Add this (for uint8_t)

// Forward declarations for FAISS
namespace faiss {
    struct Index;
    struct IndexFlat;
    struct IndexIVFFlat;
    struct IndexIVFPQ;
    struct IndexHNSW;
    struct IndexPQ;
}

namespace faiss_jni {

/**
 * Wrapper class for FAISS index with thread-safety.
 */
class IndexWrapper {
public:
    explicit IndexWrapper(faiss::Index* index);
    ~IndexWrapper();

    // Get the underlying index
    faiss::Index* getIndex() { return index_.get(); }

    // Thread-safe operations
    void add(const float* vectors, long n);
    void addWithIds(const float* vectors, const long* ids, long n);
    void train(const float* vectors, long n);
    void search(const float* queries, long nq, long k, float* distances, long* labels);
    void rangeSearch(const float* queries, long nq, float radius,
                    float* distances, long* labels, long* lims);

    // Getters
    long getNtotal() const;
    int getDimension() const;
    bool isTrained() const;

    // Persistence
    void write(const std::string& filename);
    static std::unique_ptr<IndexWrapper> read(const std::string& filename);

    // Serialization
    std::vector<uint8_t> serialize();
    static std::unique_ptr<IndexWrapper> deserialize(const uint8_t* data, size_t length);

private:
    std::unique_ptr<faiss::Index> index_;
    mutable std::mutex mutex_;  // For thread-safe operations
};

/**
 * Convert Java long handle to IndexWrapper pointer.
 */
inline IndexWrapper* handleToIndex(jlong handle) {
    return reinterpret_cast<IndexWrapper*>(handle);
}

/**
 * Convert IndexWrapper pointer to Java long handle.
 */
inline jlong indexToHandle(IndexWrapper* wrapper) {
    return reinterpret_cast<jlong>(wrapper);
}

} // namespace faiss_jni

#endif // FAISS_JNI_INDEX_WRAPPER_H
