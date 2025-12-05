package io.github.faiss.integration;

/**
 * Interface for persisting vector operations to a database.
 *
 * Implement this interface to connect FAISS to your database.
 * When vectors are added/removed from the FAISS index, these methods
 * will be called to persist the changes to your database.
 *
 * Example implementation:
 * <pre>
 * public class MyDatabaseAdapter implements VectorStorageAdapter {
 *     private final Connection dbConnection;
 *
 *     {@literal @}Override
 *     public void onVectorAdded(long vectorId, float[] vector, long timestamp) {
 *         String sql = "INSERT INTO vectors (id, vector, created_at) VALUES (?, ?, ?)";
 *         // ... execute SQL
 *     }
 *
 *     {@literal @}Override
 *     public void onVectorRemoved(long vectorId, long timestamp) {
 *         String sql = "UPDATE vectors SET deleted = true WHERE id = ?";
 *         // ... execute SQL
 *     }
 *
 *     {@literal @}Override
 *     public void onSnapshotCreated(byte[] snapshotData, long timestamp, long vectorCount) {
 *         String sql = "INSERT INTO index_snapshots (data, timestamp, count) VALUES (?, ?, ?)";
 *         // ... execute SQL
 *     }
 * }
 * </pre>
 */
public interface VectorStorageAdapter {

    /**
     * Called when a vector is added to the index.
     *
     * @param vectorId   The ID of the vector
     * @param vector     The vector data (dimension floats)
     * @param timestamp  The timestamp when this operation occurred (milliseconds since epoch)
     */
    void onVectorAdded(long vectorId, float[] vector, long timestamp);

    /**
     * Called when multiple vectors are added to the index.
     *
     * @param vectorIds  Array of vector IDs
     * @param vectors    Flattened array of vectors (n * dimension floats)
     * @param count      Number of vectors being added
     * @param dimension  Dimension of each vector
     * @param timestamp  The timestamp when this operation occurred
     */
    default void onVectorsAdded(long[] vectorIds, float[] vectors, int count, int dimension, long timestamp) {
        // Default implementation: call onVectorAdded for each vector
        for (int i = 0; i < count; i++) {
            float[] vector = new float[dimension];
            System.arraycopy(vectors, i * dimension, vector, 0, dimension);
            onVectorAdded(vectorIds[i], vector, timestamp);
        }
    }

    /**
     * Called when a vector is removed from the index.
     *
     * @param vectorId   The ID of the vector that was removed
     * @param timestamp  The timestamp when this operation occurred
     */
    void onVectorRemoved(long vectorId, long timestamp);

    /**
     * Called when multiple vectors are removed from the index.
     *
     * @param vectorIds  Array of vector IDs that were removed
     * @param count      Number of vectors being removed
     * @param timestamp  The timestamp when this operation occurred
     */
    default void onVectorsRemoved(long[] vectorIds, int count, long timestamp) {
        // Default implementation: call onVectorRemoved for each vector
        for (int i = 0; i < count; i++) {
            onVectorRemoved(vectorIds[i], timestamp);
        }
    }

    /**
     * Called when a snapshot of the index is created.
     *
     * @param snapshotData  The serialized index data
     * @param timestamp     The timestamp when the snapshot was created
     * @param vectorCount   The number of vectors in the snapshot
     */
    void onSnapshotCreated(byte[] snapshotData, long timestamp, long vectorCount);

    /**
     * Called when the index is being initialized/recovered.
     * Return the latest snapshot if available, or null if none exists.
     *
     * @return The latest snapshot data, or null if no snapshot exists
     */
    IndexSnapshot getLatestSnapshot();

    /**
     * Represents a snapshot of the index stored in the database.
     */
    class IndexSnapshot {
        public final byte[] data;
        public final long timestamp;
        public final long vectorCount;

        public IndexSnapshot(byte[] data, long timestamp, long vectorCount) {
            this.data = data;
            this.timestamp = timestamp;
            this.vectorCount = vectorCount;
        }
    }
}
