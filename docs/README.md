# FAISS Java JNI Wrapper - Documentation

Complete documentation for the FAISS Java JNI wrapper and vector store integration.

## Table of Contents

### Getting Started

- [API Documentation](API.md) - Complete API reference for the FAISS Java wrapper
- [macOS Build Guide](MACOS_BUILD.md) - Detailed build instructions for macOS (Apple Silicon & Intel)

### Vector Store Integration Analysis

Comprehensive analysis for integrating FAISS into a database with MVCC support.

#### Quick Start
- **[Quick Comparison](QUICK_COMPARISON.md)** - Start here! Visual comparison of how index persistence works
  - Operation log vs. snapshots explained simply
  - Side-by-side comparisons with traditional databases
  - Answers common questions about incremental updates

#### Detailed Guides
- **[Vector Store Integration](VECTOR_STORE_INTEGRATION.md)** - Main integration guide
  - JVector vs FAISS comparison (no blocking cleanup problem!)
  - Three integration options (memory-only, native persistence, pluggable persistence)
  - Migration path from Option 3 → Option 1
  - MVCC consistency considerations
  - Performance characteristics

- **[Option 1 Implementation Guide](OPTION1_IMPLEMENTATION_GUIDE.md)** - How to implement pluggable persistence
  - Complete code examples with VectorOperationLog, SnapshotManager, TransactionalVectorStore
  - FAISS vs JVector Option 1 detailed comparison
  - No custom storage interfaces needed (unlike JVector)
  - 4-phase migration plan (4 weeks)

- **[WAL + Checkpoint Explained](WAL_CHECKPOINT_EXPLAINED.md)** - Deep dive into the persistence model
  - What gets persisted and when
  - Detailed timeline with 15K vector example
  - Operation log (incremental) vs. snapshot (periodic) explained
  - Recovery process walkthrough
  - Comparison with regular database operations

## Key Insights

### FAISS Advantages

✅ **No Blocking Cleanup Problem** (unlike JVector)
- FAISS deletes immediately with per-operation locks (~microseconds)
- JVector requires blocking cleanup phase (50-100ms) that blocks everything
- No need for complex blue-green architecture

✅ **Simpler Option 1 Implementation** (vs JVector)
- Uses standard WAL + Checkpoint pattern (like PostgreSQL)
- No custom storage interfaces (RandomAccessReader, ReaderSupplier, etc.)
- Just operation log + periodic snapshots

✅ **Fast and Efficient**
- Write latency: ~20-200μs (only operation log append)
- Recovery time: ~300-700ms (load snapshot + replay log)
- Full rebuild time: 30-60 seconds (for comparison)

### Implementation Options

| Option | Description | Use Case |
|--------|-------------|----------|
| **Option 3: Memory-Only** | Rebuild on startup from persistent data | ⭐ **Start here** - Simple, quick to production |
| **Option 2: Native Persistence** | FAISS's own on-disk files | ❌ Not recommended - consistency issues |
| **Option 1: Pluggable Persistence** | WAL + snapshots in your database | 🎯 **Target** - Full consistency with MVCC |

### Migration Timeline

```
Week 1-2: Option 3 (Memory-Only)
    ↓ Add operation log
Week 3-4: Add Snapshots
    ↓ Add periodic snapshots & replay
Week 5-6: Option 1 (Full Pluggable Persistence)
    ↓ Tune and optimize
Ongoing: Optimization
```

## How Persistence Works

### Every Add/Delete Operation

```java
addVector(id, vector, tx) {
    // 1. Append to operation log (FAST - ~10-100μs)
    operationLog.append(operation);  // 512 bytes

    // 2. Update in-memory index
    index.addWithIds(vector, id);

    // Done! Total: ~20-200μs
}
```

### Periodic Snapshot (Every 10K ops or 1 hour)

```java
// Background thread - doesn't block users
createSnapshot() {
    byte[] snapshot = index.serialize();  // 50-200 MB
    mvStore.put("snapshot", snapshot);
    operationLog.truncateBefore(version);
}
```

### Crash Recovery

```java
initialize() {
    // 1. Load snapshot (~200-500ms)
    index = deserialize(mvStore.get("snapshot"));

    // 2. Replay operations since snapshot (~100-200ms)
    ops = operationLog.getOperationsSince(snapshotVersion);
    for (op : ops) {
        index.addWithIds(op.vector, op.id);
    }

    // Ready! Total: ~300-700ms
}
```

