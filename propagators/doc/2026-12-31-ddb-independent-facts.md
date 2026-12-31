# Reusing closure declarations across independent questions

The first [topology experiment](2026-12-31-ddb-topology.md) packed an
application after its propagators had been installed. Here we record the
declarations that *produced* that topology and instantiate them again in
a different question. For the four-choice search this avoided 627 installer
calls and saved about 10.7 MB per subsequent question. The first question
cost more. Keep this as an experiment.

## What is shared?

A prepared library owns a table of recipes. On first use the ordinary
compiler constructs the closure. The probe records its emitted cell,
propagator and name declarations, its initialization messages, and the
order in which it generated addresses and contexts. References to the
invocation become positions in a private array. Recipe execution uses
the current operator, arguments and result, regenerates derived IDs and
contexts, and emits fresh declarations to the ordinary network machinery.

A recipe can retain library addresses, operator syntax, factory functions
and the compiler. This is an in-process representation. It cannot be
persisted or safely shared between unrelated sessions. Each solve starts
from a fresh question. Its own application cache, lexical frames, runtime
cells, premises and search history remain local. The probe leaves
situation calculus, search policy and scheduler behavior to the existing
implementation.

Only recognized declarations of the original library are eligible. The
probe checks declaration ownership, compiler identity, lexical parent,
mode, arity, distinct ports, recorded external symbol addresses and
strongest-value identity. Local closures and unsupported host values
continue through the compiler. For four choices the warm run replayed
29 of 31 declarations. One contained an unsupported value and one was
local. Changing the address of data:get while preserving its current
value rejected 21 replays. Eight others still ran.

## Measurements

Java 21, embedded compiler 5d3b480, Heuristic 5231c03. Reproduce with
[the shared facts probe](../../dev/skills/lain-performance-research/references/runner.md#replay-declarations-on-fresh-roots).
Production source was unchanged. Each trial opens a cursor outside the
timer, then rotates stock, empty and previously populated recipe tables
on the same cursor. Every round opens a different cursor. All three use
the existing within-solve plan cache. The numbers below are medians from
the extra probe in the comparison run. Catalog construction adds about
0.30 MB and 0.43 ms CPU once per table in that run. It is included in
the separate batch comparison.

| Search | Stock MB | First recording MB | Warm MB | Stock CPU ms | Warm CPU ms |
|---|---:|---:|---:|---:|---:|
| Four choices | 109.73 | 121.68 | 99.04 | 86.27 | 70.61 |
| Irrelevant choice | 183.37 | 195.93 | 172.19 | 134.28 | 123.73 |
| Unsatisfiable | 175.92 | 187.50 | 165.21 | 123.44 | 113.88 |
| Chained hypothetical networks | 392.93 | 405.73 | 381.23 | 591.38 | 552.97 |
| Skip irrelevant definitions | 152.51 | 164.57 | 141.77 | 110.64 | 97.78 |

Five warmups preceded 15 measured rounds for four choices and five for
each other workload. In the four-choice case warm allocation improved in
15/15 rounds and CPU in 14/15. First recording CPU was 92.86 ms. CPU
varied between JVMs, so compare arms within a run. The ordinary two-tree
comparison was a noise control with identical production code. The table
uses stock and replay in the same process.

Physical installer returns dropped from 2,691 to 2,064. The eliminated
work occurs before ordinary propagation. It does not imply a smaller
logical graph. Holding twelve separately recorded tables for one library
and measuring after forced GC added about 1.33 MB per table in two runs.
This excludes the common library. MB elsewhere denotes cumulative decimal
megabytes allocated by the current thread.

### When does setup pay back?

A separate alternating comparison measured eight batches after four
warmups. Each batch builds a new catalog and table, with targets 4, 3,
2, 4 and 3. Both arms exclude opening the cursors. Entries are cumulative
medians over prefixes of the same batches.

| Questions | Stock MB | Sharing MB | Stock CPU ms | Sharing CPU ms | Sharing wins for bytes and CPU respectively |
|---|---:|---:|---:|---:|---|
| 1 | 109.26 | 121.50 | 77.75 | 87.93 | 0/8 and 0/8 |
| 2 | 218.55 | 220.10 | 154.85 | 154.58 | 0/8 and 5/8 |
| 3 | 327.83 | 318.71 | 230.30 | 220.89 | 8/8 and 8/8 |
| 5 | 546.32 | 515.90 | 387.59 | 353.69 | 8/8 and 8/8 |

A second JVM reproduced the third-question crossover in all eight batches.
Its four-choice medians were 109.87 to 99.14 MB and 81.59 to 69.89 ms CPU
after warming. Chained hypotheses went from 393.48 to 381.73 MB and
251.17 to 238.61 ms CPU. The absolute CPU times varied considerably.
This is evidence for a repeated-question workload on this library, without
a general claim about arbitrary programs or hardware.

## Semantic checks and limits

- Each question records its stock fresh-ID stream, then replays it through
  the experiment. Both sides must consume precisely that stream. Across
  12 questions and 163 settled plans the graph, ownership relationships,
  dictionaries, environment keys and names, semantic applications and copy
  projections matched. Each plan could read its own sentinel cell.
- The four small questions had disjoint application input and output IDs.
  Oracle answers, terminal machines and cursor observations matched, including
  lineage, observations, jumps and nogoods. The eight broader fixtures
  include Pythagorean search, disjunction, impossible goals, chained
  hypotheses and skipping an irrelevant definition.
- Two applications of the same compiled closure coexist in one network.
  Feed 5 to the second before supplying 3 to the first. The first stays
  pending until its own write. Increment gives 4 and 6. Repeating the same
  argument in addition gives 6 and 10. Their frames and local cells differ,
  and the original snapshot stays empty.
- Seven focused suites passed on the unchanged production implementation.
  The replay probe has its own differential checks. It does not compare
  opaque callbacks for equality or exercise every host extension,
  intermediate compiler view, reverse write or later change in evidence.
  It temporarily replaces process-wide Vars. These hooks are unsuitable
  for a live or concurrent session. The full production suite was not
  rerun for this isolated probe.

The next decision is whether a compiler-owned declaration interface could
replace enough existing construction code to meet the production line
budget. It would need explicit dependency information for every read and
invalidation on extension or library changes before reuse in live sessions.
