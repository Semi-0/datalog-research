# TODO — Reduce allocation during DDB without changing observable networks

Deferred performance issue. Revisit graph storage when a workload justifies
the migration cost. Keep the existing network accessors and immutable worlds.

## Reproduction

On the qualified lexical lookup branch, prepare the Heuristic world-search
cursor once and measure the solver thread through the first answer. The
four-choice question uses x in [1, 2, 3, 4] and requires x = 4. Check for 50
steps, three recoveries and the answer 4. Count allocated bytes separately
from retained heap size and CPU time.

A warmed solve allocated about 145 MB. The 127 MB estimate assumes half the
approximately 38 MB spent on graph, environment and dictionary writes could
be removed. No measured branch achieved that result.

## Storage experiments

On the same A2 snapshot, a unified row table with map views increased search
allocation by 13.9%. Paged graph nodes increased it by 13.3%. Singleton
adjacency plus private transient edits reduced two-input wiring from 4,920
to 3,800 bytes, but reduced search allocation by only 4.0% with inconsistent
CPU results and 51 additional lines of production code.

Before revisiting storage, measure repeated work in the propagation path.
Compare matched search traces, CPU and allocation across builder, compiler
and DDB cases. Preserve UUID identity, ordered arguments including duplicates,
late binding, reflective neighbor access, dependencies and branch isolation.
Validate against the production baseline and check production line count.

## Where to look first

On 2a5d19f, one instrumented search attributed about 59.6 MB including
nested work to 1,531 calls through `apply-closure-activation` in
`propagators/gur/flat.clj`. These calls include dispatch and construction of
application effects. They do not imply 1,531 unique closures. Late output
writes can legitimately wake an application. Separate necessary wakeups
from repeated construction before considering any change.

Patch handling also deserves attention. With nested graph and dictionary
writes counted separately, 2,822 ordinary cell messages accounted for
16.7 MB and 183 compound accessor declarations accounted for 7.3 MB.
The measurements depend on instrumentation boundaries. Do not sum inclusive
callback costs with individual operations inside those callbacks.

A second probe separated closure callbacks by return value. In the last
four solves, 368 nonempty returns per solve allocated about 57.5 MB
including nested work. The 1,163–1,169 empty returns cost about 0.28 MB
together. Prioritize what the nonempty calls build over suppressing empty
wakeups. Every solve reproduced the reference final machine.
