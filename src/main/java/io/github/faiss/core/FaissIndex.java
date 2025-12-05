package io.github.faiss.core;

import io.github.faiss.util.NativeLibraryLoader;
import io.github.faiss.util.VectorUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Closeable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Base class for all FAISS index implementations.
 * Provides common functionality and native method declarations.
 */
public abstract class FaissIndex implements Closeable, AutoCloseable {
    private static final Logger logger = LoggerFactory.getLogger(FaissIndex.class);

    protected long nativeHandle;
    protected final int dimension;
    protected final MetricType metricType;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    // Performance metrics
    private final AtomicLong totalAddTime = new AtomicLong(0);
    private final AtomicLong totalSearchTime = new AtomicLong(0);
    private final AtomicLong totalTrainTime = new AtomicLong(0);

    static {
        NativeLibraryLoader.loadLibrary();
    }

    protected FaissIndex(int dimension, MetricType metricType) {
        if (dimension <= 0) {
            throw new IllegalArgumentException("Dimension must be positive: " + dimension);
        }
        this.dimension = dimension;
        this.metricType = metricType != null ? metricType : MetricType.L2;
    }

    protected FaissIndex(long nativeHandle, MetricType metricType) {
        this.nativeHandle = nativeHandle;
        this.dimension = nativeGetDimension(nativeHandle);
        this.metricType = metricType != null ? metricType : MetricType.L2;
    }

    // ===== Native method declarations =====

    protected native long nativeCreateIndexFlat(int dimension, int metricType);
    protected native long nativeCreateIndexIVFFlat(int dimension, int nlist, int metricType);
    protected native long nativeCreateIndexIVFPQ(int dimension, int nlist, int M, int nbits);
    protected native long nativeCreateIndexHNSW(int dimension, int M, int metricType);
    protected native long nativeCreateIndexPQ(int dimension, int M, int nbits);
    protected native long nativeCreateIndexLSH(int dimension, int nbits);
    protected native long nativeCreateIndexScalarQuantizer(int dimension, int qtype, int metricType);
    protected native long nativeCreateFromFactory(String description, int dimension, int metricType);

    protected native void nativeDestroy(long handle);
    protected native void nativeAdd(long handle, float[] vectors, int n);
    protected native void nativeAddWithIds(long handle, float[] vectors, long[] ids, int n);
    protected native SearchResult nativeSearch(long handle, float[] queries, int nq, int k);
    protected native SearchResult nativeRangeSearch(long handle, float[] queries, int nq, float radius);
    protected native void nativeTrain(long handle, float[] vectors, int n);
    protected native boolean nativeIsTrained(long handle);
    protected native long nativeGetNtotal(long handle);
    protected native int nativeGetDimension(long handle);
    protected native float[] nativeReconstruct(long handle, long id);
    protected native float[] nativeReconstructN(long handle, long id0, long n);
    protected native int nativeRemoveIds(long handle, long[] ids, int n);
    protected native void nativeReset(long handle);
    protected native void nativeWrite(long handle, String filename);
    protected static native long nativeRead(String filename);
    protected native byte[] nativeSerialize(long handle);
    protected native long nativeDeserialize(byte[] data, int length);

    // Index-specific parameters
    protected native void nativeSetNprobe(long handle, int nprobe);
    protected native int nativeGetNprobe(long handle);
    protected native void nativeSetEfSearch(long handle, int efSearch);
    protected native void nativeSetEfConstruction(long handle, int efConstruction);

    // ===== Public API methods =====

    /**
     * Add vectors to the index.
     *
     * @param vectors Flat array of vectors (n * dimension elements)
     */
    public void add(float[] vectors) {
        checkNotClosed();
        VectorUtils.validateVectors(vectors, dimension);

        int n = vectors.length / dimension;
        logger.debug("Adding {} vectors to index", n);

        long startTime = System.currentTimeMillis();
        try {
            nativeAdd(nativeHandle, vectors, n);
        } catch (Exception e) {
            throw new FaissException.IndexException("Failed to add vectors", e);
        }
        long elapsed = System.currentTimeMillis() - startTime;
        totalAddTime.addAndGet(elapsed);

        logger.debug("Added {} vectors in {} ms", n, elapsed);
    }

    /**
     * Add vectors with specific IDs.
     *
     * @param vectors Flat array of vectors
     * @param ids Array of IDs (must have n elements)
     */
    public void addWithIds(float[] vectors, long[] ids) {
        checkNotClosed();
        VectorUtils.validateVectors(vectors, dimension);

        int n = vectors.length / dimension;
        if (ids.length != n) {
            throw new IllegalArgumentException("Number of IDs must match number of vectors");
        }

        long startTime = System.currentTimeMillis();
        try {
            nativeAddWithIds(nativeHandle, vectors, ids, n);
        } catch (Exception e) {
            throw new FaissException.IndexException("Failed to add vectors with IDs", e);
        }
        long elapsed = System.currentTimeMillis() - startTime;
        totalAddTime.addAndGet(elapsed);

        logger.debug("Added {} vectors with IDs in {} ms", n, elapsed);
    }

    /**
     * Search for k nearest neighbors.
     *
     * @param queries Query vectors
     * @param k Number of neighbors to find
     * @return Search results
     */
    public SearchResult search(float[] queries, int k) {
        checkNotClosed();
        VectorUtils.validateVectors(queries, dimension);

        if (k <= 0) {
            throw new IllegalArgumentException("k must be positive");
        }

        int nq = queries.length / dimension;
        logger.debug("Searching {} queries for top-{}", nq, k);

        long startTime = System.currentTimeMillis();
        SearchResult result;
        try {
            result = nativeSearch(nativeHandle, queries, nq, k);
        } catch (Exception e) {
            throw new FaissException.IndexException("Search failed", e);
        }
        long elapsed = System.currentTimeMillis() - startTime;
        totalSearchTime.addAndGet(elapsed);

        logger.debug("Search completed in {} ms ({} queries, {} neighbors each)",
            elapsed, nq, k);
        return result;
    }

