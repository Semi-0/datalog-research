# What survives a four-choice search?

The biggest difference here comes from preparing the continuation networks
once. Compacting their outer topology after construction saved about 1.5%
of retained plan memory. Repeated execution still allocated roughly 29 MB.
The experiment stays in the [research tools](../../dev/skills/lain-performance-research/references/deterministic-tools.md#test-a-post-construction-representation).

## Conditions

Use Java 21, the embedded compiler at c4c80be, and Heuristic driver
5231c03. The prepared cursor requires the fourth of four ordered choices.
The observation starts after the cursor exists. MB means one million bytes.
Thread allocation counts temporary objects even if they die immediately.
Live estimates come from a separate forced-GC phase. Timing is thread CPU.

### Installed versus called

The construction probe counted 2,691 installer returns representing 1,721
distinct IDs. A compiler view and a live network may use the same ID.
Match physical entries by identity and record callback invocations separately.

| Where installed | Entries | Selected directly | Callback invoked |
|---|---:|---:|---:|
| Buffered compiler view | 909 | 3 | 602 |
| Outside that view | 1,782 | 1,413 | 1,415 |

Counts are distinct physical entries for each column. Another 73 scheduler
evaluations had no matching installation during the solve. Wrappers invoke
callbacks that never appear independently in the queue. In particular,
all 211 buffered data callbacks ran. All 183 outer network slot accessors
ran too. Their 366 synchronization propagators had zero calls on this
fixture. Their installer bodies accounted for only 766,352 inclusive bytes
in a separate ledger run. A later reverse write can still need that wiring.

## Transform a constructed topology

Keep the compiler and driver unchanged. Capture the 14 settled plans and
distinguish their new IDs from their common root. Together their outer
deltas contain 1,256 cells and 1,115 propagators. These figures describe
settled plans, a different population from the lifetime install census.

For each new propagator, replace the graph node and environment entry with
one immutable row containing inputs, outputs, name and opaque activation.
Both indexes refer to the same row. Share singleton adjacency sets only for
identical endpoint objects within a plan. The temporary indexes are discarded.
The existing runner can read the row. A second experimental iterator reads
the activation directly from the graph. The original positional calling
convention stays inside the activation. Reconstruction produces the original
two records for each ID. The lossless network-facts exporter is useful for
interchange but also preserves opaque functions and nested networks.
This experiment avoids building a second full set of triples.

Three JVM medians, each from 15 alternating-order samples after six warmups,
on the identical immutable cursor root follow. Ranges span the three medians.
The preparation of the original plans is charged only in the first row.

| Operation | Thread allocation in MB | CPU in ms |
|---|---:|---:|
| Solve with fresh plans | 109.18–109.88 | 92.35–98.92 |
| Convert all 14 settled plans | 0.547–0.554 | 1.45–1.57 |
| Repeat using ordinary prepared plans | 28.47–28.75 | 25.20–26.34 |
| Repeat using packed plans and ordinary runner | 28.53–28.82 | 24.76–26.63 |
| Repeat with direct fact dispatch | 28.47–28.75 | 24.50–26.81 |
| Fully expand the packed bank | 8.805–8.810 | 3.76–4.19 |

The large change between the first and third rows relies on precisely the
same question and root. It does not establish cross-question reuse. The
first implementation used persistent updates and cost about 8.75 MB just
to convert. An ephemeral builder reduced that cost. Neither variant
eliminates the original installation work.

With 12 independently constructed banks held at a time, the estimated
saving per bank was 85,060, 71,088 and 71,364 bytes out of about 5.01 MB.
A shared root and reference bank remained live throughout. Smaller batches
were noisier. No consistent runtime speedup appeared.

### What the checks prove

All three runs produced the same complete final machine in 50 steps with
answer [[4]]. Expansion matched the captured plans. Semantic application
and copy projections matched for each outer plan. Direct dispatch checked
the live activation identity on 2,820, 2,819 and 2,823 calls respectively.

A counterexample prevents adopting the shortcut. Replace an activation in
a child using assoc-net-prop. The environment sees the replacement while
the graph row still holds the parent activation. Graph-only dispatch can
therefore run stale code. Raw record shape also changes when packed.
This probe covers one question and two trace projections. It does not
qualify a replacement for live reflection.

The next useful boundary is the settled declaration before each fresh
application installs its intermediate topology. Reuse an immutable wiring
description there and resolve the current activation and versioned cell
state from the live child. Measure avoided installation and scheduling
separately. Require tests for late binding, reverse writes, duplicate
argument positions, branch isolation, evidence and trace identity.

## Separate production changes

After [the declaration study](2026-12-31-application-declarations.md),
282958c reduced structural ID formatting, declaration and edge allocation.
c4c80be rejects impossible reducer map sizes before constructing key sets.
Across 12,840 calls that check fell from 6.26 MB to 0.55 MB in the ledger.
The two changes remove seven net production Clojure lines. The cumulative
difference from 2c9684c is 44 fewer lines under propagators.

Direct screening from the tree at 40decd5 to c4c80be used reverse-order
JVM pairs. Reported percentages are medians of paired changes.

| Workload | Allocation before and after | Allocation change | CPU change |
|---|---|---:|---:|
| Compiled addition | 240,578 to 222,318 bytes | −7.59% | −8.26% |
| Closure | 1.868 to 1.653 MB | −11.50% | −15.33% |
| Four choices | 124.66 to 109.63 MB | −12.06% | −6.07% |

Four-choice CPU medians were 88.64 and 83.47 ms. Builder literal allocation
held at 1,240 bytes but CPU medians rose from 366 to 715 ns in this run.
The two staged runs showed the opposite timing direction. Compiled addition
CPU increased 2.71% in the second stage alone. No universal speedup claim
is justified.

Two full comparisons ran 40decd5 to 282958c and 282958c to c4c80be. The
first tree was measured as local 5669fc5 with identical Git tree contents.
The larger first-triple case went from 903.58 to 887.68 MB and separately
887.06 to 833.97 MB. The saved decision tree matched. Eight oracle cases
including chained hypotheses and skips, selected trace sequences, focused
suites and reflective sibling writes passed. Each arm ran 127 namespaces.
Passing assertions went from 9,984 to 10,029 to 10,038. Each had the same
64 failed assertions and one error in experimental tracer topology,
compound tracer and compound levels demo tests. These suites are still red.
The full comparisons cover the production changes only.
