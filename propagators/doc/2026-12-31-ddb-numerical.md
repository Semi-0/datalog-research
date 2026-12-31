# Numerical DDB from reflective application facts

The [hypothesis experiment](2026-12-31-ddb-regression.md) recognized a
small language of chains in the source. This experiment takes the ordered
operator, arguments and result from the **installed application graph**.
The analyzer receives a prepared cursor and the stock library. It has no
source text or answer oracle.

## What generalized

The [adapter](../../dev/skills/lain-performance-research/scripts/ddb-numeric.clj)
locates the unique application of the library's require binding whose
result points at the current goal. It walks the producer applications
of that predicate. Argument order and multiplicity matter. A neighbor set
alone loses the second occurrence of a in (* a a).

For each supported binary operator, the host constructs a finite relation
between tagged input and output values. Equal ports must agree. Each row
records the local decision assignments that justify it. Passing a value
upwards drops correlations beyond one source. This can admit impossible
combinations, leaving those contradictions for the solver to detect.

The [Lain fold](../../dev/skills/lain-performance-research/scripts/ddb-numeric.lain)
starts at the predicate cell with value true. It keeps rows with a wanted
output and adds both inputs to the wanted facts. Decisions missing from
all surviving rows at a required operation yield exclusions. The adapter
passes single exclusions or singles plus nonredundant pairs to the
ordinary solver before the first tell.

For a² + b² = c² on 1 through 5, ten single exclusions leave a and b in
{3, 4} and c = 5. Two more rules reject (3, 3) and (4, 4). Of 125 full
assignments, only (3, 4, 5) and (4, 3, 5) survive. This used 130 local
rows. The cost of building those rows is included in the measurements.

## World search measurements

Each cell shows stock → singles plus pairs. The two measurements in
each arm are the medians of separate JVM runs with reversed rotation
order. Allocation is decimal MB on the executing thread. CPU is thread
time in milliseconds. Neither is retained memory or wall time.

| Question | Child worlds | Allocated MB | CPU ms |
|---|---:|---:|---:|
| First triple | 87 → 3 | 782.3 / 786.4 → 93.4 / 93.8 | 539.8 / 546.4 → 69.3 / 70.3 |
| x = 4 | 4 → 1 | 109.6 / 109.1 → 76.5 / 76.1 | 93.0 / 89.6 → 63.9 / 61.5 |
| All triples | 155 → 6 | 1341.2 / 1337.0 → 136.8 / 136.4 | 879.0 / 877.0 → 96.1 / 96.4 |
| Irrelevant choice | 17 → 15 | 183.1 / 182.5 → 152.3 / 151.8 | 126.1 / 127.3 → 105.5 / 106.3 |
| Unsatisfiable | 13 → 4 | 175.7 / 175.1 → 118.8 / 118.4 | 118.3 / 120.4 → 82.1 / 82.5 |
| Disjunction | 39 → 39 | 391.0 / 389.6 → 394.0 / 392.8 | 262.4 / 267.6 → 261.1 / 267.0 |
| Conjunction | 6 → 3 | 129.7 / 129.2 → 94.0 / 93.6 | 96.9 / 94.6 → 69.5 / 69.4 |
| Consistent | 14 → 14 | 140.2 / 139.7 → 142.2 / 141.8 | 106.7 / 104.7 → 109.7 / 108.9 |

First-answer mode uses the existing first-answer flag on the same
prepared cursor. The answer was (3, 4, 5). Full enumeration found both
triples in order. With singles alone, first-answer search still built
five children and used 141 MB. Enumeration built ten and used 204 MB.
The disjunction and consistent constraint generated no exclusions. On
both, the analysis added allocation. These small fixtures do not predict
scaling on wide domains.

