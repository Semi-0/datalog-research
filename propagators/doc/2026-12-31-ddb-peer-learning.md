# Sharing learned nogoods through propagators

Two local JVMs ran the [upstream experiment](2026-12-31-ddb-upstream.md)
with a separate immutable network in each worker. Passing a learned failure
from one network to the next eliminated the duplicate unsatisfiable search.
It also removed two repeated conflicts on a satisfiable question. The
single-worker structural solver remained cheaper on both questions.

## What actually propagates

```text
worker A
  inbox → join → knowledge → search → result → publish → outbox
                                                           │
                         EDN over local pipes via the driver
                                                           │
worker B                                                   ▼
  inbox ←──────────────────────────────────────────────────┘
    └───→ join → knowledge → search → result → publish → outbox
```

[The peer probe](../../dev/skills/lain-performance-research/scripts/ddb-sharing.clj)
uses three installed propagators, four cells and the ordinary Lain
propagation runner on each side. Only the join is explicitly scheduled.
It filters received facts and unions their literals into a local knowledge
cell. Its output awakens the search propagator. That propagator passes the
facts to a fresh local World cursor and runs the existing Lain choice and
learning continuations. A result wakes the publisher. The driver transports
the outbox without constructing nogoods or combining knowledge tables.
No process reads another process's cells.

The two workers agree on the ordered, reflected transition graph, full
domains and static exclusions before starting. The first input is split
into disjoint nonempty slices. A message carries the question epoch,
sender, failure kind, external context and a conjunction of source positions
and values. A receiver maps positions to **its own** cells and root.
The experiment assumes trusted peers running the same fixed question.

## When a local failure can be shared

For this closed, pure, finite model each input occurrence contributes a
leaf to the goal's reflected dependency graph. If the partitioned input
occurs anywhere in that graph, the probe refuses **all** exports for that
question. Otherwise its value cannot change the predicate. Every assignment
to the other inputs can be paired with a value from either slice. A
failure independent of that input therefore holds across both slices.
This deliberately leaves some useful proofs local.

* In `(> b (* b c))` on 1 through 3, the first worker learned the empty
  conjunction. The peer ran the Lain learn-nogood continuation with that
  proof. It completed with zero children. The order of workers made no
  difference.
* In `(= b (* b c))`, two learned pairs excluded b=1 with c=2 or c=3.
  The peer avoided both failures and still emitted every answer. All
  nine valid triples have c=1.
* In `(= a 3)`, exhausting a=1 and a=2 is local. Exporting an empty
  conjunction would erase all nine answers on the other slice. The
  reflected dependency prevented the export in both orders.

Every trial checked completion, ordered answers against exhaustive
enumeration, and each published fact against every valid answer. The
eight questions yielded 53 answers in total. The replay check included
duplicate and reordered pairs, a different epoch, the wrong sender, a
nonempty external context, an answer masquerading as a failure, a
partition literal and a value outside its declared domain. Both workers
ran as the sender. These checks do not authenticate a peer or establish
that an arbitrary well-formed assertion from a dishonest peer is true.

## Costs

Each entry is **decimal MB allocated / thread CPU ms** for one exhaustive
solve. Structural uses the previous shared static table in one cursor.
Upstream distributes those same exclusions by input in one cursor. Split
runs both workers concurrently without communication between searches.
Silent runs the two networks in sequence with delivery disabled. Relay uses
the same sequence and delivers the outbox. Compare Silent with Relay to
isolate the effect of learned facts.

| Question | Structural | Upstream | Split | Silent | Relay |
|---|---:|---:|---:|---:|---:|
| Pythagorean | 133.5 / 100.0 | 135.6 / 101.7 | 201.0 / 200.8 | 201.1 / 149.3 | 201.1 / 149.8 |
| Irrelevant inputs | 151.3 / 116.2 | 153.2 / 117.3 | 218.4 / 216.0 | 218.5 / 168.4 | 218.5 / 167.7 |
| Unsatisfiable | 116.7 / 89.7 | 118.2 / 89.8 | 236.3 / 219.0 | 236.4 / 182.2 | 132.3 / 105.4 |
| Disjunction | 391.3 / 305.2 | 394.1 / 305.6 | 477.6 / 469.6 | 476.9 / 368.1 | 476.9 / 366.6 |
| Multiple constraints | 90.7 / 68.9 | 92.0 / 70.1 | 136.6 / 124.3 | 136.8 / 102.1 | 136.8 / 102.1 |
| Consistent | 140.5 / 116.0 | 142.2 / 117.8 | 201.0 / 232.0 | 201.1 / 163.5 | 201.1 / 164.3 |
| Slice control | 135.3 / 108.4 | 137.0 / 106.9 | 175.2 / 154.4 | 175.4 / 137.2 | 175.4 / 137.8 |
| Two transferable pairs | 264.9 / 209.1 | 267.6 / 206.5 | 367.1 / 359.4 | 366.8 / 285.6 | 332.5 / 257.9 |

For the unsatisfiable case child counts fell from eight to four. Relay
saved 44% of allocation and 42% of CPU relative to Silent. CPU medians
in the two independent runs ranged from 94 to 116 ms for Relay and
166 to 200 ms for Silent. Wall time was 110.5 ms for Relay, 132.1 ms
for Split and 92.0 ms for Structural.

For the satisfiable pair case child counts fell from 25 to 23. Allocation
fell 9.4% and CPU fell 9.7%. CPU medians ranged from 249 to 259 ms
for Relay and 272 to 292 ms for Silent. Waiting for the first worker
cost time. Relay took 258.7 ms elapsed, compared with 216.1 ms for
concurrent Split and 213.1 ms for Structural. No other question benefited
from sharing.

## Reproduce

Use the [Java 21 research classpath and run_probe helper](../../dev/skills/lain-performance-research/references/deterministic-tools.md#test-structural-facts-and-nogood-learning)
with World driver 5231c03. Run in fresh processes.

```bash
run_probe ddb-sharing verify
run_probe ddb-sharing normal > normal.edn
run_probe ddb-sharing reverse > reverse.edn
run_probe ddb-share-report normal.edn reverse.edn
```

Both orders used three warmups and seven measured repetitions per arm,
rotating order and alternating which worker goes first. The table pools
the 14 samples per arm. The [report](../../dev/skills/lain-performance-research/scripts/ddb-share-report.clj)
checks complete sample sets and matching logical work across runs.
The two runs used distinct CPU sets on the same host. Other JVMs were
active and small timing differences are inconclusive.

The clock starts after question construction and static Datalog inference
in each process. It covers table installation, peer network construction,
search, fact propagation and coordinator communication. Thread counters sum
the coordinator and active worker trials. They omit worker pipe I/O outside
those trials, JIT, GC and background threads. Elapsed time includes pipe
I/O. Allocation measures cumulative traffic, not retained memory.

This is a one-hop experiment with staggered delivery at a solve boundary.
Live updates during simultaneous searches, retraction, arbitrary closures,
multi-host transport and general proof checking remain untested. The next
experiment should overlap useful computation with delivery while keeping
learned facts scoped to the current immutable question.
