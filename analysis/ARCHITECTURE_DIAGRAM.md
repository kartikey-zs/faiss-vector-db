# FAISS Option 1: Architecture Diagrams

## Write Path Architecture

```
┌─────────────────────────────────────────────────────────────────────────┐
│                         User Application                                 │
└────────────────────────────────┬────────────────────────────────────────┘
                                 │
                                 │ addVector(id, vector, tx)
                                 ▼
┌─────────────────────────────────────────────────────────────────────────┐
│                    TransactionalVectorStore                              │
│                                                                          │
│  Step 1: Log operation to WAL                                           │
│  ┌──────────────────────────────────────────┐                          │
│  │   VectorOperationLog                     │                          │
│  │   operations.put(version, operation)     │  ~10-100μs               │
│  │   [Transactional with your DB]           │                          │
│  └──────────────────────────────────────────┘                          │
│                   ↓                                                      │
│  Step 2: Update in-memory index                                         │
│  ┌──────────────────────────────────────────┐                          │
│  │   FAISS Index (in memory)                │                          │
│  │   index.addWithIds(vector, id)           │  ~10-100μs               │
│  │   [No disk I/O here!]                    │                          │
│  └──────────────────────────────────────────┘                          │
│                   ↓                                                      │
│  Step 3: Check snapshot trigger                                         │
│  ┌──────────────────────────────────────────┐                          │
│  │   VectorIndexSnapshotManager             │                          │
│  │   recordOperation()                      │  ~1μs                    │
│  │   shouldSnapshot()?                      │                          │
│  └──────────────────────────────────────────┘                          │
│                                                                          │
│  Total write latency: ~20-200μs (all in memory except WAL)             │
└─────────────────────────────────────────────────────────────────────────┘
                                 │
                                 │ (async, background)
                                 ▼
┌─────────────────────────────────────────────────────────────────────────┐
│                    Background Snapshot Thread                            │
│                    (triggered every N ops or T time)                     │
│                                                                          │
│  Step 1: Serialize index          [ReadLock only, ~200-500ms]          │
│  ┌──────────────────────────────────────────┐                          │
│  │   byte[] data = index.serialize()        │                          │
│  └──────────────────────────────────────────┘                          │
│                   ↓                                                      │
│  Step 2: Store in database                                              │
│  ┌──────────────────────────────────────────┐                          │
│  │   mvStore.put("snapshot", data)          │                          │
│  │   mvStore.put("version", currentVersion) │                          │
│  │   mvStore.commit()                       │                          │
│  └──────────────────────────────────────────┘                          │
│                   ↓                                                      │
│  Step 3: Truncate old WAL entries                                       │
│  ┌──────────────────────────────────────────┐                          │
│  │   operationLog.truncateBefore(version)   │                          │
│  └──────────────────────────────────────────┘                          │
└─────────────────────────────────────────────────────────────────────────┘
```

---

## Read Path Architecture

```
┌─────────────────────────────────────────────────────────────────────────┐
│                         User Application                                 │
└────────────────────────────────┬────────────────────────────────────────┘
                                 │
                                 │ search(query, k)
                                 ▼
┌─────────────────────────────────────────────────────────────────────────┐
│                    TransactionalVectorStore                              │
│                                                                          │
│  ReadLock acquired                                                       │
│  ┌──────────────────────────────────────────┐                          │
│  │   FAISS Index (in memory)                │                          │
│  │   return index.search(query, k)          │  ~1-10ms                 │
│  │   [Pure memory operation]                │                          │
│  └──────────────────────────────────────────┘                          │
│  ReadLock released                                                       │
│                                                                          │
│  ✅ Never blocked by snapshots (read lock compatible)                   │
│  ✅ Never blocked by writes (read-write lock)                           │
│  ✅ No disk I/O during search                                           │
└─────────────────────────────────────────────────────────────────────────┘
```

---

## Recovery Path Architecture

