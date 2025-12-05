package io.github.faiss.index.ivf;

import io.github.faiss.core.FaissException;
import io.github.faiss.core.FaissIndex;
import io.github.faiss.core.MetricType;

/**
 * Inverted File index with flat quantizer.
 * Provides approximate search by clustering the space and only searching relevant clusters.
 */
public class IndexIVFFlat extends FaissIndex {
    private final int nlist;
    private int nprobe = 1;

    /**
     * Create an IVF index.
     *
     * @param dimension Vector dimension
     * @param nlist Number of clusters (typical: sqrt(N) to 4*sqrt(N))
     * @param metric Distance metric
     */
    public IndexIVFFlat(int dimension, int nlist, MetricType metric) {
        super(dimension, metric);
        if (nlist <= 0) {
            throw new IllegalArgumentException("nlist must be positive");
        }
        this.nlist = nlist;
        this.nativeHandle = nativeCreateIndexIVFFlat(dimension, nlist, metric.getValue());
    }

    /**
     * Set the number of clusters to probe during search.
     * Higher values = better recall but slower search.
     *
     * @param nprobe Number of clusters to probe (default: 1)
     */
    public void setNprobe(int nprobe) {
        checkNotClosed();
        if (nprobe <= 0 || nprobe > nlist) {
            throw new IllegalArgumentException("nprobe must be in range [1, nlist]");
        }
        nativeSetNprobe(nativeHandle, nprobe);
        this.nprobe = nprobe;
    }

    public int getNprobe() {
        return nprobe;
    }

    public int getNlist() {
        return nlist;
    }

    @Override
    public void add(float[] vectors) {
        if (!isTrained()) {
            throw new FaissException.NotTrainedException(
                    "IndexIVFFlat must be trained before adding vectors. Call train() first.");
        }
        super.add(vectors);
    }

    @Override
    public void addWithIds(float[] vectors, long[] ids) {
        if (!isTrained()) {
            throw new FaissException.NotTrainedException(
                    "IndexIVFFlat must be trained before adding vectors. Call train() first.");
        }
        super.addWithIds(vectors, ids);
    }

    /**
     * Load from file.
     */
    public static IndexIVFFlat read(String filename) {
        long handle = nativeRead(filename);
        IndexIVFFlat index = new IndexIVFFlat(0, 1, MetricType.L2);
        index.nativeHandle = handle;
        return index;
    }

    /**
     * Deserialize from byte array.
     *
     * @param data Serialized index data
     * @return Deserialized index
     */
    public static IndexIVFFlat deserialize(byte[] data) {
        IndexIVFFlat index = new IndexIVFFlat(0, 1, MetricType.L2);
        index.nativeHandle = index.nativeDeserialize(data, data.length);
        return index;
    }

    @Override
    public String toString() {
        return String.format("IndexIVFFlat[dimension=%d, nlist=%d, nprobe=%d, ntotal=%d, trained=%s]",
                dimension, nlist, nprobe, isClosed() ? 0 : getNtotal(), isClosed() ? false : isTrained());
    }
}