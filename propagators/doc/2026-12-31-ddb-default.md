# Upstream structural DDB as the research default

The [research entry point](../../dev/skills/lain-performance-research/scripts/ddb-default.clj)
uses structural facts by default on a fresh World cursor. Run it without
arguments for both Pythagorean triples or pass a trusted finite question
file. This change is confined to the research scripts. The public CLI,
compiler, runtime and World driver are unchanged.

The adapter uses the existing Lain backward folds for
[numeric applications](2026-12-31-ddb-numerical.md) and
[closed hypothetical chains](2026-12-31-ddb-regression.md). It groups
each exclusion by the last choice needed to establish its literals.
The [input selector](../../dev/skills/lain-performance-research/scripts/ddb-upstream.lain)
matches its own group and the dynamic proof table before publishing a
child world. Local tables retain the root ID and proof contexts.
The learned table contains only proofs reached during execution.
A missing summary, zero useful exclusions, prior knowledge or a branch
budget leaves the cursor unchanged.

This is single-process search with input-local tables. It establishes a
baseline for [distributed inference](2026-12-31-ddb-upstream.md).
The runner assumes the stock bindings, finite complete domains, fixed
inputs and side-effect-free operations of the existing probes. Numerical
rules come from ordered application topology. Hypothesis rules require
the recognized source form. Arbitrary writers, live session updates,
foreign extensions and concurrent changes are outside the experiment.

## Correctness

All fifteen fixtures returned the expected ordered answers. For every
complete assignment on the fourteen exhaustive World questions, the
union of inferred and retained learned exclusions rejected precisely
the invalid tuples. This covered 272 assignments, including 46 answers.
For first-answer search the checks cover both possible witnesses when
testing proof admissibility, and expect only the first in the output.
The mixed chain needed two learned rows beyond two structural rows.
The unsatisfiable chain published zero child worlds. The unused stage and
both opaque controls matched ordinary World execution including its
retained knowledge.

The shared and upstream arms preserved observed values, evidence, versions
and reflective degrees at the same surviving prefixes. Eliminated worlds
have no runtime trace. The AMB comparison checks logical nogoods against
all valid answers separately from request-specific answer exclusions.

## Measurements

Each entry is the median in each of two fresh Java 21 JVMs, normal order
then reversed. Three warmup rounds preceded nine rotated repetitions.
Both used a 512 MiB initial heap, 3 GiB maximum and two CPU cores per
process. The processes ran concurrently on disjoint CPU pairs. CPU
variation includes host load. Each arm starts from a prepared question.
We charge fresh relation construction, the warmed Lain fold and rule
placement to both structural arms. The timer excludes JVM startup,
initial compilation, reusable query plan installation and validation.
No learned table crosses timed solves.

World runs the original search. Shared puts the same structural
exclusions into the initial common knowledge table. Upstream routes them
to input choices. AMB runs the original premise-withdrawal enumerator on
its own prepared three-source network. Its first-answer adapter runs
separately, includes solver selection and stops after one witness.
Dashes indicate no equivalent AMB question in that adapter.

### Cumulative thread allocation in decimal MB

