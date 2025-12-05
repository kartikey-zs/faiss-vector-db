# **FAISS HNSW Index Parameters**

**Overview:** Clear explanation of the common HNSW parameters in FAISS, how they affect build/search/memory, and practical tuning guidance.

***


# **1. dimension (d)**

**What it is** The number of dimensions in your vector embeddings.

**Examples**

- SIFT vectors = 128 dimensions

- OpenAI embeddings = 1536 dimensions

**How it affects performance**

- **Building:** Higher dimensions → more computation per distance calculation.

- **Searching:** Linear impact on distance computation cost.

- **Memory:** Each vector uses `d × 4` bytes (float32).

**Example (Java)**

    int d = 128;  // Each vector is a 128-dimensional float array
    IndexHNSWFlat index = new IndexHNSWFlat(d, M);

***


# **2.** `M` **(Number of Bidirectional Links)**

**What it is** Number of connections each node maintains to neighbors in the HNSW graph (each node connects to `M` neighbors per layer).

**How it affects performance**

|              |                      |                       |
| :----------: | :------------------: | :-------------------: |
|  **Aspect**  |  **Low M (e.g., 8)** | **High M (e.g., 64)** |
|    Memory    |  Lower (fewer edges) |  Higher (more edges)  |
|  Build Time  |        Faster        |         Slower        |
| Search Speed | Slower (fewer paths) |  Faster (more paths)  |
|    Recall    |         Lower        |         Higher        |
|  Index Size  |        Smaller       |         Larger        |

**Typical values**

- Low-dimensional vectors (<128d): **M = 16–32**

- High-dimensional vectors (>512d): **M = 32–64**

- **Default:** M = 16

**Rule of thumb (memory)**

    Memory per vector ≈ M × 8 bytes × (log₂(N) layers)

Example: For 1M vectors with M=16 and \~20 layers:

    ≈ 16 × 8 × 20 ≈ 2.5 KB per vector

***


# **3.** `efConstruction` **(Exploration Factor during Construction)**

**What it is** Size of the dynamic candidate list during index building — determines how thoroughly FAISS explores the graph when inserting new vectors.

**How it affects performance**

|                        |                                     |                                     |
| :--------------------: | :---------------------------------: | :---------------------------------: |
|       **Aspect**       |  **Low efConstruction (e.g., 40)**  | **High efConstruction (e.g., 400)** |
|       Build Time       |                Faster               |             Much slower             |
| Index Quality (recall) |                Lower                |                Higher               |
|      Search Speed      | Unaffected (efSearch controls this) |              Unaffected             |

**Typical values**

- Fast build: `efConstruction = 40–100

  `

- Balanced: `efConstruction = 100–200

  `

- High quality: `efConstruction = 200–500

  `

**Note** Once the index is built, changing `efConstruction` does **not** affect search performance — it only affects build quality.

**Example (C++)**

    IndexHNSWFlat index(d, M);
    index.hnsw.efConstruction = 200;  // higher-quality index

***


# **4.** `efSearch` **(Exploration Factor during Search)**

**What it is** Size of the dynamic candidate list used during query search — controls the search-time vs accuracy trade-off.

**How it affects performance**

|              |                             |                               |
| :----------: | :-------------------------: | :---------------------------: |
|  **Aspect**  | **Low efSearch (e.g., 16)** | **High efSearch (e.g., 500)** |
| Search Speed |          Very fast          |             Slower            |
|    Recall    |       Lower (\~80–90%)      |       Higher (\~95–99%)       |
|    Latency   |  Very low (<0.1 ms typical) |   Higher (0.5–2 ms typical)   |

**Typical values**

- Fast search: `efSearch = 16–64

  `

- Balanced: `efSearch = 64–128

  `

- High recall: `efSearch = 200–500

  `

**Key insight** `efSearch` is tunable at query time — increase it when you need higher recall, reduce it when you need lower latency.

**Example (C++)**

    index.hnsw.efSearch = 64;   // fast search (~90% recall)
    index.search(nq, queries, k, distances, labels);

    index.hnsw.efSearch = 200;  // high recall (~98%)
    index.search(nq, queries, k, distances, labels);

