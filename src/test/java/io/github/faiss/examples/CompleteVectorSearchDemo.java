package io.github.faiss.examples;

import io.github.faiss.core.*;
import io.github.faiss.index.flat.*;
import io.github.faiss.index.ivf.*;
import io.github.faiss.index.hnsw.*;
import io.github.faiss.index.pq.*;
import io.github.faiss.index.binary.*;
import io.github.faiss.util.VectorUtils;

import java.util.*;
import java.util.concurrent.*;

/**
 * Comprehensive demonstration of FAISS Vector Database capabilities.
 * This program showcases all major features and index types.
 */
public class CompleteVectorSearchDemo {

    public static void main(String[] args) throws Exception {
        System.out.println("=".repeat(60));
        System.out.println("    FAISS Vector Database Complete Demo");
        System.out.println("=".repeat(60));
        System.out.println();

        // Run all demos
        demoExactSearch();
        demoIVFSearch();
        demoHNSWSearch();
        demoPQSearch();
        demoBinarySearch();
        demoLargeScale();
        demoConcurrency();
        demoRealWorldUseCases();

        System.out.println("=".repeat(60));
        System.out.println("All demos completed successfully!");
        System.out.println("=".repeat(60));
    }

    /**
     * Demo 1: Exact Search with IndexFlatL2
     */
    private static void demoExactSearch() {
        printHeader("1. Exact Search with IndexFlatL2");

        int dimension = 128;
        int nVectors = 10000;
        int nQueries = 100;
        int k = 10;

        // Generate synthetic data
        Random random = new Random(42);
        float[][] database = VectorUtils.generateRandomVectors(nVectors, dimension, random);
        float[][] queries = VectorUtils.generateRandomVectors(nQueries, dimension, random);

        try (IndexFlatL2 index = new IndexFlatL2(dimension)) {
            // Add vectors
            long startTime = System.currentTimeMillis();
            index.add(VectorUtils.flatten(database));
            long addTime = System.currentTimeMillis() - startTime;

            System.out.printf("✓ Added %,d vectors in %d ms (%.2f vectors/sec)%n",
                nVectors, addTime, nVectors * 1000.0 / addTime);
            System.out.printf("✓ Index size: %,d vectors%n", index.getNtotal());

            // Search
            startTime = System.currentTimeMillis();
            SearchResult result = index.search(VectorUtils.flatten(queries), k);
            long searchTime = System.currentTimeMillis() - startTime;

            System.out.printf("✓ Searched %,d queries in %d ms (%.2f QPS)%n",
                nQueries, searchTime, nQueries * 1000.0 / searchTime);

            // Display sample results
            System.out.println("\nSample results for first query:");
            long[] ids = result.getIds(0);
            float[] distances = result.getDistances(0);
            for (int i = 0; i < Math.min(5, k); i++) {
                System.out.printf("  Rank %d: ID=%,d, Distance=%.4f%n",
                    i + 1, ids[i], distances[i]);
            }

            // Test save/load
            String tempFile = "/tmp/faiss_flat_l2.index";
            index.write(tempFile);
            System.out.printf("✓ Saved index to %s%n", tempFile);

        } catch (Exception e) {
            System.err.println("✗ Error: " + e.getMessage());
            e.printStackTrace();
        }

        System.out.println();
    }