```
┌─────────────────────────────────────────────────────────────────────────┐
│                         System Startup                                   │
└────────────────────────────────┬────────────────────────────────────────┘
                                 │
                                 │ vectorStore.initialize()
                                 ▼
┌─────────────────────────────────────────────────────────────────────────┐
│                    Recovery Process                                      │
│                                                                          │
│  Step 1: Load latest snapshot                                           │
│  ┌──────────────────────────────────────────┐                          │
│  │   snapshot = mvStore.get("snapshot")     │                          │
│  │   if (snapshot != null) {                │                          │
│  │     index = deserialize(snapshot.data)   │  ~200-500ms              │
│  │   }                                      │                          │
│  └──────────────────────────────────────────┘                          │
│                   ↓                                                      │
│  Step 2: Get snapshot version                                           │
│  ┌──────────────────────────────────────────┐                          │
│  │   version = snapshot.version             │                          │
│  │   // e.g., version = 1,450,000           │                          │
│  └──────────────────────────────────────────┘                          │
│                   ↓                                                      │
│  Step 3: Replay operations since snapshot                               │
│  ┌──────────────────────────────────────────┐                          │
│  │   ops = opLog.getOperationsSince(version)│                          │
│  │   // Typically 100-10,000 operations     │                          │
│  │                                          │                          │
│  │   for (op : ops) {                       │  ~100-500ms              │
│  │     if (op.type == ADD)                  │  (depends on ops count)  │
│  │       index.addWithIds(...)              │                          │
│  │     else                                 │                          │
│  │       index.removeIds(...)               │                          │
│  │   }                                      │                          │
│  └──────────────────────────────────────────┘                          │
│                   ↓                                                      │
│  Step 4: Ready to serve                                                 │
│  ┌──────────────────────────────────────────┐                          │
│  │   Index is fully recovered               │                          │
│  │   Total time: ~300-1000ms                │                          │
│  │   (vs. full rebuild: 30-60 seconds)      │                          │
│  └──────────────────────────────────────────┘                          │
└─────────────────────────────────────────────────────────────────────────┘
```

---

## Storage Layout in Your Database

```
┌─────────────────────────────────────────────────────────────────────────┐
│                         Your MV Store                                    │
│                                                                          │
│  ┌────────────────────────────────────────────────────────────────────┐ │
│  │ Table: vector_data                                                 │ │
│  │ ┌──────────┬─────────────────────────────────────────────────┐    │ │
│  │ │ id (PK)  │ vector_data (float[])                           │    │ │
│  │ ├──────────┼─────────────────────────────────────────────────┤    │ │
│  │ │ 1        │ [0.1, 0.2, 0.3, ...]                           │    │ │
│  │ │ 2        │ [0.4, 0.5, 0.6, ...]                           │    │ │
│  │ │ ...      │ ...                                             │    │ │
│  │ └──────────┴─────────────────────────────────────────────────┘    │ │
│  └────────────────────────────────────────────────────────────────────┘ │
│                                                                          │
│  ┌────────────────────────────────────────────────────────────────────┐ │
│  │ Table: vector_operations (WAL)                                    │ │
│  │ ┌─────────┬──────────┬──────────┬─────────────┬────────────┐     │ │
│  │ │ version │ type     │ vector_id│ vector_data │ committed  │     │ │
│  │ ├─────────┼──────────┼──────────┼─────────────┼────────────┤     │ │
│  │ │ 1450001 │ ADD      │ 5001     │ [0.1, ...]  │ true       │     │ │
│  │ │ 1450002 │ DELETE   │ 234      │ null        │ true       │     │ │
│  │ │ 1450003 │ ADD      │ 5002     │ [0.2, ...]  │ true       │     │ │
│  │ │ ...     │ ...      │ ...      │ ...         │ ...        │     │ │
│  │ └─────────┴──────────┴──────────┴─────────────┴────────────┘     │ │
│  │                                                                    │ │
│  │ ↑ Truncated periodically after successful snapshot                │ │
│  └────────────────────────────────────────────────────────────────────┘ │
│                                                                          │
│  ┌────────────────────────────────────────────────────────────────────┐ │
│  │ Key-Value: vector_index_snapshot                                  │ │
│  │ ┌──────────────────────────────────────────────────────────────┐ │ │
│  │ │ value: IndexSnapshot {                                       │ │ │
│  │ │   version: 1450000                                           │ │ │
│  │ │   timestamp: 2025-11-23 06:44:15                            │ │ │
│  │ │   sizeBytes: 52,428,800  (~50 MB)                          │ │ │
│  │ │   vectorCount: 1,000,000                                     │ │ │
│  │ │   indexData: [byte array of serialized FAISS index]         │ │ │
│  │ │ }                                                            │ │ │
│  │ └──────────────────────────────────────────────────────────────┘ │ │
│  │                                                                    │ │
│  │ ↑ Updated every N operations (e.g., 10,000) or T time (e.g., 1hr)│ │
│  └────────────────────────────────────────────────────────────────────┘ │
│                                                                          │
│  ┌────────────────────────────────────────────────────────────────────┐ │
│  │ Key-Value: vector_index_snapshot_metadata                         │ │
│  │ ┌──────────────────────────────────────────────────────────────┐ │ │
│  │ │ value: {                                                      │ │ │
│  │ │   version: 1450000                                            │ │ │
│  │ │   timestamp: 2025-11-23 06:44:15                             │ │ │
│  │ │ }                                                             │ │ │
│  │ └──────────────────────────────────────────────────────────────┘ │ │
│  └────────────────────────────────────────────────────────────────────┘ │
└─────────────────────────────────────────────────────────────────────────┘
```

