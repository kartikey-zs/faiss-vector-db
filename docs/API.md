# FAISS Java API Documentation

## Core Classes

### FaissIndex (Base Class)

Abstract base class for all FAISS indexes.

#### Methods

##### `void add(float[] vectors)`
Add vectors to the index.

**Parameters:**
- `vectors` - Flat array of vectors (n × dimension elements)

**Throws:**
- `IllegalArgumentException` - If vector array size is not a multiple of dimension
- `FaissException` - If native operation fails

##### `void addWithIds(float[] vectors, long[] ids)`
Add vectors with custom IDs.

**Parameters:**
- `vectors` - Flat array of vectors
- `ids` - Array of IDs (must have n elements)

##### `SearchResult search(float[] queries, int k)`
Search for k nearest neighbors.

**Parameters:**
- `queries` - Query vectors (nq × dimension elements)
- `k` - Number of neighbors to find

**Returns:**
- `SearchResult` containing IDs and distances

##### `void train(float[] vectors)`
Train the index (required for IVF, PQ indexes).

**Parameters:**
- `vectors` - Training vectors

##### `boolean isTrained()`
Check if index has been trained.

**Returns:**
- `true` if trained, `false` otherwise

##### `long getNtotal()`
Get number of vectors in index.

**Returns:**
- Total number of indexed vectors

##### `void write(String filename)`
Save index to file.

**Parameters:**
- `filename` - Path to save the index

##### `void close()`
Release native resources. Called automatically with try-with-resources.

## Index Types

### IndexFlatL2

Exact L2 (Euclidean) distance search.

```java
IndexFlatL2 index = new IndexFlatL2(dimension);
```

**Use cases:**
- Small to medium datasets (<1M vectors)
- When exact results are required
- As a baseline for comparison

### IndexFlatIP

Exact Inner Product search (cosine similarity with normalized vectors).

```java
IndexFlatIP index = new IndexFlatIP(dimension);
```

**Use cases:**
- Cosine similarity search
- Recommendation systems
- Text embedding search

### IndexIVFFlat

Inverted file with flat quantizer for approximate search.

```java
IndexIVFFlat index = new IndexIVFFlat(dimension, nlist, MetricType.L2);
index.train(trainingVectors);
index.setNprobe(10); // Search 10 clusters
```

**Parameters:**
- `nlist` - Number of clusters (typically sqrt(N) to 4×sqrt(N))
- `nprobe` - Number of clusters to search (speed/accuracy tradeoff)

**Use cases:**
- Medium to large datasets (1M-100M vectors)
- Good balance of speed and accuracy

### IndexIVFPQ

IVF with Product Quantization for memory-efficient search.

```java
IndexIVFPQ index = new IndexIVFPQ(dimension, nlist, M, nbits);
index.train(trainingVectors);
```

**Parameters:**
- `nlist` - Number of clusters
- `M` - Number of subquantizers
- `nbits` - Bits per subquantizer (typically 8)

**Use cases:**
- Very large datasets (100M+ vectors)
- Memory-constrained environments
- ~32× compression vs float32

### IndexHNSW

Hierarchical Navigable Small World graph index.

```java
IndexHNSW index = new IndexHNSW(dimension, M);
index.setEfConstruction(200);
index.setEfSearch(64);
```

**Parameters:**
- `M` - Number of neighbors per node (16-64)
- `efConstruction` - Build quality parameter (40-500)
- `efSearch` - Search quality parameter (16-512)

**Use cases:**
- Fast approximate search
- High recall requirements
- When memory is not a constraint

### IndexPQ

Product Quantization index.

```java
IndexPQ index = new IndexPQ(dimension, M, nbits);
index.train(trainingVectors);
```

**Use cases:**
- Memory-efficient storage
- High compression ratios

## Utility Classes

### VectorUtils

Helper methods for vector operations.

#### `float[] flatten(float[][] vectors)`
Convert 2D array to 1D flat array.

#### `float[][] unflatten(float[] flat, int dimension)`
Convert 1D flat array to 2D array.

#### `void normalize(float[] vectors, int dimension)`
Normalize vectors to unit length (L2 norm = 1).

#### `float[][] generateRandomVectors(int n, int dimension, Random random)`
Generate random test vectors.

### SearchResult

Container for search results.

**Fields:**
- `long[] ids` - IDs of nearest neighbors
- `float[] distances` - Distances to neighbors
- `int nq` - Number of queries
- `int k` - Neighbors per query

**Methods:**
- `long[] getIds(int queryIndex)` - Get IDs for specific query
- `float[] getDistances(int queryIndex)` - Get distances for specific query

## Exception Handling

### FaissException

Base exception for FAISS operations.

**Subclasses:**
- `IndexException` - Index operation failures
- `DimensionException` - Dimension mismatches
- `NotTrainedException` - Index not trained when required
- `LibraryLoadException` - Native library loading failures

## Best Practices

### Resource Management

Always use try-with-resources:

```java
try (IndexFlatL2 index = new IndexFlatL2(dimension)) {
    // Use index
} // Automatically closed
```

### Training

Train IVF/PQ indexes before adding:

```java
try (IndexIVFPQ index = new IndexIVFPQ(dimension, nlist, M, nbits)) {
    index.train(trainingVectors);
    index.add(vectors);
}
```

### Thread Safety

Indexes support concurrent reads:

```java
// Safe: Multiple threads can search concurrently
ExecutorService executor = Executors.newFixedThreadPool(10);
for (int i = 0; i < 10; i++) {
    executor.submit(() -> {
        SearchResult result = index.search(query, k);
    });
}
```

Writes are synchronized automatically.

### Performance Tuning

#### HNSW
- Higher `efSearch` → better recall, slower search
- Higher `M` → better graph quality, more memory

#### IVF
- Higher `nprobe` → better recall, slower search
- `nlist` ≈ sqrt(N) to 4×sqrt(N)

#### PQ
- More subquantizers `M` → better accuracy, more memory
- Fewer bits → more compression, less accuracy
