package io.github.faiss.index.binary;

/**
 * Flat index for binary vectors (uses Hamming distance).
 * Performs exact search on binary vectors.
 */
public class IndexBinaryFlat implements AutoCloseable {
    private long nativeHandle;
    private final int dimension;  // in bits
    private boolean closed = false;

    /**
     * Create a binary flat index.
     *
     * @param dimension Dimension in bits (must be multiple of 8)
     */
    public IndexBinaryFlat(int dimension) {
        if (dimension <= 0 || dimension % 8 != 0) {
            throw new IllegalArgumentException("Dimension must be positive and multiple of 8");
        }
        this.dimension = dimension;
        // Would need native method: nativeHandle = nativeCreateBinaryFlat(dimension);
    }

    /**
     * Add binary vectors to the index.
     *
     * @param vectors Binary vectors as byte arrays (n x dimension/8)
     */
    public void add(byte[][] vectors) {
        checkNotClosed();
        // Implementation would call native method
    }

    /**
     * Search for k nearest binary vectors.
     *
     * @param query Query vector
     * @param k Number of neighbors
     * @return Search result
     */
    public io.github.faiss.core.SearchResult search(byte[] query, int k) {
        checkNotClosed();
        // Implementation would call native method
        return null;
    }

    public long getNtotal() {
        checkNotClosed();
        // Would need native method
        return 0;
    }

    public int getDimension() {
        return dimension;
    }

    private void checkNotClosed() {
        if (closed) {
            throw new IllegalStateException("Index has been closed");
        }
    }

    @Override
    public void close() {
        if (!closed) {
            // Would call native destroy
            closed = true;
        }
    }

    @Override
    public String toString() {
        return String.format("IndexBinaryFlat[dimension=%d bits, ntotal=%d]",
            dimension, closed ? 0 : getNtotal());
    }
}
