/**
 * Implementation Example: Vector Store Integration with FAISS
 *
 * This file demonstrates the three-phase migration path:
 * - Phase 1: Memory-only (simple start)
 * - Phase 2: Snapshot-based (faster restarts)
 * - Phase 3: Pluggable persistence (full consistency)
 */

package io.github.faiss.integration;

import io.github.faiss.core.FaissIndex;
import io.github.faiss.core.MetricType;
import io.github.faiss.core.SearchResult;
import io.github.faiss.index.hnsw.IndexHNSW;
import io.github.faiss.index.flat.IndexFlatL2;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.*;
import java.util.stream.Stream;

// ============================================================================
// PHASE 1: Memory-Only Vector Store
// ============================================================================

/**
 * Simple memory-only vector store that rebuilds on startup.
 * Use this as your starting point.
 */
class Phase1_MemoryOnlyVectorStore implements AutoCloseable {

    private final int dimension;
    private final PersistentStore persistentStore;
    private final ReadWriteLock rwLock = new ReentrantReadWriteLock();
    private volatile FaissIndex index;

    public Phase1_MemoryOnlyVectorStore(int dimension, PersistentStore persistentStore) {
        this.dimension = dimension;
        this.persistentStore = persistentStore;
    }

    /**
     * Initialize by rebuilding from persistent storage.
     * This runs on every startup.
     */
    public void initialize() {
        System.out.println("Rebuilding vector index from persistent store...");
        long start = System.currentTimeMillis();

        // Create new HNSW index for high performance
        index = new IndexHNSW(dimension, 32, MetricType.L2);

        // Stream all vectors from your persistent store
        try (Stream<VectorRecord> vectors = persistentStore.getAllVectors()) {

            // Batch processing for better performance
            List<VectorRecord> batch = new ArrayList<>(1000);
            vectors.forEach(record -> {
                batch.add(record);
                if (batch.size() >= 1000) {
                    addBatch(batch);
                    batch.clear();
                }
            });

            // Process remaining
            if (!batch.isEmpty()) {
                addBatch(batch);
            }
        }

        long elapsed = System.currentTimeMillis() - start;
        System.out.printf("Index rebuilt in %dms with %d vectors%n",
                         elapsed, index.getNtotal());
    }

    private void addBatch(List<VectorRecord> batch) {
        int n = batch.size();
        float[] vectors = new float[n * dimension];
        long[] ids = new long[n];

        for (int i = 0; i < n; i++) {
            VectorRecord record = batch.get(i);
            System.arraycopy(record.vector, 0, vectors, i * dimension, dimension);
            ids[i] = record.id;
        }

        index.addWithIds(vectors, ids);
    }

    /**
     * Search for k nearest neighbors.
     * Multiple threads can search concurrently.
     */
    public SearchResult search(float[] query, int k) {
        rwLock.readLock().lock();
        try {
            return index.search(query, k);
        } finally {
            rwLock.readLock().unlock();
        }
    }

    /**
     * Add a new vector.
     * First persist to disk, then update in-memory index.
     */
    public void addVector(long id, float[] vector) {
        // 1. Persist to your store first (durability)
        persistentStore.insert(id, vector);

        // 2. Update in-memory index
        rwLock.writeLock().lock();
        try {
            index.addWithIds(vector, new long[]{id});
        } finally {
            rwLock.writeLock().unlock();
        }
    }

    /**
     * Delete a vector.
     * FAISS removes immediately - no blocking cleanup!
     */
    public void deleteVector(long id) {
        // 1. Mark deleted in your store (MVCC)
        persistentStore.markDeleted(id);

        // 2. Remove from FAISS index immediately
        rwLock.writeLock().lock();
        try {
            index.removeIds(new long[]{id});
        } finally {
            rwLock.writeLock().unlock();
        }
    }

    @Override
    public void close() {
        if (index != null) {
            index.close();
        }
    }
}


// ============================================================================
// PHASE 2: Snapshot-Based Vector Store
// ============================================================================

/**
 * Enhanced version with snapshot support for faster restarts.
 * Serializes index to byte array and stores in your MV Store.
 */
