package io.github.faiss.index.hnsw;

import io.github.faiss.core.FaissIndex;
import io.github.faiss.core.MetricType;

/**
 * Hierarchical Navigable Small World graph index.
 * Provides very fast approximate search with excellent recall.
 */
public class IndexHNSW extends FaissIndex {
    private final int M;  // Number of neighbors per node
    private int efConstruction = 40;  // Construction parameter
    private int efSearch = 16;        // Search parameter

    /**
     * Create an HNSW index.
     *
     * @param dimension Vector dimension
     * @param M Number of neighbors per node (typical: 16-64, default: 32)
     */
    public IndexHNSW(int dimension, int M) {
        this(dimension, M, MetricType.L2);
    }

    private IndexHNSW(long nativeHandle) {
        super(nativeHandle, MetricType.L2);
        this.M = 32;
    }

    /**
     * Create an HNSW index with specific metric.
     *
     * @param dimension Vector dimension
     * @param M Number of neighbors per node
     * @param metric Distance metric
     */
    public IndexHNSW(int dimension, int M, MetricType metric) {
        super(dimension, metric);
        if (M <= 0) {
            throw new IllegalArgumentException("M must be positive");
        }
        this.M = M;
        this.nativeHandle = nativeCreateIndexHNSW(dimension, M, metric.getValue());
    }

    /**
     * Set efConstruction parameter (affects index build quality and time).
     * Higher values = better quality but slower construction.
     *
     * @param efConstruction Parameter value (typical: 40-500, default: 40)
     */
    public void setEfConstruction(int efConstruction) {
        checkNotClosed();
        if (efConstruction <= 0) {
            throw new IllegalArgumentException("efConstruction must be positive");
        }
        nativeSetEfConstruction(nativeHandle, efConstruction);
        this.efConstruction = efConstruction;
    }

    /**
     * Set efSearch parameter (affects search quality and speed).
     * Higher values = better recall but slower search.
     *
     * @param efSearch Parameter value (typical: 16-512, default: 16)
     */
    public void setEfSearch(int efSearch) {
        checkNotClosed();
        if (efSearch <= 0) {
            throw new IllegalArgumentException("efSearch must be positive");
        }
        nativeSetEfSearch(nativeHandle, efSearch);
        this.efSearch = efSearch;
    }

    public int getM() {
        return M;
    }

    public int getEfConstruction() {
        return efConstruction;
    }

    public int getEfSearch() {
        return efSearch;
    }

    /**
     * Get the maximum level in the HNSW graph.
     * Note: This would require native implementation.
     */
    public int getMaxLevel() {
        // Placeholder - would need native method
        return 0;
    }

    /**
     * Load from file.
     */
    public static IndexHNSW read(String filename) {
        long handle = nativeRead(filename);
        IndexHNSW index = new IndexHNSW(0, 32);
        index.nativeHandle = handle;
        return index;
    }

    /**
     * Deserialize from byte array.
     *
     * @param data Serialized index data
     * @return Deserialized index
     */
    public static IndexHNSW deserialize(byte[] data) {
        long handle;
        try (IndexHNSW temp = new IndexHNSW(1, 32)) {
            handle = temp.nativeDeserialize(data, data.length);
        }
        return new IndexHNSW(handle);
    }

    @Override
    public String toString() {
        return String.format("IndexHNSW[dimension=%d, M=%d, efConstruction=%d, efSearch=%d, ntotal=%d]",
                dimension, M, efConstruction, efSearch, isClosed() ? 0 : getNtotal());
    }
}