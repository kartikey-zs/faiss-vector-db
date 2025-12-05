package io.github.faiss.core;

import java.util.Arrays;

/**
 * Result of a k-NN search operation.
 */
public class SearchResult {
    /**
     * IDs of the nearest neighbors (nq x k matrix flattened)
     */
    public final long[] ids;

    /**
     * Distances to the nearest neighbors (nq x k matrix flattened)
     */
    public final float[] distances;

    /**
     * Number of queries
     */
    public final int nq;

    /**
     * Number of neighbors per query (k)
     */
    public final int k;

    public SearchResult(long[] ids, float[] distances, int nq, int k) {
        this.ids = ids;
        this.distances = distances;
        this.nq = nq;
        this.k = k;
    }

    /**
     * Get IDs for a specific query.
     */
    public long[] getIds(int queryIndex) {
        if (queryIndex < 0 || queryIndex >= nq) {
            throw new IndexOutOfBoundsException("Query index out of bounds: " + queryIndex);
        }
        return Arrays.copyOfRange(ids, queryIndex * k, (queryIndex + 1) * k);
    }

    /**
     * Get distances for a specific query.
     */
    public float[] getDistances(int queryIndex) {
        if (queryIndex < 0 || queryIndex >= nq) {
            throw new IndexOutOfBoundsException("Query index out of bounds: " + queryIndex);
        }
        return Arrays.copyOfRange(distances, queryIndex * k, (queryIndex + 1) * k);
    }

    /**
     * Get total number of results.
     */
    public int size() {
        return nq * k;
    }

    @Override
    public String toString() {
        return String.format("SearchResult[nq=%d, k=%d, totalResults=%d]", nq, k, size());
    }
}