class Phase2_SnapshotVectorStore implements AutoCloseable {

    private final int dimension;
    private final PersistentStore persistentStore;
    private final MVStore mvStore;
    private final ReadWriteLock rwLock = new ReentrantReadWriteLock();
    private volatile FaissIndex index;

    public Phase2_SnapshotVectorStore(int dimension,
                                      PersistentStore persistentStore,
                                      MVStore mvStore) {
        this.dimension = dimension;
        this.persistentStore = persistentStore;
        this.mvStore = mvStore;
    }

    /**
     * Initialize: Load from snapshot if available, otherwise rebuild.
     */
    public void initialize() {
        // Try to load from snapshot first
        byte[] snapshot = mvStore.get("vector_index_snapshot");

        if (snapshot != null) {
            System.out.printf("Loading index from snapshot (%d bytes)%n", snapshot.length);
            long start = System.currentTimeMillis();

            // Deserialize - creates appropriate index type from snapshot
            index = IndexHNSW.deserialize(snapshot);

            long elapsed = System.currentTimeMillis() - start;
            System.out.printf("Index loaded in %dms with %d vectors%n",
                             elapsed, index.getNtotal());
        } else {
            // No snapshot available - rebuild from scratch
            System.out.println("No snapshot found, rebuilding from persistent store");
            rebuildFromPersistentData();
        }
    }

    private void rebuildFromPersistentData() {
        // Same as Phase 1
        long start = System.currentTimeMillis();
        index = new IndexHNSW(dimension, 32, MetricType.L2);

        try (Stream<VectorRecord> vectors = persistentStore.getAllVectors()) {
            vectors.forEach(record ->
                index.addWithIds(record.vector, new long[]{record.id})
            );
        }

        long elapsed = System.currentTimeMillis() - start;
        System.out.printf("Index rebuilt in %dms with %d vectors%n",
                         elapsed, index.getNtotal());
    }

    /**
     * Shutdown: Save snapshot for fast restart.
     */
    @Override
    public void close() {
        if (index != null) {
            try {
                System.out.println("Saving index snapshot...");
                long start = System.currentTimeMillis();

                // Serialize index to byte array
                byte[] snapshot = index.serialize();

                // Store in MV Store (your persistent storage)
                mvStore.put("vector_index_snapshot", snapshot);
                mvStore.commit();

                long elapsed = System.currentTimeMillis() - start;
                System.out.printf("Snapshot saved in %dms (%d bytes)%n",
                                 elapsed, snapshot.length);

            } finally {
                index.close();
            }
        }
    }

    // Search, add, delete methods same as Phase 1...

    public SearchResult search(float[] query, int k) {
        rwLock.readLock().lock();
        try {
            return index.search(query, k);
        } finally {
            rwLock.readLock().unlock();
        }
    }

    public void addVector(long id, float[] vector) {
        persistentStore.insert(id, vector);
        rwLock.writeLock().lock();
        try {
            index.addWithIds(vector, new long[]{id});
        } finally {
            rwLock.writeLock().unlock();
        }
    }

    public void deleteVector(long id) {
        persistentStore.markDeleted(id);
        rwLock.writeLock().lock();
        try {
            index.removeIds(new long[]{id});
        } finally {
            rwLock.writeLock().unlock();
        }
    }
}


// ============================================================================
// PHASE 3: Pluggable Persistence with Operation Log
// ============================================================================

/**
 * Full persistence with operation log for crash recovery.
 * Achieves consistency with your MVCC database.
 */
class Phase3_PluggablePersistenceVectorStore implements AutoCloseable {

    private final int dimension;
    private final PersistentStore persistentStore;
    private final MVStore mvStore;
    private final OperationLog opLog;
    private final ReadWriteLock rwLock = new ReentrantReadWriteLock();
    private final AtomicLong opsSinceSnapshot = new AtomicLong(0);
    private volatile FaissIndex index;

    // Configuration
    private static final long SNAPSHOT_INTERVAL_OPS = 10000;
    private static final long SNAPSHOT_INTERVAL_MS = 3600_000; // 1 hour
    private final ScheduledExecutorService snapshotExecutor =
        Executors.newSingleThreadScheduledExecutor();