***


# **5.** `metric_type` **(Distance Metric)**

**What it is** Similarity/distance function used to compare vectors.

**Options in FAISS**

|                        |                                                        |                       |
| :--------------------: | :----------------------------------------------------: | :-------------------: |
|       **Metric**       |                      **Use Case**                      |      **Formula**      |
|       `METRIC_L2`      |               General-purpose, Euclidean               |   sqrt(Σ(xi - yi)²)   |
| `METRIC_INNER_PRODUCT` |  Dot product — used when vectors are normalized (fast) |       Σ(xi × yi)      |
|     `METRIC_COSINE`    | Angular similarity (available in newer FAISS versions) | (Σ xi×yi) / (‖x‖×‖y‖) |

**How to choose**

- **L2:** Good general choice for many embeddings.

- **Inner Product:** When vectors are normalized (often used for embeddings).

- **Cosine:** When angular similarity is desired.

**Example**

    IndexHNSWFlat index(d, M, METRIC_INNER_PRODUCT);

***


# **6. Additional Parameters**

`max_level` **(Maximum Graph Layer)**

- Number of hierarchical layers in the HNSW graph.

- Default: computed approximately as `⌈log₂(N)⌉`.

- More layers → better search scalability but higher memory.

`level_multiplier` **(mL)**

- Controls probability distribution for assigning nodes to layers.

- Default: often `1 / log(M)`.

- Affects graph structure and layer population.

***


# **Practical Guidelines (For a 100K–1M vector benchmark)**

**Conservative starting configuration (balanced)**

    int d = 128;
    int M = 16;
    int efConstruction = 100;
    int efSearch = 64;

    IndexHNSWFlat index = new IndexHNSWFlat(d, M);
    index.hnsw.efConstruction = efConstruction;
    index.hnsw.efSearch = efSearch;

**Memory Estimation**

    Index size ≈ N × (d × 4 + M × 8 × log₂(N))
    For 1M vectors, 128-dim, M=16:
    ≈ 1M × (128×4 + 16×8×20)
    ≈ 1M × (512 + 2560)
    ≈ ~3 GB

***


# **Parameter Impact Summary**

|                    |                   |                    |                    |                        |
| :----------------: | :---------------: | :----------------: | :----------------: | :--------------------: |
|    **Parameter**   | **Affects Build** | **Affects Search** | **Affects Memory** | **Tunable at Runtime** |
|  **dimension (d)** |       ✅ High      |       ✅ High       |       ✅ High       |          ❌ No          |
|        **M**       |       ✅ High      |      ✅ Medium      |       ✅ High       |          ❌ No          |
| **efConstruction** |    ✅ Very High    |       ❌ None       |       ❌ None       |          ❌ No          |
|    **efSearch**    |       ❌ None      |     ✅ Very High    |       ❌ None       |        ✅ **Yes**       |
|  **metric\_type**  |       ✅ Low       |      ✅ Medium      |       ❌ None       |          ❌ No          |

***


# **Recommended Tuning Strategy**

**Step 1 — Start conservative**

    M = 16
    efConstruction = 100
    efSearch = 64

**Step 2 — Measure baseline**

- Build time

- Search latency (P50, P95, P99)

- Recall (using ground truth)

- Memory usage

**Step 3 — Tune based on needs**

- **If recall < 90%**

    - Increase `efSearch` to `128–200

      `

    - If still low, rebuild with `efConstruction = 200+

      `

- **If search too slow**

    - Decrease `efSearch` to `32–64` and accept lower recall

- **If build too slow**

    - Decrease `efConstruction` to `50–80` (may require larger `efSearch`)

- **If memory too high**

    - Decrease `M` to `8–12` (trade-off: lower recall/search speed)

***


# **Classic Trade-offs (One-liner)**

- **Higher M:** memory ↑, build time ↑, search speed ↑, recall ↑

- **Higher efConstruction:** build time ↑↑, index quality ↑

- **Higher efSearch:** search time ↑, recall ↑
