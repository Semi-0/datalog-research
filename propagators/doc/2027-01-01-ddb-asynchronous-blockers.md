# Three open problems for asynchronous DDB

1 January 2027 · [Peer learning experiment](2026-12-31-ddb-peer-learning.md) · [Upstream search](2026-12-31-ddb-upstream.md)

The peer experiment passed structural facts between independent networks at solve boundaries. Its trusted workers agreed on the question and domains. It conservatively refused exports when the partitioned input occurred in the goal. The following problems arise when relaxing those restrictions for live search. The proposed tests have yet to run.

## 1. When can another world use a contradiction?

A nogood says a combination of decisions cannot succeed **under the assumptions that justify the failure**. A receiver must establish that those assumptions still hold. Atomic delivery alone cannot establish that.

Suppose two workers test the same hypothesis H, which adds 5 to a sensor reading. The goal requires a result greater than 20.

| World | Sensor evidence | Result | Can we reject H? |
| --- | --- | ---: | --- |
| A | sensor S, revision 3, value 10 | 15 | Yes |
| B | sensor S, revision 4, value 30 | 35 | No |
| C | sensor S, revision 3, value 10, different unrelated display setting | 15 | Yes, if the display cannot affect the check |

If A sends only “reject H”, B can lose a valid answer. A valid conditional proof can travel to C even though the entire world differs. The sender must account for the goal, the implementation behind H and the evidence it read. A receiver also needs a trustworthy mapping between the sender's references and its own. A matching name or revision number alone is insufficient across independent roots.

Two checks matter. Did the sender capture every relevant assumption? Does the receiver satisfy them now? If either is unknown, keep searching locally. An unavailable reading by itself establishes no failure.