| Question | World | Shared | Upstream | AMB |
|---|---:|---:|---:|---:|
| x = 4 | 109.9 / 109.5 | 76.6 / 76.4 | 77.8 / 77.6 | — |
| First triple | 788.6 / 783.3 | 93.9 / 93.5 | 95.4 / 95.0 | 875.5 / 868.4 |
| Both triples | 1349.1 / 1341.7 | 137.5 / 136.9 | 139.7 / 139.0 | 2246.9 / 2239.9 |
| Irrelevant choice | 184.1 / 183.1 | 153.0 / 152.3 | 155.1 / 154.3 | 254.1 / 253.6 |
| Unsatisfiable | 176.7 / 175.6 | 119.3 / 118.8 | 120.8 / 120.3 | 382.0 / 381.3 |
| Disjunction | 393.2 / 390.9 | 396.3 / 393.9 | 396.3 / 393.8 | 522.9 / 524.1 |
| Conjunction | 130.2 / 129.7 | 94.4 / 93.9 | 95.6 / 95.3 | 134.2 / 133.6 |
| Consistent | 140.9 / 140.2 | 143.0 / 142.3 | 143.0 / 142.2 | 86.2 / 86.0 |
| Chain | 396.9 / 395.7 | 130.7 / 130.4 | 132.0 / 131.7 | — |
| Paired chain | 394.3 / 393.2 | 192.5 / 192.0 | 193.9 / 193.3 | — |
| Mixed chain | 393.5 / 392.2 | 302.9 / 301.9 | 304.5 / 303.5 | — |
| Unsatisfiable chain | 390.4 / 389.5 | 48.0 / 47.8 | 49.1 / 48.9 | — |
| Unused stage | 153.3 / 152.8 | 153.3 / 152.9 | 153.3 / 152.9 | — |
| Opaque closure | 98.9 / 98.6 | 99.3 / 99.0 | 99.3 / 99.0 | — |
| Opaque chain | 405.3 / 404.1 | 405.3 / 404.2 | 405.3 / 404.1 | — |

### Executing thread CPU in milliseconds

| Question | World | Shared | Upstream | AMB |
|---|---:|---:|---:|---:|
| x = 4 | 94.0 / 101.6 | 64.7 / 68.9 | 68.6 / 64.5 | — |
| First triple | 575.3 / 587.7 | 70.1 / 71.3 | 71.3 / 71.9 | 575.5 / 560.2 |
| Both triples | 904.9 / 927.6 | 98.0 / 97.9 | 98.5 / 101.5 | 1370.5 / 1365.1 |
| Irrelevant choice | 132.5 / 130.8 | 110.0 / 110.5 | 111.1 / 111.5 | 155.7 / 155.5 |
| Unsatisfiable | 116.1 / 120.8 | 78.2 / 81.7 | 79.0 / 82.6 | 228.3 / 231.1 |
| Disjunction | 273.5 / 260.8 | 276.5 / 264.4 | 275.3 / 262.8 | 310.7 / 307.6 |
| Conjunction | 89.4 / 86.7 | 64.6 / 62.5 | 64.8 / 64.2 | 81.5 / 81.1 |
| Consistent | 100.5 / 98.7 | 101.4 / 100.2 | 101.4 / 100.3 | 53.0 / 52.8 |
| Chain | 257.4 / 267.0 | 84.4 / 88.7 | 85.2 / 89.0 | — |
| Paired chain | 253.7 / 253.4 | 126.1 / 123.9 | 126.0 / 125.3 | — |
| Mixed chain | 251.5 / 251.6 | 194.3 / 196.0 | 195.9 / 197.2 | — |
| Unsatisfiable chain | 250.7 / 249.0 | 30.4 / 30.0 | 30.6 / 30.8 | — |
| Unused stage | 98.1 / 97.9 | 98.3 / 97.8 | 98.1 / 98.3 | — |
| Opaque closure | 62.3 / 62.1 | 63.2 / 62.9 | 63.1 / 62.9 | — |
| Opaque chain | 244.9 / 255.5 | 246.2 / 256.2 | 245.8 / 256.3 | — |

### Work performed

| Question | Answers | World children | Shared and upstream children | Static | Learned |
|---|---:|---:|---:|---:|---:|
| x = 4 | 1 | 4 | 1 | 3 | 0 |
| First triple | 1 | 87 | 3 | 12 | 0 |
| Both triples | 2 | 155 | 6 | 12 | 0 |
| Irrelevant choice | 9 | 17 | 15 | 2 | 0 |
| Unsatisfiable | 0 | 13 | 4 | 5 | 1 |
| Disjunction | 15 | 39 | 39 | 0 | 12 |
| Conjunction | 1 | 6 | 3 | 3 | 0 |
| Consistent | 8 | 14 | 14 | 0 | 0 |
| Chain | 1 | 14 | 3 | 3 | 0 |
| Paired chain | 2 | 14 | 6 | 4 | 0 |
| Mixed chain | 3 | 14 | 10 | 2 | 2 |
| Unsatisfiable chain | 0 | 14 | 0 | 6 | 1 |
| Unused stage | 2 | 4 | 4 | 0 | 1 |
| Opaque closure | 1 | 2 | 2 | 0 | 1 |
| Opaque chain | 1 | 14 | 14 | 0 | 3 |