---

## Transaction Flow Diagram

```
┌─────────────────────────────────────────────────────────────────────────┐
│                    User Code: Add Vector                                 │
└────────────────────────────────┬────────────────────────────────────────┘
                                 │
                                 ▼
                    tx = database.beginTransaction()
                                 │
                ┌────────────────┼────────────────┐
                │                │                │
                ▼                ▼                ▼
    ┌─────────────────┐  ┌─────────────────┐  ┌─────────────────┐
    │ Insert to       │  │ Log operation   │  │ Update FAISS    │
    │ vector_data     │  │ to WAL          │  │ index (memory)  │
    │ table           │  │ (transactional) │  │                 │
    └─────────────────┘  └─────────────────┘  └─────────────────┘
                │                │                │
                └────────────────┼────────────────┘
                                 │
                                 ▼
                         tx.commit()
                                 │
                   ┌─────────────┴─────────────┐
                   │                           │
                   ▼ SUCCESS                   ▼ FAILURE
        ┌─────────────────────┐     ┌─────────────────────┐
        │ All changes         │     │ All changes         │
        │ persisted:          │     │ rolled back:        │
        │ - Vector data       │     │ - Vector data       │
        │ - WAL entry         │     │ - WAL entry         │
        │ - Index (memory)    │     │ - Index (memory)    │
        │ marked committed    │     │ restored            │
        └─────────────────────┘     └─────────────────────┘
```

---

## FAISS vs JVector Option 1: Visual Comparison

### JVector Option 1: Direct Storage Integration

```
┌─────────────────────────────────────────────────────────────────────────┐
│                         User: addVector()                                │
└────────────────────────────────┬────────────────────────────────────────┘
                                 │
                                 ▼
                    ┌────────────────────────────┐
                    │  JVector GraphIndexBuilder  │
                    │  addGraphNode()             │
                    └────────────┬───────────────┘
                                 │
                                 ▼
                    ┌────────────────────────────┐
                    │  You implement:             │
                    │  RandomAccessReader         │
                    │  ReaderSupplier             │
                    │  RandomAccessVectorValues   │
                    └────────────┬───────────────┘
                                 │
                                 ▼
                    ┌────────────────────────────┐
                    │  Your Database Storage      │
                    │  (Cassandra, RocksDB, etc)  │
                    │  [Direct I/O on every op]   │
                    └─────────────────────────────┘

Every graph modification = Storage layer I/O
Complex: Must implement multiple interfaces
Performance: Depends on storage layer implementation
```

### FAISS Option 1: WAL + Snapshot Pattern

