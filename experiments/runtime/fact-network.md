# Can a propagator query the network running it?

Yes, in a small runtime experiment. A rule is an immutable row keyed by
its propagator ID. The same row drives execution and supplies the ordered
port tuples used by the existing Leapfrog Datalog engine. One propagator
asks whether the network has a directed path between two cells, including
paths through the query propagator itself.

[Runtime and checks](fact_network.clj) · [Paired benchmark](fact_bench.clj)

Run from this repository with Java 21 and the Clojure CLI.

```bash
clojure -J-Xmx2g -M -m experiments.runtime.fact-network
clojure -J-Xms512m -J-Xmx2g -J-XX:ActiveProcessorCount=2 -M -m experiments.runtime.fact-bench
clojure -J-Xms512m -J-Xmx2g -J-XX:ActiveProcessorCount=2 -M -m experiments.runtime.fact-bench reverse
```

## A network that inspects its own wiring

This is a Clojure runtime probe. It introduces no Lain source syntax.
Try this from a REPL with the repository on its classpath.

```clojure
(require '[experiments.runtime.fact-network :as f]
         '[propagators.message :refer [message]])

(let [[x y z from to answer :as cells] (f/fresh 6)
      [copy ask] (f/fresh 2)
      root (f/facts cells {copy [:copy [x] [y]]
                           ask  [:reachable? [from to] [answer]]})
      child (f/edit root copy [:copy [x] [z]])
      query (fn [n a b]
              (f/strongest (f/feed n [(message from a) (message to b)]) answer))]
  [(query root x y) (query child x y)
   (query child x z) (query child from answer)])
;; [true false true true]
```

The query reads a snapshot when its two arguments arrive. It does not subscribe
to future topology changes. Reachability means a path of at least one edge.
A path indicates a possible dependency. Causality for a particular result
still depends on the values, execution and evidence.

## What executes

- The network dictionary holds one indexed relation of rows shaped like
  `p → [:add [x x] [sum]]`. The two input occurrences are distinct.
  Cell adjacency indexes the consumers, so a change to x schedules p once.
  No propagator record or propagator graph node is needed in this mode.
- The ordinary FIFO runner, cell evaluator, merge, strongest selection and
  patch interpreter run unchanged. The iterator reads the current row on
  each dispatch and selects a shared kernel. The supported cases are numeric
  addition, subtraction and multiplication, observation transport and a
  reachability query. Each branch has its own immutable cell state.
- The query propagator follows the cell index and the output columns of
  the live rows. For bulk analysis the probe derives input and output
  tuples by position and joins them by propagator ID in Datalog. Recursive
  rules derive the transitive closure. Neither path fires the inspected rules.
- Replacing a pending rule updates both the row and its cell index in
  the child. An already queued ID uses the new operator. The original
  snapshot still selects its original operator. Expansion reconstructs
  ordinary propagator records and restores cell contents and identities.
  Pending tasks remain with the caller.

## Checks

The queued edit produced 66 in the child and 21 in the parent. A second
edit changed an input. The output stayed pending until the new input
arrived, then became 18. Expansion reproduced the queued and partially
evaluated results. Two copies in opposite directions settled from either
side. Two observation steps carried TTMS values 10 and 20, withdrawal,
reactivation without a fresh value, and then 7. The checks compare cell
content and strongest values with ordinary execution, including support,
premise status and timestamps.

The in-network query matched Datalog before and after rewiring across
72 ordered pairs. A separate exhaustive check covered all 64 directed
graphs on three cells without direct self-loops. All 192 single-source
copy executions agreed with ordinary execution. The targeted query and
Datalog agreed on all 576 source and target pairs, including cycles.

## What it costs

Two fresh JVMs ran 3 and 16 chained doublings in opposite size order.
Both paths start from the same prebuilt description, IDs, kernels and input
messages. The ordinary builder installs each rule with construct-propagator.
The fact path retains the description and builds only the cell index.
The measurements exclude source compilation, ID generation, authoring the
description and JVM startup. They count cumulative allocation on the calling
thread, independently of retained size. For each phase, 12 warmup pairs
precede 24 measured pairs with alternating execution order.

The table gives ranges across the two JVM medians for the 16-rule chain.
One kB is 1,000 bytes.

| Phase | Ordinary kB | Facts kB | Ordinary CPU µs | Facts CPU µs |
|---|---:|---:|---:|---:|
| Build | 53.47–54.23 | 30.98–31.32 | 17.15–20.01 | 9.87–11.06 |
| Execute prepared network | 75.53–75.69 | 74.38–74.61 | 42.02–49.24 | 41.39–47.70 |
| Build and execute | 128.92–129.84 | 105.28–105.85 | 60.25–60.98 | 51.70–53.07 |
| One end-to-end reachability lookup | 17.03–17.20 | 15.53–15.70 | 6.40–10.11 | 5.52–8.78 |

Build and execute saved about 18% of allocation for 16 rules and 14% for
three. Most of the gain came from skipping installation. Prepared execution
saved only about 1.5% for 16 rules. The query row measures the lookup alone.
It excludes delivering the query via a propagator.

Computing **all 136 reachable pairs** on 16 rules took 20.88–21.71 MB
and 10.79–11.22 ms CPU, including the tuple projection and Datalog query.
These are medians after six warmups and nine measured queries. This larger
query answers a different question from the one-path lookup. Keep bulk
analysis optional and indexed queries available during propagation.

## Limits

This experiment uses trusted, well-formed rows with existing cells and a
fixed kernel registry. Edits target pending work. There is no automatic
retraction of completed results, arbitrary host closure serialization,
nested application expansion or compiler integration. Existing tools that
expect propagators in the environment need the expanded form. The probe
does not measure DDB, prove a general runtime speedup or qualify this as a
replacement for the production runtime.
