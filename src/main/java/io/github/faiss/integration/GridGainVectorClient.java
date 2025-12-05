package io.github.faiss.integration;

import io.github.faiss.core.MetricType;
import io.github.faiss.index.hnsw.IndexHNSW;
import org.apache.ignite.client.IgniteClient;
import org.apache.ignite.sql.ResultSet;
import org.apache.ignite.sql.SqlRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Closeable;
import java.util.ArrayList;
import java.util.List;

/**
 * GridGain client for fetching vectors and building FAISS indexes.
 *
 * Connects to a GridGain 9 cluster via thin client, fetches vectors
 * from a specified table, and builds FAISS HNSW indexes.
 *
 * Example usage:
 * <pre>
 * try (GridGainVectorClient client = GridGainVectorClient.connect("localhost:10800")) {
 *     IndexHNSW index = client.buildHNSWIndex("vectors", "id", "embedding", 128);
 *     // Use index for searches
 * }
 * </pre>
 */
public class GridGainVectorClient implements Closeable {
    private static final Logger logger = LoggerFactory.getLogger(GridGainVectorClient.class);

    private final IgniteClient client;
    private final String[] addresses;

    /**
     * Result of fetching vectors from GridGain.
     */
    public static class VectorFetchResult {
        public final float[] vectors;      // Flat array of all vectors
        public final long[] ids;           // Original IDs from GridGain
        public final int count;            // Number of vectors
        public final int dimension;        // Vector dimension
        public final long fetchTimeMs;     // Time to fetch from GridGain

        public VectorFetchResult(float[] vectors, long[] ids, int dimension, long fetchTimeMs) {
            this.vectors = vectors;
            this.ids = ids;
            this.count = ids.length;
            this.dimension = dimension;
            this.fetchTimeMs = fetchTimeMs;
        }
    }

    /**
     * Result of building an index from GridGain data.
     */
    public static class IndexBuildResult {
        public final IndexHNSW index;
        public final VectorFetchResult fetchResult;
        public final long buildTimeMs;
        public final long totalTimeMs;

        public IndexBuildResult(IndexHNSW index, VectorFetchResult fetchResult, long buildTimeMs) {
            this.index = index;
            this.fetchResult = fetchResult;
            this.buildTimeMs = buildTimeMs;
            this.totalTimeMs = fetchResult.fetchTimeMs + buildTimeMs;
        }

        @Override
        public String toString() {
            return String.format(
                    "IndexBuildResult[vectors=%d, dim=%d, fetchMs=%d, buildMs=%d, totalMs=%d]",
                    fetchResult.count, fetchResult.dimension,
                    fetchResult.fetchTimeMs, buildTimeMs, totalTimeMs);
        }
    }

    private GridGainVectorClient(IgniteClient client, String[] addresses) {
        this.client = client;
        this.addresses = addresses;
    }

    /**
     * Connect to GridGain cluster.
     *
     * @param addresses Comma-separated list of addresses (e.g., "host1:10800,host2:10800")
     * @return Connected client
     */
    public static GridGainVectorClient connect(String addresses) {
        String[] addressArray = addresses.split(",");
        for (int i = 0; i < addressArray.length; i++) {
            addressArray[i] = addressArray[i].trim();
        }

        logger.info("Connecting to GridGain cluster: {}", addresses);

        IgniteClient igniteClient = IgniteClient.builder()
                .addresses(addressArray)
                .build();

        logger.info("Connected to GridGain cluster");
        return new GridGainVectorClient(igniteClient, addressArray);
    }

    /**
     * Fetch all vectors from a table.
     *
     * @param tableName Name of the table
     * @param idColumn Name of the ID column (must be BIGINT or INT)
     * @param vectorColumn Name of the vector column (FLOAT array or similar)
     * @param dimension Expected vector dimension
     * @return Fetch result with vectors and IDs
     */
    public VectorFetchResult fetchVectors(String tableName, String idColumn,
                                          String vectorColumn, int dimension) {
        return fetchVectors(tableName, idColumn, vectorColumn, dimension, null);
    }

