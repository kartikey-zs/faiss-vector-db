package io.github.faiss.integration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;

/**
 * Dummy implementation of VectorStorageAdapter for testing and demonstration.
 * <p>
 * This implementation simply logs all operations to the console.
 * Replace this with your actual database implementation.
 * <p>
 * Example output:
 * <pre>
 * [2025-11-23 10:00:01.234] ADDED vector id=1001, dimension=128, data=[0.1, 0.2, ...]
 * [2025-11-23 10:00:02.456] REMOVED vector id=500
 * [2025-11-23 10:05:00.789] SNAPSHOT created: 52,428,800 bytes, 1,000,000 vectors
 * </pre>
 */
public class DummyVectorStorageAdapter implements VectorStorageAdapter {

    private static final Logger logger = LoggerFactory.getLogger(DummyVectorStorageAdapter.class);
    private static final DateTimeFormatter TIME_FORMATTER =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
                        .withZone(ZoneId.systemDefault());

    private final boolean verbose;

    /**
     * Create a dummy adapter.
     *
     * @param verbose If true, prints full vector data; if false, prints only metadata
     */
    public DummyVectorStorageAdapter(boolean verbose) {
        this.verbose = verbose;
    }

    /**
     * Create a dummy adapter with verbose=false (metadata only).
     */
    public DummyVectorStorageAdapter() {
        this(false);
    }

    @Override
    public void onVectorAdded(long vectorId, float[] vector, long timestamp) {
        String timeStr = TIME_FORMATTER.format(Instant.ofEpochMilli(timestamp));

        if (verbose) {
            // Print full vector data (first 5 elements)
            String vectorPreview = Arrays.toString(
                Arrays.copyOf(vector, Math.min(5, vector.length))
            );
            if (vector.length > 5) {
                vectorPreview = vectorPreview.substring(0, vectorPreview.length() - 1) + ", ...]";
            }

            System.out.printf("[%s] ADDED vector id=%d, dimension=%d, data=%s%n",
                             timeStr, vectorId, vector.length, vectorPreview);
        } else {
            // Print metadata only
            System.out.printf("[%s] ADDED vector id=%d, dimension=%d%n",
                             timeStr, vectorId, vector.length);
        }

        logger.debug("Vector added: id={}, dimension={}, timestamp={}",
                    vectorId, vector.length, timestamp);
    }

    @Override
    public void onVectorsAdded(long[] vectorIds, float[] vectors, int count, int dimension, long timestamp) {
        String timeStr = TIME_FORMATTER.format(Instant.ofEpochMilli(timestamp));

        System.out.printf("[%s] ADDED batch: %d vectors, dimension=%d, total_data=%.2f KB%n",
                         timeStr, count, dimension,
                         (count * dimension * 4) / 1024.0);

        logger.debug("Vector batch added: count={}, dimension={}, timestamp={}",
                    count, dimension, timestamp);

        // Optionally log individual vectors if verbose
        if (verbose && count <= 10) {
            // Call individual onVectorAdded for small batches
            VectorStorageAdapter.super.onVectorsAdded(vectorIds, vectors, count, dimension, timestamp);
        }
    }

    @Override
    public void onVectorRemoved(long vectorId, long timestamp) {
        String timeStr = TIME_FORMATTER.format(Instant.ofEpochMilli(timestamp));

        System.out.printf("[%s] REMOVED vector id=%d%n", timeStr, vectorId);

        logger.debug("Vector removed: id={}, timestamp={}", vectorId, timestamp);
    }

    @Override
    public void onVectorsRemoved(long[] vectorIds, int count, long timestamp) {
        String timeStr = TIME_FORMATTER.format(Instant.ofEpochMilli(timestamp));

        System.out.printf("[%s] REMOVED batch: %d vectors%n", timeStr, count);

        logger.debug("Vector batch removed: count={}, timestamp={}", count, timestamp);

        // Optionally log individual vectors if verbose
        if (verbose && count <= 10) {
            VectorStorageAdapter.super.onVectorsRemoved(vectorIds, count, timestamp);
        }
    }

    @Override
    public void onSnapshotCreated(byte[] snapshotData, long timestamp, long vectorCount) {
        String timeStr = TIME_FORMATTER.format(Instant.ofEpochMilli(timestamp));

        System.out.printf("[%s] SNAPSHOT created: %,d bytes (%.2f MB), %,d vectors%n",
                         timeStr,
                         snapshotData.length,
                         snapshotData.length / (1024.0 * 1024.0),
                         vectorCount);

        logger.info("Snapshot created: size={} bytes, vectors={}, timestamp={}",
                   snapshotData.length, vectorCount, timestamp);
    }

    @Override
    public IndexSnapshot getLatestSnapshot() {
        // Dummy implementation - no snapshots stored
        System.out.println("[QUERY] Retrieving latest snapshot: none available (dummy implementation)");
        logger.debug("getLatestSnapshot() called - returning null (dummy implementation)");
        return null;
    }

    /**
     * Simulates storing a snapshot and then retrieving it.
     * Useful for testing the round-trip.
     */
    public void simulateSnapshotRoundTrip(byte[] snapshotData, long timestamp, long vectorCount) {
        onSnapshotCreated(snapshotData, timestamp, vectorCount);
        System.out.println("[SIMULATE] Snapshot would be stored in database");
        System.out.printf("[SIMULATE] On recovery, would load %,d bytes with %,d vectors%n",
                         snapshotData.length, vectorCount);
    }
}
