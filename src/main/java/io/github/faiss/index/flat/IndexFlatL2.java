package io.github.faiss.index.flat;

import io.github.faiss.core.FaissIndex;
import io.github.faiss.core.MetricType;

/**
 * Exact search using L2 (Euclidean) distance.
 * This is the simplest and most accurate index type, but also the slowest for large datasets.
 */
public class IndexFlatL2 extends FaissIndex {

    public IndexFlatL2(int dimension) {
        super(dimension, MetricType.L2);
        this.nativeHandle = nativeCreateIndexFlat(dimension, MetricType.L2.getValue());
    }

    /**
     * Load an existing IndexFlatL2 from file.
     *
     * @param filename Path to the index file
     * @return Loaded index
     */
    public static IndexFlatL2 read(String filename) {
        long handle = nativeRead(filename);
        IndexFlatL2 index = new IndexFlatL2(0);
        index.nativeHandle = handle;
        return index;
    }

    /**
     * Deserialize from byte array.
     *
     * @param data Serialized index data
     * @return Deserialized index
     */
    public static IndexFlatL2 deserialize(byte[] data) {
        IndexFlatL2 index = new IndexFlatL2(0);
        index.nativeHandle = index.nativeDeserialize(data, data.length);
        return index;
    }

    @Override
    public String toString() {
        return String.format("IndexFlatL2[dimension=%d, ntotal=%d]",
            dimension, isClosed() ? 0 : getNtotal());
    }
}