    /**
     * Fetch vectors from a table with optional WHERE clause.
     *
     * @param tableName Name of the table
     * @param idColumn Name of the ID column
     * @param vectorColumn Name of the vector column
     * @param dimension Expected vector dimension
     * @param whereClause Optional WHERE clause (without "WHERE" keyword), null for all rows
     * @return Fetch result with vectors and IDs
     */
    public VectorFetchResult fetchVectors(String tableName, String idColumn,
                                          String vectorColumn, int dimension,
                                          String whereClause) {
        String sql = String.format("SELECT %s, %s FROM %s", idColumn, vectorColumn, tableName);
        if (whereClause != null && !whereClause.isEmpty()) {
            sql += " WHERE " + whereClause;
        }

        logger.info("Fetching vectors: {}", sql);
        long startTime = System.currentTimeMillis();

        List<Long> idList = new ArrayList<>();
        List<float[]> vectorList = new ArrayList<>();

        try (ResultSet<SqlRow> rs = client.sql().execute(null, sql)) {
            while (rs.hasNext()) {
                SqlRow row = rs.next();

                // Get ID (handle both INT and BIGINT)
                long id;
                Object idObj = row.value(0);
                if (idObj instanceof Long) {
                    id = (Long) idObj;
                } else if (idObj instanceof Integer) {
                    id = ((Integer) idObj).longValue();
                } else {
                    throw new RuntimeException("Unsupported ID type: " + idObj.getClass());
                }

                // Get vector - handle various formats
                float[] vector = parseVector(row.value(1), dimension);

                idList.add(id);
                vectorList.add(vector);
            }
        }

        long fetchTimeMs = System.currentTimeMillis() - startTime;

        // Convert to flat arrays
        int count = idList.size();
        long[] ids = new long[count];
        float[] vectors = new float[count * dimension];

        for (int i = 0; i < count; i++) {
            ids[i] = idList.get(i);
            System.arraycopy(vectorList.get(i), 0, vectors, i * dimension, dimension);
        }

        logger.info("Fetched {} vectors in {} ms ({} vectors/sec)",
                count, fetchTimeMs, count * 1000L / Math.max(1, fetchTimeMs));

        return new VectorFetchResult(vectors, ids, dimension, fetchTimeMs);
    }

    /**
     * Parse vector from various SQL result formats.
     */
    private float[] parseVector(Object value, int expectedDimension) {
        if (value == null) {
            throw new RuntimeException("Null vector value");
        }

        float[] result;

        if (value instanceof float[]) {
            result = (float[]) value;
        } else if (value instanceof Float[]) {
            Float[] boxed = (Float[]) value;
            result = new float[boxed.length];
            for (int i = 0; i < boxed.length; i++) {
                result[i] = boxed[i];
            }
        } else if (value instanceof double[]) {
            double[] doubles = (double[]) value;
            result = new float[doubles.length];
            for (int i = 0; i < doubles.length; i++) {
                result[i] = (float) doubles[i];
            }
        } else if (value instanceof Double[]) {
            Double[] boxed = (Double[]) value;
            result = new float[boxed.length];
            for (int i = 0; i < boxed.length; i++) {
                result[i] = boxed[i].floatValue();
            }
        } else if (value instanceof byte[]) {
            // VARBINARY format - convert bytes to floats
            result = bytesToFloats((byte[]) value);
        } else if (value instanceof String) {
            // Parse comma-separated or JSON-like format
            result = parseVectorString((String) value, expectedDimension);
        } else {
            throw new RuntimeException("Unsupported vector type: " + value.getClass());
        }

        if (result.length != expectedDimension) {
            throw new RuntimeException(String.format(
                    "Vector dimension mismatch: expected %d, got %d", expectedDimension, result.length));
        }

        return result;
    }

    /**
     * Convert byte array (VARBINARY) to float array.
     * Assumes little-endian IEEE 754 floats (4 bytes each).
     */
    private float[] bytesToFloats(byte[] bytes) {
        if (bytes.length % 4 != 0) {
            throw new RuntimeException(
                    "Invalid VARBINARY length for float array: " + bytes.length + " (must be multiple of 4)");
        }

        int floatCount = bytes.length / 4;
        float[] result = new float[floatCount];

        java.nio.ByteBuffer buffer = java.nio.ByteBuffer.wrap(bytes);
        buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN);

        for (int i = 0; i < floatCount; i++) {
            result[i] = buffer.getFloat();
        }

