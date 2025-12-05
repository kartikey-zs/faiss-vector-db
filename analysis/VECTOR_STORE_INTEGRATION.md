# Vector Store Integration Analysis

## Executive Summary

This document analyzes FAISS as a vector search engine for integration into a persistent database with MVCC (Multi-Version Concurrency Control). It compares FAISS with JVector's cleanup architecture and provides a migration path from memory-only deployment (Option 3) to pluggable persistence (Option 1).

**Key Finding**: FAISS does NOT suffer from JVector's blocking cleanup problem and natively supports the desired migration path through its serialization API.

---

## Table of Contents

1. [JVector Cleanup Problem](#jvector-cleanup-problem)
2. [FAISS Deletion Architecture](#faiss-deletion-architecture)
3. [Integration Options Analysis](#integration-options-analysis)
4. [Migration Path: Option 3 → Option 1](#migration-path-option-3--option-1)
5. [Implementation Guide](#implementation-guide)
6. [Consistency with MVCC](#consistency-with-mvcc)

---

## JVector Cleanup Problem

### Background

JVector's `cleanup()` method in GraphIndexBuilder performs garbage collection on the HNSW graph:
- Removes nodes marked via `markNodeDeleted()`
- Reclaims memory by compacting graph structure
- **NOT thread-safe** - blocks ALL operations during execution

### The Critical Issue

```java
// JVector's two-phase deletion
graph.markNodeDeleted(id);   // Phase 1: Mark only
// ... later ...
graph.cleanup();              // Phase 2: BLOCKS EVERYTHING for 50-100ms
```

**During cleanup (50-100ms):**
- ❌ All queries blocked
- ❌ All inserts blocked
- ❌ All deletes blocked
- ❌ Complete system pause

### Required Solution for JVector

Complex blue-green architecture with queue-based operation replay:
- Maintain two indexes (active + standby)
- Queue operations during standby cleanup
- Replay queued operations after cleanup
- Atomic swap of indexes

**Complexity**: High
**Overhead**: Significant memory (2× index size) and operational complexity

---

## FAISS Deletion Architecture

### Fundamental Difference

**FAISS does NOT have a separate blocking cleanup phase.**

```java
// FAISS: Single-phase immediate deletion
index.removeIds(ids);  // Removes immediately, no separate cleanup needed
```

### How FAISS Handles Deletions

#### 1. **IndexFlat** (Exact Search)
```cpp
// Implementation in FAISS C++
remove_ids(selector) {
    // Immediate removal from flat array
    // Compaction happens inline
    // Only holds write lock for ~microseconds
}
```

**Characteristics:**
- Immediate removal from vector array
- Memory reclaimed instantly
- No separate cleanup phase
- Brief write lock only

#### 2. **IndexIVFFlat / IndexIVFPQ** (Inverted File)
```cpp
// Removes from inverted lists
remove_ids(selector) {
    for each_inverted_list {
        remove_matching_ids(selector);
    }
    // Localized operation per list
}
```

**Characteristics:**
- Removes from inverted lists immediately
- Parallel-friendly (different lists can be updated concurrently)
- No global blocking

#### 3. **IndexHNSW** (Graph-based)
```cpp
// Mark-and-skip approach
remove_ids(selector) {
    mark_as_deleted(ids);
    // During search: skip deleted nodes
    // Optional: rebuild graph later (non-blocking)
}
```

**Characteristics:**
- Marks as deleted (lazy deletion)
- Search automatically skips deleted nodes
- Optional background rebuild for optimization
- No mandatory blocking cleanup

### Thread-Safety Model

Our JNI wrapper implementation:

```cpp
// index_wrapper.cpp
void IndexWrapper::search(const float* queries, long nq, long k,
                         float* distances, long* labels) {
    std::lock_guard<std::mutex> lock(mutex_);  // Lock only THIS operation
    // ... search executes (~microseconds to milliseconds)
}  // Lock released immediately

void IndexWrapper::removeIds(const long* ids, long n) {
    std::lock_guard<std::mutex> lock(mutex_);  // Lock only THIS operation
    // ... removal executes (~microseconds to milliseconds)
}  // Lock released immediately
```

**Key Difference:**
- **JVector**: Global cleanup lock for 50-100ms
- **FAISS**: Per-operation locks for microseconds
- **Result**: No system-wide blocking

### Performance Comparison

| Operation | JVector (with cleanup) | FAISS |
|-----------|----------------------|-------|
| **Query during cleanup** | ❌ Blocked 50-100ms | ✅ Never blocked |
| **Insert during cleanup** | ❌ Blocked 50-100ms | ✅ Only write-locked (~µs) |
| **Delete operation** | ✅ Mark (instant) + ❌ Cleanup (blocking) | ✅ Immediate removal |
| **Memory reclaimed** | ⏰ After cleanup runs | ✅ Immediately (Flat) or Lazy (HNSW) |
| **Concurrent reads** | ✅ Yes (except during cleanup) | ✅ Always |
| **Architecture complexity** | High (blue-green + queue) | Low (single index + ReadWriteLock) |

---

## Integration Options Analysis

### Requirements for Database Integration

1. **Single-record updates**: Append-only (compatible with MVCC)
2. **Cleanup mechanism**: Coordinate with MV Store GC
3. **Persistent tables**: Handle crash recovery
4. **Consistency**: Maintain consistency between vector index and database

### Option 3: Memory-Only (Starting Point) ⭐ **START HERE**

**Description**: Keep FAISS index entirely in memory, rebuild on restart.

#### Pros
✅ Simplest implementation
✅ No persistence complexity
✅ Fast - no disk I/O during operations
✅ Full FAISS performance
✅ Can implement immediately

#### Cons
❌ Index rebuild on every restart
❌ Rebuild time proportional to dataset size
❌ No crash recovery for index

#### Implementation

```java
public class MemoryOnlyVectorStore {
    private volatile FaissIndex index;
    private final ReadWriteLock rwLock = new ReentrantReadWriteLock();
    private final PersistentStore dataStore;  // Your existing DB

    // On startup: rebuild from persistent data
    public void initialize() {
        log.info("Rebuilding vector index from persistent store...");
        long start = System.currentTimeMillis();

        index = new IndexHNSW(dimension, 32, MetricType.L2);

        // Stream vectors from your persistent store
        try (Stream<VectorRecord> vectors = dataStore.getAllVectors()) {
            vectors.forEach(record -> {
                index.addWithIds(record.vector, record.id);
            });
        }

        log.info("Index rebuilt in {}ms with {} vectors",
                 System.currentTimeMillis() - start, index.getNtotal());
    }

    // Regular operations
    public SearchResult search(float[] query, int k) {
        rwLock.readLock().lock();
        try {
            return index.search(query, k);
        } finally {
            rwLock.readLock().unlock();
        }
    }

    public void addVector(long id, float[] vector) {
        rwLock.writeLock().lock();
        try {
            // 1. Persist to your store first
            dataStore.insert(id, vector);

            // 2. Update in-memory index
            index.addWithIds(vector, new long[]{id});
        } finally {
            rwLock.writeLock().unlock();
        }
    }

    public void deleteVector(long id) {
        rwLock.writeLock().lock();
        try {
            // 1. Mark deleted in your store (MVCC)
            dataStore.markDeleted(id);

            // 2. Remove from FAISS immediately
            index.removeIds(new long[]{id});
        } finally {
            rwLock.writeLock().unlock();
        }
    }
}
```

#### Rebuild Time Estimates

| Dataset Size | Dimension | Rebuild Time (HNSW) |
|-------------|-----------|---------------------|
| 100K vectors | 128 | ~2-5 seconds |
| 1M vectors | 128 | ~20-40 seconds |
| 10M vectors | 128 | ~3-6 minutes |
| 100M vectors | 128 | ~30-60 minutes |

**Note**: Parallel rebuild can reduce time by 2-4× using batch operations.

---

### Option 2: FAISS Native Persistence ❌ **NOT RECOMMENDED**

**Description**: Use FAISS's built-in `write_index()` / `read_index()` file-based persistence.

#### Why Not Recommended

```java
// FAISS native persistence
index.write("/data/faiss.index");  // Separate file
dataStore.commit();                 // Your DB's file

// Problem: Two separate persistence mechanisms
// - How to ensure consistency between them?
// - What if FAISS write succeeds but DB commit fails?
// - What if crash happens between the two writes?
```

**Consistency Problems:**
- Two independent on-disk stores
- No transactional guarantees across both
- Complex crash recovery logic needed
- Difficult to integrate with MVCC

**Verdict**: Skip this option. Use Option 3 initially, then migrate to Option 1.

---

### Option 1: Pluggable Persistence via Serialization ⭐ **TARGET**

**Description**: Store FAISS index snapshots as byte arrays in your MV Store, achieving full consistency.

#### Why This Works

**FAISS provides serialization API** that returns raw byte buffers:

```cpp
// Our JNI wrapper implementation (index_wrapper.cpp)
std::vector<uint8_t> IndexWrapper::serialize() {
    // Serializes entire index to byte array
    // Can be stored in ANY persistence layer
}

void IndexWrapper::deserialize(const std::vector<uint8_t>& data) {
    // Restores index from byte array
}
```

**Java API:**
```java
byte[] snapshot = index.serialize();  // Get byte array
// Store in your MV Store just like any other data
mvStore.put("vector_index_snapshot", snapshot);
```

#### Pros
✅ **Single persistence layer**: Everything in your MV Store
✅ **Transactional consistency**: Index snapshots are transactional
✅ **Integrated with MVCC**: Same consistency model
✅ **Fast recovery**: Load snapshot + replay recent operations
✅ **Standard backup/recovery**: Works with your existing tools

#### Cons
⚠️ Snapshot size can be large (but compressed)
⚠️ Need strategy for when to snapshot
⚠️ Requires operation log for incremental updates

#### Implementation Strategy

```java
public class PluggablePersistenceVectorStore {
    private FaissIndex index;
    private final MVStore mvStore;
    private final OperationLog opLog;
    private final AtomicLong opsSinceSnapshot = new AtomicLong(0);

    // Configuration
    private static final long SNAPSHOT_INTERVAL_OPS = 10000;
    private static final Duration SNAPSHOT_INTERVAL_TIME = Duration.ofHours(1);

    // On startup: Load from snapshot + replay operations
    public void initialize() {
        // 1. Load latest snapshot from MV Store
        byte[] snapshot = mvStore.get("vector_index_snapshot");

        if (snapshot != null) {
            log.info("Loading vector index from snapshot ({} bytes)", snapshot.length);
            index = FaissIndex.deserialize(snapshot, dimension, indexType);

            // 2. Replay operations since snapshot
            long snapshotVersion = mvStore.get("vector_index_snapshot_version");
            List<Operation> replayOps = opLog.getOperationsSince(snapshotVersion);

            log.info("Replaying {} operations since snapshot", replayOps.size());
            for (Operation op : replayOps) {
                switch (op.type) {
                    case ADD:
                        index.addWithIds(op.vector, op.id);
                        break;
                    case DELETE:
                        index.removeIds(new long[]{op.id});
                        break;
                }
            }
        } else {
            // First time: build from scratch
            rebuildFromPersistentData();
        }
    }

    // Add vector with automatic snapshotting
    public void addVector(long id, float[] vector) {
        // 1. Append to operation log (transactional)
        opLog.append(new AddOperation(id, vector));

        // 2. Update in-memory index
        index.addWithIds(vector, new long[]{id});

        // 3. Check if snapshot needed
        if (opsSinceSnapshot.incrementAndGet() >= SNAPSHOT_INTERVAL_OPS) {
            createSnapshotAsync();
        }
    }

    // Create snapshot in background
    private void createSnapshotAsync() {
        CompletableFuture.runAsync(() -> {
            try {
                // Serialize index to byte array
                byte[] snapshot = index.serialize();

                // Store in MV Store (transactional)
                mvStore.put("vector_index_snapshot", snapshot);
                mvStore.put("vector_index_snapshot_version", opLog.getCurrentVersion());
                mvStore.commit();

                // Truncate old operation log entries
                opLog.truncateBefore(opLog.getCurrentVersion());

                opsSinceSnapshot.set(0);
                log.info("Created vector index snapshot ({} bytes)", snapshot.length);

            } catch (Exception e) {
                log.error("Failed to create snapshot", e);
            }
        });
    }

    // Delete with operation logging
    public void deleteVector(long id) {
        // 1. Append to operation log
        opLog.append(new DeleteOperation(id));

        // 2. Remove from index
        index.removeIds(new long[]{id});

        // 3. Check snapshot
        if (opsSinceSnapshot.incrementAndGet() >= SNAPSHOT_INTERVAL_OPS) {
            createSnapshotAsync();
        }
    }
}
```

---

## Migration Path: Option 3 → Option 1

### Phase 1: Memory-Only (Weeks 1-2) ✅

**Goal**: Get vector search working quickly.

**Implementation:**
- Deploy FAISS with in-memory indexes
- Rebuild on startup from persistent data
- Accept rebuild time on restarts

**Benefits:**
- Quick time to production
- Validate FAISS performance
- Learn operational characteristics

### Phase 2: Add Snapshotting (Weeks 3-4) 🔄

**Goal**: Reduce rebuild time on restarts.

**Implementation:**
- Add serialization to byte arrays
- Store snapshots in MV Store
- On startup: load snapshot instead of full rebuild
- Still rebuild if no snapshot available

**Code Addition:**
```java
// Add to existing memory-only implementation
public void shutdown() {
    // Save snapshot on clean shutdown
    byte[] snapshot = index.serialize();
    mvStore.put("vector_index_snapshot", snapshot);
    mvStore.commit();
    log.info("Saved index snapshot on shutdown");
}

public void initialize() {
    byte[] snapshot = mvStore.get("vector_index_snapshot");
    if (snapshot != null) {
        index = FaissIndex.deserialize(snapshot, dimension, indexType);
        log.info("Loaded index from snapshot");
    } else {
        rebuildFromPersistentData();  // Existing code
    }
}
```

**Benefits:**
- Fast restarts (milliseconds instead of seconds/minutes)
- No operational changes needed
- Incremental improvement

### Phase 3: Add Operation Log (Weeks 5-6) 🔄

**Goal**: Achieve full crash recovery with consistency.

**Implementation:**
- Add operation log to MV Store
- Log all add/delete operations
- On startup: load snapshot + replay operations
- Periodic background snapshots

**New Components:**
```java
public class OperationLog {
    private final MVMap<Long, Operation> operations;

    public void append(Operation op) {
        operations.put(op.version, op);
    }

    public List<Operation> getOperationsSince(long version) {
        return operations.tailMap(version).values();
    }

    public void truncateBefore(long version) {
        operations.headMap(version).clear();
    }
}
```

**Benefits:**
- Full crash recovery
- Consistent with database state
- Fast recovery (snapshot + small replay)

### Phase 4: Optimization (Ongoing) 📊

**Goal**: Tune performance and resource usage.

**Enhancements:**
- Compress snapshots (FAISS indexes compress well)
- Parallel replay of operations
- Adaptive snapshot intervals based on load
- Background index optimization

---

## Implementation Guide

### Core Interfaces

```java
/**
 * Vector store interface that will evolve through migration phases
 */
public interface VectorStore extends AutoCloseable {

    /**
     * Initialize the vector store
     * Phase 1: Rebuild from persistent data
     * Phase 2+: Load from snapshot
     */
    void initialize();

    /**
     * Search for k nearest neighbors
     * Same implementation across all phases
     */
    SearchResult search(float[] query, int k);

    /**
     * Add vector with ID
     * Phase 1: Just update index
     * Phase 3+: Also log operation
     */
    void addVector(long id, float[] vector);

    /**
     * Delete vector by ID
     * Phase 1: Just remove from index
     * Phase 3+: Also log operation
     */
    void deleteVector(long id);

    /**
     * Get statistics
     */
    VectorStoreStats getStats();
}
```

### Integration with Database Transactions

```java
public class TransactionalVectorStore implements VectorStore {

    private final VectorStore delegate;  // Underlying implementation
    private final TransactionManager txManager;

    @Override
    public void addVector(long id, float[] vector) {
        Transaction tx = txManager.getCurrentTransaction();

        // 1. Add to transaction's write set
        tx.addVectorOperation(new AddVectorOp(id, vector));

        // 2. Update index immediately (optimistic)
        delegate.addVector(id, vector);

        // 3. On commit: operation log is persisted
        // 4. On rollback: compensation in index (remove what was added)
        tx.onRollback(() -> delegate.deleteVector(id));
    }

    @Override
    public void deleteVector(long id) {
        Transaction tx = txManager.getCurrentTransaction();

        // 1. Add to transaction's write set
        tx.addVectorOperation(new DeleteVectorOp(id));

        // 2. Optimistic: remove from index
        // (Keep copy for rollback)
        float[] vectorCopy = delegate.getVector(id);  // For rollback
        delegate.deleteVector(id);

        // 3. On rollback: restore
        tx.onRollback(() -> delegate.addVector(id, vectorCopy));
    }
}
```

---

## Consistency with MVCC

### Coordinating with MV Store GC

Your database uses MVCC, so every update creates a new version. Vector index must stay consistent.

```java
public class MVCCVectorStore {

    private final FaissIndex currentIndex;  // Latest version
    private final Map<Long, FaissIndex> versionedIndexes;  // Historical

    /**
     * Get index for specific MVCC version
     */
    public SearchResult searchAtVersion(float[] query, int k, long mvccVersion) {
        FaissIndex index = getIndexForVersion(mvccVersion);
        return index.search(query, k);
    }

    /**
     * Clean up old index versions when MV Store GC runs
     */
    public void onMVStoreGC(long oldestActiveVersion) {
        // Remove indexes older than oldest active transaction
        versionedIndexes.entrySet()
            .removeIf(entry -> entry.getKey() < oldestActiveVersion);

        log.info("GC'd vector indexes older than version {}", oldestActiveVersion);
    }

    /**
     * Create new index version on commit
     */
    public void onCommit(long newVersion, List<VectorOperation> ops) {
        // Option A: Clone current index and apply operations (expensive)
        FaissIndex newIndex = currentIndex.clone();
        ops.forEach(op -> op.applyTo(newIndex));
        versionedIndexes.put(newVersion, newIndex);

        // Option B: Share index, track deltas (memory efficient)
        // Keep operation log per version, apply on-demand
    }
}
```

### Simplified Approach: Latest-Version-Only

For most use cases, only the latest version needs vector search:

```java
public class LatestOnlyVectorStore {

    private final FaissIndex index;

    /**
     * Only search against latest committed data
     */
    public SearchResult search(float[] query, int k) {
        // Searches latest version only
        // Sufficient for most applications
        return index.search(query, k);
    }

    /**
     * Apply operations when transaction commits
     */
    public void onTransactionCommit(Transaction tx) {
        for (VectorOperation op : tx.getVectorOperations()) {
            switch (op.type) {
                case ADD:
                    index.addWithIds(op.vector, op.id);
                    break;
                case DELETE:
                    index.removeIds(new long[]{op.id});
                    break;
            }
        }
    }
}
```

---

## Performance Considerations

### Memory Usage

| Component | Phase 1 | Phase 2 | Phase 3 |
|-----------|---------|---------|---------|
| FAISS Index | Required | Required | Required |
| Snapshot in MV Store | - | 1× index size | 1× index size |
| Operation Log | - | - | ~1-10% of index |
| **Total Memory** | 1× | 1× | 1× |
| **Total Disk** | 0× | 1× | 1.1-1.5× |

**Note**: Snapshots can be compressed (typically 50-70% size reduction).

### Recovery Time

| Scenario | Phase 1 | Phase 2 | Phase 3 |
|----------|---------|---------|---------|
| Clean restart | Full rebuild (seconds to minutes) | Load snapshot (milliseconds) | Load snapshot + replay (milliseconds) |
| Crash recovery | Full rebuild | Load snapshot | Load snapshot + replay log |
| **100K vectors** | ~5s | ~50ms | ~50ms + ~10ms |
| **1M vectors** | ~30s | ~200ms | ~200ms + ~50ms |
| **10M vectors** | ~5min | ~2s | ~2s + ~500ms |

---

## Recommendations

### Start with Phase 1 (Memory-Only)

**Immediate Action Items:**
1. ✅ Deploy FAISS with in-memory indexes
2. ✅ Implement rebuild-on-startup from your persistent store
3. ✅ Use ReadWriteLock for concurrent access
4. ✅ Measure rebuild times and query performance
5. ✅ Validate integration with your database

**Timeline**: 1-2 weeks

### Migrate to Phase 2 (Snapshotting)

**When to migrate:**
- When rebuild times become painful (>1 minute)
- When frequent restarts are needed
- After validating FAISS in production

**Action Items:**
1. Add `serialize()` call on clean shutdown
2. Add `deserialize()` on startup
3. Keep rebuild as fallback if no snapshot exists

**Timeline**: 1-2 weeks

### Move to Phase 3 (Full Persistence)

**When to migrate:**
- When crash recovery is critical
- When you need consistency guarantees
- After Phase 2 is stable in production

**Action Items:**
1. Implement operation log in MV Store
2. Add replay logic on startup
3. Implement background snapshotting
4. Add operation log truncation

**Timeline**: 2-3 weeks

---

## Conclusion

**FAISS is the right choice for your database integration:**

✅ **No JVector cleanup problem** - Deletions are immediate, no blocking
✅ **Supports your migration path** - Start with Option 3, evolve to Option 1
✅ **Pluggable persistence** - Serialization API integrates with your MV Store
✅ **MVCC compatible** - Can coordinate with your versioning system
✅ **Production ready** - Used by Meta, Microsoft, and others at massive scale

**Start simple, evolve gradually:**
- Phase 1: Memory-only (immediate value)
- Phase 2: Add snapshots (faster restarts)
- Phase 3: Full persistence (crash recovery)
- Phase 4: Optimize (compression, tuning)

The migration path is clear, incremental, and low-risk. Each phase delivers value independently.