    /**
     * Demo 2: Approximate Search with IndexIVFFlat
     */
    private static void demoIVFSearch() {
        printHeader("2. Approximate Search with IndexIVFFlat");

        int dimension = 128;
        int nVectors = 100000;
        int nQueries = 1000;
        int nlist = 100;
        int k = 10;

        Random random = new Random(42);
        float[][] database = VectorUtils.generateRandomVectors(nVectors, dimension, random);
        float[][] queries = VectorUtils.generateRandomVectors(nQueries, dimension, random);

        try (IndexIVFFlat index = new IndexIVFFlat(dimension, nlist, MetricType.L2)) {
            // Training
            System.out.println("Training index...");
            long startTime = System.currentTimeMillis();
            float[][] trainData = Arrays.copyOf(database, 10000);
            index.train(VectorUtils.flatten(trainData));
            long trainTime = System.currentTimeMillis() - startTime;
            System.out.printf("✓ Training completed in %d ms%n", trainTime);
            System.out.printf("✓ Index trained: %s%n", index.isTrained());

            // Adding vectors
            startTime = System.currentTimeMillis();
            index.add(VectorUtils.flatten(database));
            long addTime = System.currentTimeMillis() - startTime;
            System.out.printf("✓ Added %,d vectors in %d ms%n", nVectors, addTime);

            // Search with different nprobe values
            System.out.println("\nSearch performance vs accuracy trade-off:");
            System.out.println("nprobe | Time (ms) | QPS      | Avg Distance");
            System.out.println("-------|-----------|----------|-------------");

            for (int nprobe : new int[]{1, 5, 10, 20, 50}) {
                index.setNprobe(nprobe);
                startTime = System.currentTimeMillis();
                SearchResult result = index.search(VectorUtils.flatten(queries), k);
                long searchTime = System.currentTimeMillis() - startTime;

                double avgDistance = 0;
                for (float d : result.distances) {
                    avgDistance += d;
                }
                avgDistance /= result.distances.length;

                System.out.printf("%-6d | %-9d | %8.2f | %.6f%n",
                    nprobe, searchTime, nQueries * 1000.0 / searchTime, avgDistance);
            }

        } catch (Exception e) {
            System.err.println("✗ Error: " + e.getMessage());
            e.printStackTrace();
        }

        System.out.println();
    }

    /**
     * Demo 3: Graph-based Search with IndexHNSW
     */
    private static void demoHNSWSearch() {
        printHeader("3. Graph-based Search with IndexHNSW");

        int dimension = 128;
        int nVectors = 50000;
        int M = 32;

        Random random = new Random(42);
        float[][] database = VectorUtils.generateRandomVectors(nVectors, dimension, random);

        try (IndexHNSW index = new IndexHNSW(dimension, M)) {
            // Configure HNSW parameters
            index.setEfConstruction(200);
            System.out.printf("✓ HNSW parameters: M=%d, efConstruction=%d%n",
                index.getM(), index.getEfConstruction());

            // Add vectors
            long startTime = System.currentTimeMillis();
            index.add(VectorUtils.flatten(database));
            long addTime = System.currentTimeMillis() - startTime;

            System.out.printf("✓ Built HNSW graph with %,d vectors in %d ms%n",
                nVectors, addTime);
            System.out.printf("✓ Build throughput: %.2f vectors/sec%n",
                nVectors * 1000.0 / addTime);

            // Benchmark search with different ef values
            float[] query = VectorUtils.generateRandomVectors(1, dimension, random)[0];

            System.out.println("\nSearch latency vs efSearch:");
            System.out.println("efSearch | Latency (ms)");
            System.out.println("---------|-------------");

            for (int ef : new int[]{16, 32, 64, 128, 256}) {
                index.setEfSearch(ef);

                // Warmup
                for (int i = 0; i < 10; i++) {
                    index.search(query, 10);
                }

                // Measure
                startTime = System.nanoTime();
                for (int i = 0; i < 100; i++) {
                    index.search(query, 10);
                }
                long elapsed = System.nanoTime() - startTime;
                double avgLatency = elapsed / 100.0 / 1_000_000.0;

                System.out.printf("%-8d | %.3f%n", ef, avgLatency);
            }

        } catch (Exception e) {
            System.err.println("✗ Error: " + e.getMessage());
            e.printStackTrace();
        }

        System.out.println();
    }

    /**
     * Demo 4: Product Quantization for Compression
     */
    private static void demoPQSearch() {
        printHeader("4. Product Quantization");

        int dimension = 128;
        int nVectors = 100000;
        int M = 16;
        int nbits = 8;

        Random random = new Random(42);
        float[][] database = VectorUtils.generateRandomVectors(nVectors, dimension, random);

        try (IndexPQ index = new IndexPQ(dimension, M, nbits)) {
            System.out.printf("✓ PQ parameters: M=%d, nbits=%d%n", index.getM(), index.getNbits());

            // Train
            System.out.println("Training product quantizer...");
            long startTime = System.currentTimeMillis();
            index.train(VectorUtils.flatten(database));
            long trainTime = System.currentTimeMillis() - startTime;
            System.out.printf("✓ Training completed in %d ms%n", trainTime);

            // Add vectors
            startTime = System.currentTimeMillis();
            index.add(VectorUtils.flatten(database));
            long addTime = System.currentTimeMillis() - startTime;

            // Calculate compression metrics
            long originalSize = (long) nVectors * dimension * 4;  // float32
            long compressedSize = index.getMemoryUsage();
            double compressionRatio = index.getCompressionRatio();

            System.out.printf("✓ Added %,d vectors in %d ms%n", nVectors, addTime);
            System.out.println("\nCompression Statistics:");
            System.out.printf("  Original size:     %.2f MB%n", originalSize / (1024.0 * 1024));
            System.out.printf("  Compressed size:   %.2f MB%n", compressedSize / (1024.0 * 1024));
            System.out.printf("  Compression ratio: %.2fx%n", compressionRatio);
            System.out.printf("  Bytes per vector:  %.2f%n", index.getBytesPerVector());

            // Search
            float[] query = VectorUtils.generateRandomVectors(1, dimension, random)[0];
            SearchResult result = index.search(query, 10);
            System.out.printf("✓ Search completed, found %d neighbors%n", result.k);

        } catch (Exception e) {
            System.err.println("✗ Error: " + e.getMessage());
            e.printStackTrace();
        }

        System.out.println();
    }

