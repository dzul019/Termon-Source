SKILL: performance-opt
TRIGGERS: lambat, slow, lag, optimasi, performance, memory, ram, cpu, leak, baterai, benchmark
RULES:
1. Measure or identify the actual bottleneck first (allocations in loops, N+1 queries, unrecycled bitmaps).
2. Avoid premature micro-optimization; fix algorithmic and I/O hotspots first.
