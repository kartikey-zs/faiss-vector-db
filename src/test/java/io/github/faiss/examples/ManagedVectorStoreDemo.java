package io.github.faiss.examples;

import io.github.faiss.core.SearchResult;
import io.github.faiss.integration.DummyVectorStorageAdapter;
import io.github.faiss.integration.ManagedVectorStore;
import io.github.faiss.util.VectorUtils;

import java.util.Random;

/**
 * Demonstration of ManagedVectorStore with database integration.
 * <p>
 * This example shows:
 * - Creating a managed vector store with database adapter
 * - Adding vectors (automatically persisted to database)
 * - Searching vectors
 * - Deleting vectors (automatically persisted)
 * - Automatic periodic snapshots
 * - Graceful shutdown with final snapshot
 */
public class ManagedVectorStoreDemo {

    private static final int DIMENSION = 128;
    private static final Random random = new Random(42);

    public static void main(String[] args) throws InterruptedException {
        System.out.println("=== Managed Vector Store Demo ===\n");

        // Create a dummy database adapter (prints operations)
        // In production, replace this with your actual database implementation
        DummyVectorStorageAdapter dbAdapter = new DummyVectorStorageAdapter(false);

        System.out.println("Creating ManagedVectorStore...");
        ManagedVectorStore store = new ManagedVectorStore(DIMENSION, dbAdapter);

        try {
            // Initialize the store
            store.initialize();
            System.out.println("Vector store initialized\n");

            // ====================================================================
            // DEMO 1: Add single vectors
            // ====================================================================
            System.out.println("--- Demo 1: Adding Single Vectors ---");
            for (int i = 1; i <= 5; i++) {
                long vectorId = 1000 + i;
                float[] vector = VectorUtils.generateRandomVectors(1, DIMENSION, random)[0];
                store.addVector(vectorId, vector);
                System.out.println("Added vector " + vectorId);
            }
            System.out.println();

            // ====================================================================
            // DEMO 2: Add vectors in batch
            // ====================================================================
            System.out.println("--- Demo 2: Adding Batch of Vectors ---");
            int batchSize = 100;
            long[] batchIds = new long[batchSize];
            float[] batchVectors = new float[batchSize * DIMENSION];

            for (int i = 0; i < batchSize; i++) {
                batchIds[i] = 2000 + i;
                float[] vector = VectorUtils.generateRandomVectors(1, DIMENSION, random)[0];
                System.arraycopy(vector, 0, batchVectors, i * DIMENSION, DIMENSION);
            }

            store.addVectors(batchIds, batchVectors);
            System.out.println("Added batch of " + batchSize + " vectors\n");

            // ====================================================================
            // DEMO 3: Search
            // ====================================================================
            System.out.println("--- Demo 3: Searching Vectors ---");
            float[] queryVector = VectorUtils.generateRandomVectors(1, DIMENSION, random)[0];

            SearchResult result = store.search(queryVector, 10);

            System.out.println("Search results (k=10):");
            for (int i = 0; i < result.k; i++) {
                System.out.printf("  %d. ID=%d, distance=%.4f%n",
                        i + 1, result.ids[i], result.distances[i]);
            }
            System.out.println();

            // ====================================================================
            // DEMO 4: Delete vectors
            // ====================================================================
            System.out.println("--- Demo 4: Deleting Vectors ---");
            store.deleteVector(1001);
            System.out.println("Deleted vector 1001");

            store.deleteVector(1002);
            System.out.println("Deleted vector 1002\n");

            // ====================================================================
            // DEMO 5: Check statistics
            // ====================================================================
            System.out.println("--- Demo 5: Vector Store Statistics ---");
            ManagedVectorStore.VectorStoreStats stats = store.getStats();
            System.out.println(stats);
            System.out.println();

            // ====================================================================
            // DEMO 6: Trigger many operations to force snapshot
            // ====================================================================
            System.out.println("--- Demo 6: Adding Many Vectors to Trigger Snapshot ---");
            System.out.println("Adding 10,000 vectors to trigger automatic snapshot...");

            for (int i = 0; i < 10_000; i++) {
                long vectorId = 10_000 + i;
                float[] vector = VectorUtils.generateRandomVectors(1, DIMENSION, random)[0];
                store.addVector(vectorId, vector);

                // Print progress every 1000 vectors
                if ((i + 1) % 1000 == 0) {
                    System.out.printf("  Added %,d vectors...%n", i + 1);
                }
            }

            System.out.println("Finished adding 10,000 vectors");
            System.out.println("Snapshot should have been triggered automatically!\n");

            // Wait a bit for background snapshot to complete
            Thread.sleep(2000);

            // ====================================================================
            // DEMO 7: Force snapshot manually
            // ====================================================================
            System.out.println("--- Demo 7: Force Manual Snapshot ---");
            System.out.println("Creating manual snapshot...");

            var snapshotResult = store.forceSnapshot();

            if (snapshotResult.success) {
                System.out.printf("Snapshot created successfully:%n");
                System.out.printf("  Size: %,d bytes (%.2f MB)%n",
                        snapshotResult.sizeBytes,
                        snapshotResult.sizeBytes / (1024.0 * 1024.0));
                System.out.printf("  Vectors: %,d%n", snapshotResult.vectorCount);
                System.out.printf("  Time: %d ms%n", snapshotResult.elapsedMs);
            } else {
                System.err.println("Snapshot failed: " + snapshotResult.error);
            }
            System.out.println();

            // ====================================================================
            // DEMO 8: Final statistics
            // ====================================================================
            System.out.println("--- Demo 8: Final Statistics ---");
            stats = store.getStats();
            System.out.println(stats);
            System.out.printf("Total vectors in index: %,d%n", stats.vectorCount);
            System.out.println();

            // ====================================================================
            // DEMO 9: Batch delete
            // ====================================================================
            System.out.println("--- Demo 9: Batch Delete ---");
            long[] deleteIds = {10_000, 10_001, 10_002, 10_003, 10_004};
            store.deleteVectors(deleteIds);
            System.out.println("Deleted " + deleteIds.length + " vectors in batch\n");

        } finally {
            // Cleanup - this will create a final snapshot
            System.out.println("--- Shutdown ---");
            System.out.println("Closing vector store (will create final snapshot)...");
            store.close();
            System.out.println("Vector store closed successfully");
        }

        System.out.println("\n=== Demo Complete ===");
        System.out.println("\nKey Observations:");
        System.out.println("1. Every add/delete operation was logged via DummyVectorStorageAdapter");
        System.out.println("2. Snapshot was created automatically after 10,000 operations");
        System.out.println("3. Final snapshot was created on shutdown");
        System.out.println("4. In production, replace DummyVectorStorageAdapter with your DB implementation");
    }
}