The Java 21 runs used two CPUs and a 512 MiB initial, 3 GiB maximum
heap. Three warmup rounds preceded nine rotated rounds per arm. Every
solve started from the same immutable question in its JVM. The timer
includes graph extraction, relation construction, the warmed Lain
network, seeding and ordinary solving. It excludes JVM startup, query
preparation, compilation of the question and verification. No learned
rule table crosses timed solves. See the [commands](../../dev/skills/lain-performance-research/references/deterministic-tools.md#regress-numerical-goals-from-application-topology).

## Premises and other search strategies

For the goal x = limit with x in {1, 2}, the test published limit = 2,
withdrew it, restored 2, then published 1. The original exclusion of
x = 1 was usable only at epoch 1. At epoch 2 the input was unbound and
the analyzer declined to prune. Restoring 2 at epoch 3 required fresh
support. At epoch 4 the answer changed to 1. The probe checked both
the World evidence predicate and AMB context matching. Each epoch uses
a new cursor. Continuous in-place invalidation remains untested.

The [AMB experiment](../../dev/skills/lain-performance-research/scripts/ddb-amb.clj)
translates source/value decisions into source/domain-index literals.
The adapter pairs equivalent closed questions by their known source
order and checks the domains. It refuses to transport external contexts.
All 125 Pythagorean assignments were checked against AMB blocking and
the independent oracle. The ordinary withdrawal and choice protocol
found a first valid tuple.

Full AMB enumeration exposed a distinct problem. After recording one
answer, moving to the other permutation requires changing both a and b.
Changing either alone passes through a blocked (3, 3) or (4, 4). The unmodified policy raised “Exhausted choices require a
resolved no-good” when seeded with pairs. The unseeded and singles-only
controls completed. The paired experiment intercepts that dead end,
looks for a two-coordinate destination allowed by the current rules,
then issues one ordinary withdrawal and lets the existing policy
re-evaluate. It needed one intervention for this fixture. This is
bounded lookahead with a retry limit. Completeness remains open.
All six AMB fixtures returned the exhaustive answers with the stock,
singles and experimental paired policies. Only the triple fixture needed
lookahead.

## Verification and limits

The World probe compared completion status, ordered answers, admissibility
of learned rules and surviving prefixes against the baseline. Goal and
choice inspections cover values, evidence, versions, node identity,
names, kinds and neighbor counts. The smaller execution has a different
history. A skipped branch cannot supply a runtime failure observation.
The six standard numerical questions have independent exhaustive oracles.
An opaque unary closure triggered fallback and matched the original
result and observations. Reusing the actual failure on the same immutable
question reduced its second run from two child worlds to one.

The supported fragment uses stock binary integer arithmetic (+, −, ×),
comparisons and Boolean conjunction or disjunction. This is a bounded
model over pure, single-producer, finite expressions. It limits recursion
depth and candidate products. Unsupported producers, missing inputs and
cycles fall back to ordinary search. A ready leaf without a recorded
producer is assumed fixed for this controlled question. The probe does
not certify arbitrary writers, custom merges, opaque effects, concurrent
modification or equality of all reflective topology. A general extension
would need explicit conservative operator relations, valid domains,
complete writer information and revocable justifications. For unknown
operations the solver can still learn from checked failures at runtime.

The measurements apply to World search. The AMB comparison checks
correctness only. Distributed premise closures, branch-limited queries
and concurrent checkpoint solvers have no new optimization here.
All changes are confined to research tools and documentation.

## Test status

Seven focused suites ran 78 tests and 737 assertions. The four driver
suites and the AMB learning and enumeration suites passed. Nine assertions
in amb_premise_selection_test.clj failed on procedure results, readiness,
choice versions, support and exhaustion. Running that namespace separately
on the unmodified ff76f76 checkout reproduced the same nine failure
locations, expectations and actual values after normalizing UUIDs.
Procedure selection remains an open interoperability issue. The CLI
experiments run in separate processes from those suites.

## Bounded inference with Datalog

The adapter can also send the same finite transition facts to the existing
[Leapfrog engine](../semantic_trace/logic.clj). Each node in this query is
a pair of cell identity and candidate value. A backward edge connects an
output tag to an input tag from the same possible transition. The stage
identifies the occurrence of an operation. The following is rule notation.

```prolog
wanted(T)      :- seed(T).
wanted(I)      :- edge(O, I), wanted(O).
supported(S,D) :- row(O, S, D), wanted(O).
```

All derived terms come from the input. Starting with the goal tag, the
positive rules run until no new facts appear. Only then does the adapter
take the difference between candidate and supported decisions for each
required stage, and remove redundant pairs. Stopping early would make
absence unsafe as a basis for pruning. The same applies to incomplete
domains, missing operator descriptions or outdated premise versions.

The resulting exclusion sets matched the Lain fold on all six fixtures.
In table order starting with all triples the counts were 12, 2, 5, 0,
3 and 0. No exclusion rejected an answer from exhaustive enumeration.
This comparison reuses the same host-generated transition rows. It checks
the inference step only. It measures neither speed nor incremental updates.