[Production inspection and matching](https://github.com/Semi-0/lain-runtime-clojure/blob/1fc9abed89a67d89de7d3a0088e9fe316b52b853/src/propagators/runtime/ddb/facts.clj#L149-L171) extracts supporting choices, falls back to the full assignment for opaque failures and can retain temporal evidence. Matching compares decision literals within a query. [Query reuse](https://github.com/Semi-0/lain-runtime-clojure/blob/1fc9abed89a67d89de7d3a0088e9fe316b52b853/src/propagators/runtime/ddb/language.clj#L128-L155) supplies additional context checks. A full assignment still cannot identify a changed external reading. The [research proof checker](https://github.com/Semi-0/heuristic/blob/5231c0357620e9e2ec4f70316664dc9a99bea56f/experiments/world-search/search/proof.clj) checks root and current evidence locally.

**Test** — Delay A's message until B has obtained revision 4. Replay it twice and in reverse order with the update. B must keep its answer. Check that C can reuse the proof under verified equivalent assumptions. Repeat with a changed implementation under the same label and with a missing reading. Compare every accepted exclusion to exhaustive enumeration in the receiving world.

## 2. When have we exhausted the alternatives?

Even perfectly justified individual failures can be combined incorrectly. For a goal requiring a = 3, a worker assigned 1 and 2 can reject each of those values. Only a worker covering 3 can find the answer. A local exhaustion claim must retain the domain it covers.

The research coverage checker requires compatible failures for every declared pivot value. A distributed design must also establish that the declared domain is complete for the question. One candidate is an explicit premise recording domain closure and its revision. Adding an alternative could invalidate the exhaustion conclusion while preserving independent failures for old alternatives.

**Test** — Partition 1 through 3 across workers, duplicate failure messages and withhold the worker covering 3. The global question must stay unresolved. Also start with an open domain containing only 1 and 2, then append 3. Verify that search finds 3 and retains any still-valid individual proofs.

## 3. What must become visible together during activation?

An atomic cell merge prevents concurrent contributions from overwriting one another when implemented correctly. A closure activation may also install cells, edges and subscriptions. A writer could publish a value after a reader checks the old cell but before the reader registers as a neighbor. Both local operations could succeed while the reader misses the update.

The [released runner](https://github.com/Semi-0/lain-infrastructure/blob/9d585e9883285851ca9645c052d523d84ad527ed/src/propagators/infra/runner.clj) returns an immutable network. Start with independent child worlds and local runners. For shared topology, investigate committing a complete activation or registering then rechecking the observed revision. Keep physical scheduling separate from logical world identity.

**Test** — Force the read, write and registration interleaving above. Compare final values, supports, reflected neighbors and pending work against sequential execution. Include duplicate installation and concurrent late binding. Require no lost wakeups, no duplicate logical edges and no speculative external effects.

## Results from the first experiments

All three experiments use the [alpha.3 release](https://github.com/Semi-0/lain-lang/releases/tag/v0.1.0-alpha.3) on Linux ARM64, runtime `1fc9abe`, compiler `5b79e77`, infrastructure `9d585e9` and the bundled Java 17. The installed control passed 740 tests with 4,282 assertions. A separate control replay matched 28 live stages across 13 cases. Those checks establish the baseline. The experimental adapters have the narrower checks below.

Each link points to a pinned implementation with replay commands. Figures are medians from warmed runs in two orders, with decimal MB of cumulative allocation. CPU covers the calling thread for the single-thread experiments and the coordinator and both workers for the split. Compare within each row only. The workloads and timing boundaries differ. None of the branches alters production source.

| Experiment | Work timed | Alpha.3 → experiment CPU ms | Alpha.3 → experiment MB |
| --- | --- | ---: | ---: |
| [Temporal proofs](https://github.com/Semi-0/lain-runtime-clojure/tree/44b4d37d5d619c2aa6e1e732c22cea412392642f/dev/temporal) | Eight submissions with reflective observations | 479.59 → 452.53 | 652.64 → 629.94 |
| [Local decisions](https://github.com/Semi-0/lain-runtime-clojure/tree/fdca9cbf67517514435a895fb7a77e04821fef26/dev/autonomous) | Sum of seven question medians, extraction through report | 386.52 → 277.30 | 533.43 → 383.60 |
| [Two workers](https://github.com/Semi-0/lain-runtime-clojure/tree/b90d600c3d2bc1a2ed897a9408ce846d92af6dba/dev/concurrency) | Prepared two-triple solve | 121.55 → 249.46 | 170.86 → 320.42 |
| Two workers | Prepared unsatisfiable solve | 126.26 → 343.15 | 187.65 → 373.86 |
| Two workers | Prepared chained hypotheses | 71.26 → 189.53 | 102.46 → 209.42 |

### A. A remembered exclusion can become applicable again

The fixed Boolean gate alternates between two pure hypotheses. Consecutive revisions compress into inclusive runs 1–2, 3–4 and 5–6. On the return to true at revision 5, the solver uses an old failure with current supporting evidence. The test compares public proofs, paths, answers, cell identities, statuses and neighbor counts. The same-time conflict drops the cache. Pruning replaces some conflict events, so the detailed trace changes. CPU samples overlap. No history was deleted or retained-heap saving established.

Before general use, test changes to an unobserved capture, replacement of a definition under the same name, multiple independent justifications and dormant readers of old revisions. Reattaching current evidence to a remembered failure requires a justification for every dependency. This experiment supplies that guarantee through its fixed input protocol.

### B. A proof can affect a later choice within one solve

The Lain policy emits jobs from immutable parent situations. When spare = 1, the solver discovers that x = 1 fails independently of spare. When spare = 2, the proof excludes x = 1. Disabling delivery costs a sixth child and a second conflict. With delivery the solver visits five children and encounters one conflict, matching stock. Both answers survive.

All seven forward reports matched the release. Under reversed delivery the transfer tree swaps which sibling learns and which prunes. Other report fields and the remaining six results agree. An ordered output cannot disguise a different causal history. Keep replay order visible. The harness simulates scheduling with one queue and a local knowledge vector. It does not establish simultaneous live subscriptions. Its timing also includes fewer continuation calls, so the savings cannot be attributed to message passing alone.

### C. Whole-snapshot publication and parallel partitioning are separate tests

Two writers raced installation against a cell update in 4,000 trials. Publishing a settled immutable snapshot with compare-and-set and retrying pure work preserved the tested values and topology. Half the trials deliberately forced a retry. This says nothing about retrying external effects.

Splitting the first choice across workers preserved ordered answers but increased cost on every timed case. In the unsatisfiable case both sequential and concurrent splits visited 11 children and hit two conflicts against 10 children and one conflict in stock. Splitting itself duplicated proof discovery. The additional cost of parallel execution remains unexplained. Keep this design out of production.

## Progress tracking and the next experiment

Use the repository's [frontiers](../../differential_dataflow/frontier.clj), [version closure rule](../../differential_dataflow/versioned_graph.clj#L128-L135) and [signed multisets](../../differential_dataflow/multiset.clj). All 52 assertions across the two frontier and multiset suites passed. For a fixed revision, include every producer still able to generate work and all outstanding deliveries.

```clojure
(require '[differential-dataflow.frontier :as f])

(defn finished? [revision worker-a worker-b in-flight]
  (let [pending (f/frontier (concat worker-a worker-b in-flight))]
    (not (f/frontier-lte-version? pending revision))))

(assert (not (finished? 3 [4] [4] [3])))
(assert (finished? 3 [4] [4] []))
```

Combining outstanding versions requires the minimal antichain of their union. Here `frontier-meet` takes the maximum of scalar frontiers and would miss a lagging worker. A frontier can establish that work at a revision has drained only if accounting is complete. It cannot certify domain coverage. Likewise, adding two copies of a signed proof and withdrawing one leaves weight one. Duplicate delivery needs a stable update identity or an exactly-once protocol.

Next, replace the simulated knowledge vector with a solver-local cell and publish one justified update as it is learned. Keep transport internal. Delay, reorder and duplicate those messages across independent workers. Track the frontier while checking domain closure separately. Compare against exhaustive answers, live provenance, causal histories, reflective edits and unsplit alpha.3 costs before considering integration.

[Future research on derivation provenance and hypothetical repair](2027-01-01-reasons-and-hypothetical-repair.md)

[Follow-up measurements of three choice policies](2027-01-01-ddb-choice-bias.md)
