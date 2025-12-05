package io.github.faiss.integration;

import io.github.faiss.core.FaissIndex;
import io.github.faiss.core.MetricType;
import io.github.faiss.core.SearchResult;
import io.github.faiss.index.flat.IndexFlatL2;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Function;

/**
 * Managed vector store that integrates FAISS with database persistence.
 *
 * This class provides a complete solution that:
 * - Manages a FAISS index in memory
 * - Automatically persists operations to your database via VectorStorageAdapter
 * - Creates periodic snapshots automatically
 * - Handles recovery from snapshots
 * - Thread-safe for concurrent operations
 * - Handles custom vector IDs (maps to sequential FAISS IDs internally)
 *
 * Usage:
 * <pre>
 * // Create with your database adapter
 * VectorStorageAdapter adapter = new MyDatabaseAdapter();
 * ManagedVectorStore store = new ManagedVectorStore(128, adapter);
 * store.initialize();
 *
 * // Or with custom index factory
 * ManagedVectorStore store = new ManagedVectorStore(
 *     128,
 *     adapter,
 *     dim -> new IndexFlatL2(dim)  // Any index type
 * );
 *
 * // Add vectors - automatically persisted to database
 * store.addVector(1001, new float[]{0.1f, 0.2f, ...});
 *
 * // Search - pure in-memory, very fast
 * SearchResult results = store.search(queryVector, 10);
 *
 * // Delete vectors - automatically persisted
 * store.deleteVector(1001);
 *
 * // Shutdown - creates final snapshot
 * store.close();
 * </pre>
 */
public class ManagedVectorStore implements AutoCloseable {

    private static final Logger logger = LoggerFactory.getLogger(ManagedVectorStore.class);

    private final int dimension;
    private final VectorStorageAdapter storageAdapter;
    private final Function<Integer, FaissIndex> indexFactory;
    private final ReadWriteLock rwLock = new ReentrantReadWriteLock();

    // ID mapping: user ID -> sequential FAISS internal ID
    private final ConcurrentHashMap<Long, Long> userIdToInternalId = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Long> internalIdToUserId = new ConcurrentHashMap<>();
    private long nextInternalId = 0;

    private FaissIndex index;
    private SnapshotManager snapshotManager;
    private boolean initialized = false;
    private volatile boolean closed = false;

    /**
     * Create a managed vector store with default IndexFlatL2.
     * IndexFlatL2 supports custom IDs and is suitable for most use cases.
     *
     * @param dimension       Dimension of vectors
     * @param storageAdapter  Adapter for persisting to your database
     */
    public ManagedVectorStore(int dimension, VectorStorageAdapter storageAdapter) {
        this(dimension, storageAdapter, dim -> new IndexFlatL2(dim));
    }

    /**
     * Create a managed vector store with custom index factory.
     *
     * Note: The index must support add_with_ids for custom ID support.
     * Use IndexFlatL2, IndexFlatIP, or wrap with IndexIDMap.
     *
     * @param dimension       Dimension of vectors
     * @param storageAdapter  Adapter for persisting to your database
     * @param indexFactory    Factory function to create the index
     */
    public ManagedVectorStore(int dimension,
                              VectorStorageAdapter storageAdapter,
                              Function<Integer, FaissIndex> indexFactory) {
        this.dimension = dimension;
        this.storageAdapter = storageAdapter;
        this.indexFactory = indexFactory;
    }

    /**
     * Initialize the vector store.
     *
     * This will:
     * 1. Try to load the latest snapshot from the database
     * 2. Create a new index if no snapshot exists
     * 3. Start the snapshot manager
     */
    public void initialize() {
        if (initialized) {
            logger.warn("ManagedVectorStore already initialized");
            return;
        }

        logger.info("Initializing ManagedVectorStore with dimension={}", dimension);
        long startTime = System.currentTimeMillis();

        try {
            // Try to load snapshot from database
            VectorStorageAdapter.IndexSnapshot snapshot = storageAdapter.getLatestSnapshot();

            if (snapshot != null) {
                logger.info("Loading index from snapshot: {} bytes, {} vectors",
                        snapshot.data.length, snapshot.vectorCount);

                // Deserialize the index
                // Note: The snapshot contains the serialized index type
                index = IndexFlatL2.deserialize(snapshot.data);

                logger.info("Snapshot loaded successfully with {} vectors",
                        index.getNtotal());
            } else {
                logger.info("No snapshot found, creating new index");

                // Create new index using factory
                index = indexFactory.apply(dimension);

                logger.info("Created index type: {}", index.getClass().getSimpleName());
            }

            // Create and start snapshot manager
            snapshotManager = new SnapshotManager(
                    index,
                    storageAdapter,
                    rwLock,
                    10_000,      // Snapshot every 10K operations
                    3_600_000    // Or every 1 hour
            );

            snapshotManager.start();

            initialized = true;
            long elapsed = System.currentTimeMillis() - startTime;

            logger.info("ManagedVectorStore initialized in {}ms with {} vectors",
                    elapsed, index.getNtotal());

        } catch (Exception e) {
            logger.error("Failed to initialize ManagedVectorStore", e);
            throw new RuntimeException("Failed to initialize ManagedVectorStore", e);
        }
    }

