# Rejecting child worlds before propagation

[Earlier work](2026-12-31-ddb-world-facts.md) shortened proofs learned
during enumeration. That helped a later search in a different order.
Can the first search reject some choices from the goal itself?

## The chain

The world-search example asks for a composition that turns 5 into 41.
The candidates add 1 or 10, multiply by 2 or 3, then subtract 1 or 4.
The forward pass records small transition rows. A row holds input,
output, the choice and its pairing with the preceding choice. Reachable
states with equal value and last decision share subsequent work.

```text
Forward values         Backward filter from 41
5                      5  ── add 10 ──▶ 15
6, 15                  15 ── times 3 ─▶ 45
12, 18, 30, 45         45 ── minus 4 ─▶ 41
11, 8, 17, 14,
29, 26, 44, 41
```

The [Lain network](../../dev/skills/lain-performance-research/scripts/ddb-regress.lain)
walks the layers backwards. At each layer it keeps rows whose output
is wanted, then passes their inputs to the preceding layer. Every row
already has a reachable input. For this closed chain the remaining
suffix depends only on the current integer. Thus a choice or adjacent
pair absent from all surviving rows cannot participate in any answer.

The [host probe](../../dev/skills/lain-performance-research/scripts/ddb-regress.clj)
recognizes the source, constructs the bounded arithmetic relation, drops
pairs covered by a single exclusion and seeds the current root's ordinary
nogood table. The existing Lain choice network checks it before publishing
a tell. The solver still propagates actual closures on each surviving path.
This is finite goal regression over a small arithmetic model. It can still
visit as many transition rows as there are tree edges. The original chain
has 14 lightweight rows and needs only three actual child worlds.

## Verification

Each row compares a fresh enumeration with the same prepared question.
The two variants use the same backward pass and differ in which rules
are supplied to the solver. Every candidate starts with new rules.

| Question | Stock children | Singles | Singles and pairs | Answers |
|---|---:|---:|---:|---:|
| Original chain | 14 | 3 | 3 | 1 |
| Two answers | 14 | 14 | 6 | 2 |
| Unreachable goal 42 | 14 | 0 | 0 | 0 |
| Three additions | 14 | 14 | 10 | 3 |
| Unsupported nested expression | 14 | 14 | 14 | 1 |

The two-answer case changes subtraction by 4 to subtraction by 34 and
asks for 11. Both 6 × 2 − 1 and 15 × 3 − 34 work. Every individual
choice occurs in an answer. Four impossible adjacent pairs eliminate
eight children. In the addition case each stage adds 1 or 2 to an
initial 5 with target 9. The all-ones sequence passes each adjacent
test and still fails. Ordinary DDB handled two remaining recoveries.

For all five questions the probe checks ordered answers and completion
status against stock and checks known answer tuples. It compares each
surviving prefix with the same prefix in the stock run using world
inspection on decision, requirement and operand cells. This checks
values, evidence, versions, node identity, kind, name and neighbor counts.
It does not establish full topology equality. The pruned search has a
different history and fewer runtime contradiction reports. An excluded
branch has a rule in the seed table but no TTMS observation of an
executed failure. The unsupported case checks full result and observed
trace equality with stock.

## Measurements

Two fresh Java 21 processes on the same pair of CPUs used a 512 MiB
initial heap and 3 GiB maximum. Each rotated three modes in opposite
orders for three warmup and nine measured rounds. Each entry gives the
two process medians, normal order then reverse. Values are decimal MB
allocated by the executing thread and milliseconds of thread CPU.
They do not measure retained heap or elapsed time.

| Question | Mode | Allocation MB | CPU ms |
|---|---|---:|---:|
| Original | Stock | 398.20 / 393.13 | 305.13 / 301.17 |
| Original | Singles | 130.83 / 129.98 | 101.87 / 96.65 |
| Original | Singles and pairs | 130.83 / 130.03 | 101.74 / 99.85 |
| Two answers | Stock | 395.85 / 390.83 | 279.80 / 275.17 |
| Two answers | Singles | 397.73 / 392.76 | 281.40 / 272.93 |
| Two answers | Singles and pairs | 193.02 / 191.13 | 137.28 / 132.49 |

The timer includes analysis of the source, forward facts, the backward
network, rule insertion and ordinary solve from a prepared cursor. It
excludes preparing the question, trace checks and reusable query setup.
The backward query took 9.24 / 9.37 MB to prepare. First derivation
including lazy plan installation cost 12.50 / 12.57 MB. Rebuilding
rules on the original chain after warmup took 1.88 / 1.86 MB and
1.30 / 1.24 ms. No learned table crossed solves. On the two-answer
question, singles alone added allocation without eliminating work.

The embedded source was 422709e and the world-search driver was 5231c03.

## Boundaries

Only the research adapter runs this optimization. It pairs a fresh cursor
with its own source under the stock library. It accepts a single closed
equality, unique stages in declaration order and unary bodies of the form
x + k, x − k or x × k. The limit is 12 stages, 4,096 transition rows and
integer magnitudes through one million. Unsupported questions fall back
to normal search. No live redefinition, external premise, effect or
branch budget is modeled. Even an equivalent nested addition falls back.

A live implementation would need a certificate binding each exclusion to
the current operators, complete domains, goal, root and support versions.
A change must invalidate dependent exclusions before any pruning. The
host arithmetic assumptions and empty evidence are only justified for
these controlled fixtures. No production solver or compiler changed.

See the [reproduction commands](../../dev/skills/lain-performance-research/references/deterministic-tools.md#regress-a-finite-goal-before-the-first-child).