    public Phase3_PluggablePersistenceVectorStore(int dimension,
                                                   PersistentStore persistentStore,
                                                   MVStore mvStore,
                                                   OperationLog opLog) {
        this.dimension = dimension;
        this.persistentStore = persistentStore;
        this.mvStore = mvStore;
        this.opLog = opLog;

        // Schedule periodic snapshots
        snapshotExecutor.scheduleAtFixedRate(
            this::createSnapshot,
            SNAPSHOT_INTERVAL_MS,
            SNAPSHOT_INTERVAL_MS,
            TimeUnit.MILLISECONDS
        );
    }

    /**
     * Initialize: Load snapshot + replay operations for full consistency.
     */
    public void initialize() {
        byte[] snapshot = mvStore.get("vector_index_snapshot");

        if (snapshot != null) {
            System.out.printf("Loading snapshot (%d bytes)%n", snapshot.length);
            long start = System.currentTimeMillis();

            // 1. Deserialize index from snapshot
            index = IndexHNSW.deserialize(snapshot);
            long loadTime = System.currentTimeMillis() - start;
            System.out.printf("Snapshot loaded in %dms%n", loadTime);

            // 2. Replay operations since snapshot
            long snapshotVersion = mvStore.get("vector_index_snapshot_version");
            List<Operation> replayOps = opLog.getOperationsSince(snapshotVersion);

            if (!replayOps.isEmpty()) {
                System.out.printf("Replaying %d operations...%n", replayOps.size());
                start = System.currentTimeMillis();

                for (Operation op : replayOps) {
                    applyOperation(op);
                }

                long replayTime = System.currentTimeMillis() - start;
                System.out.printf("Replay completed in %dms%n", replayTime);
            }

            System.out.printf("Index ready with %d vectors%n", index.getNtotal());

        } else {
            // First time - rebuild from persistent data
            System.out.println("No snapshot found, rebuilding");
            rebuildFromPersistentData();
        }
    }

    private void applyOperation(Operation op) {
        switch (op.type) {
            case ADD:
                index.addWithIds(op.vector, new long[]{op.id});
                break;
            case DELETE:
                index.removeIds(new long[]{op.id});
                break;
        }
    }

    private void rebuildFromPersistentData() {
        index = new IndexHNSW(dimension, 32, MetricType.L2);
        try (Stream<VectorRecord> vectors = persistentStore.getAllVectors()) {
            vectors.forEach(record ->
                index.addWithIds(record.vector, new long[]{record.id})
            );
        }
        // Create initial snapshot
        createSnapshot();
    }

    /**
     * Add vector with operation logging.
     */
    public void addVector(long id, float[] vector) {
        // 1. Append to operation log (transactional with your store)
        long version = opLog.append(new Operation(OperationType.ADD, id, vector));

        // 2. Persist vector data
        persistentStore.insert(id, vector);

        // 3. Update in-memory index
        rwLock.writeLock().lock();
        try {
            index.addWithIds(vector, new long[]{id});
        } finally {
            rwLock.writeLock().unlock();
        }

        // 4. Check if snapshot needed
        if (opsSinceSnapshot.incrementAndGet() >= SNAPSHOT_INTERVAL_OPS) {
            createSnapshotAsync();
        }
    }

    /**
     * Delete vector with operation logging.
     */
    public void deleteVector(long id) {
        // 1. Append to operation log
        opLog.append(new Operation(OperationType.DELETE, id, null));

        // 2. Mark deleted in store
        persistentStore.markDeleted(id);

        // 3. Remove from index immediately (no blocking!)
        rwLock.writeLock().lock();
        try {
            index.removeIds(new long[]{id});
        } finally {
            rwLock.writeLock().unlock();
        }

        // 4. Check snapshot
        if (opsSinceSnapshot.incrementAndGet() >= SNAPSHOT_INTERVAL_OPS) {
            createSnapshotAsync();
        }
    }

    /**
     * Search - same as previous phases.
     */
    public SearchResult search(float[] query, int k) {
        rwLock.readLock().lock();
        try {
            return index.search(query, k);
        } finally {
            rwLock.readLock().unlock();
        }
    }

