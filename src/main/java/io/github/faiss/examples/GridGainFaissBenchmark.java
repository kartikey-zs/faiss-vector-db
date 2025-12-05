package io.github.faiss.examples;

import io.github.faiss.integration.GridGainVectorClient;
import io.github.faiss.integration.GridGainVectorClient.IndexBuildResult;
import io.github.faiss.integration.GridGainVectorClient.VectorFetchResult;
import io.github.faiss.index.hnsw.IndexHNSW;
import io.github.faiss.core.SearchResult;
import io.github.faiss.core.MetricType;
import io.github.faiss.util.HNSWRebuildUtil;
import io.github.faiss.util.HNSWRebuildUtil.RebuildResult;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Benchmark FAISS HNSW with GridGain as the vector source.
 */
public class GridGainFaissBenchmark {

    private static final int HNSW_M = 16;
    private static final int HNSW_EF_CONSTRUCTION = 100;
    private static final int HNSW_EF_SEARCH = 100;
    private static final int SEARCH_K = 10;
    private static final int WARMUP_QUERIES = 100;
    private static final int BENCHMARK_QUERIES = 1000;
    private static final int CONCURRENT_SEARCH_THREADS = 50;

    private final GridGainVectorClient client;
    private final String tableName;
    private final String idColumn;
    private final String vectorColumn;
    private final int dimension;

    public GridGainFaissBenchmark(GridGainVectorClient client, String tableName,
                                  String idColumn, String vectorColumn, int dimension) {
        this.client = client;
        this.tableName = tableName;
        this.idColumn = idColumn;
        this.vectorColumn = vectorColumn;
        this.dimension = dimension;
    }

    public void runBenchmark() throws Exception {
        System.out.println("=".repeat(60));
        System.out.println("FAISS HNSW Benchmark with GridGain");
        System.out.println("=".repeat(60));
        System.out.println();

        // Step 1: Build index from GridGain
        System.out.println("--- Step 1: Index Build ---");
        IndexBuildResult buildResult = client.buildHNSWIndex(
                tableName, idColumn, vectorColumn, dimension,
                HNSW_M, HNSW_EF_CONSTRUCTION, HNSW_EF_SEARCH, MetricType.L2);

        printBuildResults(buildResult);

        try (IndexHNSW index = buildResult.index) {
            // Step 2: Steady-state search benchmark
            System.out.println("\n--- Step 2: Search Benchmark ---");
            runSearchBenchmark(index, buildResult.fetchResult);

            // Step 3: Concurrent search benchmark
            System.out.println("\n--- Step 3: Concurrent Search Benchmark ---");
            runConcurrentSearchBenchmark(index, buildResult.fetchResult);

            // Step 4: Deletion storm benchmark
            System.out.println("\n--- Step 4: Deletion Storm Benchmark ---");
            runDeletionStormBenchmark(index, buildResult.fetchResult);
        }

        System.out.println("\n" + "=".repeat(60));
        System.out.println("Benchmark Complete");
        System.out.println("=".repeat(60));
    }

    private void printBuildResults(IndexBuildResult result) {
        System.out.printf("Vectors fetched:     %,d%n", result.fetchResult.count);
        System.out.printf("Vector dimension:    %d%n", result.fetchResult.dimension);
        System.out.printf("Fetch time:          %,d ms%n", result.fetchResult.fetchTimeMs);
        System.out.printf("Build time:          %,d ms%n", result.buildTimeMs);
        System.out.printf("Total time:          %,d ms%n", result.totalTimeMs);
        System.out.printf("Throughput:          %,.0f vectors/sec%n",
                result.fetchResult.count * 1000.0 / result.totalTimeMs);
    }

    private void runSearchBenchmark(IndexHNSW index, VectorFetchResult fetchResult) {
        int vectorCount = fetchResult.count;
        Random random = new Random(42);

        // Warmup
        System.out.printf("Warmup: %d queries...%n", WARMUP_QUERIES);
        for (int i = 0; i < WARMUP_QUERIES; i++) {
            int idx = random.nextInt(vectorCount);
            float[] query = extractVector(fetchResult.vectors, idx, dimension);
            index.search(query, SEARCH_K);
        }

        // Benchmark
        System.out.printf("Running %d queries...%n", BENCHMARK_QUERIES);
        long[] latencies = new long[BENCHMARK_QUERIES];

        long startTime = System.currentTimeMillis();
        for (int i = 0; i < BENCHMARK_QUERIES; i++) {
            int idx = random.nextInt(vectorCount);
            float[] query = extractVector(fetchResult.vectors, idx, dimension);

            long queryStart = System.nanoTime();
            SearchResult result = index.search(query, SEARCH_K);
            latencies[i] = System.nanoTime() - queryStart;
        }
        long totalTime = System.currentTimeMillis() - startTime;

        // Calculate statistics
        java.util.Arrays.sort(latencies);
        double qps = BENCHMARK_QUERIES * 1000.0 / totalTime;
        double p50 = latencies[BENCHMARK_QUERIES / 2] / 1_000_000.0;
        double p95 = latencies[(int) (BENCHMARK_QUERIES * 0.95)] / 1_000_000.0;
        double p99 = latencies[(int) (BENCHMARK_QUERIES * 0.99)] / 1_000_000.0;

        System.out.printf("QPS:                 %,.0f%n", qps);
        System.out.printf("P50 latency:         %.3f ms%n", p50);
        System.out.printf("P95 latency:         %.3f ms%n", p95);
        System.out.printf("P99 latency:         %.3f ms%n", p99);
    }

