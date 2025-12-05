package io.github.faiss.index.flat;

import io.github.faiss.core.FaissIndex;
import io.github.faiss.core.MetricType;

/**
 * Exact search using Inner Product (maximum inner product search).
 * Vectors should be normalized for cosine similarity.
 */
public class IndexFlatIP extends FaissIndex {

    public IndexFlatIP(int dimension) {
        super(dimension, MetricType.INNER_PRODUCT);
        this.nativeHandle = nativeCreateIndexFlat(dimension, MetricType.INNER_PRODUCT.getValue());
    }

    /**
     * Load an existing IndexFlatIP from file.
     */
    public static IndexFlatIP read(String filename) {
        long handle = nativeRead(filename);
        IndexFlatIP index = new IndexFlatIP(0);
        index.nativeHandle = handle;
        return index;
    }

    /**
     * Deserialize from byte array.
     */
    public static IndexFlatIP deserialize(byte[] data) {
        IndexFlatIP index = new IndexFlatIP(0);
        index.nativeHandle = index.nativeDeserialize(data, data.length);
        return index;
    }

    @Override
    public String toString() {
        return String.format("IndexFlatIP[dimension=%d, ntotal=%d]",
            dimension, isClosed() ? 0 : getNtotal());
    }
}
