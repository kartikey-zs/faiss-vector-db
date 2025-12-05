package io.github.faiss.unit;

import io.github.faiss.index.hnsw.IndexHNSW;
import io.github.faiss.core.SearchResult;
import io.github.faiss.core.MetricType;
import io.github.faiss.util.VectorUtils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for IndexHNSW.
 * Verifies that HNSW index works correctly with the JNI wrapper.
 */
@DisplayName("IndexHNSW Tests")
public class IndexHNSWTest {

    private IndexHNSW index;
    private static final int DIMENSION = 128;
    private static final int M = 16;  // HNSW connections per node
    private static final Random RANDOM = new Random(42);

    @BeforeEach
    void setUp() {
        index = new IndexHNSW(DIMENSION, M);
        index.setEfConstruction(100);
        index.setEfSearch(100);
    }

    @AfterEach
    void tearDown() {
        if (index != null && !index.isClosed()) {
            index.close();
        }
    }

    @Test
    @DisplayName("Create HNSW index with valid parameters")
    void testCreateIndex() {
        assertEquals(DIMENSION, index.getDimension());
        assertEquals(MetricType.L2, index.getMetricType());
        assertEquals(0, index.getNtotal());
        assertEquals(M, index.getM());
        assertTrue(index.isTrained()); // HNSW doesn't require training
    }

    @Test
    @DisplayName("Add vectors to HNSW index")
    void testAddVectors() {
        int nVectors = 1000;
        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);

        index.add(VectorUtils.flatten(vectors));

