import io.github.faiss.index.flat.IndexFlatL2;
import io.github.faiss.core.SearchResult;
import io.github.faiss.util.VectorUtils;

import java.util.Random;

/**
 * Simple example of using FAISS for vector search.
 */
public class SimpleVectorSearch {
    public static void main(String[] args) {
        System.out.println("Simple Vector Search Example");
        System.out.println("============================\n");

        int dimension = 128;
        int nVectors = 10000;
        int k = 10;

        Random random = new Random(42);

        // Create index
        try (IndexFlatL2 index = new IndexFlatL2(dimension)) {
            System.out.println("Created IndexFlatL2 with dimension " + dimension);

            // Generate and add vectors
            float[][] vectors = VectorUtils.generateRandomVectors(nVectors, dimension, random);
            index.add(VectorUtils.flatten(vectors));

            System.out.println("Added " + index.getNtotal() + " vectors to the index\n");

            // Perform search
            float[] query = vectors[0];
            SearchResult result = index.search(query, k);

            System.out.println("Top " + k + " nearest neighbors:");
            long[] ids = result.getIds(0);
            float[] distances = result.getDistances(0);

            for (int i = 0; i < k; i++) {
                System.out.printf("%2d. ID=%,6d  Distance=%.6f%n",
                    i + 1, ids[i], distances[i]);
            }

            // Save index
            String filename = "/tmp/simple_index.faiss";
            index.write(filename);
            System.out.println("\nIndex saved to " + filename);

        } catch (Exception e) {
            System.err.println("Error: " + e.getMessage());
            e.printStackTrace();
        }

        System.out.println("\nDone!");
    }
}
