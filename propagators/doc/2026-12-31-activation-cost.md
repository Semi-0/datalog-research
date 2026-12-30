# What made 368 productive callbacks expensive?

The [qualified lexical checkpoint](2026-12-30-world-search.md) ran the
four-choice question from a prepared cursor. This follow-up compares
2c9684c with two independent changes and their combination. These are
local research results on Java 21 ARM64.

## Attribution

Instrument the return of the flat GUR closure activation. Check the final
machine on every solve. Six warmups and eight observations gave median
productive allocation of 57.76 MB. Empty returns cost about 0.28 MB in
total. A second probe wrapped nested functions to identify which calls
allocated. Those additional counters perturb the total slightly.

| Callable | Productive returns | Distinct application keys | Instrumented allocation |
|---|---:|---:|---:|
| Compiled closure | 31 | 31 | 52.04 MB |
| Primitive operator | 245 | 245 | 5.65 MB |
| Output handler | 92 | 31 | 0.62 MB |

The 31 closures used 28 operator cell IDs. The 92 outputs share application
keys with closures. Body compilation accounted for 43.38 MB of the 52.04 MB.
A single closure cost as much as 5.88 MB. Blanket memoization based on
operator alone would conflate distinct applications and lexical frames.

## Two changes

1. The compiler repeatedly records a partial declaration in an immutable
   buffer. Use a fixed-field record, direct updates and name lookup only for
   binding operations. Each application still has an independent buffer.
   Compiler tests check fork isolation and duplicate declarations.
2. Collect nested activation returns into one accumulator. Previously each
   child returned a new pair of vectors and a map, which its parent then
   appended into another pair. Preserve order within each channel and apply
   effects before messages. Preserve invalid-return errors.

| Four-choice comparison | Paired control MB | Candidate MB | Allocation change | Thread CPU change |
|---|---:|---:|---:|---:|
| Collection alone | 145.08 | 137.32 | −5.35% | −2.02% |
| Buffer alone | 144.85 | 136.82 | −5.53% | −4.23% |
| Both | 144.85 | 129.26 | −10.74% | −4.70% |

The combined result reduced productive allocation from 57.76 to 45.64 MB.
The 31 closure body compilations still took 33.41 MB in the detailed probe.
There were still 368 productive returns, 2,691 DDB installations and 42
installations in the arithmetic closure fixture. The remaining work includes
2,219 derived IDs in closure bodies and their surrounding declarations.

For two fresh JVM orders, pair 12 warmed solves per order, alternating the
checkout that runs first. Report medians of paired percent changes. Builder
addition allocated 5.59% less, compiled addition 17.34% less and closure
application 10.94% less. Single builder cell allocation varied by +1.29%
even though this path bypasses both changes. Avoid claims of universal
speedup.

For the first Pythagorean triple, use two warmups and five measured solves
per order on CPUs 18 and 19 with a 1,300 MiB heap. Check the reference
decision tree, [3 4 5], 87 tells and 69 recoveries. Allocation fell from
974.66 to 915.68 MB. Thread CPU changed by −0.64% with one order flat.
Treat this as a memory improvement.

## Checks

All eight DDB case summaries and selected trace hashes agreed. The focused
suite passed 679 assertions. A differential probe compared 5,000 generated
nested returns including invalid inputs. All outputs and error data matched.
Across 127 production namespaces the candidate had 9,976 passing assertions,
64 existing failures and one existing error, matching the control diagnostics
and adding eight passing assertions. Formatting passed. Lint reported one
existing unused test import. Production code shrank by 16 lines.

The next discriminating measurement is per compiler form inside the 31
distinct calls. Separate the cost of constructing a declaration from the
cost of installing it and retain the identities of late-bound applications.
