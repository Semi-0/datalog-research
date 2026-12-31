# What can we learn from structural nogoods?

A nogood is a conjunction of choice assignments that implies failure under
a particular root and external evidence. Any matching nogood can reject a
branch, so the table is a disjunction of those conjunctions. This gives
two ways to save work. Shorter proofs can match earlier. An index can
reduce the cost of finding a proof.

## A shorter proof that crosses choice frames

Suppose a and b each take values 1 or 2. In the search requiring both
values to exceed 1, the current solver learned these two rules.

```text
a = 1            ⇒ contradiction
a = 2 AND b = 1  ⇒ contradiction
```

With b = 1 every possible a fails. The second rule can be replaced by
b = 1. The combined forbidden condition is now (a = 1 OR b = 1).
For a different question, the only forbidden condition might be
(a = 1 AND b = 1). Neither literal alone would then justify pruning.

The driver already minimizes supersets and resolves an exhausted frame
in search/knowledge.lain and search/resolution.lain. The new
[probe](../../dev/skills/lain-performance-research/scripts/ddb-nogoods.clj)
tries a further reduction across stored rows. For each literal in a row,
remove it tentatively and fill its source with every declared value.
For each completion find a stored reason contained in that completion
that includes the source. Pass all those reasons through the driver's
proof/coverage check. Remove the pivot, delete subsumed rows and repeat
while the number of literal occurrences falls. This finds a local
simplification. It has no guarantee of finding the smallest possible table.

The experiment only uses context-free proofs within a single immutable
root with closed finite domains. It never uses the observed failures as
the domain. If a third value remains possible, the binary proof fails.
The probe also rejects a witness with external evidence. Applying this
to live TTMS requires retaining the justification and domain version,
validating all underlying support and restoring the original reasons
if a derived rule becomes invalid. A branch limit cannot certify coverage.

## Measurements

Each fixture starts from a prepared cursor with order a, b, c. All three
variables have the same domain 1 through n. The first run enumerates
all answers. Online reduction revisits the rule table when it changes.
Replay gives both arms the same learned information from the first run,
in its original or reduced form. The reordered replay tries b, a, c in
both arms. A tell publishes a choice into a child world.

| Constraint | n | Rules | Literal occurrences | Online tells | Reordered replay tells |
|---|---:|---:|---:|---:|---:|
| a + b > 2 or c > 2 | 2 | 1 → 1 | 2 → 2 | 14 → 14 | 11 → 11 |
| a + b > 2 or c = 2 | 2 | 1 → 1 | 3 → 3 | 14 → 14 | 13 → 13 |
| a > 1 and b > 1 | 2 | 2 → 2 | 3 → 2 | 6 → 6 | 5 → 4 |
| a > 3 and b > 3 | 4 | 6 → 6 | 9 → 6 | 12 → 12 | 9 → 6 |
| a > 1 and b > 3 | 4 | 10 → 4 | 19 → 4 | 28 → 28 | 19 → 16 |
| a > 1 or (b > 1 and c > 1) | 2 | 2 → 2 | 5 → 4 | 12 → 12 | 10 → 10 |

The first pair exercises the driver's built-in resolution. Changing just
the test for c gives one successful completion. The three-literal nogood
must then stay intact. The last fixture factors into
a = 1 AND (b = 1 OR c = 1). Factoring saves a condition even when the
choice order offers no earlier rejection.

| Four-value fixture | Allocation MB | CPU ms |
|---|---:|---:|
| a > 3 and b > 3, first solve with online reduction | 164.07 → 164.28 | 122.95 → 125.63 |
| Same question, original order replay | 107.62 → 107.77 | 78.70 → 78.26 |
| Same question, reordered replay | 147.61 → 107.77 | 106.40 → 76.97 |
| a > 1 and b > 3, reordered replay | 204.20 → 164.26 | 148.37 → 116.31 |

Original order replay used six tells in each arm for the first question
and eighteen in each arm for the second.

The replay measurements include reduction on each candidate run and
exclude the preceding learning run. These are medians after four warmup
pairs and nine alternating measured pairs. Allocation counts cumulative
thread bytes in decimal MB. Literal counts measure logical size. Neither
measures retained heap. The probe checks every complete assignment for
equal rejection by the two tables, compares every search to exhaustive
enumeration and checks ordered answers within each pair. The two replay
orders have independent controls. Cold and replay traces may differ
by design. There is no evidence here of a speedup on a first solve.

## Other structural experiments

The [world probe](../../dev/skills/lain-performance-research/scripts/ddb-world.clj)
uses process-local hooks. It preserves live compound cells and the ordinary
situation network. Each row has its own warmed reference. The three
columns give stock → candidate MB per prepared search, upper middle of
ten alternating pairs after four warmups. Timing varied across JVMs.

| Change | Four choices | Irrelevant choice | Chained hypotheses |
|---|---:|---:|---:|
| A Build compound slot indexes in one pass | 109.71 → 109.08 | 183.67 → 182.89 | 392.98 → 392.49 |
| B Inherit assignment facts from the parent | 109.66 → 109.66 | 183.16 → 183.11 | 395.15 → 394.98 |
| C Index the first literal of each reason | 109.63 → 109.67 | 183.69 → 183.73 | 392.93 → 392.97 |
| D Skip candidate setup for an existing private frame | 109.16 → 109.18 | 182.59 → 182.60 | 391.17 → 388.81 |
| Leapfrog instead of C | 109.45 → 109.49 | 183.36 → 183.51 | 392.36 → 392.51 |
| A through D | 109.47 → 108.89 | 183.52 → 182.76 | 394.86 → 392.00 |
| A through D plus shared TTMS slot schemas | 109.74 → 109.02 | 183.78 → 182.80 | 398.24 → 393.27 |

In the chained question D avoided 56 of 84 setup requests. Both live input
and evidence propagation continued. The ledger measured 394.82 MB plain
and 400.80 MB instrumented. Of that instrumented total, 567 calls to
state-aware-projection accounted for 91.45 MB exclusive of separately
instrumented children. Sharing slot schemas alone saved about 1.77 MB.
This leaves the cost of selecting and combining current observations open.

A synthetic last-hit lookup over 1,024 two-literal nogoods exposed a
different regime. Scanning allocated 607,584 B per warm lookup and took
364 microseconds. The postings index used 2,648 B and 3.8 microseconds.
Cold allocation went from 608,352 B to 728,064 B including index creation.
The existing Leapfrog join used 87,701,056 B warm. An experimental cursor
that seeks in the sorted map reduced this to 470,096 B in a separate JVM.
This query joins one active token against a selective first literal.
The real four-choice search made just four lookups. The probe rebuilds
the index on table replacement. It does not implement a general incremental
join engine.

## Reproduce and interpret

Use the [commands and modes](../../dev/skills/lain-performance-research/references/deterministic-tools.md#test-structural-facts-and-nogood-learning)
with Java 21, embedded checkout 30f72d5 and world-search driver 5231c03.
The combined world probe matched final machines, observed events and
answer oracles on eight fixtures including the hypothesis chain and
backjump. Seven focused suites ran 72 tests with 804 assertions. Both
the unmodified checkout and the combined probe failed the same four
assertions in ttms_application_test.clj at lines 102 (twice), 238 and
276. These concern recovered member support, an incompatible return
interface and nested withdrawal. No production changes were made.

The next useful experiment is to keep a coverage index per source and
remaining reason, then update only affected groups when a proof arrives.
Measure the cost of maintaining that index and retaining its justifications.
For a first solve with a fixed order, a proof learned after the relevant
branches have closed has little opportunity to save search work.