    private void runConcurrentSearchBenchmark(IndexHNSW index, VectorFetchResult fetchResult)
            throws Exception {
        int vectorCount = fetchResult.count;
        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_SEARCH_THREADS);
        AtomicLong totalQueries = new AtomicLong(0);
        ConcurrentLinkedQueue<Long> latencies = new ConcurrentLinkedQueue<>();
        AtomicBoolean running = new AtomicBoolean(true);

        int testDurationMs = 5000;
        System.out.printf("Running %d threads for %d ms...%n",
                CONCURRENT_SEARCH_THREADS, testDurationMs);

        // Start search threads
        for (int t = 0; t < CONCURRENT_SEARCH_THREADS; t++) {
            final int threadId = t;
            executor.submit(() -> {
                Random random = new Random(42 + threadId);
                while (running.get()) {
                    int idx = random.nextInt(vectorCount);
                    float[] query = extractVector(fetchResult.vectors, idx, dimension);

                    long start = System.nanoTime();
                    index.search(query, SEARCH_K);
                    long elapsed = System.nanoTime() - start;

                    latencies.add(elapsed);
                    totalQueries.incrementAndGet();
                }
            });
        }

        // Run for specified duration
        Thread.sleep(testDurationMs);
        running.set(false);
        executor.shutdown();
        executor.awaitTermination(5, TimeUnit.SECONDS);

        // Calculate statistics
        long[] latencyArray = latencies.stream().mapToLong(Long::longValue).sorted().toArray();
        int count = latencyArray.length;
        double qps = count * 1000.0 / testDurationMs;
        double p50 = latencyArray[count / 2] / 1_000_000.0;
        double p95 = latencyArray[(int) (count * 0.95)] / 1_000_000.0;
        double p99 = latencyArray[(int) (count * 0.99)] / 1_000_000.0;

        System.out.printf("Total queries:       %,d%n", count);
        System.out.printf("Concurrent QPS:      %,.0f%n", qps);
        System.out.printf("P50 latency:         %.3f ms%n", p50);
        System.out.printf("P95 latency:         %.3f ms%n", p95);
        System.out.printf("P99 latency:         %.3f ms%n", p99);
    }

    private void runDeletionStormBenchmark(IndexHNSW index, VectorFetchResult fetchResult)
            throws Exception {
        int vectorCount = fetchResult.count;
        int deleteCount = vectorCount / 10;  // Delete 10%

        System.out.printf("Simulating deletion of %,d vectors (10%%)...%n", deleteCount);

        // Generate random IDs to delete
        Set<Long> idsToDelete = new HashSet<>();
        Random random = new Random(42);
        while (idsToDelete.size() < deleteCount) {
            idsToDelete.add((long) random.nextInt(vectorCount));
        }

        // Measure rebuild time (this is what FAISS requires for deletion)
        System.out.println("Rebuilding index (FAISS deletion method)...");
        RebuildResult rebuildResult = HNSWRebuildUtil.rebuildExcluding(index, idsToDelete);

        System.out.printf("Extract time:        %,d ms%n", rebuildResult.extractTimeMs);
        System.out.printf("Build time:          %,d ms%n", rebuildResult.buildTimeMs);
        System.out.printf("TOTAL BLOCKING:      %,d ms%n", rebuildResult.totalTimeMs);
        System.out.println();
        System.out.println("NOTE: During this entire period, FAISS HNSW is unavailable.");
        System.out.println("      JVector cleanup() blocks for only 50-100ms.");

        rebuildResult.newIndex.close();
    }

    private float[] extractVector(float[] flatArray, int index, int dimension) {
        float[] result = new float[dimension];
        System.arraycopy(flatArray, index * dimension, result, 0, dimension);
        return result;
    }

    public static void main(String[] args) {
        String gridgainAddress = System.getProperty("gridgainAddress", "localhost:10800");
        String tableName = System.getProperty("tableName", "vectors");
        String idColumn = System.getProperty("idColumn", "id");
        String vectorColumn = System.getProperty("vectorColumn", "embedding");
        int dimension = Integer.parseInt(System.getProperty("dimension", "128"));

        System.out.printf("GridGain Address: %s%n", gridgainAddress);
        System.out.printf("Table: %s.%s (dim=%d)%n", tableName, vectorColumn, dimension);
        System.out.println();

        try (GridGainVectorClient client = GridGainVectorClient.connect(gridgainAddress)) {
            GridGainFaissBenchmark benchmark = new GridGainFaissBenchmark(
                    client, tableName, idColumn, vectorColumn, dimension);
            benchmark.runBenchmark();
        } catch (Exception e) {
            System.err.println("Benchmark failed: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }
}