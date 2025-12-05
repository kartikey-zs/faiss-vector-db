package io.github.faiss.unit;

import io.github.faiss.index.flat.IndexFlatL2;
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
 * Unit tests for IndexFlatL2.
 */
@DisplayName("IndexFlatL2 Tests")
public class IndexFlatL2Test {

    private IndexFlatL2 index;
    private static final int DIMENSION = 128;
    private static final Random RANDOM = new Random(42);

    @BeforeEach
    void setUp() {
        index = new IndexFlatL2(DIMENSION);
    }

    @AfterEach
    void tearDown() {
        if (index != null && !index.isClosed()) {
            index.close();
        }
    }

    @Test
    @DisplayName("Create index with valid dimension")
    void testCreateIndex() {
        assertEquals(DIMENSION, index.getDimension());
        assertEquals(MetricType.L2, index.getMetricType());
        assertEquals(0, index.getNtotal());
        assertTrue(index.isTrained()); // Flat indexes are always trained
    }

    @Test
    @DisplayName("Add vectors to index")
    void testAddVectors() {
        int nVectors = 100;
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
    @DisplayName("Search finds exact match at distance 0")
    void testSearchExactMatch() {
        int nVectors = 100;
        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);
        index.add(VectorUtils.flatten(vectors));

        // Search for a vector that's in the index
        float[] query = vectors[0];
        SearchResult result = index.search(query, 5);

        // First result should be the vector itself with distance 0
        assertEquals(0, result.ids[0]);
        assertEquals(0.0f, result.distances[0], 1e-6);
    }

    @Test
    @DisplayName("Add with custom IDs is not supported for IndexFlat")
    void testAddWithIds() {
        int nVectors = 100;
        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);

        long[] ids = new long[nVectors];
        for (int i = 0; i < nVectors; i++) {
            ids[i] = 1000 + i;
        }

        // IndexFlat doesn't support add_with_ids natively in FAISS
        // This is expected to throw an exception
        assertThrows(Exception.class, () -> {
            index.addWithIds(VectorUtils.flatten(vectors), ids);
        });

        // Note: To use custom IDs with Flat indexes, wrap with IndexIDMap:
        // IndexIDMap idMapIndex = new IndexIDMap(new IndexFlatL2(dimension));
        // idMapIndex.addWithIds(vectors, ids);
    }

    @Test
    @DisplayName("Multiple queries in single search")
    void testBatchSearch() {
        int nVectors = 100;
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
    @DisplayName("Reset clears all vectors")
    void testReset() {
        int nVectors = 100;
        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);
        index.add(VectorUtils.flatten(vectors));

        assertEquals(nVectors, index.getNtotal());

        index.reset();
        assertEquals(0, index.getNtotal());
    }

    @Test
    @DisplayName("Close index makes it unusable")
    void testClose() {
        index.close();
        assertTrue(index.isClosed());

        assertThrows(IllegalStateException.class, () -> {
            index.getNtotal();
        });
    }

    @Test
    @DisplayName("Invalid dimension throws exception")
    void testInvalidDimension() {
        assertThrows(IllegalArgumentException.class, () -> {
            new IndexFlatL2(0);
        });

        assertThrows(IllegalArgumentException.class, () -> {
            new IndexFlatL2(-10);
        });
    }

    @Test
    @DisplayName("Invalid vector array throws exception")
    void testInvalidVectorArray() {
        float[] invalidVectors = new float[DIMENSION + 1]; // Not multiple of dimension

        assertThrows(IllegalArgumentException.class, () -> {
            index.add(invalidVectors);
        });
    }

    @Test
    @DisplayName("Statistics are updated correctly")
    void testStatistics() {
        int nVectors = 100;
        float[][] vectors = VectorUtils.generateRandomVectors(nVectors, DIMENSION, RANDOM);

        index.add(VectorUtils.flatten(vectors));

        var stats = index.getStats();
        assertEquals(nVectors, stats.getNtotal());
        assertTrue(stats.isTrained());
        assertTrue(stats.getAddTimeMs() >= 0);
    }
}