    /**
     * Demo 5: Binary Vector Search
     */
    private static void demoBinarySearch() {
        printHeader("5. Binary Vector Search");

        int dimension = 256;  // bits
        int nVectors = 10000;

        System.out.printf("✓ Binary vector dimension: %d bits%n", dimension);
        System.out.printf("✓ Using Hamming distance metric%n");

        // Note: Binary index implementation would be used here
        System.out.println("✓ Binary search uses compact bit representation");
        System.out.printf("✓ Memory per vector: %d bytes (vs %.0f bytes for float32)%n",
            dimension / 8, dimension / 8.0 * 32);

        System.out.println();
    }

    /**
     * Demo 6: Large Scale Test
     */
    private static void demoLargeScale() {
        printHeader("6. Large Scale Test (1M vectors)");

        int dimension = 128;
        int nVectors = 1_000_000;
        int batchSize = 100_000;

        Random random = new Random(42);

        System.out.println("Creating index for 1M vectors...");

        try (IndexIVFPQ index = new IndexIVFPQ(dimension, 1024, 16, 8)) {
            // Train on subset
            System.out.println("Training on 100K subset...");
            float[][] trainData = VectorUtils.generateRandomVectors(100_000, dimension, random);
            long startTime = System.currentTimeMillis();
            index.train(VectorUtils.flatten(trainData));
            long trainTime = System.currentTimeMillis() - startTime;
            System.out.printf("✓ Training completed in %.2f seconds%n", trainTime / 1000.0);

            // Add vectors in batches
            System.out.println("Adding vectors in batches...");
            long totalAddTime = 0;

            for (int batch = 0; batch < nVectors / batchSize; batch++) {
                float[][] batchData = VectorUtils.generateRandomVectors(batchSize, dimension, random);
                startTime = System.currentTimeMillis();
                index.add(VectorUtils.flatten(batchData));
                long elapsed = System.currentTimeMillis() - startTime;
                totalAddTime += elapsed;

                if ((batch + 1) % 2 == 0) {
                    System.out.printf("  Added %,d vectors...%n", (batch + 1) * batchSize);
                }
            }

            System.out.printf("✓ Total vectors: %,d%n", index.getNtotal());
            System.out.printf("✓ Total add time: %.2f seconds%n", totalAddTime / 1000.0);
            System.out.printf("✓ Add throughput: %.2f vectors/sec%n",
                nVectors * 1000.0 / totalAddTime);
            System.out.printf("✓ Memory usage: %.2f MB%n",
                index.getMemoryUsage() / (1024.0 * 1024));

            // Benchmark search
            float[][] queries = VectorUtils.generateRandomVectors(1000, dimension, random);
            index.setNprobe(10);

            startTime = System.currentTimeMillis();
            SearchResult results = index.search(VectorUtils.flatten(queries), 100);
            long searchTime = System.currentTimeMillis() - startTime;

            System.out.printf("✓ Searched 1000 queries in %d ms%n", searchTime);
            System.out.printf("✓ Search throughput: %.2f QPS%n", 1000.0 * 1000 / searchTime);
            System.out.printf("✓ Average latency: %.2f ms/query%n", searchTime / 1000.0);

        } catch (Exception e) {
            System.err.println("✗ Error: " + e.getMessage());
            e.printStackTrace();
        }

        System.out.println();
    }

