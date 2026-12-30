# The cost of reflective application declarations

This follows [the callback study](2026-12-31-activation-cost.md). Compare
8730333 with d91f9c8 using the same prepared four-choice cursor and world
search driver 5231c03. All MB figures measure cumulative JVM thread
allocation in decimal units. They do not measure retained graph size.

## What must remain visible?

A compiler extension can inspect the graph while a closure body is being
compiled. Deferring the installation of 262 applications until replay saved
5.11% allocation and 6.29% thread CPU on the small search. All eight final
DDB summaries and selected trace hashes agreed. Yet the extension could
no longer see any of three nested applications. Reject this shortcut.
The new application runtime test checks the intermediate view, argument
order, repeated arguments, snapshot isolation and declaration count.

Instead, collect ordered application bindings in one vector, install the
known effects directly and update the scope's name table in two steps.
Keep watcher behavior, application identity and the independent compiler
view. Production shrank by 21 lines. The test adds 22 lines.

## Where the savings came from

| Measurement | 8730333 | d91f9c8 |
|---|---:|---:|
| Productive callbacks, 368, median MB | 45.64 | 43.30 |
| Compile body, 31, instrumented MB | 33.57 | 31.31 |
| Declare application topology, 262, instrumented MB | 13.83 | 11.88 |

The rows overlap. The first uses six warmups and eight observations.
Nested counters in the other probe add overhead. Fact replay classified
31 closure, 245 operator and 92 output returns in both captures.
The arithmetic application still installed 42 propagators with 29 distinct
IDs. The small search still installed 2,691.

## Paired results on ARM64, Java 21

Alternate execution order inside a pair of fresh JVMs, then reverse the
launch order in a second pair. Use 24 warmed pairs per order for micro
cases and 12 per order for the four-choice solve. Percentages are medians
of pairwise changes. Absolute columns are medians of individual arms.

| Case | Baseline bytes | Candidate bytes | Allocation | Thread CPU |
|---|---:|---:|---:|---:|
| Builder literal | 1,239 | 1,224 | −1.21% | −34.15% |
| Builder addition | 15,391 | 15,327 | −0.20% | −0.21% |
| Compiled literal | 24,852 | 24,540 | −1.26% | +4.30% |
| Compiled addition | 249,037 | 236,885 | −4.85% | −1.93% |
| Arithmetic closure | 1,926,871 | 1,854,685 | −3.75% | −6.67% |
| Four choices | 129,259,520 | 124,302,340 | −3.82% | −3.40% |
| First Pythagorean triple | 912,621,752 | 903,515,056 | −1.01% | +1.14% |

The large case uses two warmups and five measured solves per order,
checking the reference decision tree, [3 4 5], 87 tells and 69 recoveries.
Both orders showed slightly higher CPU there. The compiled literal also
got slower in both orders. Builder literal timings reversed direction in
a separate three-arm run. Treat this as a local allocation checkpoint.
A general CPU win remains unproven.

All eight DDB summaries and selected trace hashes matched. The comparison
across 127 namespaces added eight passing assertions for 9,984 passes.
The same 64 failures and one error remain. Formatting passed and lint
reported five warnings with zero errors. Nine snapshot sizes passed.

## Follow-up on declaration recording

The detailed probe counted 10,768 buffer updates costing 5.06 MB exclusive
of instrumented children. In a separate worktree, fold effects over the
immutable buffer and publish once per group. Against d91f9c8, the same
two-order protocol saved 1.09% of four-choice allocation (124.56 to
123.16 MB). Search CPU moved −6.56% and +0.36%. Arithmetic closure CPU
rose in both orders (+23.69% and +1.80%). All 687 focused assertions
passed and eight search summaries and selected trace hashes agreed.
Keep this experiment separate. It adds one production line and the CPU
tradeoff is unfavorable. No full-suite claim for this variant.

The remaining 43.30 MB of productive callbacks leave roughly 81 MB of
the solve outside these callbacks. Profile the full solve before further
changes to declaration recording. Distinguish replayed installations,
queue handling, propagation and evidence processing, with nested calls
charged once.

## Whole-solve check

For the same four-choice cursor, attribute each byte to the innermost
instrumented call. Six warmups and five plain runs gave 124.89–125.43 MB.
After three instrumented warmups the median of seven traced runs was
125.16 MB. Each ended after 50 steps with answer [[4]]. Call counts varied
across runs, so these counts describe the median run only.

| Exclusive bucket | Calls | MB |
|---|---:|---:|
| Anonymous activation, including uninstrumented children | 1,758 | 17.54 |
| assoc-graph | 27,936 | 11.47 |
| derived-id | 4,574 | 11.46 |
| enqueue-all | 30,756 | 8.22 |
| evaluate-cell | 3,054 | 7.95 |
| cell-updated? | 2,947 | 6.09 |

These totals cover the entire solve and overlap the earlier callback study.
The next question is how often graph updates change an adjacency entry
versus writing an equivalent one. Compare old and new endpoints, direction,
multiplicity and observed snapshots before eliminating any writes.