    /**
     * Add a single vector to the index.
     *
     * This will:
     * 1. Persist to your database via storageAdapter.onVectorAdded()
     * 2. Update the in-memory FAISS index
     * 3. Trigger snapshot if threshold reached
     *
     * @param vectorId  The ID of the vector
     * @param vector    The vector data (must be dimension floats)
     */
    public void addVector(long vectorId, float[] vector) {
        checkInitialized();
        checkNotClosed();

        if (vector.length != dimension) {
            throw new IllegalArgumentException(
                    String.format("Vector dimension mismatch: expected %d, got %d",
                            dimension, vector.length)
            );
        }

        long timestamp = System.currentTimeMillis();

        // 1. Notify database adapter
        storageAdapter.onVectorAdded(vectorId, vector, timestamp);

        // 2. Update in-memory FAISS index with ID mapping
        rwLock.writeLock().lock();
        try {
            // Generate sequential internal ID and store mapping
            long internalId = nextInternalId++;
            userIdToInternalId.put(vectorId, internalId);
            internalIdToUserId.put(internalId, vectorId);

            // Add to FAISS with sequential ID (FAISS assigns IDs 0, 1, 2, ...)
            index.add(vector);
        } finally {
            rwLock.writeLock().unlock();
        }

        // 3. Record operation for snapshot manager
        snapshotManager.recordOperation();

        logger.debug("Added vector id={} (internal={})", vectorId, nextInternalId - 1);
    }

    /**
     * Add multiple vectors in a batch.
     *
     * @param vectorIds  Array of vector IDs
     * @param vectors    Flattened array of vectors (vectorIds.length * dimension floats)
     */
    public void addVectors(long[] vectorIds, float[] vectors) {
        checkInitialized();
        checkNotClosed();

        int count = vectorIds.length;
        if (vectors.length != count * dimension) {
            throw new IllegalArgumentException(
                    String.format("Vector data size mismatch: expected %d floats, got %d",
                            count * dimension, vectors.length)
            );
        }

        long timestamp = System.currentTimeMillis();

        // 1. Notify database adapter
        storageAdapter.onVectorsAdded(vectorIds, vectors, count, dimension, timestamp);

        // 2. Update in-memory FAISS index with ID mapping
        rwLock.writeLock().lock();
        try {
            // Store mappings for all vectors in batch
            for (long vectorId : vectorIds) {
                long internalId = nextInternalId++;
                userIdToInternalId.put(vectorId, internalId);
                internalIdToUserId.put(internalId, vectorId);
            }

            // Add all vectors to FAISS (FAISS assigns sequential IDs)
            index.add(vectors);
        } finally {
            rwLock.writeLock().unlock();
        }

        // 3. Record operations
        snapshotManager.recordOperations(count);

        logger.debug("Added {} vectors", count);
    }

    /**
     * Delete a vector from the index.
     *
     * @param vectorId  The ID of the vector to delete
     */
    public void deleteVector(long vectorId) {
        checkInitialized();
        checkNotClosed();

        long timestamp = System.currentTimeMillis();

        // 1. Notify database adapter
        storageAdapter.onVectorRemoved(vectorId, timestamp);

        // 2. Remove from in-memory FAISS index
        rwLock.writeLock().lock();
        try {
            // Look up internal ID and remove from FAISS
            Long internalId = userIdToInternalId.get(vectorId);
            if (internalId != null) {
                index.removeIds(new long[]{internalId});

                // Remove from ID mappings
                userIdToInternalId.remove(vectorId);
                internalIdToUserId.remove(internalId);
            }
        } finally {
            rwLock.writeLock().unlock();
        }

        // 3. Record operation
        snapshotManager.recordOperation();

        logger.debug("Deleted vector id={}", vectorId);
    }

    /**
     * Delete multiple vectors in a batch.
     *
     * @param vectorIds  Array of vector IDs to delete
     */
    public void deleteVectors(long[] vectorIds) {
        checkInitialized();
        checkNotClosed();

        long timestamp = System.currentTimeMillis();

        // 1. Notify database adapter
        storageAdapter.onVectorsRemoved(vectorIds, vectorIds.length, timestamp);

        // 2. Remove from in-memory FAISS index
        rwLock.writeLock().lock();
        try {
            // Collect internal IDs for all vectors to delete
            long[] internalIds = new long[vectorIds.length];
            int count = 0;

            for (long vectorId : vectorIds) {
                Long internalId = userIdToInternalId.get(vectorId);
                if (internalId != null) {
                    internalIds[count++] = internalId;

                    // Remove from ID mappings
                    userIdToInternalId.remove(vectorId);
                    internalIdToUserId.remove(internalId);
                }
            }

            // Remove from FAISS if we found any valid IDs
            if (count > 0) {
                long[] idsToRemove = java.util.Arrays.copyOf(internalIds, count);
                index.removeIds(idsToRemove);
            }
        } finally {
            rwLock.writeLock().unlock();
        }

        // 3. Record operations
        snapshotManager.recordOperations(vectorIds.length);

        logger.debug("Deleted {} vectors", vectorIds.length);
    }

