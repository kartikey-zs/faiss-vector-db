# How WAL + Checkpoint Works for Vector Indexes

## Your Key Questions Answered

### Q1: "The operation log is to add the actual vector, right? But I want to update the stored index"

**Critical Insight**: You're storing the index in TWO different forms:

1. **Operation Log (WAL)** - Stores the *operations* (what to do)
2. **Snapshot (Checkpoint)** - Stores the *index structure* (result state)

Let me show you exactly what gets stored where:

---

## What Actually Gets Persisted

### In Your Database Storage:

```
┌─────────────────────────────────────────────────────────────────────────┐
│                         Your MV Store / Database                         │
│                                                                          │
│  1. VECTOR DATA TABLE (your existing data)                              │
│  ┌────────────────────────────────────────────────────────────────────┐ │
│  │ id  │ vector_data                                                  │ │
│  │ 1   │ [0.1, 0.2, 0.3, ..., 0.128]   128 floats = 512 bytes       │ │
│  │ 2   │ [0.4, 0.5, 0.6, ..., 0.256]                                 │ │
│  └────────────────────────────────────────────────────────────────────┘ │
│                                                                          │
│  2. OPERATION LOG (incremental, per-operation)                          │
│  ┌────────────────────────────────────────────────────────────────────┐ │
│  │ version │ type   │ vector_id │ vector_data                         │ │
│  │ 1001    │ ADD    │ 1         │ [0.1, 0.2, ..., 0.128]  512 bytes  │ │
│  │ 1002    │ ADD    │ 2         │ [0.4, 0.5, ..., 0.256]  512 bytes  │ │
│  │ 1003    │ DELETE │ 1         │ null                     0 bytes   │ │
│  └────────────────────────────────────────────────────────────────────┘ │
│  ↑ THIS IS INCREMENTAL - one row per add/delete operation              │
│  ↑ Stores the INPUT (what you want to do)                              │
│  ↑ Size: ~512 bytes per ADD, ~100 bytes per DELETE                     │
│                                                                          │
│  3. INDEX SNAPSHOT (periodic, full state)                               │
│  ┌────────────────────────────────────────────────────────────────────┐ │
│  │ Key: "vector_index_snapshot"                                       │ │
│  │ Value: {                                                           │ │
│  │   version: 1000                                                    │ │
│  │   timestamp: 2025-11-23 10:00:00                                  │ │
│  │   indexData: [SERIALIZED FAISS INDEX STRUCTURE]                   │ │
│  │              ↑                                                      │ │
│  │              └─ This is the ENTIRE HNSW graph:                     │ │
│  │                 - Node connections                                 │ │
│  │                 - Graph layers                                     │ │
│  │                 - Distance cache                                   │ │
│  │                 - All internal FAISS structures                    │ │
│  │                 Size: ~50-200 MB for 1M vectors                    │ │
│  │ }                                                                   │ │
│  └────────────────────────────────────────────────────────────────────┘ │
│  ↑ THIS IS PERIODIC - updated every 10K operations or 1 hour           │
│  ↑ Stores the OUTPUT (the complete index structure)                    │
│  ↑ Size: Depends on index size (50-200 MB for 1M vectors)              │
└─────────────────────────────────────────────────────────────────────────┘
```

---

## Detailed Example: What Happens Per Operation

### When You Add 1 Vector:

```java
vectorStore.addVector(id=5001, vector=[0.1, 0.2, ..., 0.128], tx);
```

**What gets persisted IMMEDIATELY:**

