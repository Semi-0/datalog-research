# Incremental open hypotheses with a reflective World

The [research launcher](../../dev/skills/lain-performance-research/scripts/ddb-default.clj)
uses guarded incremental search by default for open input. This extends
the [arithmetic experiment](2026-12-31-ddb-incremental.md) to multi-input
hypotheses, nested closures, shared helpers, lists, conditionals, a local
bidirectional wire and a callable slot in a partially populated compound.
It does not establish that arbitrary Lain networks are invariant under
adding a definition. The full search remains the reference and fallback.

## What changes on a new label?

Consider a left and right constraint. A left proposal already contradicts
the observation regardless of what the right side does. A new right
proposal introduces new tuples, but the left contradiction still applies.

1. The [driver](https://github.com/Semi-0/heuristic/blob/c5df62bde9012387c57207854ada4d163a4108c4/experiments/world-search/search/model.clj)
   installs the new conditional closure and samples all label inputs.
   The same frame, selectors, solver, observations and callable cells survive.
2. The [launcher](../../dev/skills/lain-performance-research/scripts/ddb-resume.clj)
   checks that one label was appended to one family in this stream and
   that the older definitions are an exact prefix. Only the proposal cursor
   for that family is restricted to the new label. Each new complete tuple
   therefore appears once. Prefix Worlds can still be rebuilt.
3. At a direct recovery followed by learning, retain the supporting
   selector literals and their external TTMS context. Require the same ports,
   allowed values and current evidence. A full tuple cannot match a later
   slice. The Lain choice network checks the imported entries, and the same
   Lain solver learns, resolves, backjumps and produces witnesses.
4. Merge answers in declaration order, even when an earlier family grows.
   Report the first witness from the actual winning World. An exhaustive
   open run publishes a list without committing incompatible choices.
   A close always performs a full search before certifying exhaustion.

The cache belongs to one stock launcher invocation. The host observes
Lain continuation events and holds the answer tuples and evidence rows
between revisions. Search counters measure the current work. A subscriber
that could inspect counters or detailed proofs gets a fresh run. The bank
is confined to the open stream and carries no World checkpoints.

The syntax check accepts closed expressions over the declared names,
parameters and locals using a small set of stock value operations.
Unknown operators, missing names, graph queries, host effects, unsupported
listeners and non-wire checks use fresh search. A changed question, fork
with changed definitions, missing prefix or a non-append edit cannot
reuse the previous revision. A pending or erroneous slice is replayed
in full and clears reuse. Arbitrary host extensions, mutable external
inputs, replacement, retraction, concurrent writers and cross-question
sharing have no incremental guarantee. Finite World and AMB runs are
unchanged.

## Two failures that answer equality alone can miss

* Restricting the **input cell** made the observer see only `[ten]` after
  `one` and `ten` were offered. The answer was still correct. The
  inspector now reads the complete list from the root and answer Worlds.
* A resolved exhaustion proof and a direct contradiction both have
  `:kind :failure`. Treating the marker as sufficient removed **both**
  valid answers in the hidden chain. Exhaustion can retain a current TTMS
  timestamp after becoming false. Only the direct recovery path qualifies.
  The corrected run produced `[plus-ten double plus-twelve]` and
  `[plus-ten triple minus-three]`, with the same observations and support
  as full replay.

## Measurements

[Raw samples](2026-12-31-ddb-general.csv) include three measured rounds
per order after controls and two warmups. Each round rotates the order
of fresh replay, new tuples only, and new tuples with proof reuse.
The reverse order ran in another JVM. The normal-order run reached an
obsolete hit-count assertion after five workloads. With full domain
sampling, direct failures are learned before every family has labels.
The expected hits changed from 6 and 8 to 8 and 10. Those two normal-order
workloads were restarted in separate JVMs with the corrected checks.
All 126 timed samples reproduced the corresponding control traces.

The columns show medians for **fresh / new tuples / new tuples with reuse**.
Savings compare reuse with fresh within each round. The parentheses
give the range across paired CPU measurements. Costs cover construction,
all offers, sampling, solving and receipt publication for a whole stream
through the last offer or first witness. They exclude JVM startup, library
preparation, terminal IO and closing replay. MB are cumulative allocated
bytes divided by one million. Retained heap was not measured.

| Stream | MB | CPU ms | Elapsed ms | Fewer bytes | Less CPU |
| --- | ---: | ---: | ---: | ---: | ---: |
| mixed-live | 2859.3 / 1129.4 / 1129.6 | 1882.3 / 710.8 / 706.0 | 1926.4 / 719.9 / 717.0 | 60.5% | 62.3% (61.4 to 63.1) |
| multi | 584.7 / 341.5 / 341.5 | 433.6 / 252.4 / 254.0 | 440.8 / 257.0 / 258.9 | 41.6% | 41.7% (40.6 to 42.5) |
| first | 987.4 / 946.3 / 947.6 | 725.1 / 696.6 / 696.7 | 733.6 / 705.4 / 706.6 | 4.0% | 2.6% (0.8 to 6.1) |
| chain | 1552.7 / 1350.7 / 1350.5 | 1126.6 / 975.3 / 975.7 | 1140.4 / 987.4 / 990.2 | 13.0% | 12.4% (10.7 to 14.3) |
| hidden | 6328.5 / 4168.0 / 4166.2 | 4135.5 / 2755.2 / 2722.8 | 4227.8 / 2814.8 / 2783.4 | 34.2% | 34.3% (32.8 to 36.0) |
| independent | 3283.5 / 2323.9 / 1527.0 | 2260.1 / 1621.4 / 1066.8 | 2300.7 / 1651.1 / 1086.5 | 53.5% | 53.7% (51.7 to 54.2) |
| earlier | 4460.1 / 2886.6 / 1918.6 | 3217.6 / 2092.0 / 1400.1 | 3267.6 / 2123.9 / 1424.8 | 57.0% | 56.0% (54.2 to 57.5) |

| Stream | Child Worlds across offers | Imported proof hits |
| --- | ---: | ---: |
| Six different closure bodies | 21 / 6 / 6 | 0 |
| Two parameters | 6 / 3 / 3 | 0 |
| First witness | 9 / 9 / 9 | 0 |
| Exhaustive arithmetic chain | 14 / 13 / 13 | 0 |
| Chain with a nested addition | 70 / 46 / 46 | 0 |
| Independent constraints | 28 / 19 / 11 | 8 |
| Earlier family extended | 38 / 24 / 14 | 10 |

Most streams benefit from avoiding repeated tuples. Only the last two
demonstrate extra savings from imported proofs. The first-witness chain
already prunes heavily upstream and saves little. Preserving full sampling
costs more than the earlier arithmetic prototype, which also skipped
incomplete products. These measurements do not predict an improvement
for every stream. Large answer lists still require storage and sorting.

## Reproduce

Use the [driver](https://github.com/Semi-0/heuristic/tree/c5df62bde9012387c57207854ada4d163a4108c4/experiments/world-search)
at `c5df62bde9012387c57207854ada4d163a4108c4` and the scripts in
this checkout, based on `ed6a45d050dfd28c291cc22b1447eadbb13a7f1c`.
Set `WORLD` to the absolute path of that driver's `experiments/world-search`.
From the datalog-research root with Java 21 and the Clojure CLI, run

```bash
launcher=dev/skills/lain-performance-research/scripts/ddb-default.clj
cp="$WORLD:$(clojure -Srepro -Spath)"
run_search() {
  java -Xms512m -Xmx3g -XX:ActiveProcessorCount=2 -cp "$cp" clojure.main "$launcher" "$@"
}
run_search verify
run_search incremental verify
run_search incremental normal 3
run_search incremental reverse 3
```

[Checks](../../dev/skills/lain-performance-research/scripts/ddb-incremental.clj)
compare every revision's ordered answers and status, TTMS support,
timestamps, premises and domain visibility. They cover a changed body in
a sibling, stale evidence, obsolete exhaustion, a missing binding, close,
and actual console transcripts. The launcher also passed 21 finite
fixtures and open witness and enumeration checks. The World suite passed
65 tests with 564 assertions on both dependency sets.

The full propagator comparison against the same production sources had
10,038 passes, 64 failures and one error per checkout across 127 namespaces.
Failure signatures matched in compound-levels-demo, compound-tracer and
tracer-topology. The eight reference answers, selected traces and fork
controls agreed. This comparison checks the underlying engine. The
launcher measurements above exercise the changed dispatch. The compiler,
kernel and production propagator sources have zero changed lines.

For the unchanged engine controls, median allocation differences ranged
from −0.21% to +1.29% on builder and compiled expressions. Four-choice
DDB differed by −0.06% in allocation and −1.39% CPU. The first triple
differed by +0.37% and +0.24%, with the CPU direction reversing between
orders. These controls do not call the stream launcher. Timing variation
there cannot establish a change in general propagator speed.
