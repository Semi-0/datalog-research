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