```
1. Operation Log Entry (512 bytes):
   ┌──────────────────────────────────────────────────────────────┐
   │ version: 1004                                                │
   │ type: ADD                                                    │
   │ vector_id: 5001                                              │
   │ vector_data: [0.1, 0.2, 0.3, ..., 0.128]  (128 floats)      │
   │ transaction_id: 12345                                        │
   │ timestamp: 2025-11-23 10:00:01.234                          │
   └──────────────────────────────────────────────────────────────┘
   ✅ Written to disk immediately (appended to operation log)
   ✅ Transactional (part of your DB transaction)
   ✅ Size: ~512 bytes
   ✅ Time: ~10-100 microseconds (sequential append)

2. In-Memory Index Update:
   ┌──────────────────────────────────────────────────────────────┐
   │ FAISS HNSW Index (in RAM):                                   │
   │ - Adds vector to graph structure                             │
   │ - Creates connections to nearby vectors                      │
   │ - Updates graph layers                                       │
   │ - Immediately searchable                                     │
   └──────────────────────────────────────────────────────────────┘
   ✅ Updated in memory immediately
   ✅ NOT written to disk yet (except via operation log)
   ✅ Time: ~10-100 microseconds
```

**What gets persisted PERIODICALLY (every 10K operations):**

```
3. Index Snapshot (only when triggered):
   ┌──────────────────────────────────────────────────────────────┐
   │ Serialized FAISS Index (entire structure):                   │
   │ - All graph nodes                                            │
   │ - All graph edges/connections                                │
   │ - All layers                                                 │
   │ - All internal FAISS metadata                                │
   │                                                              │
   │ byte[] indexData = index.serialize();                        │
   │ // Returns complete index as byte array                      │
   │                                                              │
   │ mvStore.put("vector_index_snapshot", indexData);             │
   │ mvStore.commit();                                            │
   └──────────────────────────────────────────────────────────────┘
   ✅ Written to disk every 10K operations (or 1 hour)
   ✅ Contains COMPLETE index structure at that point in time
   ✅ Size: ~50-200 MB (for 1M vectors)
   ✅ Time: ~200-500 ms (background thread, non-blocking)
```

---

## Q2: "But that means the index is not getting appended, right?"

**Correct! And that's intentional.** Here's why this works:

### The Index Structure is NOT Incrementally Persisted

You're right - we do NOT append to the index structure on disk with each operation.

**Instead:**
- ✅ We append to the **operation log** (incremental, per-operation)
- ✅ We update the **in-memory index** (immediate)
- ✅ We snapshot the **complete index** (periodic, full state)

**Why this is better than incremental index persistence:**

```
Traditional Database Index (B-Tree):
  Add record → Update B-tree nodes on disk → Sync
  ↑ Possible because B-tree is disk-oriented structure

FAISS HNSW Index:
  Add vector → Update graph in memory → ???
  ↑ HNSW is memory-oriented structure
  ↑ No built-in "append mode" for graph on disk
  ↑ Graph structure is complex (layers, connections, etc.)
```

---

## Q3: "What is 'Background Snapshots'?"

**Background snapshot** = A separate thread periodically saves the entire index:

```java
// Background thread runs periodically
ScheduledExecutorService snapshotExecutor = ...;

snapshotExecutor.scheduleAtFixedRate(() -> {
    if (opsSinceLastSnapshot >= 10_000) {
        // This runs in background - doesn't block user operations
        createSnapshot();
    }
}, 60, 60, TimeUnit.SECONDS);  // Check every 60 seconds

void createSnapshot() {
    // Step 1: Serialize index (with read lock - doesn't block searches)
    byte[] indexData = index.serialize();

    // Step 2: Store in database
    mvStore.put("vector_index_snapshot", indexData);
    mvStore.commit();

    // Step 3: Truncate old operation log entries
    operationLog.truncateBefore(currentVersion);
}
```

**"Background" means:**
- ✅ Runs in a separate thread
- ✅ Doesn't block user add/delete/search operations
- ✅ Uses read lock only (multiple threads can still search)
- ✅ Triggered by threshold (10K ops) or time (1 hour)

---

## Q4: "How does WAL + Checkpoint work?"

Let me show you with a timeline:

### Timeline Example: Adding 15,000 Vectors

