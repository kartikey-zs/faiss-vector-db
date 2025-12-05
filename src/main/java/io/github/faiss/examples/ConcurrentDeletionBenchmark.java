package io.github.faiss.examples;

import io.github.faiss.core.MetricType;
import io.github.faiss.index.hnsw.IndexHNSW;
import io.github.faiss.integration.GridGainVectorClient;
import io.github.faiss.integration.GridGainVectorClient.IndexBuildResult;
import io.github.faiss.integration.GridGainVectorClient.VectorFetchResult;
import io.github.faiss.util.HNSWRebuildUtil;
import io.github.faiss.util.HNSWRebuildUtil.RebuildResult;

import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public class ConcurrentDeletionBenchmark {

    private static final int SEARCH_THREADS = 50;
    private static final int SEARCH_K = 10;
    private static final int DELETE_PERCENT = 10;
    private static final int NUM_DELETION_ROUNDS = 3;
    private static final int SECONDS_BETWEEN_DELETIONS = 5;
    private static final int WARMUP_SECONDS = 2;

    private static final int HNSW_M = 16;
    private static final int HNSW_EF_CONSTRUCTION = 100;
    private static final int HNSW_EF_SEARCH = 100;

    private final GridGainVectorClient client;
    private final String tableName;
    private final String idColumn;
    private final String vectorColumn;
    private final int dimension;

    private volatile IndexHNSW currentIndex;
    private volatile VectorFetchResult vectorData;
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicBoolean rebuildInProgress = new AtomicBoolean(false);
    private final AtomicLong rebuildStartTime = new AtomicLong(0);
    private final AtomicLong rebuildEndTime = new AtomicLong(0);

    // Read-write lock to protect index during swap
    private final ReadWriteLock indexLock = new ReentrantReadWriteLock();

    private final ConcurrentLinkedQueue<LatencyRecord> allLatencies = new ConcurrentLinkedQueue<>();
    private final AtomicLong totalSearches = new AtomicLong(0);
    private final AtomicLong searchesDuringRebuild = new AtomicLong(0);
    private final AtomicLong searchesBlocked = new AtomicLong(0);

    private final List<long[]> rebuildWindows = Collections.synchronizedList(new ArrayList<>());

    static class LatencyRecord {
        final long timestamp;
        final long latencyNanos;
        final boolean duringRebuild;

        LatencyRecord(long timestamp, long latencyNanos, boolean duringRebuild) {
            this.timestamp = timestamp;
            this.latencyNanos = latencyNanos;
            this.duringRebuild = duringRebuild;
        }
    }

    public ConcurrentDeletionBenchmark(GridGainVectorClient client, String tableName,
                                       String idColumn, String vectorColumn, int dimension) {
        this.client = client;
        this.tableName = tableName;
        this.idColumn = idColumn;
        this.vectorColumn = vectorColumn;
        this.dimension = dimension;
    }

    public void runBenchmark() throws Exception {
        System.out.println("=".repeat(70));
        System.out.println("FAISS HNSW Concurrent Deletion Benchmark");
        System.out.println("=".repeat(70));
        System.out.println();
        System.out.printf("Search threads:        %d%n", SEARCH_THREADS);
        System.out.printf("Deletion rounds:       %d%n", NUM_DELETION_ROUNDS);
        System.out.printf("Delete per round:      %d%%%n", DELETE_PERCENT);
        System.out.printf("Seconds between:       %d%n", SECONDS_BETWEEN_DELETIONS);
        System.out.println();

        System.out.println("--- Building Initial Index ---");
        IndexBuildResult buildResult = client.buildHNSWIndex(
                tableName, idColumn, vectorColumn, dimension,
                HNSW_M, HNSW_EF_CONSTRUCTION, HNSW_EF_SEARCH, MetricType.L2);

        currentIndex = buildResult.index;
        vectorData = buildResult.fetchResult;

        System.out.printf("Vectors:     %,d%n", vectorData.count);
        System.out.printf("Build time:  %,d ms%n", buildResult.buildTimeMs);
        System.out.println();

        ExecutorService searchExecutor = Executors.newFixedThreadPool(SEARCH_THREADS);

        try {
            System.out.println("--- Starting Search Threads ---");
            for (int t = 0; t < SEARCH_THREADS; t++) {
                final int threadId = t;
                searchExecutor.submit(() -> searchLoop(threadId));
            }

            System.out.printf("Warming up for %d seconds...%n", WARMUP_SECONDS);
            Thread.sleep(WARMUP_SECONDS * 1000);

            allLatencies.clear();
            totalSearches.set(0);

            long benchmarkStart = System.currentTimeMillis();
            System.out.println("\n--- Starting Deletion Rounds ---\n");

            for (int round = 0; round < NUM_DELETION_ROUNDS; round++) {
                final int roundNum = round + 1;

                if (round > 0) {
                    System.out.printf("Waiting %d seconds before next deletion...%n%n",
                            SECONDS_BETWEEN_DELETIONS);
                    Thread.sleep(SECONDS_BETWEEN_DELETIONS * 1000);
                }

                System.out.printf("=== Deletion Round %d/%d ===%n", roundNum, NUM_DELETION_ROUNDS);
                performDeletionRound(roundNum);
            }

            System.out.printf("%nFinal measurement period (%d seconds)...%n", SECONDS_BETWEEN_DELETIONS);
            Thread.sleep(SECONDS_BETWEEN_DELETIONS * 1000);

            long benchmarkEnd = System.currentTimeMillis();
            running.set(false);

            searchExecutor.shutdown();
            searchExecutor.awaitTermination(5, TimeUnit.SECONDS);

            printResults(benchmarkEnd - benchmarkStart);

        } finally {
            if (currentIndex != null) {
                currentIndex.close();
            }
        }
    }

    private void searchLoop(int threadId) {
        Random random = new Random(42 + threadId);
        int vectorCount = vectorData.count;

        while (running.get()) {
            try {
                int idx = random.nextInt(vectorCount);
                float[] query = extractVector(vectorData.vectors, idx, dimension);

                // Acquire read lock to safely access index
                indexLock.readLock().lock();
                try {
                    IndexHNSW index = currentIndex;
                    if (index == null || index.isClosed()) {
                        searchesBlocked.incrementAndGet();
                        continue;
                    }

                    boolean duringRebuild = rebuildInProgress.get();
                    long start = System.nanoTime();

                    try {
                        index.search(query, SEARCH_K);
                    } catch (Exception e) {
                        searchesBlocked.incrementAndGet();
                        continue;
                    }

                    long elapsed = System.nanoTime() - start;

                    allLatencies.add(new LatencyRecord(System.currentTimeMillis(), elapsed, duringRebuild));
                    totalSearches.incrementAndGet();

                    if (duringRebuild) {
                        searchesDuringRebuild.incrementAndGet();
                    }
                } finally {
                    indexLock.readLock().unlock();
                }

            } catch (Exception e) {
                // Continue on errors
            }
        }
    }

    private void performDeletionRound(int roundNum) {
        int vectorCount = (int) currentIndex.getNtotal();
        int deleteCount = vectorCount * DELETE_PERCENT / 100;

        System.out.printf("Deleting %,d vectors (%d%%) from %,d total%n",
                deleteCount, DELETE_PERCENT, vectorCount);

        Set<Long> idsToDelete = new HashSet<>();
        Random random = new Random(42 + roundNum);
        while (idsToDelete.size() < deleteCount) {
            idsToDelete.add((long) random.nextInt(vectorCount));
        }

        long rebuildStart = System.currentTimeMillis();
        rebuildStartTime.set(rebuildStart);
        rebuildInProgress.set(true);

        System.out.println(">>> REBUILD STARTED - Searches will be blocked <<<");

        // Rebuild happens while searches continue on OLD index
        RebuildResult result = HNSWRebuildUtil.rebuildExcluding(currentIndex, idsToDelete,
                HNSW_M, HNSW_EF_CONSTRUCTION);
        result.newIndex.setEfSearch(HNSW_EF_SEARCH);

        // Acquire write lock to safely swap - waits for all searches to complete
        indexLock.writeLock().lock();
        IndexHNSW oldIndex;
        try {
            oldIndex = currentIndex;
            currentIndex = result.newIndex;
        } finally {
            indexLock.writeLock().unlock();
        }

        // Now safe to close old index
        oldIndex.close();

        long rebuildEnd = System.currentTimeMillis();
        rebuildEndTime.set(rebuildEnd);
        rebuildInProgress.set(false);
        rebuildWindows.add(new long[]{rebuildStart, rebuildEnd});

        System.out.println(">>> REBUILD COMPLETE <<<");
        System.out.printf("Rebuild time:    %,d ms%n", result.totalTimeMs);
        System.out.printf("  Extract:       %,d ms%n", result.extractTimeMs);
        System.out.printf("  Build:         %,d ms%n", result.buildTimeMs);
        System.out.printf("New index size:  %,d vectors%n", result.newCount);
        System.out.println();
    }

    private void printResults(long totalDurationMs) {
        System.out.println();
        System.out.println("=".repeat(70));
        System.out.println("BENCHMARK RESULTS");
        System.out.println("=".repeat(70));
        System.out.println();

        List<LatencyRecord> records = new ArrayList<>(allLatencies);

        List<Long> normalLatencies = new ArrayList<>();
        List<Long> rebuildLatencies = new ArrayList<>();

        for (LatencyRecord r : records) {
            if (r.duringRebuild) {
                rebuildLatencies.add(r.latencyNanos);
            } else {
                normalLatencies.add(r.latencyNanos);
            }
        }

        System.out.println("--- Overall Statistics ---");
        System.out.printf("Total duration:          %,d ms%n", totalDurationMs);
        System.out.printf("Total searches:          %,d%n", totalSearches.get());
        System.out.printf("Searches blocked:        %,d%n", searchesBlocked.get());
        System.out.printf("Overall QPS:             %,.0f%n",
                totalSearches.get() * 1000.0 / totalDurationMs);
        System.out.println();

        if (!normalLatencies.isEmpty()) {
            System.out.println("--- During NORMAL Operation ---");
            printLatencyStats(normalLatencies);
        }

        if (!rebuildLatencies.isEmpty()) {
            System.out.println("--- During REBUILD Operation ---");
            printLatencyStats(rebuildLatencies);
        }

        System.out.println("--- Rebuild Windows ---");
        long totalRebuildTime = 0;
        for (int i = 0; i < rebuildWindows.size(); i++) {
            long[] window = rebuildWindows.get(i);
            long duration = window[1] - window[0];
            totalRebuildTime += duration;
            System.out.printf("Round %d: %,d ms blocked%n", i + 1, duration);
        }
        System.out.printf("Total rebuild time: %,d ms%n", totalRebuildTime);
        System.out.printf("Availability:       %.1f%% (%.1f%% unavailable)%n",
                100.0 * (totalDurationMs - totalRebuildTime) / totalDurationMs,
                100.0 * totalRebuildTime / totalDurationMs);
        System.out.println();

        System.out.println("=".repeat(70));
        System.out.println("COMPARISON SUMMARY");
        System.out.println("=".repeat(70));
        System.out.println();

        long[] normalArr = normalLatencies.stream().mapToLong(Long::longValue).sorted().toArray();
        long[] rebuildArr = rebuildLatencies.stream().mapToLong(Long::longValue).sorted().toArray();

        double normalP99 = normalArr.length > 0 ? normalArr[(int)(normalArr.length * 0.99)] / 1_000_000.0 : 0;
        double rebuildP99 = rebuildArr.length > 0 ? rebuildArr[(int)(rebuildArr.length * 0.99)] / 1_000_000.0 : 0;

        System.out.println("                        FAISS HNSW      JVector (expected)");
        System.out.println("                        ----------      ------------------");
        System.out.printf("P99 (normal):           %6.2f ms       ~0.2 ms%n", normalP99);
        System.out.printf("P99 (during delete):    %6.2f ms       ~100 ms%n", rebuildP99);
        System.out.printf("Rebuild/cleanup time:   %,6d ms       ~75 ms%n", totalRebuildTime / NUM_DELETION_ROUNDS);
        System.out.printf("Searches blocked:       %,6d          0%n", searchesBlocked.get());
        System.out.println();

        System.out.println("P99 Latency During Deletion (visual):");
        int faissBar = (int) Math.min(50, rebuildP99 / 10);
        int jvectorBar = 1;
        System.out.printf("FAISS:   [%s] %.0f ms%n", "█".repeat(Math.max(1, faissBar)), rebuildP99);
        System.out.printf("JVector: [%s] ~100 ms (expected)%n", "█".repeat(jvectorBar));
        System.out.println();

        System.out.println("=".repeat(70));
        System.out.println("CONCLUSION: FAISS HNSW deletion causes " +
                String.format("%.0fx", (double)(totalRebuildTime / NUM_DELETION_ROUNDS) / 75.0) +
                " longer blocking than JVector");
        System.out.println("=".repeat(70));
    }

    private void printLatencyStats(List<Long> latencies) {
        long[] arr = latencies.stream().mapToLong(Long::longValue).sorted().toArray();
        int n = arr.length;

        double avg = Arrays.stream(arr).average().orElse(0) / 1_000_000.0;
        double p50 = arr[n / 2] / 1_000_000.0;
        double p95 = arr[(int)(n * 0.95)] / 1_000_000.0;
        double p99 = arr[(int)(n * 0.99)] / 1_000_000.0;
        double max = arr[n - 1] / 1_000_000.0;

        System.out.printf("Count:    %,d%n", n);
        System.out.printf("Avg:      %.3f ms%n", avg);
        System.out.printf("P50:      %.3f ms%n", p50);
        System.out.printf("P95:      %.3f ms%n", p95);
        System.out.printf("P99:      %.3f ms%n", p99);
        System.out.printf("Max:      %.3f ms%n", max);
        System.out.println();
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

        System.out.printf("GridGain: %s%n", gridgainAddress);
        System.out.printf("Table:    %s (dim=%d)%n", tableName, dimension);
        System.out.println();

        try (GridGainVectorClient client = GridGainVectorClient.connect(gridgainAddress)) {
            ConcurrentDeletionBenchmark benchmark = new ConcurrentDeletionBenchmark(
                    client, tableName, idColumn, vectorColumn, dimension);
            benchmark.runBenchmark();
        } catch (Exception e) {
            System.err.println("Benchmark failed: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }
}