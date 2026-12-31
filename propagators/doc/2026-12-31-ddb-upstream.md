# Can upstream choices use distributed structural inference?

Yes, for six closed, finite questions. Two worker JVMs on one host computed
the same demand and support relations as a single Datalog engine. Input
selectors used the resulting exclusions before constructing a child world.
The two workers then searched disjoint branches. The coordinator still owns
round completion and result ordering. This is a research probe. The public
solver, compiler and runtime are unchanged.

## Where the choice happens

[Radul and Sussman](https://groups.csail.mit.edu/mac/users/gjs/propagators/)
describe an amb that can use known nogoods when making a choice. The
existing World driver already calls a choice frame's proposal network.
Ordinarily it looks up the candidate assignment in a shared table. The
experiment gives each source its own table of static exclusions within the
search state. The [Lain selector](../../dev/skills/lain-performance-research/scripts/ddb-upstream.lain)
checks that table and the branch's learned proofs. Only a surviving
proposal reaches the usual attempt and publication path.

For example, with a chosen before b, the pair a=3 and b=3 cannot yield a
Pythagorean triple in the test domain. The b selector can reject 3 as soon
as it sees a=3. Rejecting a=3 on its own would lose (3,4,5). Each rule
therefore belongs to its **last** participating input in the fixed order.
Dynamic learning, resolution and backtracking still run inside each World
machine. The per-input tables do not require a separate thread per cell.

## What crossed the process boundary

```text
                goal value and question epoch
                              |
              +---------------+---------------+
              v                               v
      JVM 0, even stages             JVM 1, odd stages
              |  new wanted facts, support    |
              +----------> coordinator <------+
                  repeat until no new wants
                              |
                complete support → exclusions
                    /                   \
             a in [1,2,3]             a in [4,5]
           selectors a,b,c          selectors a,b,c
             (3,4,5)                  (4,3,5)
                    \                   /
                      ordered answers
```

The [probe](../../dev/skills/lain-performance-research/scripts/ddb-upstream.clj)
starts two processes and sends a built-in question number over local
pipes. All processes compile the same question independently. They compare
the complete ordered finite descriptions after renaming local node IDs by
first occurrence and numbering sources by declaration order. EDN messages
carry data only. This check duplicates setup and assumes matching fixtures.

Each process runs the [positive Datalog rules](2026-12-31-ddb-numerical.md#bounded-inference-with-datalog)
on its assigned stages. Each round broadcasts newly wanted tags. Workers
recompute local closure and return new tags and current support. Once both
report no globally new demand, the coordinator can take the complement of
support per stage and drop pairs covered by a single exclusion. It checks
the result against a separate whole-table evaluation.

The coordinator rejects duplicate or missing ranks and stale rounds or
epochs, and accepts reversed reply order. An unanswered read times out.
Taking the complement after round one would have discarded at least one
valid answer in **every satisfiable fixture**. Silence from a worker
cannot justify a contradiction.

The workers split the first input into contiguous slices and concatenate
answers in slice order. Each worker uses a fresh root and rebinds source
indices to local cells. A proof derived by exhausting a slice can be false
on the full domain. No learned branch proofs leave the worker.

## Results

Counts are child worlds published during exhaustive World search.
Shared and upstream are two separate runs over the full domain, using the
same inferred exclusions in a shared table or at the participating inputs.
The last column reports both independent workers.

| Question | Answers | Rounds | Exclusions | Stock | Shared | Upstream | Split upstream |
|---|---:|---:|---:|---:|---:|---:|---:|
| Pythagorean, 1 through 5 | 2 | 4 | 12 | 155 | 6 | 6 | 3 + 3 |
| Irrelevant inputs | 9 | 2 | 2 | 17 | 15 | 15 | 10 + 5 |
| Unsatisfiable | 0 | 2 | 5 | 13 | 4 | 4 | 4 + 4 |
| Disjunction | 15 | 3 | 0 | 39 | 39 | 39 | 26 + 13 |
| Multiple constraints | 1 | 4 | 3 | 6 | 3 | 3 | 0 + 3 |
| Consistent | 8 | 2 | 0 | 14 | 14 | 14 | 7 + 7 |
| Total | 35 | | | 244 | 81 | 81 | 85 |

All ordered answers matched exhaustive enumeration. In the full-domain
runs we compared completion, surviving prefixes and observations of goals
and choices, including evidence, versions and neighbor counts. The
unsatisfiable question demonstrates duplicated work. Each partition had
to discover the failure independently. The reduction from 155 to 6 was
already available with shared structural exclusions. This experiment
measures branch work, without a claim about elapsed time or memory.

A separate [AMB network](../../dev/skills/lain-performance-research/scripts/ddb-amb.clj)
consumed the distributed result after mapping values to domain indices.
It ran locally with three p:amb sources and a backtrack controller.
Stock, singles only and the experimental paired strategy each returned
all 35 answers. The paired strategy needed one two-input repair to move
between the Pythagorean permutations. The [known one-input limitation](2026-12-31-ddb-numerical.md)
remains.

## Scope and reproduction

Use the [research runner](../../dev/skills/lain-performance-research/references/deterministic-tools.md#verify-upstream-choices)
with compiler baseline 8520071 and World driver 5231c03. The probe only
accepts fixed, closed numerical fixtures with exhaustive search and no
external premise evidence. There is no live retraction protocol, machine
failure recovery, arbitrary Datalog partitioner or distributed scheduler
for a single mutable network. Tests used two processes on one machine.

The next useful test is to transmit a conflict that is independent of the
partitioned input. Require proof of the complete relevant domain, matching
source identities and current evidence. Test rejection of a proof obtained
from one slice alone. That would address the duplicated unsatisfiable
work without making local exhaustion a global fact.