    /**
     * Create snapshot in background thread (non-blocking).
     */
    private void createSnapshotAsync() {
        CompletableFuture.runAsync(() -> createSnapshot());
    }

    /**
     * Create snapshot and update operation log.
     */
    private void createSnapshot() {
        try {
            System.out.println("Creating snapshot...");
            long start = System.currentTimeMillis();

            // 1. Serialize current index state
            byte[] snapshot;
            rwLock.readLock().lock();
            try {
                snapshot = index.serialize();
            } finally {
                rwLock.readLock().unlock();
            }

            // 2. Get current operation log version
            long currentVersion = opLog.getCurrentVersion();

            // 3. Store snapshot in MV Store (transactional)
            mvStore.put("vector_index_snapshot", snapshot);
            mvStore.put("vector_index_snapshot_version", currentVersion);
            mvStore.commit();

            // 4. Truncate old operation log entries
            opLog.truncateBefore(currentVersion);

            // 5. Reset counter
            opsSinceSnapshot.set(0);

            long elapsed = System.currentTimeMillis() - start;
            System.out.printf("Snapshot created in %dms (%d bytes, version %d)%n",
                             elapsed, snapshot.length, currentVersion);

        } catch (Exception e) {
            System.err.println("Failed to create snapshot: " + e.getMessage());
            e.printStackTrace();
        }
    }

    @Override
    public void close() {
        snapshotExecutor.shutdown();

        // Final snapshot on shutdown
        createSnapshot();

        if (index != null) {
            index.close();
        }
    }
}


// ============================================================================
// Supporting Data Structures
// ============================================================================

/**
 * Operation types for the operation log.
 */
enum OperationType {
    ADD, DELETE
}

/**
 * Represents a logged operation.
 */
class Operation {
    final OperationType type;
    final long id;
    final float[] vector;
    final long version;

    public Operation(OperationType type, long id, float[] vector) {
        this.type = type;
        this.id = id;
        this.vector = vector;
        this.version = System.currentTimeMillis(); // Or use your MVCC version
    }
}

/**
 * Operation log stored in MV Store.
 */
class OperationLog {
    private final MVMap<Long, Operation> operations;
    private final AtomicLong versionCounter = new AtomicLong(0);

    public OperationLog(MVStore mvStore) {
        this.operations = mvStore.openMap("vector_operation_log");
    }

    /**
     * Append operation to log.
     */
    public long append(Operation op) {
        long version = versionCounter.incrementAndGet();
        operations.put(version, op);
        return version;
    }

    /**
     * Get all operations since a specific version.
     */
    public List<Operation> getOperationsSince(long version) {
        List<Operation> result = new ArrayList<>();
        for (Map.Entry<Long, Operation> entry : operations.tailMap(version).entrySet()) {
            result.add(entry.getValue());
        }
        return result;
    }

    /**
     * Truncate operations older than version.
     */
    public void truncateBefore(long version) {
        List<Long> toRemove = new ArrayList<>();
        for (Long key : operations.keySet()) {
            if (key < version) {
                toRemove.add(key);
            }
        }
        toRemove.forEach(operations::remove);
    }

    public long getCurrentVersion() {
        return versionCounter.get();
    }
}

/**
 * Vector record from persistent store.
 */
class VectorRecord {
    final long id;
    final float[] vector;

    public VectorRecord(long id, float[] vector) {
        this.id = id;
        this.vector = vector;
    }
}

/**
 * Interface to your persistent storage.
 */
interface PersistentStore {
    void insert(long id, float[] vector);
    void markDeleted(long id);
    Stream<VectorRecord> getAllVectors();
}

/**
 * Simplified MV Store interface.
 */
interface MVStore {
    <K, V> MVMap<K, V> openMap(String name);
    void put(String key, Object value);
    <T> T get(String key);
    void commit();
}

/**
 * Simplified map interface.
 */
interface MVMap<K, V> {
    void put(K key, V value);
    V get(K key);
    void remove(K key);
    Set<K> keySet();
    Map<K, V> tailMap(K fromKey);
}
