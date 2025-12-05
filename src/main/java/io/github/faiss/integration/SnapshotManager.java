package io.github.faiss.integration;

import io.github.faiss.core.FaissIndex;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReadWriteLock;

/**
 * Manages periodic snapshots of a FAISS index.
 *
 * This class handles:
 * - Tracking operations since last snapshot
 * - Triggering snapshots based on operation count or time
 * - Creating snapshots in background thread (non-blocking)
 * - Notifying storage adapter when snapshots are created
 *
 * Usage:
 * <pre>
 * SnapshotManager manager = new SnapshotManager(
 *     index,
 *     storageAdapter,
 *     rwLock,
 *     10000,  // Snapshot every 10K operations
 *     3600000 // Or every 1 hour
 * );
 *
 * manager.start();
 *
 * // After each operation
 * manager.recordOperation();
 *
 * // On shutdown
 * manager.shutdown();
 * </pre>
 */
public class SnapshotManager {

    private static final Logger logger = LoggerFactory.getLogger(SnapshotManager.class);

    private final FaissIndex index;
    private final VectorStorageAdapter storageAdapter;
    private final ReadWriteLock rwLock;

    // Configuration
    private final long snapshotOperationInterval;  // Snapshot after N operations
    private final long snapshotTimeIntervalMs;     // Snapshot after N milliseconds

    // State
    private final AtomicLong operationsSinceLastSnapshot = new AtomicLong(0);
    private volatile long lastSnapshotTime;
    private volatile long lastSnapshotVectorCount = 0;
    private volatile boolean running = false;

    // Background executor
    private final ScheduledExecutorService snapshotExecutor;
    private final ExecutorService snapshotWorker;
    private ScheduledFuture<?> checkTask;

    /**
     * Create a snapshot manager.
     *
     * @param index                       The FAISS index to snapshot
     * @param storageAdapter              Storage adapter for persisting snapshots
     * @param rwLock                      Read-write lock for thread safety
     * @param snapshotOperationInterval   Create snapshot after this many operations
     * @param snapshotTimeIntervalMs      Create snapshot after this many milliseconds
     */
    public SnapshotManager(FaissIndex index,
                          VectorStorageAdapter storageAdapter,
                          ReadWriteLock rwLock,
                          long snapshotOperationInterval,
                          long snapshotTimeIntervalMs) {
        this.index = index;
        this.storageAdapter = storageAdapter;
        this.rwLock = rwLock;
        this.snapshotOperationInterval = snapshotOperationInterval;
        this.snapshotTimeIntervalMs = snapshotTimeIntervalMs;
        this.lastSnapshotTime = System.currentTimeMillis();

        // Create executors
        this.snapshotExecutor = Executors.newSingleThreadScheduledExecutor(
            r -> new Thread(r, "SnapshotManager-Checker")
        );
        this.snapshotWorker = Executors.newSingleThreadExecutor(
            r -> new Thread(r, "SnapshotManager-Worker")
        );
    }

    /**
     * Create a snapshot manager with default intervals.
     * - Snapshot every 10,000 operations
     * - Snapshot every 1 hour (3,600,000 ms)
     */
    public SnapshotManager(FaissIndex index,
                          VectorStorageAdapter storageAdapter,
                          ReadWriteLock rwLock) {
        this(index, storageAdapter, rwLock, 10_000, 3_600_000);
    }

    /**
     * Start the snapshot manager.
     * Checks every 60 seconds if a snapshot is needed.
     */
    public void start() {
        if (running) {
            logger.warn("SnapshotManager already running");
            return;
        }

        running = true;
        logger.info("Starting SnapshotManager: operation_interval={}, time_interval={}ms",
                   snapshotOperationInterval, snapshotTimeIntervalMs);

        // Schedule periodic checks
        checkTask = snapshotExecutor.scheduleAtFixedRate(
            this::checkAndSnapshot,
            60,  // Initial delay: 60 seconds
            60,  // Period: 60 seconds
            TimeUnit.SECONDS
        );
    }

