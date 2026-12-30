# World search on 30 December 2026

## What changed

The compiler declares live lexical descriptors on a shared compound owner.
A binding is addressed by frame identity and symbol. Nested frames can share
an owner while independent top-level applications own separate graphs.
A declared local shadows an outer binding even before its value arrives.
The editor reads frame metadata without resolving the user's value.

A2 names this qualified representation. H1 defers the installation of lexical
slots while compiling the closure declaration so the caller installs them
once. H2 wires primitives to caller ports and removes the derived scope chain
and depth slots. Readers follow live frame facts. See the [environment
API](compiler-2-environment-api.md) for the new reflection contract.

## Two different workloads

| Workload | Earlier | Qualified lexical lookup | Evidence |
|---|---:|---:|---|
| First Pythagorean triple, allocated | 21.97 GB | 972.72 MB | Historical and current medians |
| First Pythagorean triple, elapsed | 11.683 s | 0.733 s | Same fixture and heap size |
| Four-choice solve, allocated | 204.37 MB | 145.31 MB | Paired with 56a8850 |
| Four-choice solve, thread CPU | 156.35 ms | 112.76 ms | Paired with 56a8850 |
| Arithmetic closure, allocated | 3.92 MB | 2.17 MB | Paired with 56a8850 |
| Arithmetic closure, thread CPU | 3.32 ms | 2.19 ms | Paired with 56a8850 |

The first two rows cover the day's cumulative work including scheduler,
identity, validation and application changes. The first-witness driver in
Heuristic uses three domains 1 through 5 and a² + b² = c². On Linux ARM64,
Java 21, two CPUs, a 1,300 MiB heap and one warmup, all three trials matched
the saved decision tree, [3 4 5], 87 tells and 69 recoveries. Timing depends
on host load. GB and MB measure cumulative solver-thread allocation.

For the other rows, alternate baseline and candidate samples in two pairs of
fresh JVMs, reversing order. Use the same prepared environment for each
repetition in a JVM. The closure fixture evaluates
`((network [x y] (* (+ x y) 4)) 1 2)` to 12 in 42 installations, down from
91. There are 48 paired application samples. For world search, start from a
prepared cursor with domain [1 2 3 4] and require x = 4. Check the final
machine and 50 steps. The 24 paired solves had 2,691 installations, down
from 4,430. Allocation fell 28.9% and thread CPU fell 28.8%. Earlier
325 MB measurements used an older checkpoint.

## What remains expensive

An instrumented solve returned 368 nonempty application results. These
covered 307 distinct application keys. The 31 compiled closures had 31
distinct keys and accounted for about 52 MB. The 245 primitive operators
took about 5.65 MB. The remaining 92 output handlers took 0.62 MB.
Around 1,166 empty callbacks cost 0.28 MB in a separate probe. Late
bidirectional wakeups are legitimate. Repeated body compilation for the
same application was not demonstrated here.

Body compilation accounted for about 43.4 MB *within* the closure total.
Exclusive categories across the closure path included 8,267 effect buffer
updates (10.2 MB), 2,219 derived IDs (6.6 MB), and 6,296 normalization
calls including recursive visits (5.1 MB). Instrumentation changes the
absolute counts of allocated bytes. Compare uninstrumented pairs for
performance claims. [Graph storage experiments](../../todo/ddb-storage-allocation.md)
are deferred.

## Validation and decisions

The seven changed compiler files shrank by 92 lines. The integrated
production run covered 127 namespaces with 9,968 passing assertions, 64
pre-existing failures and one pre-existing error. No new failure signatures
appeared. The live environment suite adds 60 passing assertions. The
compiler tests cover late binding, sibling isolation, shadowing and writing
through reflected descriptors. These are local results with a non-green
baseline. No hosted CI result is implied.

Use one revision per hypothesis, measure primitive costs and a complete
solve, verify the decision tree, then test combinations independently.
Keep CPU time separate from elapsed time, and allocations separate from
retained bytes. Preserve unrelated regression tests through integration.