## Two Forms of Index Persistence

The index is persisted in **TWO equivalent forms**:

### 1. Operation Log (Incremental)
- **What**: Individual operations (ADD/DELETE with vector data)
- **Size**: ~512 bytes per operation
- **Frequency**: Every operation
- **Purpose**: Durability - no data loss on crash

### 2. Snapshot (Periodic)
- **What**: Complete FAISS index structure (HNSW graph)
- **Size**: ~50-200 MB (for 1M vectors)
- **Frequency**: Every 10K operations or 1 hour
- **Purpose**: Fast recovery - don't replay millions of operations

**Both represent the same index!** Recovery = snapshot + recent operations.

## Storage in Your Database

```
Your MV Store:
├── vector_data               (your existing data)
│   └── [id, vector_data]
│
├── vector_operations         (operation log / WAL)
│   └── [version, type, vector_id, vector_data, committed]
│   └── ~512 bytes per ADD, ~100 bytes per DELETE
│   └── Truncated after snapshot
│
└── vector_index_snapshot     (periodic checkpoint)
    └── {version, timestamp, indexData: [50-200 MB blob]}
    └── Complete FAISS HNSW graph structure
    └── Updated every 10K ops or 1 hour
```

## Code Examples

Complete working code is available in:
- `analysis/IMPLEMENTATION_EXAMPLE.java` - All three phases with working code
- `docs/OPTION1_IMPLEMENTATION_GUIDE.md` - Detailed implementation guide

## Performance Characteristics

### Write Performance

| Operation | Latency | Disk I/O |
|-----------|---------|----------|
| Add vector | ~20-200μs | ~512 bytes (operation log) |
| Delete vector | ~20-200μs | ~100 bytes (operation log) |
| Search (k=10) | ~1-10ms | None (memory only) |
| Snapshot | ~200-500ms | ~50-200 MB (background) |

### Recovery Performance

| Dataset | Rebuild Time | Snapshot + Replay |
|---------|--------------|-------------------|
| 100K vectors | ~5 seconds | ~50ms + ~10ms |
| 1M vectors | ~30 seconds | ~200ms + ~50ms |
| 10M vectors | ~5 minutes | ~2s + ~500ms |

### Memory Usage

| Component | Phase 1 | Phase 2 | Phase 3 (Option 1) |
|-----------|---------|---------|---------------------|
| In-memory index | 1× | 1× | 1× |
| Snapshot in DB | - | 1× | 1× |
| Operation log | - | - | ~1-10% of index |
| **Total Disk** | 0× | 1× | ~1.1-1.5× |

## FAQ

**Q: Do I need to persist the index on every add/delete?**
A: No! You only append to the operation log (~512 bytes). The complete index is snapshotted periodically (every 10K ops or 1 hour).

**Q: The index is not getting appended, right?**
A: Correct - the index structure is NOT incrementally appended to disk. Instead, it's persisted via operation log (incremental) + snapshots (periodic). Both together = full persistence.

**Q: How is this different from JVector Option 1?**
A: JVector requires implementing custom storage interfaces (RandomAccessReader, ReaderSupplier, etc.) for direct storage layer integration. FAISS uses the simpler WAL + checkpoint pattern - just serialize/deserialize + operation log.

**Q: Will I face JVector's blocking cleanup problem?**
A: No! FAISS deletes immediately with per-operation locks (~microseconds). No separate blocking cleanup phase needed.

**Q: Can I start simple and evolve to full persistence?**
A: Yes! Start with memory-only (Option 3), add snapshots for faster restarts, then add operation log for full crash recovery. Each phase is production-ready.

## Next Steps

1. **Read the Quick Comparison** - Understand how persistence works
2. **Review Integration Analysis** - Choose your approach
3. **Follow Implementation Guide** - Build Option 1 step by step
4. **Deploy incrementally** - Start simple, evolve over 4-6 weeks

## Additional Resources

- Main README: `../README.md`
- Implementation examples: `../analysis/IMPLEMENTATION_EXAMPLE.java`
- Architecture diagrams: `../analysis/ARCHITECTURE_DIAGRAM.md`