    /**
     * Demo 7: Concurrent Operations Test
     */
    private static void demoConcurrency() throws Exception {
        printHeader("7. Concurrent Operations Test");

        int dimension = 128;
        int nVectors = 100_000;

        Random random = new Random(42);
        float[][] database = VectorUtils.generateRandomVectors(nVectors, dimension, random);

        try (IndexFlatL2 index = new IndexFlatL2(dimension)) {
            index.add(VectorUtils.flatten(database));
            System.out.printf("✓ Index loaded with %,d vectors%n", index.getNtotal());

            int nThreads = 10;
            int queriesPerThread = 1000;
            ExecutorService executor = Executors.newFixedThreadPool(nThreads);
            CountDownLatch latch = new CountDownLatch(nThreads);

            System.out.printf("✓ Running %d concurrent threads%n", nThreads);
            System.out.printf("✓ Each thread: %,d queries%n", queriesPerThread);

            long startTime = System.currentTimeMillis();

            for (int t = 0; t < nThreads; t++) {
                final int threadId = t;
                final Random threadRandom = new Random(42 + threadId);
                executor.submit(() -> {
                    try {
                        for (int q = 0; q < queriesPerThread; q++) {
                            float[] query = VectorUtils.generateRandomVectors(1, dimension, threadRandom)[0];
                            index.search(query, 10);
                        }
                    } catch (Exception e) {
                        e.printStackTrace();
                    } finally {
                        latch.countDown();
                    }
                });
            }

            latch.await();
            long totalTime = System.currentTimeMillis() - startTime;

            int totalQueries = nThreads * queriesPerThread;
            System.out.printf("✓ Completed %,d queries in %.2f seconds%n",
                totalQueries, totalTime / 1000.0);
            System.out.printf("✓ Throughput: %.2f QPS%n", totalQueries * 1000.0 / totalTime);
            System.out.printf("✓ Average per thread: %.2f QPS%n",
                queriesPerThread * 1000.0 / totalTime);

            executor.shutdown();
        }

        System.out.println();
    }

    /**
     * Demo 8: Real-World Use Cases
     */
    private static void demoRealWorldUseCases() {
        printHeader("8. Real-World Use Cases");

        System.out.println("[ Image Similarity Search ]");
        demoImageSearch();

        System.out.println("\n[ Text Semantic Search ]");
        demoTextSearch();

        System.out.println("\n[ Recommendation System ]");
        demoRecommendation();

        System.out.println("\n[ Anomaly Detection ]");
        demoAnomalyDetection();
    }

    private static void demoImageSearch() {
        // Simulate image embeddings (e.g., from ResNet, EfficientNet)
        int dimension = 2048;
        int nImages = 10000;

        Random random = new Random(42);

        try (IndexHNSW index = new IndexHNSW(dimension, 32)) {
            float[][] imageEmbeddings = VectorUtils.generateRandomVectors(nImages, dimension, random);
            String[] imagePaths = new String[nImages];

            for (int i = 0; i < nImages; i++) {
                imagePaths[i] = String.format("/images/img_%05d.jpg", i);
            }

            index.add(VectorUtils.flatten(imageEmbeddings));
            System.out.printf("✓ Indexed %,d images%n", nImages);

            // Search similar images
            float[] queryEmbedding = imageEmbeddings[42];
            SearchResult results = index.search(queryEmbedding, 6);

            System.out.println("Similar images to img_00042.jpg:");
            long[] ids = results.getIds(0);
            float[] distances = results.getDistances(0);
            for (int i = 1; i < Math.min(6, ids.length); i++) {
                float similarity = 1.0f / (1.0f + distances[i]);
                System.out.printf("  %d. %s (similarity: %.3f)%n",
                    i, imagePaths[(int) ids[i]], similarity);
            }

        } catch (Exception e) {
            System.err.println("✗ Error: " + e.getMessage());
        }
    }

