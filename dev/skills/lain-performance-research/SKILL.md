---
name: lain-performance-research
description: Investigate allocation, CPU, topology growth and regressions in Lain's propagator compiler, runtime and world-search DDB. Use for deterministic Lain analysis tools, matched benchmarks, isolated optimization experiments and evidence-based landing decisions.
---

# Lain performance research

Start by locating the active compiler, embedded runtime, Heuristic driver and release pins. Check each working tree and the loaded classpath. Historical compilers and sibling worktrees can silently change the system being measured. Preserve the user's current scope for changes, including any frozen layers.

## Run the comparison first

For the supported embedded compiler and Heuristic driver, **run** [lain-perf](scripts/lain-perf) for each screening comparison and use its full mode before accepting a combined change. Read the [setup, measurements and report format](references/runner.md). Use repository-relative or absolute paths to two separate worktrees. Keep every run in its own output directory.

```bash
lain-perf "$baseline" "$candidate"
lain-perf "$baseline" "$candidate" --full
```

Read report.md, manifest.json, ledger.txt and the raw failures. A successful command means that the comparison ran and semantic checks matched. Require a separate performance and production-line decision. Use the existing probes to explain a result. Extend the runner for recurring measurements instead of generating another temporary harness. If the driver or layout differs, adapt and test its adapter before relying on the comparison.

## Establish the question

- Name the exact program, strategy, stopping rule, expected witness, measurement boundary and revision of every component. Reproduce the baseline. Separate prepared-cursor execution from compilation, startup and question construction.
- Preserve the computational contract. Keep search policy in Lain when required. Check ordinary compound objects, situation identity, branch isolation, bidirectional flow, late binding and reflective reads **and writes**. Distinguish TTMS time and support from distributed premise retraction. Preserve meaningful intermediate topology and globally unique identities.
- For an intentional semantic migration, update readers and tests to exercise the replacement. Demonstrate the new behavior with a witness. Avoid adding compatibility state solely to satisfy obsolete assertions.

## Explain the cost

1. Compare equivalent direct-builder and compiler expressions. Count physical installations, distinct IDs, settled nodes, internal synchronizers, evaluations and emitted effects separately.
2. Measure cumulative allocation, retained bytes, elapsed time and thread CPU separately. For a call tree, show inclusive costs to locate expensive paths and exclusive costs to partition the total. Count nested bytes once. Verify answers with instrumentation on and off.
3. Split expensive groups by actual operation, including unnamed closures. Separate empty wakeups from productive returns and first-time construction from repeated installation. Check application identity within each world before assuming reuse is safe.
4. Predict the whole-workload impact from measured counts times per-operation savings. State assumptions and units. Treat projections as hypotheses until measured end to end.

## Investigate the largest remaining cost

1. Rank exclusive costs and map the largest one back to the responsible Lain expression. Split fixed construction from per-invocation work by varying problem size. Repeat within the dominant group until you can name the operation, input shape and frequency. Confirm attribution with a controlled intervention on the same question. Keep fresh and reused questions separate.
2. When removing an intermediate structure breaks reflection, identify exactly which accessor lost which facts and at what instant. Inspect pending declarations and existing indexes before adding storage. Derive a read-only view from authoritative facts when possible. Use an independently materialized snapshot as the oracle. See [the application witness](references/derived-reflection.md).
3. When the user requests parallel verification, dispatch independent hypotheses on separate branches from the same commit. Give each agent a measurable prediction, disproof condition, semantic witnesses and a matched benchmark. Reserve separate resources. Have one investigator try to falsify the optimization with counterexamples. Collect raw evidence before combining changes.
4. Retest the combined version against the original baseline. Re-profile the largest remaining cost after each accepted change. Keep a negative result when a faster shortcut loses observability, shifts work outside the timer or violates the production line budget.

## Turn recurring questions into deterministic tools

When an investigation needs repeated manual inference, extract the smallest reusable measurement and a falsifiable rule. Use Lain reflection for live application identity, neighbor traversal and bindings. Snapshots omit discarded installations and allocation traffic. For those, instrument only the observation boundary in an isolated host process. Keep inputs, outputs and the attribution boundary explicit.

