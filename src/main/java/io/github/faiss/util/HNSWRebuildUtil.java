package io.github.faiss.util;

import io.github.faiss.index.hnsw.IndexHNSW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.Set;

/**
 * Utility for rebuilding HNSW indexes after deletions.
 * <p>
 * FAISS IndexHNSW does not support remove_ids() - the only way to
 * delete vectors is to rebuild the entire index from scratch.
 * <p>
 * This utility provides methods to:
 * 1. Rebuild an index excluding specific IDs
 * 2. Measure rebuild time for benchmarking
 */
public class HNSWRebuildUtil {
    private static final Logger logger = LoggerFactory.getLogger(HNSWRebuildUtil.class);

    /**
     * Result of a rebuild operation, including timing metrics.
     */
    public static class RebuildResult {
        public final IndexHNSW newIndex;
        public final long extractTimeMs;
        public final long buildTimeMs;
        public final long totalTimeMs;
        public final int originalCount;
        public final int newCount;
        public final int deletedCount;

        public RebuildResult(IndexHNSW newIndex, long extractTimeMs, long buildTimeMs,
                             int originalCount, int newCount) {
            this.newIndex = newIndex;
            this.extractTimeMs = extractTimeMs;
            this.buildTimeMs = buildTimeMs;
            this.totalTimeMs = extractTimeMs + buildTimeMs;
            this.originalCount = originalCount;
            this.newCount = newCount;
            this.deletedCount = originalCount - newCount;
        }

        @Override
        public String toString() {
            return String.format(
                    "RebuildResult[original=%d, deleted=%d, new=%d, extractMs=%d, buildMs=%d, totalMs=%d]",
                    originalCount, deletedCount, newCount, extractTimeMs, buildTimeMs, totalTimeMs);
        }
    }

    /**
     * Rebuild an HNSW index excluding the specified IDs.
     * <p>
     * This is a BLOCKING operation that:
     * 1. Extracts all vectors from the original index
     * 2. Filters out vectors with IDs in the delete set
     * 3. Creates a new index with the remaining vectors
     *
     * @param original The original index
     * @param idsToDelete Set of vector IDs to exclude from new index
     * @param M HNSW M parameter for new index
     * @param efConstruction efConstruction parameter for new index
     * @return RebuildResult containing new index and timing metrics
     */
    public static RebuildResult rebuildExcluding(IndexHNSW original, Set<Long> idsToDelete,
                                                 int M, int efConstruction) {
        int dimension = original.getDimension();
        long ntotal = original.getNtotal();

        logger.info("Starting HNSW rebuild: {} vectors, {} to delete", ntotal, idsToDelete.size());

        // Phase 1: Extract vectors
        long extractStart = System.currentTimeMillis();

        int keepCount = (int) ntotal - idsToDelete.size();
        float[] keptVectors = new float[keepCount * dimension];
        int keptIndex = 0;

        for (long id = 0; id < ntotal; id++) {
            if (!idsToDelete.contains(id)) {
                float[] vector = original.reconstruct(id);
                System.arraycopy(vector, 0, keptVectors, keptIndex * dimension, dimension);
                keptIndex++;
            }
        }

        long extractTimeMs = System.currentTimeMillis() - extractStart;
        logger.debug("Extracted {} vectors in {} ms", keptIndex, extractTimeMs);

        // Phase 2: Build new index
        long buildStart = System.currentTimeMillis();

        IndexHNSW newIndex = new IndexHNSW(dimension, M, original.getMetricType());
        newIndex.setEfConstruction(efConstruction);
        newIndex.setEfSearch(original.getEfSearch());

        if (keptIndex > 0) {
            newIndex.add(keptVectors);
        }

        long buildTimeMs = System.currentTimeMillis() - buildStart;
        logger.info("Rebuilt index in {} ms (extract: {} ms, build: {} ms)",
                extractTimeMs + buildTimeMs, extractTimeMs, buildTimeMs);

        return new RebuildResult(newIndex, extractTimeMs, buildTimeMs, (int) ntotal, keptIndex);
    }

    /**
     * Convenience overload using original index parameters.
     */
    public static RebuildResult rebuildExcluding(IndexHNSW original, Set<Long> idsToDelete) {
        return rebuildExcluding(original, idsToDelete,
                original.getM(), original.getEfConstruction());
    }

    /**
     * Rebuild excluding IDs specified as an array.
     */
    public static RebuildResult rebuildExcluding(IndexHNSW original, long[] idsToDelete) {
        Set<Long> deleteSet = new HashSet<>();
        for (long id : idsToDelete) {
            deleteSet.add(id);
        }
        return rebuildExcluding(original, deleteSet);
    }

    /**
     * Benchmark rebuild time without keeping the new index.
     * Useful for measuring worst-case deletion overhead.
     *
     * @param original Index to rebuild
     * @param deleteCount Number of random IDs to "delete"
     * @return RebuildResult with timing metrics
     */
    public static RebuildResult benchmarkRebuild(IndexHNSW original, int deleteCount) {
        long ntotal = original.getNtotal();
        if (deleteCount > ntotal) {
            throw new IllegalArgumentException(
                    "Cannot delete " + deleteCount + " from index with " + ntotal + " vectors");
        }

        // Generate random IDs to delete (evenly distributed)
        Set<Long> idsToDelete = new HashSet<>();
        long step = ntotal / deleteCount;
        for (int i = 0; i < deleteCount; i++) {
            idsToDelete.add(i * step);
        }

        return rebuildExcluding(original, idsToDelete);
    }

    /**
     * Estimate rebuild time based on index size.
     * Useful for capacity planning.
     *
     * @param vectorCount Number of vectors
     * @param dimension Vector dimension
     * @param M HNSW M parameter
     * @return Estimated rebuild time in milliseconds
     */
    public static long estimateRebuildTimeMs(int vectorCount, int dimension, int M) {
        // Rough estimates based on typical hardware:
        // - Extract: ~0.01ms per vector
        // - Build: ~0.1ms per vector for M=16, scales with M
        double extractMs = vectorCount * 0.01;
        double buildMs = vectorCount * 0.1 * (M / 16.0);
        return (long) (extractMs + buildMs);
    }
}