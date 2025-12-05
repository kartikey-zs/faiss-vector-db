package io.github.faiss.unit;

import io.github.faiss.index.hnsw.IndexHNSW;
import io.github.faiss.util.HNSWRebuildUtil;
import io.github.faiss.util.HNSWRebuildUtil.RebuildResult;
import io.github.faiss.util.VectorUtils;
import io.github.faiss.core.SearchResult;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for HNSWRebuildUtil.
 */
@DisplayName("HNSW Rebuild Utility Tests")
public class HNSWRebuildUtilTest {

    private static final int DIMENSION = 128;
    private static final int M = 16;
    private static final Random RANDOM = new Random(42);

    @Test
    @DisplayName("Rebuild with no deletions preserves all vectors")
    void testRebuildNoDeletions() {
        int nVectors = 1000;
        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);

        try (IndexHNSW original = new IndexHNSW(DIMENSION, M)) {
            original.setEfConstruction(100);
            original.add(VectorUtils.flatten(vectors));

            Set<Long> emptySet = new HashSet<>();
            RebuildResult result = HNSWRebuildUtil.rebuildExcluding(original, emptySet);

            assertEquals(nVectors, result.originalCount);
            assertEquals(nVectors, result.newCount);
            assertEquals(0, result.deletedCount);
            assertEquals(nVectors, result.newIndex.getNtotal());

            result.newIndex.close();
        }
    }

    @Test
    @DisplayName("Rebuild excludes specified IDs")
    void testRebuildWithDeletions() {
        int nVectors = 1000;
        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);

        try (IndexHNSW original = new IndexHNSW(DIMENSION, M)) {
            original.setEfConstruction(100);
            original.add(VectorUtils.flatten(vectors));

            // Delete IDs 0, 100, 200, 300, 400
            Set<Long> toDelete = new HashSet<>();
            toDelete.add(0L);
            toDelete.add(100L);
            toDelete.add(200L);
            toDelete.add(300L);
            toDelete.add(400L);

            RebuildResult result = HNSWRebuildUtil.rebuildExcluding(original, toDelete);

            assertEquals(nVectors, result.originalCount);
            assertEquals(nVectors - 5, result.newCount);
            assertEquals(5, result.deletedCount);
            assertEquals(nVectors - 5, result.newIndex.getNtotal());

            result.newIndex.close();
        }
    }

    @Test
    @DisplayName("Rebuilt index is searchable")
    void testRebuiltIndexSearchable() {
        int nVectors = 1000;
        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);

        try (IndexHNSW original = new IndexHNSW(DIMENSION, M)) {
            original.setEfConstruction(100);
            original.setEfSearch(100);
            original.add(VectorUtils.flatten(vectors));

            // Delete first 100 vectors
            Set<Long> toDelete = new HashSet<>();
            for (long i = 0; i < 100; i++) {
                toDelete.add(i);
            }

            RebuildResult result = HNSWRebuildUtil.rebuildExcluding(original, toDelete);

            // Search using a vector that was NOT deleted (index 500 in original)
            // In the new index, this is now at a different position
            float[] query = vectors[500];
            SearchResult searchResult = result.newIndex.search(query, 5);

            assertNotNull(searchResult);
            assertEquals(5, searchResult.ids.length);

            // The query vector should be found (distance ~0)
            boolean foundSelf = false;
            for (int i = 0; i < searchResult.distances.length; i++) {
                if (searchResult.distances[i] < 1e-5) {
                    foundSelf = true;
                    break;
                }
            }
            assertTrue(foundSelf, "Query vector should find itself in rebuilt index");

            result.newIndex.close();
        }
    }

    @Test
    @DisplayName("Rebuild with array of IDs")
    void testRebuildWithArray() {
        int nVectors = 500;
        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);

        try (IndexHNSW original = new IndexHNSW(DIMENSION, M)) {
            original.add(VectorUtils.flatten(vectors));

            long[] idsToDelete = {0, 10, 20, 30, 40};
            RebuildResult result = HNSWRebuildUtil.rebuildExcluding(original, idsToDelete);

            assertEquals(nVectors - 5, result.newCount);
            result.newIndex.close();
        }
    }

    @Test
    @DisplayName("Benchmark rebuild measures timing")
    void testBenchmarkRebuild() {
        int nVectors = 5000;
        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);

        try (IndexHNSW original = new IndexHNSW(DIMENSION, M)) {
            original.setEfConstruction(100);
            original.add(VectorUtils.flatten(vectors));

            // Benchmark deleting 10% of vectors
            RebuildResult result = HNSWRebuildUtil.benchmarkRebuild(original, 500);

            assertEquals(nVectors, result.originalCount);
            assertEquals(nVectors - 500, result.newCount);
            assertTrue(result.extractTimeMs >= 0);
            assertTrue(result.buildTimeMs >= 0);
            assertTrue(result.totalTimeMs > 0);

            System.out.printf("Rebuild benchmark (5K vectors, 10%% deletion):%n");
            System.out.printf("  Extract: %d ms%n", result.extractTimeMs);
            System.out.printf("  Build:   %d ms%n", result.buildTimeMs);
            System.out.printf("  Total:   %d ms%n", result.totalTimeMs);

            result.newIndex.close();
        }
    }

    @Test
    @DisplayName("Large scale rebuild - 100K vectors")
    void testLargeScaleRebuild() {
        int nVectors = 100_000;
        int deleteCount = 10_000; // 10%

        System.out.println("Generating 100K vectors...");
        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);

        try (IndexHNSW original = new IndexHNSW(DIMENSION, M)) {
            original.setEfConstruction(100);

            System.out.println("Building original index...");
            long buildStart = System.currentTimeMillis();
            original.add(VectorUtils.flatten(vectors));
            long buildTime = System.currentTimeMillis() - buildStart;
            System.out.printf("Original build: %d ms%n", buildTime);

            System.out.printf("Rebuilding with %d deletions (%.1f%%)...%n",
                    deleteCount, 100.0 * deleteCount / nVectors);

            RebuildResult result = HNSWRebuildUtil.benchmarkRebuild(original, deleteCount);

            System.out.println("=== FAISS HNSW Rebuild Benchmark ===");
            System.out.printf("Original vectors:  %,d%n", result.originalCount);
            System.out.printf("Deleted:           %,d (%.1f%%)%n",
                    result.deletedCount, 100.0 * result.deletedCount / result.originalCount);
            System.out.printf("Remaining:         %,d%n", result.newCount);
            System.out.printf("Extract time:      %,d ms%n", result.extractTimeMs);
            System.out.printf("Build time:        %,d ms%n", result.buildTimeMs);
            System.out.printf("TOTAL BLOCKING:    %,d ms%n", result.totalTimeMs);
            System.out.println("====================================");

            // Verify new index works
            SearchResult search = result.newIndex.search(vectors[50000], 10);
            assertEquals(10, search.ids.length);

            result.newIndex.close();
        }
    }

    @Test
    @DisplayName("Delete all vectors results in empty index")
    void testDeleteAll() {
        int nVectors = 100;
        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);

        try (IndexHNSW original = new IndexHNSW(DIMENSION, M)) {
            original.add(VectorUtils.flatten(vectors));

            Set<Long> allIds = new HashSet<>();
            for (long i = 0; i < nVectors; i++) {
                allIds.add(i);
            }

            RebuildResult result = HNSWRebuildUtil.rebuildExcluding(original, allIds);

            assertEquals(0, result.newCount);
            assertEquals(0, result.newIndex.getNtotal());

            result.newIndex.close();
        }
    }

    @Test
    @DisplayName("Time estimate is reasonable")
    void testTimeEstimate() {
        long estimate = HNSWRebuildUtil.estimateRebuildTimeMs(100_000, 128, 16);

        // Should be in reasonable range (1-60 seconds for 100K vectors)
        assertTrue(estimate > 1000, "Estimate too low: " + estimate);
        assertTrue(estimate < 60000, "Estimate too high: " + estimate);

        System.out.printf("Estimated rebuild time for 100K vectors: %,d ms%n", estimate);
    }
}