# A concurrent runner for Lain

**Design proposal.** Let the network decide what can be known. Let the runner execute ready work, publish results and account for outstanding work. Alpha.3 runs the example below sequentially. This proposal changes no language syntax.

## A network that starts with missing information

Run `lain run fan-in.lain`. The [file](fan-in.lain) uses the default session. In the live prompt the same forms can be entered one at a time.

```lain
(define left
  (+ reading 1))

(define right
  (* reading 2))

(define total
  (+ left right))

(console:out total)

(define reading 3)
```

The packaged alpha.3 CLI printed `10`. The following is one possible schedule for the proposed runner. It is an illustration, not a measured trace.

```text
             + 1 → left  = 4 ─┐
reading = 3 ─┤                + → total = 10 → console
             × 2 → right = 6 ─┘
```

1. Install the network before the reading arrives. The runner can execute any queued activation. It never tests whether the arguments are sufficiently informative.
2. Publish 3. The two branches can evaluate on the same immutable snapshot. The left contribution arrives first.
3. The sum may run with left = 4 and right still unknown. Ordinary addition cannot yet contribute a number. Other propagators may derive useful partial information in the same circumstances.
4. Suppose right becomes 6 while the sum is still running. Record the new wakeup even if the sum already has a worker. After that worker finishes, run the sum again against the current snapshot. Its contribution is 10.
5. The console interpreter handles committed output. Speculation cannot print.

A task is ready because the network requested its activation. A worker need not spin or poll an empty input. If notifications coalesce before the sum starts, one run may suffice. Intermediate activation counts can differ from FIFO.

## What stays in the network