```
Time: 10:00:00 AM
─────────────────────────────────────────────────────────────────
Snapshot exists at version 1,000,000 (contains 1M vectors)
Operation log is empty

Time: 10:00:01 AM - User adds vector 1,000,001
─────────────────────────────────────────────────────────────────
Operation Log:
  [1,000,001] ADD vector [0.1, 0.2, ...]  ✅ Written to disk

In-Memory Index:
  Contains 1,000,001 vectors ✅ Updated

Snapshot:
  Still at version 1,000,000 (NOT updated yet)

Time: 10:05:00 AM - User has added 10,000 more vectors
─────────────────────────────────────────────────────────────────
Operation Log:
  [1,000,001] ADD vector [0.1, 0.2, ...]
  [1,000,002] ADD vector [0.4, 0.5, ...]
  ...
  [1,010,000] ADD vector [0.7, 0.8, ...]
  ✅ 10,000 entries in log (~5 MB)

In-Memory Index:
  Contains 1,010,000 vectors ✅ All searchable

Snapshot:
  Still at version 1,000,000 (threshold reached, will trigger)

Time: 10:05:05 AM - Background snapshot starts
─────────────────────────────────────────────────────────────────
Background Thread:
  1. Serialize index → byte[] (200ms)
  2. Store in database (100ms)
  3. Truncate operation log before 1,010,000

  Total time: ~300ms (background, doesn't block users)

After Snapshot:
─────────────────────────────────────────────────────────────────
Operation Log:
  (Empty - all operations now in snapshot)

Snapshot:
  Version 1,010,000 containing complete HNSW graph with 1,010,000 vectors
  Size: ~55 MB

In-Memory Index:
  Still contains 1,010,000 vectors (unchanged)

Time: 10:10:00 AM - User adds 5,000 more vectors
─────────────────────────────────────────────────────────────────
Operation Log:
  [1,010,001] ADD vector [...]
  [1,010,002] ADD vector [...]
  ...
  [1,015,000] ADD vector [...]
  ✅ 5,000 entries (~2.5 MB)

Snapshot:
  Version 1,010,000 (NOT updated - threshold not reached)

Time: 10:15:00 AM - SYSTEM CRASHES! 💥
─────────────────────────────────────────────────────────────────
Disk contains:
  ✅ Snapshot at version 1,010,000 (1,010,000 vectors)
  ✅ Operation log with 5,000 operations (versions 1,010,001-1,015,000)

Time: 10:16:00 AM - System restarts
─────────────────────────────────────────────────────────────────
Recovery Process:

1. Load snapshot (200ms):
   index = deserialize(snapshot.data);
   // Index now has 1,010,000 vectors

2. Get snapshot version (1ms):
   version = 1,010,000

3. Replay operation log (100ms):
   ops = operationLog.getOperationsSince(1,010,000);
   // Returns 5,000 operations

   for (op : ops) {
       index.addWithIds(op.vector, op.id);
   }
   // Index now has 1,015,000 vectors

4. Done! (Total: ~300ms)

Time: 10:16:01 AM - System operational
─────────────────────────────────────────────────────────────────
Index fully recovered with all 1,015,000 vectors ✅
```

---

## The Key Difference: Operations vs. Structure

### What's in the Operation Log (Incremental):

```
Row 1: ADD vector_id=1001, vector=[0.1, 0.2, ...]    512 bytes
Row 2: ADD vector_id=1002, vector=[0.4, 0.5, ...]    512 bytes
Row 3: DELETE vector_id=500                          100 bytes
Row 4: ADD vector_id=1003, vector=[0.7, 0.8, ...]    512 bytes
...

Total for 10K operations: ~5 MB
```

This is **cheap** - just the raw operation data.

### What's in the Snapshot (Full State):

```
Serialized FAISS Index containing:
├── Graph Structure
│   ├── Layer 0: Connections for all 1M vectors
│   ├── Layer 1: Connections for subset
│   ├── Layer 2: Connections for smaller subset
│   └── ...
├── Vector Data (or references)
├── Distance Cache
├── Metadata
└── Internal FAISS structures

Total: ~50-200 MB for 1M vectors
```

