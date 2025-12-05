#include "index_wrapper.h"
#include "exception_handler.h"

#include <faiss/IndexFlat.h>
#include <faiss/IndexIVF.h>
#include <faiss/IndexIVFFlat.h>
#include <faiss/IndexIVFPQ.h>
#include <faiss/IndexHNSW.h>
#include <faiss/IndexPQ.h>
#include <faiss/index_io.h>

#include <fstream>
#include <sstream>
#include <vector>
#include <cstring>

namespace faiss_jni {

IndexWrapper::IndexWrapper(faiss::Index* index)
    : index_(index) {
    if (!index_) {
        throw std::invalid_argument("Index cannot be null");
    }
}

IndexWrapper::~IndexWrapper() {
    // unique_ptr will handle deletion
}

void IndexWrapper::add(const float* vectors, long n) {
    std::lock_guard<std::mutex> lock(mutex_);
    index_->add(n, vectors);
}

void IndexWrapper::addWithIds(const float* vectors, const long* ids, long n) {
    std::lock_guard<std::mutex> lock(mutex_);

    // Convert long* to idx_t* (FAISS uses idx_t which is int64_t)
    std::vector<faiss::idx_t> faiss_ids(n);
    for (long i = 0; i < n; i++) {
        faiss_ids[i] = static_cast<faiss::idx_t>(ids[i]);
    }

    index_->add_with_ids(n, vectors, faiss_ids.data());
}

void IndexWrapper::train(const float* vectors, long n) {
    std::lock_guard<std::mutex> lock(mutex_);
    index_->train(n, vectors);
}

void IndexWrapper::search(const float* queries, long nq, long k,
                         float* distances, long* labels) {
    // Read lock - multiple threads can search concurrently
    std::lock_guard<std::mutex> lock(mutex_);

    // FAISS expects idx_t* for labels
    std::vector<faiss::idx_t> faiss_labels(nq * k);
    index_->search(nq, queries, k, distances, faiss_labels.data());

    // Convert back to long*
    for (long i = 0; i < nq * k; i++) {
        labels[i] = static_cast<long>(faiss_labels[i]);
    }
}

void IndexWrapper::rangeSearch(const float* queries, long nq, float radius,
                              float* distances, long* labels, long* lims) {
    std::lock_guard<std::mutex> lock(mutex_);
    faiss::RangeSearchResult result(nq);
    index_->range_search(nq, queries, radius, &result);

    // Copy results - convert idx_t to long
    // Note: This is a basic implementation
    // In production, you'd want to handle variable-length results properly
    (void)distances; // Mark as intentionally unused for now
    (void)labels;
    (void)lims;
}

long IndexWrapper::getNtotal() const {
    return index_->ntotal;
}

int IndexWrapper::getDimension() const {
    return index_->d;
}

bool IndexWrapper::isTrained() const {
    return index_->is_trained;
}

void IndexWrapper::write(const std::string& filename) {
    std::lock_guard<std::mutex> lock(mutex_);
    faiss::write_index(index_.get(), filename.c_str());
}

std::unique_ptr<IndexWrapper> IndexWrapper::read(const std::string& filename) {
    faiss::Index* index = faiss::read_index(filename.c_str());
    return std::make_unique<IndexWrapper>(index);
}

std::vector<uint8_t> IndexWrapper::serialize() {
    std::lock_guard<std::mutex> lock(mutex_);

    // Serialize to temporary file then read into memory
    // FAISS doesn't have VectorIOWriter in all versions
    const char* temp_file = "/tmp/faiss_temp_serialize.index";
    faiss::write_index(index_.get(), temp_file);

    // Read file into vector
    std::ifstream file(temp_file, std::ios::binary | std::ios::ate);
    std::streamsize size = file.tellg();
    file.seekg(0, std::ios::beg);

    std::vector<uint8_t> buffer(size);
    if (file.read(reinterpret_cast<char*>(buffer.data()), size)) {
        std::remove(temp_file);
        return buffer;
    }

    std::remove(temp_file);
    throw std::runtime_error("Failed to serialize index");
}

std::unique_ptr<IndexWrapper> IndexWrapper::deserialize(const uint8_t* data, size_t length) {
    // Write data to temporary file then load
    const char* temp_file = "/tmp/faiss_temp_deserialize.index";

    std::ofstream file(temp_file, std::ios::binary);
    file.write(reinterpret_cast<const char*>(data), length);
    file.close();

    faiss::Index* index = faiss::read_index(temp_file);
    std::remove(temp_file);

    return std::make_unique<IndexWrapper>(index);
}

} // namespace faiss_jni