Across the six comparable exhaustive questions, summed per-fixture
medians for allocation and CPU were as follows.

| Solver | Allocated MB | CPU ms |
|---|---:|---:|
| World | 2374.17 / 2361.32 | 1616.96 / 1625.31 |
| Shared | 1043.49 / 1038.05 | 728.80 / 717.18 |
| Upstream | 1050.31 / 1044.67 | 730.06 / 722.78 |
| AMB | 3626.25 / 3618.52 | 2199.69 / 2193.20 |

Both orders put upstream allocation about 56% below ordinary World,
71% below AMB and 0.64% above the shared structural table.
The structural summaries account for the major reductions. Per-input
routing preserved the same child counts and added some allocation over
a shared table. On the consistent constraint AMB used less CPU and
allocation than any World arm. When inference produces no exclusions,
the attempt to derive them still costs time and allocation. Results
measure neither elapsed time nor retained heap.

## Reproduction

Use the [Java classpath and run_probe shell function](../../dev/skills/lain-performance-research/references/deterministic-tools.md#test-structural-facts-and-nogood-learning)
with embedded baseline f5fb5cc and World driver 5231c03. Run trusted
scripts in isolated JVMs. The optional last argument selects one fixture.

```bash
run_probe ddb-default
run_probe ddb-default "$LAIN_DRIVER/examples/hypotheses.lain"
run_probe ddb-default verify
run_probe ddb-default normal 9
run_probe ddb-default reverse 9
run_probe ddb-default first-control
run_probe ddb-default first-control
run_probe ddb-default normal 9 mixed
```

The cost vectors give cumulative bytes and CPU nanoseconds. The tells
vector gives World, shared and upstream child counts in order. Static
counts include excluded literals and pairs. Learned counts refer to
the final upstream dynamic table after subsumption.

## Follow-up · solve at a named output

Use the [wired model and World driver](https://github.com/Semi-0/heuristic/blob/1e9986021fc14ca3dbd077974a8071c646495311/experiments/world-search/examples/solve-cell.lain)
with the [probe commands](../../dev/skills/lain-performance-research/references/deterministic-tools.md#solve-a-research-question-and-compare-strategies).
The model names the last application, connects it with `(<-> result 41)`
and asks `(ddb:solve result)`. The driver supplies the endpoint and
the fixed source ID. The recognizer reads the target from the World
and carries its versioned evidence into each structural exclusion.
The selected closures must still jointly support the result. The
recognizer accepts one supported wire and a bounded chain of arithmetic
definitions. Unsupported networks continue through World search.

Java 21 verification covered all 21 fixtures, including six new cell
cases. Ordinary search took 14 tells in each new case. Upstream search
took three at 41, three with the reversed wire at 44, zero for impossible
42, six for two valid chains, three with named intermediate results and
14 for the opaque control. Ordered answers, surviving observations and
coverage checks passed. These counts describe the search tree. The
earlier timing and allocation measurements above predate this change.

## Open hypothesis streams

Use [World driver b4dcdd0](https://github.com/Semi-0/heuristic/blob/b4dcdd0c0aa12dd9325a5e52f77e3e66d91b8f3f/docs/2026-12-31-open-hypotheses.md)
for this revision. Pass `-` for streamed Lain input or the path to
`examples/open.lain`. The driver installs each hypothesis into the
original unsampled session. Each revision has its own World and fresh
exclusions. The launcher applies the existing upstream selector at that
revision. A previously exhausted domain cannot block a new label.

`ddb:solve` on a named wire settles on the first witness. The open driver
delivers its World, including the selected callables and TTMS evidence,
to prewired console listeners. Use `ddb:solve-all` to enumerate independent
tuples without merging incompatible decisions. This is now explicit in
the finite comparison fixture. The verification command checks 21 finite
fixtures plus both modes on the open chain at 42. Each final chain search
took three tells. That count excludes the preceding revisions and says
nothing about end-to-end speed.
