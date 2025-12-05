package io.github.faiss.util;

import java.util.Random;

/**
 * Utility methods for vector operations.
 */
public class VectorUtils {

    /**
     * Normalize vectors to unit length (L2 norm = 1).
     */
    public static void normalize(float[] vectors, int dimension) {
        int n = vectors.length / dimension;
        for (int i = 0; i < n; i++) {
            float norm = 0;
            int offset = i * dimension;

            // Calculate L2 norm
            for (int j = 0; j < dimension; j++) {
                float val = vectors[offset + j];
                norm += val * val;
            }
            norm = (float) Math.sqrt(norm);

            // Normalize
            if (norm > 0) {
                for (int j = 0; j < dimension; j++) {
                    vectors[offset + j] /= norm;
                }
            }
        }
    }

    /**
     * Flatten 2D array to 1D array.
     */
    public static float[] flatten(float[][] vectors) {
        if (vectors == null || vectors.length == 0) {
            return new float[0];
        }

        int n = vectors.length;
        int d = vectors[0].length;
        float[] flat = new float[n * d];

        for (int i = 0; i < n; i++) {
            System.arraycopy(vectors[i], 0, flat, i * d, d);
        }

        return flat;
    }

    /**
     * Unflatten 1D array to 2D array.
     */
    public static float[][] unflatten(float[] flat, int dimension) {
        if (flat == null || flat.length == 0) {
            return new float[0][0];
        }

        int n = flat.length / dimension;
        float[][] vectors = new float[n][dimension];

        for (int i = 0; i < n; i++) {
            System.arraycopy(flat, i * dimension, vectors[i], 0, dimension);
        }

        return vectors;
    }

    /**
     * Generate random vectors (Gaussian distribution).
     */
    public static float[][] generateRandomVectors(int n, int dimension, Random random) {
        float[][] vectors = new float[n][dimension];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < dimension; j++) {
                vectors[i][j] = (float) random.nextGaussian();
            }
        }
        return vectors;
    }

    /**
     * Generate a single random vector (Gaussian distribution).
     */
    public static float[] generateRandomVector(int dimension, Random random) {
        float[] vector = new float[dimension];
        for (int i = 0; i < dimension; i++) {
            vector[i] = (float) random.nextGaussian();
        }
        return vector;
    }

    /**
     * Generate random normalized vectors.
     */
    public static float[][] generateRandomNormalizedVectors(int n, int dimension, Random random) {
        float[][] vectors = generateRandomVectors(n, dimension, random);
        for (float[] vector : vectors) {
            normalizeVector(vector);
        }
        return vectors;
    }

    /**
     * Normalize a single vector.
     */
    public static void normalizeVector(float[] vector) {
        float norm = 0;
        for (float v : vector) {
            norm += v * v;
        }
        norm = (float) Math.sqrt(norm);

        if (norm > 0) {
            for (int i = 0; i < vector.length; i++) {
                vector[i] /= norm;
            }
        }
    }

    /**
     * Calculate L2 distance between two vectors.
     */
    public static float l2Distance(float[] a, float[] b) {
        if (a.length != b.length) {
            throw new IllegalArgumentException("Vector dimensions must match");
        }

        float sum = 0;
        for (int i = 0; i < a.length; i++) {
            float diff = a[i] - b[i];
            sum += diff * diff;
        }
        return (float) Math.sqrt(sum);
    }

    /**
     * Calculate inner product between two vectors.
     */
    public static float innerProduct(float[] a, float[] b) {
        if (a.length != b.length) {
            throw new IllegalArgumentException("Vector dimensions must match");
        }

        float sum = 0;
        for (int i = 0; i < a.length; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }

    /**
     * Calculate cosine similarity between two vectors.
     */
    public static float cosineSimilarity(float[] a, float[] b) {
        if (a.length != b.length) {
            throw new IllegalArgumentException("Vector dimensions must match");
        }

        float dotProduct = 0;
        float normA = 0;
        float normB = 0;

        for (int i = 0; i < a.length; i++) {
            dotProduct += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }

        return dotProduct / (float) (Math.sqrt(normA) * Math.sqrt(normB));
    }

    /**
     * Validate vector array dimensions.
     */
    public static void validateVectors(float[] vectors, int expectedDimension) {
        if (vectors == null) {
            throw new IllegalArgumentException("Vectors cannot be null");
        }
        if (vectors.length % expectedDimension != 0) {
            throw new IllegalArgumentException(
                    String.format("Vector array length %d is not a multiple of dimension %d",
                            vectors.length, expectedDimension));
        }
    }
}