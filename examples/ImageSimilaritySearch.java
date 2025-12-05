import io.github.faiss.index.hnsw.IndexHNSW;
import io.github.faiss.core.SearchResult;
import io.github.faiss.util.VectorUtils;

import java.util.Random;

/**
 * Example of using FAISS for image similarity search.
 * In a real application, you would use actual image embeddings from
 * a deep learning model like ResNet or EfficientNet.
 */
public class ImageSimilaritySearch {
    public static void main(String[] args) {
        System.out.println("Image Similarity Search Example");
        System.out.println("================================\n");

        int dimension = 2048;  // e.g., ResNet-50 features
        int nImages = 50000;
        int topK = 10;

        Random random = new Random(42);

        // Create HNSW index for fast similarity search
        try (IndexHNSW index = new IndexHNSW(dimension, 32)) {
            // Configure for good accuracy
            index.setEfConstruction(200);
            index.setEfSearch(64);

            System.out.println("Creating HNSW index for " + nImages + " images");
            System.out.println("Dimension: " + dimension);
            System.out.println("M: " + index.getM());
            System.out.println("efConstruction: " + index.getEfConstruction());
            System.out.println();

            // Simulate loading image embeddings
            System.out.println("Loading image embeddings...");
            float[][] imageEmbeddings = VectorUtils.generateRandomNormalizedVectors(
                nImages, dimension, random);

            // Create image metadata
            String[] imagePaths = new String[nImages];
            for (int i = 0; i < nImages; i++) {
                imagePaths[i] = String.format("images/photo_%05d.jpg", i);
            }

            // Add to index
            long startTime = System.currentTimeMillis();
            index.add(VectorUtils.flatten(imageEmbeddings));
            long buildTime = System.currentTimeMillis() - startTime;

            System.out.println("Index built in " + buildTime + " ms");
            System.out.println("Indexed " + index.getNtotal() + " images\n");

            // Search for similar images
            int queryImageId = 12345;
            float[] queryEmbedding = imageEmbeddings[queryImageId];

            System.out.println("Finding images similar to: " + imagePaths[queryImageId]);
            System.out.println();

            startTime = System.nanoTime();
            SearchResult result = index.search(queryEmbedding, topK);
            long searchTime = System.nanoTime() - startTime;

            System.out.println("Similar images (found in " +
                String.format("%.3f", searchTime / 1_000_000.0) + " ms):");

            long[] ids = result.getIds(0);
            float[] distances = result.getDistances(0);

            for (int i = 0; i < topK; i++) {
                float similarity = 1.0f / (1.0f + distances[i]);
                System.out.printf("%2d. %s (similarity: %.4f)%n",
                    i + 1, imagePaths[(int) ids[i]], similarity);
            }

        } catch (Exception e) {
            System.err.println("Error: " + e.getMessage());
            e.printStackTrace();
        }

        System.out.println("\nDone!");
    }
}