- Freeze an EDN event stream with a schema, revisions, workload and outcome. Preserve identity relationships using trace-local keys. Never infer identity from display text. Pin the analyzer separately from the measured code.
- Express repeatable decisions as executable Lain networks. Use the host for counters, serialization and data preparation. Treat an LLM as a source of hypotheses and explanations. Replay must work offline with no model or external provider.
- Compare two independent replays byte for byte. Test a mismatched fixture and an alternate decision branch. Distinguish deterministic replay from live CPU and allocation samples. Never equate repeated callbacks with redundant computation.
- For finite World DDB research, start with the [upstream research launcher](references/deterministic-tools.md#solve-a-research-question-and-compare-strategies). For inter-worker learning, run the [two-process replay](references/deterministic-tools.md#share-learned-facts-between-two-local-jvms) and report the matched control and single-worker cost.
- For the four-choice DDB callback investigation use [capture and replay](references/deterministic-tools.md) and [the Lain rules](scripts/analyze.lain). Extend the schema or add a new observer when the question changes. Verify it against an independently known answer before using it for decisions.
- For whole-solve costs use the [allocation and live heap probes](references/deterministic-tools.md#whole-solve-allocation-and-live-heap). Reconcile exclusive bytes and check call ranges before attributing cost to duplicate writes.
- For topology changes, [test the constructed representation](references/deterministic-tools.md#test-a-post-construction-representation) against equally prepared plans. Check raw reflection, child replacement and conversion cost.
- For cross-question reuse, [run the shared declaration probe](references/runner.md#replay-declarations-on-fresh-roots). Test a changed lexical address with the same value and verify actual hits, installation counts and cumulative break-even over fresh questions.
- For high setup costs, [trace construction](references/deterministic-tools.md#locate-construction-costs) by reflected continuation, compiler view, and domain size. Separate first solve from identical-root reuse.

## Test and decide

- Write one falsifiable prediction per change. Use isolated worktrees from a common baseline. When parallel work is requested, assign independent branches and collect results with the same driver. Keep timed comparisons off contended cores where possible.
- Run warmed interleaved pairs in fresh JVMs, reverse order, and report variability. Compare builder, compiled arithmetic, closure application, four-choice DDB, and a larger search when relevant. Recheck a combined candidate against the same baseline. Inspect [the worked example](references/lain-ddb.md) for measurements and interpretation.
- Compare answers, branch skips, tells, recoveries, trace or tree, contradictions, dependency provenance, late declarations, sibling captures and snapshot independence. Test numerical, unsatisfiable and chained hypothetical cases. Check editor observation for accidental evaluation. Run affected suites and full baseline comparison before recommending production integration. Compare failure identities as well as counts.
- Record production line delta separately from tests and docs. Apply the user's acceptance criteria. Reject gains that move costs elsewhere, regress unrelated behavior, or lose required semantics. Keep negative results and identify the next discriminating experiment.
- Report evidence, uncertainty, status, and exact branch. A local commit, a verified remote ref, a merged branch and hosted CI are distinct milestones. Push only authorized work. For autonomous runs, continue the next evidence-backed experiment within scope, checkpoint progress, and stop at the agreed goal or a concrete blocker.

For matched Lain speed logs, run `python3 scripts/paired.py baseline1 candidate1 baseline2 candidate2`. Supply the baseline first in each pair regardless of execution order. The script checks measurement rows. Independently verify revisions, driver, answers, sample completeness and order.

## Save accepted work

Keep independent hypotheses on separate local branches. For an authorized branch push, review the complete outgoing diff and history, check the author identity, scan for secrets and private workstation information, commit the tested source, regression tests and findings, then push the accepted research branch. Verify the remote SHA and inspect any hosted checks. Avoid force pushes, merges into main and release publication without explicit authorization. Do not publish discarded prototypes, raw private logs or local configuration. For ongoing Lain research, honor standing branch-push authorization in the current conversation. The skill alone never grants authorization.