    /**
     * Search for k nearest neighbors.
     *
     * This is a pure in-memory operation - very fast!
     * Multiple threads can search concurrently.
     *
     * @param query  Query vector (must be dimension floats)
     * @param k      Number of nearest neighbors to return
     * @return Search results with IDs and distances
     */
    public SearchResult search(float[] query, int k) {
        checkInitialized();
        checkNotClosed();

        if (query.length != dimension) {
            throw new IllegalArgumentException(
                    String.format("Query dimension mismatch: expected %d, got %d",
                            dimension, query.length)
            );
        }

        SearchResult result;
        rwLock.readLock().lock();
        try {
            result = index.search(query, k);

            // Translate internal IDs back to user IDs
            for (int i = 0; i < result.ids.length; i++) {
                long internalId = result.ids[i];
                if (internalId >= 0) {  // -1 means no result
                    Long userId = internalIdToUserId.get(internalId);
                    if (userId != null) {
                        result.ids[i] = userId;
                    }
                }
            }
        } finally {
            rwLock.readLock().unlock();
        }

        return result;
    }

    /**
     * Force creation of a snapshot immediately.
     *
     * @return Result of the snapshot operation
     */
    public SnapshotManager.SnapshotResult forceSnapshot() {
        checkInitialized();
        checkNotClosed();

        logger.info("Forcing immediate snapshot");
        return snapshotManager.createSnapshotNow();
    }

    /**
     * Get statistics about the vector store.
     */
    public VectorStoreStats getStats() {
        checkInitialized();

        long vectorCount = 0;
        rwLock.readLock().lock();
        try {
            vectorCount = index.getNtotal();
        } finally {
            rwLock.readLock().unlock();
        }

        SnapshotManager.SnapshotStats snapshotStats = snapshotManager.getStats();

        return new VectorStoreStats(
                dimension,
                vectorCount,
                snapshotStats.operationsSinceLastSnapshot,
                snapshotStats.lastSnapshotTime,
                snapshotStats.lastSnapshotVectorCount,
                initialized,
                !closed
        );
    }

    /**
     * Get the underlying FAISS index (for advanced operations).
     * Use with caution - direct modifications bypass the storage adapter!
     */
    public FaissIndex getIndex() {
        checkInitialized();
        return index;
    }

    /**
     * Get the read-write lock for external synchronization.
     */
    public ReadWriteLock getLock() {
        return rwLock;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }

        logger.info("Closing ManagedVectorStore");

        // Shutdown snapshot manager (creates final snapshot)
        if (snapshotManager != null) {
            snapshotManager.shutdown();
        }

        // Close the index
        if (index != null) {
            index.close();
        }

        closed = true;
        logger.info("ManagedVectorStore closed");
    }

    private void checkInitialized() {
        if (!initialized) {
            throw new IllegalStateException(
                    "ManagedVectorStore not initialized. Call initialize() first."
            );
        }
    }

    private void checkNotClosed() {
        if (closed) {
            throw new IllegalStateException("ManagedVectorStore is closed");
        }
    }

    /**
     * Statistics about the vector store.
     */
    public static class VectorStoreStats {
        public final int dimension;
        public final long vectorCount;
        public final long operationsSinceLastSnapshot;
        public final long lastSnapshotTime;
        public final long lastSnapshotVectorCount;
        public final boolean initialized;
        public final boolean running;

        public VectorStoreStats(int dimension,
                                long vectorCount,
                                long operationsSinceLastSnapshot,
                                long lastSnapshotTime,
                                long lastSnapshotVectorCount,
                                boolean initialized,
                                boolean running) {
            this.dimension = dimension;
            this.vectorCount = vectorCount;
            this.operationsSinceLastSnapshot = operationsSinceLastSnapshot;
            this.lastSnapshotTime = lastSnapshotTime;
            this.lastSnapshotVectorCount = lastSnapshotVectorCount;
            this.initialized = initialized;
            this.running = running;
        }

        @Override
        public String toString() {
            return String.format(
                    "VectorStoreStats{dimension=%d, vectors=%d, ops_since_snapshot=%d, " +
                            "last_snapshot_vectors=%d, initialized=%s, running=%s}",
                    dimension, vectorCount, operationsSinceLastSnapshot,
                    lastSnapshotVectorCount, initialized, running
            );
        }
    }
}