        return result;
    }

    /**
     * Convert float array to byte array (VARBINARY).
     * Uses little-endian IEEE 754 format.
     */
    public static byte[] floatsToBytes(float[] floats) {
        java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate(floats.length * 4);
        buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN);

        for (float f : floats) {
            buffer.putFloat(f);
        }

        return buffer.array();
    }

    /**
     * Parse vector from string format (e.g., "[1.0, 2.0, 3.0]" or "1.0,2.0,3.0").
     */
    private float[] parseVectorString(String str, int expectedDimension) {
        str = str.trim();
        if (str.startsWith("[")) {
            str = str.substring(1);
        }
        if (str.endsWith("]")) {
            str = str.substring(0, str.length() - 1);
        }

        String[] parts = str.split(",");
        float[] result = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            result[i] = Float.parseFloat(parts[i].trim());
        }
        return result;
    }

    /**
     * Build HNSW index from vectors in a GridGain table.
     *
     * @param tableName Name of the table
     * @param idColumn Name of the ID column
     * @param vectorColumn Name of the vector column
     * @param dimension Vector dimension
     * @return Build result with index and timing metrics
     */
    public IndexBuildResult buildHNSWIndex(String tableName, String idColumn,
                                           String vectorColumn, int dimension) {
        return buildHNSWIndex(tableName, idColumn, vectorColumn, dimension,
                16, 100, 100, MetricType.L2);
    }

    /**
     * Build HNSW index with custom parameters.
     *
     * @param tableName Name of the table
     * @param idColumn Name of the ID column
     * @param vectorColumn Name of the vector column
     * @param dimension Vector dimension
     * @param M HNSW M parameter
     * @param efConstruction efConstruction parameter
     * @param efSearch efSearch parameter
     * @param metric Distance metric
     * @return Build result with index and timing metrics
     */
    public IndexBuildResult buildHNSWIndex(String tableName, String idColumn,
                                           String vectorColumn, int dimension,
                                           int M, int efConstruction, int efSearch,
                                           MetricType metric) {
        // Fetch vectors
        VectorFetchResult fetchResult = fetchVectors(tableName, idColumn, vectorColumn, dimension);

        // Build index
        logger.info("Building HNSW index: M={}, efConstruction={}", M, efConstruction);
        long buildStart = System.currentTimeMillis();

        IndexHNSW index = new IndexHNSW(dimension, M, metric);
        index.setEfConstruction(efConstruction);
        index.setEfSearch(efSearch);

        if (fetchResult.count > 0) {
            index.add(fetchResult.vectors);
        }

        long buildTimeMs = System.currentTimeMillis() - buildStart;

        logger.info("Built HNSW index: {} vectors in {} ms ({} vectors/sec)",
                fetchResult.count, buildTimeMs,
                fetchResult.count * 1000L / Math.max(1, buildTimeMs));

        return new IndexBuildResult(index, fetchResult, buildTimeMs);
    }

    /**
     * Execute a SQL query and return results.
     */
    public ResultSet<SqlRow> executeQuery(String sql) {
        return client.sql().execute(null, sql);
    }

    /**
     * Execute a SQL statement (INSERT, UPDATE, DELETE, DDL).
     */
    public void executeStatement(String sql) {
        client.sql().execute(null, sql);
    }

    /**
     * Get the underlying Ignite client for advanced operations.
     */
    public IgniteClient getIgniteClient() {
        return client;
    }

    /**
     * Insert a vector into a table.
     * Converts float[] to VARBINARY format.
     *
     * @param tableName Table name
     * @param id Vector ID
     * @param vector Vector data
     */
    public void insertVector(String tableName, long id, float[] vector) {
        byte[] bytes = floatsToBytes(vector);
        String sql = String.format("INSERT INTO %s (id, embedding) VALUES (?, ?)", tableName);
        client.sql().execute(null, sql, id, bytes);
    }

    /**
     * Insert multiple vectors in a batch.
     *
     * @param tableName Table name
     * @param ids Vector IDs
     * @param vectors Flat array of vectors
     * @param dimension Vector dimension
     */
    public void insertVectors(String tableName, long[] ids, float[] vectors, int dimension) {
        if (vectors.length != ids.length * dimension) {
            throw new IllegalArgumentException("Vector array size mismatch");
        }

        logger.info("Inserting {} vectors into {}", ids.length, tableName);
        long startTime = System.currentTimeMillis();

        String sql = String.format("INSERT INTO %s (id, embedding) VALUES (?, ?)", tableName);

        for (int i = 0; i < ids.length; i++) {
            float[] vector = new float[dimension];
            System.arraycopy(vectors, i * dimension, vector, 0, dimension);
            byte[] bytes = floatsToBytes(vector);
            client.sql().execute(null, sql, ids[i], bytes);
        }

        long elapsed = System.currentTimeMillis() - startTime;
        logger.info("Inserted {} vectors in {} ms ({} vectors/sec)",
                ids.length, elapsed, ids.length * 1000L / Math.max(1, elapsed));
    }

    /**
     * Check if connected to GridGain.
     */
    public boolean isConnected() {
        try {
            // Try a simple query to check connection
            client.sql().execute(null, "SELECT 1");
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void close() {
        if (client != null) {
            logger.info("Closing GridGain connection");
            try {
                client.close();
            } catch (Exception e) {
                logger.warn("Error closing GridGain client", e);
            }
        }
    }

    @Override
    public String toString() {
        return String.format("GridGainVectorClient[addresses=%s]", String.join(",", addresses));
    }
}