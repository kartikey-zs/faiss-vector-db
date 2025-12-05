package io.github.faiss.examples;

import io.github.faiss.integration.GridGainVectorClient;
import io.github.faiss.util.VectorUtils;

import java.util.Random;

/**
 * Loads random vectors into GridGain for benchmark testing.
 * <p>
 * Usage:
 *   ./gradlew runDataLoader -PgridgainAddress=localhost:10800 -PvectorCount=100000 -Pdimension=128
 */
public class GridGainDataLoader {

    public static void main(String[] args) {
        String gridgainAddress = System.getProperty("gridgainAddress", "localhost:10800");
        int vectorCount = Integer.parseInt(System.getProperty("vectorCount", "100000"));
        int dimension = Integer.parseInt(System.getProperty("dimension", "128"));
        String tableName = System.getProperty("tableName", "vectors");
        int batchSize = Integer.parseInt(System.getProperty("batchSize", "1000"));

        System.out.println("=".repeat(60));
        System.out.println("GridGain Vector Data Loader");
        System.out.println("=".repeat(60));
        System.out.printf("GridGain:     %s%n", gridgainAddress);
        System.out.printf("Table:        %s%n", tableName);
        System.out.printf("Vectors:      %,d%n", vectorCount);
        System.out.printf("Dimension:    %d%n", dimension);
        System.out.printf("Batch size:   %d%n", batchSize);
        System.out.println();

        try (GridGainVectorClient client = GridGainVectorClient.connect(gridgainAddress)) {
            // Create table if not exists
            System.out.println("Creating table (if not exists)...");
            try {
                client.executeStatement(String.format(
                        "CREATE TABLE %s (id BIGINT PRIMARY KEY, embedding VARBINARY)", tableName));
                System.out.println("Table created.");
            } catch (Exception e) {
                if (e.getMessage() != null && e.getMessage().contains("already exists")) {
                    System.out.println("Table already exists.");
                } else {
                    System.out.println("Table creation skipped: " + e.getMessage());
                }
            }

            // Check current count
            long currentCount = 0;
            try {
                var rs = client.executeQuery("SELECT COUNT(*) FROM " + tableName);
                if (rs.hasNext()) {
                    currentCount = ((Number) rs.next().value(0)).longValue();
                }
                rs.close();
            } catch (Exception e) {
                // Table might be empty or not exist
            }
            System.out.printf("Current row count: %,d%n", currentCount);

            if (currentCount >= vectorCount) {
                System.out.println("Table already has enough vectors. Skipping insert.");
                return;
            }

            // Generate and insert vectors
            System.out.printf("%nInserting %,d vectors...%n", vectorCount);
            Random random = new Random(42);
            long startTime = System.currentTimeMillis();
            int inserted = 0;

            for (int batch = 0; batch < vectorCount / batchSize; batch++) {
                int batchStart = batch * batchSize;

                for (int i = 0; i < batchSize; i++) {
                    long id = batchStart + i;
                    float[] vector = VectorUtils.generateRandomVector(dimension, random);

                    try {
                        client.insertVector(tableName, id, vector);
                        inserted++;
                    } catch (Exception e) {
                        // Skip duplicates
                        if (!e.getMessage().contains("duplicate") &&
                                !e.getMessage().contains("already exists")) {
                            System.err.println("Insert error at id " + id + ": " + e.getMessage());
                        }
                    }
                }

                // Progress update
                if ((batch + 1) % 10 == 0) {
                    long elapsed = System.currentTimeMillis() - startTime;
                    int done = (batch + 1) * batchSize;
                    double rate = done * 1000.0 / elapsed;
                    int remaining = vectorCount - done;
                    double etaSeconds = remaining / rate;

                    System.out.printf("  Progress: %,d / %,d (%.1f%%) - %.0f vectors/sec - ETA: %.0fs%n",
                            done, vectorCount, 100.0 * done / vectorCount, rate, etaSeconds);
                }
            }

            // Handle remaining vectors
            int remainder = vectorCount % batchSize;
            if (remainder > 0) {
                int batchStart = (vectorCount / batchSize) * batchSize;
                for (int i = 0; i < remainder; i++) {
                    long id = batchStart + i;
                    float[] vector = VectorUtils.generateRandomVector(dimension, random);
                    try {
                        client.insertVector(tableName, id, vector);
                        inserted++;
                    } catch (Exception e) {
                        // Skip duplicates
                    }
                }
            }

            long totalTime = System.currentTimeMillis() - startTime;

            System.out.println();
            System.out.println("=".repeat(60));
            System.out.printf("Inserted:     %,d vectors%n", inserted);
            System.out.printf("Time:         %,d ms%n", totalTime);
            System.out.printf("Throughput:   %.0f vectors/sec%n", inserted * 1000.0 / totalTime);
            System.out.println("=".repeat(60));

        } catch (Exception e) {
            System.err.println("Failed: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }
}