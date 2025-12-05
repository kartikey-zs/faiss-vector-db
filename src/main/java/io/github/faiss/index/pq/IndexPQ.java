package io.github.faiss.index.pq;

import io.github.faiss.core.FaissException;
import io.github.faiss.core.FaissIndex;
import io.github.faiss.core.MetricType;

/**
 * Product Quantization index.
 * Compresses vectors using product quantization for memory-efficient storage.
 */
public class IndexPQ extends FaissIndex {
    private final int M;        // Number of subquantizers
    private final int nbits;    // Bits per subquantizer

    /**
     * Create a PQ index.
     *
     * @param dimension Vector dimension (must be divisible by M)
     * @param M Number of subquantizers
     * @param nbits Bits per subquantizer (typically 8)
     */
    public IndexPQ(int dimension, int M, int nbits) {
        super(dimension, MetricType.L2);
        if (dimension % M != 0) {
            throw new IllegalArgumentException(
                    String.format("Dimension %d must be divisible by M=%d", dimension, M));
        }
        this.M = M;
        this.nbits = nbits;
        this.nativeHandle = nativeCreateIndexPQ(dimension, M, nbits);
    }

    public int getM() {
        return M;
    }

    public int getNbits() {
        return nbits;
    }

    /**
     * Get bytes per vector after compression.
     */
    public double getBytesPerVector() {
        return M * nbits / 8.0;
    }

    /**
     * Get compression ratio compared to float32 storage.
     */
    public double getCompressionRatio() {
        double originalSize = dimension * 4.0;  // float32
        return originalSize / getBytesPerVector();
    }

    /**
     * Get estimated memory usage.
     */
    public long getMemoryUsage() {
        if (isClosed()) {
            return 0;
        }
        return (long) (getNtotal() * getBytesPerVector());
    }

    @Override
    public void add(float[] vectors) {
        if (!isTrained()) {
            throw new FaissException.NotTrainedException(
                    "IndexPQ must be trained before adding vectors. Call train() first.");
        }
        super.add(vectors);
    }

    /**
     * Load from file.
     */
    public static IndexPQ read(String filename) {
        long handle = nativeRead(filename);
        IndexPQ index = new IndexPQ(0, 1, 8);
        index.nativeHandle = handle;
        return index;
    }

    /**
     * Deserialize from byte array.
     *
     * @param data Serialized index data
     * @return Deserialized index
     */
    public static IndexPQ deserialize(byte[] data) {
        IndexPQ index = new IndexPQ(0, 1, 8);
        index.nativeHandle = index.nativeDeserialize(data, data.length);
        return index;
    }

    @Override
    public String toString() {
        return String.format("IndexPQ[dimension=%d, M=%d, nbits=%d, compression=%.1fx, " +
                        "ntotal=%d, memoryMB=%.2f, trained=%s]",
                dimension, M, nbits, getCompressionRatio(),
                isClosed() ? 0 : getNtotal(),
                isClosed() ? 0 : getMemoryUsage() / (1024.0 * 1024.0),
                isClosed() ? false : isTrained());
    }
}