The [released runner](https://github.com/Semi-0/lain-infrastructure/blob/9d585e9883285851ca9645c052d523d84ad527ed/src/propagators/infra/runner.clj) already separates evaluate-propagator from evaluate-patches. Preserve emitter identity, effect-before-message ordering and the existing scoped routing. The [cell evaluator](https://github.com/Semi-0/lain-infrastructure/blob/9d585e9883285851ca9645c052d523d84ad527ed/src/propagators/infra/cell_evaluator.clj) computes cell-merge, strongest-value, cell-updated? and contradiction handling. Retain refined content even when the strongest value does not change. Use exactly the tasks the evaluator returns. Comparing raw values in the scheduler could suppress a change in support.

The earlier [batch runner](../../../experiments/amb_search/concurrent_runner.clj) uses a caller-supplied access plan to preserve FIFO behavior. Here, sharing an input, reading another task's output or addressing the same destination does not by itself prohibit concurrent pure evaluation.

## Proposed execution protocol

```text
ready tasks → workers reading immutable snapshots → activation results
     ↑                                                   ↓
     └── committed wakeups ← publish network + tasks ← evaluate patches
```

1. **Dispatch.** Keep one runtime execution context per world. Give each task a world identity, propagator identity and physical notification generation. Claim one queued activation per identity at a time. A wakeup during execution advances its requested generation. Atomically finish or requeue according to that generation. Never substitute this counter for logical time, TTMS evidence or a premise.
2. **Evaluate.** Run pure propagators concurrently using evaluate-propagator. Preserve the source snapshot and emitter with each result. Workers return patches. They cannot overwrite the live network with their snapshot.
3. **Publish.** Start with one short commit step per world. Apply the result through evaluate-patches against the current immutable network. Publish the new network, resulting tasks and completion together. This gives a reference implementation with parallel evaluation and serialized publication. Include errors in completion accounting.
4. **Parallelize merge computation.** For pure replayable patches, workers can prepare candidate network transitions concurrently. Compare-and-set the world snapshot and corresponding work record. On contention, reapply valid contributions to the latest state. A single root still serializes successful commits and may waste work on unrelated cells. Measure retries before considering independent cell commits. A per-cell atomic swap alone cannot preserve a consistent reflective snapshot across changes to several cells or edges.
5. **Validate stale results.** A pure contribution can still be obsolete. Rebase without reevaluating only where the contribution stays justified under refinement and the merge tolerates reordering. Otherwise validate the input, topology and evidence revisions or recompute against the new snapshot. Initially use whole-snapshot validation for uncertain operations. Replay unsafe or order-sensitive operations exclusively. Never assume that all generic merges commute.
6. **Install topology.** Keep new bindings, edges, reverse edges, subscriptions and initial wakeups together. A concurrent write must either see the new reader or be visible to its initial activation. Preserve the original application identities and reflective graph. A retried installation cannot leak extra nodes.
7. **Finish.** Account for queued work, active workers, unpublished results, undelivered wakeups and pending effect requests. An empty queue alone is insufficient. A drained network may still await external information. Establishing unsatisfiability also requires complete domain coverage and valid proofs.

The worker pool and queue are physical scheduling machinery. Keep all semantic values, derivations, decisions and learned clauses in inspectable network state. For a first prototype, admit replayable pure computation and keep arbitrary host effects behind the existing interpreter boundary. Preserve ordered events that cannot safely be coalesced.

## Why this matters for DDB

Consider two learners contributing justified exclusions A ∧ B and B ∧ C. They can compute at the same time. A solver-local cell can retain both contributions when their evidence is valid in that world. A choice propagator subscribed to that cell sees the refined information. A change to a premise or temporal input must be handled by the truth-maintenance semantics. Permanently unioning bare labels would be unsound. A conflicting pair does not establish that either decision alone is bad.

This is a proposed use of the runner. Alpha.3's existing search continuation still coordinates decisions. Parallel execution of independent arithmetic propagators alone does not turn it into autonomous DDB.

## What would establish that it works?

- Compare sequential FIFO, deterministic forced interleavings and actual 2/4-worker runs. Use barriers to prove overlap. Include the late reading above, both arrival orders, a notification during completion, duplicate delivery, two writers to one cell and a write racing a new subscription.
- Check cell contents and strongest values, supporting premises, contradictions, TTMS revisions, reflected topology, late binding, effect counts and pending work. Test noncommutative extensions on the ordered path. Verify that snapshots retained by sibling worlds never change.
- Then test autonomous choices with delayed and duplicated nogoods, simultaneous withdrawals, pending inputs and a late valid alternative. Check answers against exhaustive enumeration. Track repeated assignments, oscillation, starvation, unnecessary withdrawals, stale proofs and time to a stable answer. Compare declaration order, uniform choice, both Bayesian policies and directional repair under matched schedules.
- Measure elapsed time, total worker and coordinator CPU, cumulative allocated bytes, activations, replays, commit retries and queue depth. Compare identical workloads. A faster run that loses a wakeup or publishes an invalid explanation fails.

See [the prior concurrency probes](../2027-01-01-ddb-asynchronous-blockers.md) and [the sequential policy controls](../ddb-cold/README.md).

## Executable experiment A · an advance network as a message

[advance.lain](advance.lain) owns the scheduling decision. [work.lain](work.lain) is the pure late-input graph. [drain.lain](drain.lain) repeatedly applies a step network as a first-class argument inside a disposable JVM editor session. Inspect `answer` for the result. The host snapshots the compiled graph before installing the runner, so the workers never try to schedule their own controller.

[controller.lain](controller.lain) exercises the same advance definition with the released TTMS library in a second session. The research editor uses an older compiler and lacks this library. Both sessions operate on copies of the same prepared editor graph through [session.clj](session.clj). No running editor pane is changed. The host supplies the thread pool, immutable snapshot access, activation and patch primitives. It also supplies test inputs and checks results.

From the research checkout with Java 21, Clojure CLI and the unpacked alpha.3 package, run

```bash
P=/absolute/path/to/alpha3/package propagators/doc/concurrent-runner/run
```

The runner files require this experiment's session bindings. They cannot be run independently with plain lain run. The separate [fan-in example](fan-in.lain) works with the released CLI.

After loading the controller, the test sends ordinary Lain forms like these, one submission per line.

```lain
(ttms:send incoming 1 advance)

(ttms:send incoming 1 advance)

(ttms:send incoming 2 advance)
```

Revision 1 computes two activation results on a common snapshot. Repeating revision 1 leaves the state unchanged. Revision 2 publishes the first result through the original patch evaluator. Publication also merges the evaluator's returned tasks into the remaining queue. The selected batch was already removed from that queue, allowing fresh wakeups to survive. No readiness test examines cell values.

Observed locally on the editor backend and alpha.3 library classpath

```text
Editor answer 10
TTMS answer 10 steps 15 batches 5
```

The test checks equality of both completed immutable networks with a FIFO run, including their topology. An extra step after draining leaves the snapshot unchanged. A countdown latch requires two worker jobs to overlap before they evaluate a pair. It provides no evidence of throughput gains. The 100-step assertion is a test timeout for this fixture.

This is a synchronized two-worker batch experiment. Results are published individually in queue order. Publication does not overlap activation. Only use this with the supplied pure arithmetic graph. The adapter has no stale-read validation, effect isolation for arbitrary user programs, concurrent topology protocol or independent worker completion tracking. The TTMS driver sends the next revision after the previous submission settles. Bursty concurrent delivery, shared-cell races and autonomous DDB remain untested.

## Hosted Lain model of the propagator runner constructor

Start with [network-iterator.lain](network-iterator.lain) for the design discussion. It runs in the hosted research editor with its ordinary bindings and needs no thread pool or session extension. It describes the [existing iterator contract](../../runner_constructor.clj) in Lain. The Clojure constructor takes a task policy and two evaluators. The model passes the three policy operations separately, passes the network and queue as two arguments and represents callbacks as networks. The driver owns repetition. One call to advance ends in done, fail or continue.

The proposed change is to admit up to two tasks as a wave. Both read one immutable network. Each returns a patch network that can publish against the latest state. The patch evaluator threads that state through the patches and collects new work. Only the cell's behavior chooses a stronger bound and emits neighbor tasks. The driver can observe an empty queue only after the wave has joined.

The graph is a small functional model. The queue contains callable propagators instead of IDs. The input is 3, the initial lower bound is 0, and a downstream propagator squares the bound. Applying 4 then 6 schedules two square activations. Applying 6 then 4 schedules only one. Both yielded 36 in the hosted editor. The list queue intentionally exposes duplicate notifications. The real FIFO policy deduplicates them.

For the other checks evaluate the definitions through failed, then [iterator-checks.lain](iterator-checks.lain). The hosted editor returned 0 for stopped, "rejected" for rejected and 16 for single. These check completion, patch failure and a one-element wave. The example uses explicit joins and ordered publication. It does not simulate arbitrary in-flight deliveries, evaluate general TTMS merges or prove that every propagator may safely publish stale results.
