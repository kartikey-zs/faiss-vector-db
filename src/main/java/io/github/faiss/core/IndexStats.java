package io.github.faiss.core;

/**
 * Statistics about index performance and usage.
 */
public class IndexStats {
    private final long ntotal;
    private final long memoryUsageBytes;
    private final long addTimeMs;
    private final long searchTimeMs;
    private final long trainTimeMs;
    private final boolean isTrained;

    public IndexStats(long ntotal, long memoryUsageBytes, long addTimeMs,
                      long searchTimeMs, long trainTimeMs, boolean isTrained) {
        this.ntotal = ntotal;
        this.memoryUsageBytes = memoryUsageBytes;
        this.addTimeMs = addTimeMs;
        this.searchTimeMs = searchTimeMs;
        this.trainTimeMs = trainTimeMs;
        this.isTrained = isTrained;
    }

    public long getNtotal() {
        return ntotal;
    }

    public long getMemoryUsageBytes() {
        return memoryUsageBytes;
    }

    public double getMemoryUsageMB() {
        return memoryUsageBytes / (1024.0 * 1024.0);
    }

    public double getMemoryUsageGB() {
        return memoryUsageBytes / (1024.0 * 1024.0 * 1024.0);
    }

    public long getAddTimeMs() {
        return addTimeMs;
    }

    public long getSearchTimeMs() {
        return searchTimeMs;
    }

    public long getTrainTimeMs() {
        return trainTimeMs;
    }

    public boolean isTrained() {
        return isTrained;
    }

    @Override
    public String toString() {
        return String.format("IndexStats[vectors=%d, memory=%.2fMB, trained=%s, addTime=%dms, searchTime=%dms]",
            ntotal, getMemoryUsageMB(), isTrained, addTimeMs, searchTimeMs);
    }
}
