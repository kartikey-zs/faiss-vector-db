package io.github.faiss.index.composite;

import io.github.faiss.core.FaissIndex;
import io.github.faiss.core.MetricType;

/**
 * Wrapper that adds custom ID mapping to any index.
 * Allows using arbitrary 64-bit IDs instead of sequential IDs.
 */
public class IndexIDMap extends FaissIndex {
    private final FaissIndex baseIndex;

    /**
     * Wrap an existing index with ID mapping.
     *
     * @param baseIndex The underlying index
     */
    public IndexIDMap(FaissIndex baseIndex) {
        super(baseIndex.getDimension(), baseIndex.getMetricType());
        this.baseIndex = baseIndex;
        // Would need native method to create IDMap wrapper
        // this.nativeHandle = nativeCreateIDMap(baseIndex.nativeHandle);
    }

    public FaissIndex getBaseIndex() {
        return baseIndex;
    }

    @Override
    public void close() {
        super.close();
        // Note: Don't close baseIndex as it might be used elsewhere
    }

    @Override
    public String toString() {
        return String.format("IndexIDMap[base=%s, ntotal=%d]",
            baseIndex.getClass().getSimpleName(),
            isClosed() ? 0 : getNtotal());
    }
}