```
┌─────────────────────────────────────────────────────────────────────────┐
│                         User: addVector()                                │
└────────────────────────────────┬────────────────────────────────────────┘
                                 │
                                 ▼
                    ┌────────────────────────────┐
                    │  TransactionalVectorStore   │
                    └────────────┬───────────────┘
                                 │
                    ┌────────────┼────────────┐
                    │            │            │
                    ▼            ▼            ▼
          ┌──────────────┐  ┌─────────┐  ┌──────────────┐
          │ Append to    │  │ Update  │  │ Check        │
          │ WAL          │  │ FAISS   │  │ snapshot     │
          │ [Fast]       │  │ (memory)│  │ trigger      │
          └──────┬───────┘  └────┬────┘  └──────┬───────┘
                 │               │              │
                 └───────────────┼──────────────┘
                                 │
                    (later, background thread)
                                 │
                                 ▼
                    ┌────────────────────────────┐
                    │  Periodic Snapshot          │
                    │  serialize() → byte[]       │
                    │  store in database          │
                    └────────────┬───────────────┘
                                 │
                                 ▼
                    ┌────────────────────────────┐
                    │  Your Database Storage      │
                    │  (stores snapshots + WAL)   │
                    └─────────────────────────────┘

Only WAL append per operation (fast)
Simple: Standard database pattern
Performance: Predictable, optimized
```

---

## Timeline: Operation Log Growth and Truncation

```
Time →
│
├─ t0: Snapshot created (version 1,000,000)
│      └─ WAL truncated, keeping last 1000 ops for safety
│
├─ t1: 5,000 operations occurred
│      └─ WAL has 5,000 entries (versions 1,000,001 - 1,005,000)
│
├─ t2: 10,000 operations occurred (trigger reached)
│      └─ Background snapshot created (version 1,010,000)
│      └─ WAL truncated again, keeping last 1000 ops
│      └─ WAL now has only ~1,000 entries
│
├─ t3: 8,000 more operations
│      └─ WAL has 8,000 entries
│
├─ t4: System crashes! 💥
│
├─ t5: System restarts
│      └─ Load snapshot from version 1,010,000
│      └─ Replay 8,000 operations from WAL
│      └─ Index fully recovered in ~500ms
│
└─ t6: System operational again ✅
```

---

## Memory and Disk Usage Over Time

```
               Memory Usage (In-Memory Index)
                        │
         1.2 GB ┼───────┼───────┼───────┼───────┼───────
                │░░░░░░░│░░░░░░░│░░░░░░░│░░░░░░░│░░░░░░░
         1.0 GB ┼░░░░░░░┼░░░░░░░┼░░░░░░░┼░░░░░░░┼░░░░░░░
                │░░░░░░░│░░░░░░░│░░░░░░░│░░░░░░░│░░░░░░░
                │░░Index░│░Index░│░Index░│░Index░│░Index░
                └───────┴───────┴───────┴───────┴───────
                  t0      t1      t2      t3      t4

               Disk Usage (Snapshots + WAL)
                        │
           2 GB ┼       │       │       │       │
                │       │       │  📸   │       │
         1.5 GB ┼  📸  │       ┼───────┼       │
                │━━━━━━│━━━━━━━│━━━━━━━│━━━━━━━│━━━━━━━
         1.0 GB ┼━━━━━━┼━━━━━━━┼━━━━━━━┼━━━━━━━┼━━━━━━━
                │━━━━━━│━━━━━━━│━━━━━━━│━━━━━━━│━━━━━━━
           500MB┼━Snap━│━Snap━━│━Snap━━│━Snap━━│━Snap━━
                │ +WAL │ +WAL  │ +WAL  │ +WAL  │ +WAL
                └───────┴───────┴───────┴───────┴───────
                  t0      t1      t2      t3      t4

Legend:
  ░░░ = In-memory index (constant size)
  ━━━ = Snapshot (updated at t0, t2)
  📸  = Snapshot creation event
  WAL = Operation log (grows, then truncated)
```

---

## Conclusion

The FAISS Option 1 architecture is:
- ✅ **Simpler**: No custom storage interfaces
- ✅ **Faster**: Only WAL append per operation
- ✅ **Familiar**: Standard database pattern (WAL + checkpoints)
- ✅ **Reliable**: Well-understood recovery model
- ✅ **Efficient**: Background snapshots, no write amplification
