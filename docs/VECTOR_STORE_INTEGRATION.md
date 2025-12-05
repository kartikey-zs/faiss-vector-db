# FAISS based Vector Store Analysis

## Executive Summary

This document analyzes FAISS as a vector search engine. It compares FAISS with JVector's cleanup architecture with FAISS and also provides a path from memory-only deployment (Option 3) to pluggable persistence (Option 1).

**Key Finding**: FAISS does NOT suffer from JVector's blocking cleanup problem and natively supports the desired path through its serialization API.

## JVector Cleanup Problem

### Background

JVector's `cleanup()` method in GraphIndexBuilder performs garbage collection on the HNSW graph:
- Removes nodes marked via `markNodeDeleted()`
- Reclaims memory by compacting graph structure
- **NOT thread-safe** - blocks ALL operations during execution

### Required Solution for JVector

Complex blue-green architecture with queue-based operation replay:
- Maintain two indexes (active + standby)
- Queue operations during standby cleanup
- Replay queued operations after cleanup
- Atomic swap of indexes

**Complexity**: High
**Overhead**: Significant memory (2× index size) and operational complexity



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
| **Query during cleanup** | Blocked 50-100ms | Never blocked |
| **Insert during cleanup** | Blocked 50-100ms | Only write-locked (~µs) |
| **Delete operation** | Mark (instant) + Cleanup (blocking) | Immediate removal |
| **Memory reclaimed** | After cleanup runs | Immediately (Flat) or Lazy (HNSW) |
| **Concurrent reads** | Yes (except during cleanup) | Always |
| **Architecture complexity** | High (blue-green + queue) | Low (single index + ReadWriteLock) |



## Integration Options Analysis

### Requirements for Database Integration

1. **Single-record updates**: Append-only (compatible with MVCC)
2. **Cleanup mechanism**: Coordinate with MV Store GC
3. **Persistent tables**: Handle crash recovery
4. **Consistency**: Maintain consistency between vector index and database

### Option 3: Memory-Only (Starting Point) ⭐ **START HERE**

**Description**: Keep FAISS index entirely in memory, rebuild on restart.

#### Pros
Simplest implementation
No persistence complexity
Fast - no disk I/O during operations
Full FAISS performance
Can implement immediately

#### Cons
Index rebuild on every restart
Rebuild time proportional to dataset size
No crash recovery for index

#### Rebuild Time Estimates

| Dataset Size | Dimension | Rebuild Time (HNSW) |
|-------------|-----------|---------------------|
| 100K vectors | 128 | ~2-5 seconds |
| 1M vectors | 128 | ~20-40 seconds |
| 10M vectors | 128 | ~3-6 minutes |
| 100M vectors | 128 | ~30-60 minutes |

**Note**: Parallel rebuild can reduce time by 2-4× using batch operations.


### Option 1: Pluggable Persistence via Serialization

**Description**: Store FAISS index snapshots.

#### Why This Works

**FAISS provides serialization API** that returns raw byte buffers

#### Pros
**Single persistence layer**: Everything in our Store
**Transactional consistency**: Index snapshots are transactional
**Integrated with MVCC**: Same consistency model
**Fast recovery**: Load snapshot + replay recent operations
**Standard backup/recovery**: Works with your existing tools

#### Cons
⚠️ Snapshot size can be large (but compressed)
⚠️ Need strategy for when to snapshot
⚠️ Requires operation log for incremental updates

## Path from Option 3 → Option 1

### Phase 1: Memory-Only

**Goal**: Get vector search working quickly.

**Implementation:**
- Deploy FAISS with in-memory indexes
- Rebuild on startup from persistent data
- Accept rebuild time on restarts

**Benefits:**
- Quick time to production
- Validate FAISS performance
- Learn operational characteristics

### Phase 2: Add Snapshotting and Operation log

**Goal**: Reduce rebuild time on restarts.

**Implementation:**
- Add serialization to byte arrays
- Store snapshots in MV Store
- On startup: load snapshot instead of full rebuild
- Still rebuild if no snapshot available

**Benefits:**
- Fast restarts (milliseconds instead of seconds/minutes)
- No operational changes needed
- Incremental improvement

**Goal**: Achieve full crash recovery with consistency.

**Implementation:**
- Add operation log to MV Store
- Log all add/delete operations
- On startup: load snapshot + replay operations
- Periodic background snapshots

**Benefits:**
- Full crash recovery
- Consistent with database state
- Fast recovery (snapshot + small replay)

### Phase 3: Optimization 

**Goal**: Tune performance and resource usage.

**Enhancements:**
- Compress snapshots (FAISS indexes compress well)
- Parallel replay of operations
- Adaptive snapshot intervals based on load
- Background index optimization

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