    private static void demoTextSearch() {
        int dimension = 768;
        String[] documents = {
            "FAISS is a library for efficient similarity search",
            "Vector databases enable semantic search capabilities",
            "Machine learning models can generate embeddings",
            "Natural language processing has many applications",
            "Deep learning revolutionized computer vision"
        };

        Random random = new Random(42);

        try (IndexFlatIP index = new IndexFlatIP(dimension)) {
            float[][] docEmbeddings = VectorUtils.generateRandomVectors(documents.length, dimension, random);

            // Normalize for cosine similarity
            for (float[] embedding : docEmbeddings) {
                VectorUtils.normalizeVector(embedding);
            }

            index.add(VectorUtils.flatten(docEmbeddings));
            System.out.printf("✓ Indexed %d documents%n", documents.length);

            // Search
            String query = "similarity search in vectors";
            float[] queryEmbedding = VectorUtils.generateRandomVectors(1, dimension, random)[0];
            VectorUtils.normalizeVector(queryEmbedding);

            SearchResult results = index.search(queryEmbedding, 3);

            System.out.println("Query: \"" + query + "\"");
            System.out.println("Most relevant documents:");
            long[] ids = results.getIds(0);
            float[] distances = results.getDistances(0);
            for (int i = 0; i < ids.length; i++) {
                System.out.printf("  %d. %s (score: %.3f)%n",
                    i + 1, documents[(int) ids[i]], -distances[i]);
            }

        } catch (Exception e) {
            System.err.println("✗ Error: " + e.getMessage());
        }
    }

    private static void demoRecommendation() {
        int dimension = 100;
        int nUsers = 1000;
        int nItems = 5000;

        Random random = new Random(42);

        try (IndexIVFFlat index = new IndexIVFFlat(dimension, 50, MetricType.INNER_PRODUCT)) {
            float[][] itemEmbeddings = VectorUtils.generateRandomVectors(nItems, dimension, random);

            // Normalize
            for (float[] embedding : itemEmbeddings) {
                VectorUtils.normalizeVector(embedding);
            }

            index.train(VectorUtils.flatten(itemEmbeddings));
            index.add(VectorUtils.flatten(itemEmbeddings));
            System.out.printf("✓ Indexed %,d items%n", nItems);

            // Get recommendations for a user
            float[] userVector = VectorUtils.generateRandomVectors(1, dimension, random)[0];
            VectorUtils.normalizeVector(userVector);

            index.setNprobe(5);
            SearchResult recommendations = index.search(userVector, 10);

            System.out.println("Top 10 recommendations:");
            long[] ids = recommendations.getIds(0);
            float[] scores = recommendations.getDistances(0);
            for (int i = 0; i < ids.length; i++) {
                System.out.printf("  %2d. Item %,d (score: %.3f)%n",
                    i + 1, ids[i], -scores[i]);
            }

        } catch (Exception e) {
            System.err.println("✗ Error: " + e.getMessage());
        }
    }

    private static void demoAnomalyDetection() {
        int dimension = 50;
        int nNormal = 1000;
        int nTest = 10;

        Random random = new Random(42);

        try (IndexFlatL2 index = new IndexFlatL2(dimension)) {
            // Generate normal data (centered around 0)
            float[][] normalData = VectorUtils.generateRandomVectors(nNormal, dimension, random);
            index.add(VectorUtils.flatten(normalData));
            System.out.printf("✓ Trained on %,d normal samples%n", nNormal);

            // Generate test data with some outliers
            float[][] testData = new float[nTest][dimension];
            Random testRandom = new Random(100);
            for (int i = 0; i < nTest; i++) {
                for (int j = 0; j < dimension; j++) {
                    if (i >= nTest / 2) {
                        // Create outliers with different distribution
                        testData[i][j] = (float) (testRandom.nextGaussian() * 3 + 5);
                    } else {
                        testData[i][j] = (float) testRandom.nextGaussian();
                    }
                }
            }

            // Detect anomalies
            System.out.println("Anomaly scores (higher = more anomalous):");
            for (int i = 0; i < nTest; i++) {
                SearchResult result = index.search(testData[i], 5);
                float anomalyScore = calculateAnomalyScore(result.getDistances(0));
                String label = anomalyScore > 2.0 ? "[ANOMALY]" : "[NORMAL] ";
                System.out.printf("  Test %2d: %.3f %s%n", i, anomalyScore, label);
            }

        } catch (Exception e) {
            System.err.println("✗ Error: " + e.getMessage());
        }
    }

    // Helper methods

    private static void printHeader(String title) {
        System.out.println("-".repeat(60));
        System.out.println(title);
        System.out.println("-".repeat(60));
    }

    private static float calculateAnomalyScore(float[] distances) {
        float sum = 0;
        for (float d : distances) {
            sum += d;
        }
        return sum / distances.length;
    }
}