    /**
     * Stop the snapshot manager.
     * Creates a final snapshot before shutting down.
     */
    public void shutdown() {
        if (!running) {
            return;
        }

        logger.info("Shutting down SnapshotManager");
        running = false;

        // Cancel scheduled checks
        if (checkTask != null) {
            checkTask.cancel(false);
        }

        // Create final snapshot
        try {
            logger.info("Creating final snapshot before shutdown");
            SnapshotResult result = createSnapshotNow();
            if (result.success) {
                logger.info("Final snapshot created: {} bytes", result.sizeBytes);
            } else {
                logger.error("Failed to create final snapshot", result.error);
            }
        } catch (Exception e) {
            logger.error("Error creating final snapshot", e);
        }

        // Shutdown executors
        snapshotExecutor.shutdown();
        snapshotWorker.shutdown();

        try {
            snapshotExecutor.awaitTermination(10, TimeUnit.SECONDS);
            snapshotWorker.awaitTermination(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.warn("Interrupted while waiting for shutdown");
        }

        logger.info("SnapshotManager shut down");
    }

    /**
     * Record that an operation occurred.
     * Call this after every add/delete operation.
     */
    public void recordOperation() {
        long ops = operationsSinceLastSnapshot.incrementAndGet();

        // Trigger immediate snapshot if operation threshold reached
        if (ops >= snapshotOperationInterval) {
            logger.debug("Operation threshold reached: {} operations", ops);
            triggerSnapshot();
        }
    }

    /**
     * Record multiple operations at once.
     */
    public void recordOperations(long count) {
        long ops = operationsSinceLastSnapshot.addAndGet(count);

        if (ops >= snapshotOperationInterval) {
            logger.debug("Operation threshold reached: {} operations", ops);
            triggerSnapshot();
        }
    }

    /**
     * Check if snapshot is needed and trigger if so.
     */
    private void checkAndSnapshot() {
        if (!running) {
            return;
        }

        if (shouldSnapshot()) {
            triggerSnapshot();
        }
    }

    /**
     * Determine if a snapshot should be created.
     */
    private boolean shouldSnapshot() {
        long opsSince = operationsSinceLastSnapshot.get();
        long timeSince = System.currentTimeMillis() - lastSnapshotTime;

        boolean opsThreshold = opsSince >= snapshotOperationInterval;
        boolean timeThreshold = timeSince >= snapshotTimeIntervalMs;

        if (opsThreshold) {
            logger.debug("Snapshot needed: {} operations (threshold: {})",
                        opsSince, snapshotOperationInterval);
        }
        if (timeThreshold) {
            logger.debug("Snapshot needed: {} ms elapsed (threshold: {} ms)",
                        timeSince, snapshotTimeIntervalMs);
        }

        return opsThreshold || timeThreshold;
    }

    /**
     * Trigger snapshot creation in background thread.
     */
    private void triggerSnapshot() {
        snapshotWorker.submit(() -> {
            try {
                SnapshotResult result = createSnapshotNow();
                if (result.success) {
                    logger.info("Background snapshot created: {} bytes, {} vectors, {} ms",
                               result.sizeBytes, result.vectorCount, result.elapsedMs);
                } else {
                    logger.error("Background snapshot failed", result.error);
                }
            } catch (Exception e) {
                logger.error("Error in background snapshot", e);
            }
        });
    }

    /**
     * Force creation of a snapshot immediately.
     * This method blocks until the snapshot is created.
     *
     * @return Result of the snapshot operation
     */
    public SnapshotResult createSnapshotNow() {
        long startTime = System.currentTimeMillis();

        try {
            // 1. Serialize the index (uses read lock - doesn't block searches)
            byte[] snapshotData;
            long vectorCount;

            rwLock.readLock().lock();
            try {
                snapshotData = index.serialize();
                vectorCount = index.getNtotal();
            } finally {
                rwLock.readLock().unlock();
            }

            // 2. Get timestamp
            long timestamp = System.currentTimeMillis();

            // 3. Notify storage adapter
            storageAdapter.onSnapshotCreated(snapshotData, timestamp, vectorCount);

            // 4. Update state
            operationsSinceLastSnapshot.set(0);
            lastSnapshotTime = timestamp;
            lastSnapshotVectorCount = vectorCount;

            long elapsed = System.currentTimeMillis() - startTime;

            return new SnapshotResult(
                true,
                snapshotData.length,
                vectorCount,
                elapsed,
                null
            );

        } catch (Exception e) {
            long elapsed = System.currentTimeMillis() - startTime;
            logger.error("Failed to create snapshot after {} ms", elapsed, e);

            return new SnapshotResult(
                false,
                0,
                0,
                elapsed,
                e
            );
        }
    }

    /**
     * Get statistics about the snapshot manager.
     */
    public SnapshotStats getStats() {
        return new SnapshotStats(
            operationsSinceLastSnapshot.get(),
            lastSnapshotTime,
            lastSnapshotVectorCount,
            snapshotOperationInterval,
            snapshotTimeIntervalMs,
            running
        );
    }

    /**
     * Result of a snapshot operation.
     */
    public static class SnapshotResult {
        public final boolean success;
        public final long sizeBytes;
        public final long vectorCount;
        public final long elapsedMs;
        public final Exception error;

        public SnapshotResult(boolean success, long sizeBytes, long vectorCount,
                            long elapsedMs, Exception error) {
            this.success = success;
            this.sizeBytes = sizeBytes;
            this.vectorCount = vectorCount;
            this.elapsedMs = elapsedMs;
            this.error = error;
        }
    }

    /**
     * Statistics about the snapshot manager.
     */
    public static class SnapshotStats {
        public final long operationsSinceLastSnapshot;
        public final long lastSnapshotTime;
        public final long lastSnapshotVectorCount;
        public final long snapshotOperationInterval;
        public final long snapshotTimeIntervalMs;
        public final boolean running;

        public SnapshotStats(long operationsSinceLastSnapshot,
                           long lastSnapshotTime,
                           long lastSnapshotVectorCount,
                           long snapshotOperationInterval,
                           long snapshotTimeIntervalMs,
                           boolean running) {
            this.operationsSinceLastSnapshot = operationsSinceLastSnapshot;
            this.lastSnapshotTime = lastSnapshotTime;
            this.lastSnapshotVectorCount = lastSnapshotVectorCount;
            this.snapshotOperationInterval = snapshotOperationInterval;
            this.snapshotTimeIntervalMs = snapshotTimeIntervalMs;
            this.running = running;
        }

        @Override
        public String toString() {
            long timeSince = System.currentTimeMillis() - lastSnapshotTime;
            return String.format(
                "SnapshotStats{ops_since=%d, time_since=%dms, last_count=%d, " +
                "op_interval=%d, time_interval=%dms, running=%s}",
                operationsSinceLastSnapshot,
                timeSince,
                lastSnapshotVectorCount,
                snapshotOperationInterval,
                snapshotTimeIntervalMs,
                running
            );
        }
    }
}