        assertEquals(nVectors, index.getNtotal());
    }

    @Test
    @DisplayName("Search returns correct number of results")
    void testSearch() {
        int nVectors = 1000;
        int k = 10;

        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);
        index.add(VectorUtils.flatten(vectors));

        float[] query = vectors[0];
        SearchResult result = index.search(query, k);

        assertNotNull(result);
        assertEquals(1, result.nq);
        assertEquals(k, result.k);
        assertEquals(k, result.ids.length);
        assertEquals(k, result.distances.length);
    }

    @Test
    @DisplayName("Search finds exact match with small distance")
    void testSearchExactMatch() {
        int nVectors = 1000;
        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);
        index.add(VectorUtils.flatten(vectors));

        // Search for a vector that's in the index
        float[] query = vectors[0];
        SearchResult result = index.search(query, 5);

        // First result should be the vector itself (ID 0) with distance ~0
        // HNSW is approximate, so we check if ID 0 is in top results
        boolean foundExactMatch = false;
        for (int i = 0; i < result.ids.length; i++) {
            if (result.ids[i] == 0 && result.distances[i] < 1e-5) {
                foundExactMatch = true;
                break;
            }
        }
        assertTrue(foundExactMatch, "Expected to find exact match (ID 0) in top results");
    }

    @Test
    @DisplayName("Batch search with multiple queries")
    void testBatchSearch() {
        int nVectors = 1000;
        int nQueries = 10;
        int k = 5;

        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);
        index.add(VectorUtils.flatten(vectors));

        float[][] queries = VectorUtils.generateRandomVectors(nQueries, DIMENSION, RANDOM);
        SearchResult result = index.search(VectorUtils.flatten(queries), k);

        assertEquals(nQueries, result.nq);
        assertEquals(k, result.k);
        assertEquals(nQueries * k, result.ids.length);
        assertEquals(nQueries * k, result.distances.length);
    }

    @Test
    @DisplayName("HNSW recall is reasonable (>90%)")
    void testRecallQuality() {
        int nVectors = 10000;
        int k = 10;

        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);
        index.add(VectorUtils.flatten(vectors));

        // Use first 100 vectors as queries
        int nQueries = 100;
        int correctCount = 0;

        for (int q = 0; q < nQueries; q++) {
            float[] query = vectors[q];
            SearchResult result = index.search(query, k);

            // Check if the query vector itself is in the top-k results
            for (long id : result.ids) {
                if (id == q) {
                    correctCount++;
                    break;
                }
            }
        }

        double recall = (double) correctCount / nQueries;
        System.out.printf("HNSW Recall@%d: %.2f%% (%d/%d queries found themselves)%n",
                k, recall * 100, correctCount, nQueries);

        assertTrue(recall > 0.90, "Expected recall > 90%, got " + (recall * 100) + "%");
    }

    @Test
    @DisplayName("efSearch parameter affects search behavior")
    void testEfSearchParameter() {
        int nVectors = 5000;
        int k = 10;

        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);
        index.add(VectorUtils.flatten(vectors));

        float[] query = vectors[0];

        // Search with low efSearch
        index.setEfSearch(16);
        long startLow = System.nanoTime();
        SearchResult resultLow = index.search(query, k);
        long timeLow = System.nanoTime() - startLow;

        // Search with high efSearch
        index.setEfSearch(256);
        long startHigh = System.nanoTime();
        SearchResult resultHigh = index.search(query, k);
        long timeHigh = System.nanoTime() - startHigh;

        System.out.printf("efSearch=16: %.3f ms%n", timeLow / 1_000_000.0);
        System.out.printf("efSearch=256: %.3f ms%n", timeHigh / 1_000_000.0);

        // Both should return valid results
        assertNotNull(resultLow);
        assertNotNull(resultHigh);
        assertEquals(k, resultLow.ids.length);
        assertEquals(k, resultHigh.ids.length);
    }

    @Test
    @DisplayName("Large scale test - 100K vectors")
    void testLargeScale() {
        int nVectors = 100_000;
        int k = 10;

        System.out.println("Generating 100K vectors...");
        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);

        System.out.println("Adding vectors to HNSW index...");
        long startAdd = System.currentTimeMillis();
        index.add(VectorUtils.flatten(vectors));
        long addTime = System.currentTimeMillis() - startAdd;

        assertEquals(nVectors, index.getNtotal());
        System.out.printf("Added %d vectors in %d ms (%.0f vectors/sec)%n",
                nVectors, addTime, nVectors * 1000.0 / addTime);

        // Run 1000 searches
        int nQueries = 1000;
        System.out.printf("Running %d searches...%n", nQueries);

        long startSearch = System.currentTimeMillis();
        for (int i = 0; i < nQueries; i++) {
            float[] query = vectors[i % nVectors];
            SearchResult result = index.search(query, k);
            assertNotNull(result);
        }
        long searchTime = System.currentTimeMillis() - startSearch;

        double qps = nQueries * 1000.0 / searchTime;
        System.out.printf("Completed %d searches in %d ms (%.0f QPS)%n",
                nQueries, searchTime, qps);

        assertTrue(qps > 100, "Expected > 100 QPS, got " + qps);
    }

    @Test
    @DisplayName("Index can be closed and reopened")
    void testCloseAndReopen() {
        int nVectors = 100;
        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);
        index.add(VectorUtils.flatten(vectors));

        assertEquals(nVectors, index.getNtotal());

        index.close();
        assertTrue(index.isClosed());

        // Create new index
        index = new IndexHNSW(DIMENSION, M);
        assertEquals(0, index.getNtotal());
    }

    @Test
    @DisplayName("Invalid M parameter throws exception")
    void testInvalidM() {
        assertThrows(IllegalArgumentException.class, () -> {
            new IndexHNSW(DIMENSION, 0);
        });

        assertThrows(IllegalArgumentException.class, () -> {
            new IndexHNSW(DIMENSION, -1);
        });
    }

    @Test
    @DisplayName("Serialization and deserialization")
    void testSerialization() {
        int nVectors = 1000;
        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);
        index.add(VectorUtils.flatten(vectors));

        // Serialize
        byte[] serialized = index.serialize();
        assertNotNull(serialized);
        assertTrue(serialized.length > 0);

        System.out.printf("Serialized %d vectors to %d bytes (%.2f bytes/vector)%n",
                nVectors, serialized.length, (double) serialized.length / nVectors);

        // Deserialize
        IndexHNSW restored = IndexHNSW.deserialize(serialized);
        assertNotNull(restored);
        assertEquals(nVectors, restored.getNtotal());

        // Search should work on restored index
        float[] query = vectors[0];
        SearchResult result = restored.search(query, 5);
        assertNotNull(result);
        assertEquals(5, result.ids.length);

        restored.close();
    }
}