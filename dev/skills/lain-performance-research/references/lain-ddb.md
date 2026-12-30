# A worked investigation of Lain world search

These are historical observations from 30 December 2026. Re-establish the baseline after changing the JVM, compiler, driver, strategy or setup. Read the [checkpoint report](https://github.com/Semi-0/datalog-research/blob/2c9684cceb229e7349101ca792383bc0a78ee979/propagators/doc/2026-12-30-world-search.md) for the architecture.

## Find comparable fixtures

Use [the comparison command](runner.md) from the installed skill. The benchmark controller runs two orders in fresh JVMs and retains raw logs.

- b1 and b3 build a cell or a two-input addition. c1 and c3 compile and settle a literal or addition on a prepared environment.
- app compiles and settles `((network [x y] (* (+ x y) 4)) 1 2)` to 12. Count all installations separately from the 29 distinct IDs in the A2 result.
- ddb solves the four-choice question from a prepared cursor. Expect x = 4, three recoveries and 50 steps on the recorded revision. The final lexical checkpoint took 145.31 MB and 112.76 ms of thread CPU. The preceding paired implementation used 204.37 MB and 156.35 ms.
- The independent first-witness driver in `experiments/world-search/benchmarks` uses a, b and c in 1 through 5. Verify the decision tree, first answer [3 4 5], 87 tells and 69 recoveries. Its cumulative allocation dropped from 21.97 GB to 972.72 MB across the day's work. A comparison of 21.97 GB to 145 MB mixes workloads.

For a new environment recreate the fixtures using the corresponding compiler and Heuristic tests. Record driver and component commits, dirty diffs, classpath, JVM, heap, CPU affinity, warmup, sample count and units. Do not silently substitute a release CLI for a prepared solver cursor.

## Read the evidence

- `unit-wire.clj` measures cell insertion and wiring independently from execution. `ddb-ledger.clj` uses JVM thread allocation counters. Inspect labels, nesting and call counts before interpreting the totals.
- `productive2.clj` splits callback allocation by callable kind, application key and innermost observed operation. Of 368 productive returns, 31 distinct closure applications used about 52 of 58 MB. Body compilation was inside that total. The 92 output notifications on 31 application keys were cheap. Distinct closures can share immutable descriptions only if identities, effects, support and late binding remain independent.
- `qchecks.clj` compares eight cases and runs focused suites. `storage-snapshots.clj` checks old snapshots and forked worlds. Compare serialized decisions when available. Hash equality over selected fields is a narrower check.
- Keep profile instrumentation out of timed comparisons. Compare an individual operation to the matched workload. Compact adjacency plus transient updates saved 23% of wiring allocation and about 4% of whole-search allocation, with mixed CPU results. Avoid extrapolating one proportion to the other.
- The original raw named binding path and ancestry slots were intentionally retired. New witnesses used qualified [frame, symbol] descriptors. Preserving reflection means reading and writing the same live cell through the current representation. Editor completion must discover names without forcing bindings.

## Record the decision

Save the hypothesis, expected mechanism, observed falsifier, branch/commit, code delta, exact matched input, raw logs, table of results, baseline failures and remaining questions. Distinguish a measurement, a proposed explanation, and the result of changing one variable. For long autonomous work, leave a resumable checkpoint with the next command and any scope limitations. A request to continue research alone does not grant permission to publish further experiments.

## Follow-up check on the method

The next experiment changed only the compiler declaration buffer and the collection of nested activation results. Separate arms saved 5.53% and 5.35% of four-choice allocation. Their combined run saved 10.74% while retaining 368 productive calls. The larger triple search saved 6.07% with essentially flat thread CPU. The conclusion depends on the workload. In the evidence directory, compare `buf1-qualified.log` with `buf1-fusion.log`, then `buf2-qualified.log` with `buf2-fusion.log`. The two orders contain 24 paired DDB samples. The `finalp` logs use the larger triple workload and must be summarized separately.
