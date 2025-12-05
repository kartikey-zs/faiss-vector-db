package io.github.faiss.index.ivf;

import io.github.faiss.core.FaissException;
import io.github.faiss.core.FaissIndex;
import io.github.faiss.core.MetricType;

/**
 * Inverted File index with Product Quantization.
 * Provides memory-efficient approximate search by compressing vectors.
 */
public class IndexIVFPQ extends FaissIndex {
    private final int nlist;
    private final int M;        // Number of subquantizers
    private final int nbits;    // Bits per subquantizer
    private int nprobe = 1;

    /**
     * Create an IVF-PQ index.
     *
     * @param dimension Vector dimension (must be divisible by M)
     * @param nlist Number of clusters
     * @param M Number of subquantizers (typical: 8, 16, 32)
     * @param nbits Bits per subquantizer (typical: 8)
     */
    public IndexIVFPQ(int dimension, int nlist, int M, int nbits) {
        super(dimension, MetricType.L2);
        if (dimension % M != 0) {
            throw new IllegalArgumentException(
                    String.format("Dimension %d must be divisible by M=%d", dimension, M));
        }
        if (nlist <= 0) {
            throw new IllegalArgumentException("nlist must be positive");
        }
        this.nlist = nlist;
        this.M = M;
        this.nbits = nbits;
        this.nativeHandle = nativeCreateIndexIVFPQ(dimension, nlist, M, nbits);
    }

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

    public int getM() {
        return M;
    }

    public int getNbits() {
        return nbits;
    }

    /**
     * Get approximate memory usage per vector in bytes.
     */
    public double getBytesPerVector() {
        return M * nbits / 8.0;
    }

    /**
     * Get estimated memory usage for the index.
     */
    public long getMemoryUsage() {
        if (isClosed()) {
            return 0;
        }
        long ntotal = getNtotal();
        return (long) (ntotal * getBytesPerVector());
    }

    @Override
    public void add(float[] vectors) {
        if (!isTrained()) {
            throw new FaissException.NotTrainedException(
                    "IndexIVFPQ must be trained before adding vectors. Call train() first.");
        }
        super.add(vectors);
    }

    /**
     * Load from file.
     */
    public static IndexIVFPQ read(String filename) {
        long handle = nativeRead(filename);
        IndexIVFPQ index = new IndexIVFPQ(0, 1, 1, 8);
        index.nativeHandle = handle;
        return index;
    }

    /**
     * Deserialize from byte array.
     *
     * @param data Serialized index data
     * @return Deserialized index
     */
    public static IndexIVFPQ deserialize(byte[] data) {
        IndexIVFPQ index = new IndexIVFPQ(0, 1, 1, 8);
        index.nativeHandle = index.nativeDeserialize(data, data.length);
        return index;
    }

    @Override
    public String toString() {
        return String.format("IndexIVFPQ[dimension=%d, nlist=%d, M=%d, nbits=%d, nprobe=%d, " +
                        "ntotal=%d, memoryMB=%.2f, trained=%s]",
                dimension, nlist, M, nbits, nprobe,
                isClosed() ? 0 : getNtotal(),
                isClosed() ? 0 : getMemoryUsage() / (1024.0 * 1024.0),
                isClosed() ? false : isTrained());
    }
}