    /**
     * Range search - find all neighbors within a radius.
     *
     * @param queries Query vectors
     * @param radius Search radius
     * @return Search results
     */
    public SearchResult rangeSearch(float[] queries, float radius) {
        checkNotClosed();
        VectorUtils.validateVectors(queries, dimension);

        int nq = queries.length / dimension;
        logger.debug("Range searching {} queries with radius {}", nq, radius);

        long startTime = System.currentTimeMillis();
        SearchResult result;
        try {
            result = nativeRangeSearch(nativeHandle, queries, nq, radius);
        } catch (Exception e) {
            throw new FaissException.IndexException("Range search failed", e);
        }
        long elapsed = System.currentTimeMillis() - startTime;
        totalSearchTime.addAndGet(elapsed);

        logger.debug("Range search completed in {} ms", elapsed);
        return result;
    }

    /**
     * Train the index (required for some index types).
     *
     * @param vectors Training vectors
     */
    public void train(float[] vectors) {
        checkNotClosed();
        VectorUtils.validateVectors(vectors, dimension);

        int n = vectors.length / dimension;
        logger.debug("Training index with {} vectors", n);

        long startTime = System.currentTimeMillis();
        try {
            nativeTrain(nativeHandle, vectors, n);
        } catch (Exception e) {
            throw new FaissException.IndexException("Training failed", e);
        }
        long elapsed = System.currentTimeMillis() - startTime;
        totalTrainTime.addAndGet(elapsed);

        logger.info("Index trained in {} ms", elapsed);
    }

    /**
     * Check if the index has been trained.
     */
    public boolean isTrained() {
        checkNotClosed();
        return nativeIsTrained(nativeHandle);
    }

    /**
     * Get the number of vectors in the index.
     */
    public long getNtotal() {
        checkNotClosed();
        return nativeGetNtotal(nativeHandle);
    }

    /**
     * Get the dimension of vectors in this index.
     */
    public int getDimension() {
        return dimension;
    }

    /**
     * Get the metric type used by this index.
     */
    public MetricType getMetricType() {
        return metricType;
    }

    /**
     * Reconstruct a vector by its ID.
     *
     * @param id Vector ID
     * @return Reconstructed vector
     */
    public float[] reconstruct(long id) {
        checkNotClosed();
        try {
            return nativeReconstruct(nativeHandle, id);
        } catch (Exception e) {
            throw new FaissException.IndexException("Failed to reconstruct vector " + id, e);
        }
    }

    /**
     * Reconstruct multiple consecutive vectors.
     *
     * @param id0 Starting ID
     * @param n Number of vectors to reconstruct
     * @return Reconstructed vectors as flat array
     */
    public float[] reconstructN(long id0, int n) {
        checkNotClosed();
        try {
            return nativeReconstructN(nativeHandle, id0, n);
        } catch (Exception e) {
            throw new FaissException.IndexException(
                String.format("Failed to reconstruct %d vectors starting from %d", n, id0), e);
        }
    }

    /**
     * Remove vectors by IDs.
     *
     * @param ids IDs to remove
     * @return Number of vectors actually removed
     */
    public int removeIds(long[] ids) {
        checkNotClosed();
        if (ids == null || ids.length == 0) {
            return 0;
        }

        try {
            return nativeRemoveIds(nativeHandle, ids, ids.length);
        } catch (Exception e) {
            throw new FaissException.IndexException("Failed to remove vectors", e);
        }
    }

    /**
     * Remove all vectors from the index.
     */
    public void reset() {
        checkNotClosed();
        logger.debug("Resetting index");
        try {
            nativeReset(nativeHandle);
        } catch (Exception e) {
            throw new FaissException.IndexException("Failed to reset index", e);
        }
    }

    /**
     * Save index to file.
     *
     * @param filename Path to save the index
     */
    public void write(String filename) {
        checkNotClosed();
        logger.info("Saving index to {}", filename);
        try {
            nativeWrite(nativeHandle, filename);
        } catch (Exception e) {
            throw new FaissException.IndexException("Failed to write index to " + filename, e);
        }
    }

    /**
     * Serialize index to byte array.
     *
     * @return Serialized index
     */
    public byte[] serialize() {
        checkNotClosed();
        try {
            return nativeSerialize(nativeHandle);
        } catch (Exception e) {
            throw new FaissException.IndexException("Failed to serialize index", e);
        }
    }

    /**
     * Get performance statistics.
     */
    public IndexStats getStats() {
        checkNotClosed();
        return new IndexStats(
            getNtotal(),
            0, // Memory usage - would need native implementation
            totalAddTime.get(),
            totalSearchTime.get(),
            totalTrainTime.get(),
            isTrained()
        );
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            if (nativeHandle != 0) {
                logger.debug("Closing index with handle {}", nativeHandle);
                nativeDestroy(nativeHandle);
                nativeHandle = 0;
            }
        }
    }

    protected void checkNotClosed() {
        if (closed.get()) {
            throw new IllegalStateException("Index has been closed");
        }
    }

    public boolean isClosed() {
        return closed.get();
    }

    @Override
    protected void finalize() throws Throwable {
        try {
            close();
        } finally {
            super.finalize();
        }
    }
}
