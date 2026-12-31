# Incremental search when a new hypothesis arrives

Research experiment on the open [World driver](https://github.com/Semi-0/heuristic/tree/b4dcdd0c0aa12dd9325a5e52f77e3e66d91b8f3f/experiments/world-search)
and embedded checkout 24c53ad. The installed solver and compiler are unchanged.
[Reproduce the experiment](../../dev/skills/lain-performance-research/references/deterministic-tools.md#extend-the-hypothesis-domain-incrementally)
with the [benchmark](../../dev/skills/lain-performance-research/scripts/ddb-incremental.clj).

Across five streams, searching only new combinations and carrying eligible
failures cut CPU by 42–62% and allocated bytes by 42–62%. Reusing proofs
accounted for an additional 31% relative to the delta strategy on two
streams with independent constraints. No old proof matched a new branch
in the three chain streams. Small timing differences there are noise.

## What can survive a new definition?

Suppose `f(5)` must be 15. When the only proposal is `plus-one`, we learn
two things. That definition cannot work. Also, none of the choices tried
so far worked. Adding `plus-ten` preserves the first conclusion while
invalidating the second. Both conclusions can carry a current timestamp
for the observation. Checking the timestamp alone is insufficient.

The experiment compares three strategies.

1. **Fresh** runs the current upstream search over every available label
   after each offer.
2. **Delta** installs the same guarded closure into the same question.
   A tuple is new exactly when the newly extended family selects its new
   label. Supply just that label at that domain input for this revision.
   If a family is empty there are no new complete tuples. Keep prior
   answers and merge newly proven answers in declaration order.
3. **Reuse** also listens for a direct DDB failure followed by learning.
   It saves the proof's selector literals and fixed TTMS context.
   Only rows with matching ports, allowed labels and current evidence
   enter the new snapshot's initially empty table. The usual Lain
   proposal network and proof matcher handle skips. A full assignment
   can never match a future delta and is discarded. Domain exhaustion
   and derived resolution proofs stay with the sample that produced them.

No complete old tuple needs another solve. Earlier prefixes can still
be rebuilt when a later family grows. The host experiment prepares
the slice and carries rows between snapshots. The same Lain networks
choose proposals, propagate evidence, justify failures and backtrack.
An extension still costs compilation, and each nonempty slice still
needs a fresh World. There is no persisted state across questions.

## Measurements

The unit is one whole stream after library preparation. Timing includes
model construction, offer installation, snapshot creation, structural
routing, search, answer ordering, proof handling and report publication.
JVM startup, parsing the fixture into input forms, shared library loading,
console IO and verification are outside. Bytes count cumulative allocation
on the calling thread, not retained heap. Times measure thread CPU and wall
time separately. One tell creates one child World.

Java 21 on an ARM64 GX10, two fresh JVMs on disjoint CPU sets of the
same maximum frequency, rotating strategy order in opposite directions.
Each case has one correctness pass, two warmup rounds and five recorded
rounds per JVM. Reported costs are medians over ten trials per strategy.
Savings are medians of within-round percentage changes. A preliminary
run on lower frequency cores was excluded from both orders.

Each cost column lists fresh / delta / reuse, in that order. The last two columns compare reuse with fresh. [Individual samples](2026-12-31-ddb-incremental.csv)

| Stream | Allocated MB | CPU ms | Elapsed ms | Fewer bytes | Less CPU |
| --- | ---: | ---: | ---: | ---: | ---: |
| first | 987.2 / 458.7 / 458.8 | 706.1 / 331.1 / 331.7 | 716.9 / 338.8 / 336.3 | 53.5% | 52.9% |
| chain | 1552.0 / 770.2 / 771.2 | 1024.8 / 514.1 / 514.3 | 1040.4 / 523.8 / 524.1 | 50.3% | 49.6% |
| hidden | 6326.9 / 3645.7 / 3649.7 | 4076.1 / 2341.2 / 2346.9 | 4152.9 / 2387.9 / 2399.0 | 42.3% | 42.1% |
| independent | 3284.7 / 1908.5 / 1311.9 | 2197.9 / 1281.9 / 883.4 | 2246.1 / 1310.0 / 905.4 | 60.1% | 59.8% |
| earlier | 4454.5 / 2465.6 / 1699.4 | 2957.1 / 1634.6 / 1129.3 | 3014.6 / 1674.5 / 1152.7 | 61.8% | 61.8% |

Child Worlds and recoveries below use the same order. Extra savings compare reuse with delta, isolating the benefit of carrying proofs.

| Stream | Child Worlds | Recoveries | Saved proof hits | CPU savings by order | Extra CPU savings from proofs |
| --- | ---: | ---: | ---: | ---: | ---: |
| first | 9 / 3 / 3 | 0 / 0 / 0 | 0 | 52.9% / 52.3% | 1.0% |
| chain | 14 / 6 / 6 | 0 / 0 / 0 | 0 | 49.5% / 49.8% | 0.0% |
| hidden | 70 / 40 / 40 | 37 / 14 / 14 | 0 | 42.2% / 41.9% | -0.1% |
| independent | 28 / 16 / 10 | 20 / 10 / 4 | 6 | 60.1% / 59.6% | 31.4% |
| earlier | 38 / 21 / 13 | 24 / 12 / 4 | 8 | 61.8% / 61.7% | 31.2% |

## Cases and checks

- **first** uses the seven offers in the [open example](https://github.com/Semi-0/heuristic/blob/b4dcdd0c0aa12dd9325a5e52f77e3e66d91b8f3f/experiments/world-search/examples/open.lain)
  and stops at `plus-ten triple minus-three`. Early empty products account
  for six avoided child Worlds. Structural inference already excludes
  the losing complete chains before a runtime failure needs learning.
- **chain** enumerates and adds `plus-twelve` to the last stage. The
  new answer precedes the old one in declaration order.
- **hidden** wraps the first addition in an extra addition of zero.
  This defeats the bounded recognizer while preserving both answers.
  All three decisions support each conflict, so none of those complete
  tuples can help a later slice.
- **independent** requires both `f(5)` and `g(5)` to equal 15. The first
  two definitions of f each fail independently of g. When a new g
  arrives, both failures remain useful.
- **earlier** then extends f. The two failures that depend only on g
  can now prune branches under the new f. Four answers survive.

Fresh and incremental search agreed on ordered answers and status
after every offer. The untimed check read each observed result cell in
the successful World, normalized the sources to their family names and
compared values, timestamps and premise states. It rejected a repeated
answer event across delta revisions, stale evidence and sibling ports.
A counterexample checked that a previously learned empty resolvent had
current evidence even as the widened question acquired a valid answer.

The baseline screening run compared two clean checkouts of 24c53ad.
The eight reference answers, selected traces and focused tests matched.
That run checked the harness. All performance claims above come from
the stream experiment. No production code was changed.

## Limits

Only these append-only arithmetic fixtures were tested. They have fixed
inputs, closed candidate bodies, distinct immutable labels, unchanged
constraints and fixed family names. No label replacement, effects,
retracted assumptions or arbitrary new free bindings were admitted.
Arbitrary Lain programs may inspect topology or depend on a changing
environment. Before broader use, establish that previous proofs and
answers remain valid under those observations or fall back to fresh
search. No production change or general soundness claim follows from
these measurements.