This is **expensive** but **complete** - the entire index structure.

---

## How This Differs from Regular Database

### Regular Database (e.g., PostgreSQL):

```
User: INSERT INTO table VALUES (...)
  ↓
1. Append to WAL (~10μs)
2. Update in-memory buffer pool
3. Mark page as dirty
  ↓
Background checkpoint process:
  - Flush dirty pages to data files
  - Update index files (B-tree)

Both data AND indexes persisted incrementally
```

### Vector Store with FAISS:

```
User: addVector(id, vector)
  ↓
1. Append to operation log (~10μs)
2. Update in-memory FAISS index
  ↓
Background snapshot process:
  - Serialize ENTIRE index to byte array
  - Store as single blob

Operations persisted incrementally
Index persisted as complete snapshots
```

**Why different?**
- Regular indexes (B-tree): Designed for disk, can be updated incrementally
- FAISS indexes (HNSW): Designed for memory, complex graph structure

---

## Your Concern: "I want to update the stored index"

You ARE updating the stored index, but indirectly:

```
┌─────────────────────────────────────────────────────────────────┐
│  Logical View (what user sees):                                 │
│                                                                  │
│  addVector() → Index updated → Persisted                        │
│                                                                  │
└─────────────────────────────────────────────────────────────────┘

┌─────────────────────────────────────────────────────────────────┐
│  Physical View (what actually happens):                         │
│                                                                  │
│  addVector()                                                    │
│      ↓                                                          │
│  1. Operation logged to disk (immediate)                        │
│  2. In-memory index updated (immediate)                         │
│  3. Snapshot updated (periodic - every 10K ops)                 │
│                                                                  │
│  The "stored index" IS updated via:                             │
│  - Operation log (incremental persistence of changes)           │
│  - Snapshot (periodic persistence of full state)                │
│                                                                  │
│  On recovery:                                                   │
│  stored_index = snapshot + replay(operation_log)                │
└─────────────────────────────────────────────────────────────────┘
```

---

## Comparison: Incremental vs. Snapshot-Based

### If We Tried Incremental Index Persistence (like JVector Option 1):

```
Every addVector():
  1. Append to operation log         ~10μs
  2. Update in-memory index          ~10μs
  3. Update index on disk            ~???μs
     └─ Write new graph connections
     └─ Update multiple layers
     └─ Sync to disk

Problem: FAISS doesn't expose API for incremental on-disk updates
Solution: Implement custom storage layer (complex! like JVector)
```

### With Snapshot-Based (What we're doing):

```
Every addVector():
  1. Append to operation log         ~10μs   ✅ Fast
  2. Update in-memory index          ~10μs   ✅ Fast
  Total: ~20μs per operation

Every 10K operations (background):
  3. Snapshot entire index           ~300ms  ✅ Non-blocking

Benefit: Simple, fast, no custom storage interfaces needed
```

---

## Conclusion: You ARE Persisting the Index

**Both approaches persist the index, just differently:**

**JVector Option 1 (Incremental):**
- Index structure continuously updated on disk
- Every graph modification hits storage layer
- Complex: Must implement RandomAccessReader, ReaderSupplier, etc.

**FAISS Option 1 (Snapshot + WAL):**
- Operations continuously logged to disk (incremental)
- Index snapshots periodically (complete state)
- Simple: Just serialize/deserialize + operation log

**Both give you crash recovery and consistency!**

The FAISS approach is actually MORE efficient because:
1. Writes are faster (just append to log)
2. No complex storage interface implementation needed
3. Standard database pattern (WAL + checkpoint)

The trade-off is:
- More disk space during operation (log + snapshot)
- Periodic snapshot overhead (but background, non-blocking)

But the benefits outweigh the costs for most use cases!
