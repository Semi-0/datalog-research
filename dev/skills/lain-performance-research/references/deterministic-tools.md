# Deterministic analysis in Lain

Use this tool to ask whether most bytes among productive flat-GUR callbacks come from distinct compiled applications or callbacks sharing a key. This is a narrow diagnosis. A key may be shared across worlds. A repeat is a reason to inspect identity and state, never permission to suppress an activation.

## Replay the example without running search

Use the embedded compiler checkout as the working directory. Java 21 and the compiler classpath are needed. The original analyzer snapshot is available as `fc51375`. Use a fixed analyzer for both inputs.

```bash
cd "$baseline"
skill="$HOME/.codex/skills/lain-performance-research"
export LAIN_CP="${LAIN_CLASSPATH:-$(clojure -Spath -A:test)}"
java -Xmx4g -XX:ActiveProcessorCount=2 -cp "$LAIN_CP" clojure.main \
  "$skill/scripts/replay.clj" "$skill/fixtures/qualified.facts.edn" "$skill/fixtures/fusion.facts.edn"
bash "$skill/scripts/check-replay.sh"
```

Elsewhere, resolve the equivalent classpath in the compiler checkout, for example with `export LAIN_CP="$(clojure -Spath -A:test)"` if its dependencies and aliases are available. Keep the analyzer checkout fixed for both inputs.

[The replay adapter](../scripts/replay.clj) validates the schema, checks matched pairs and aggregates counts, distinct IDs and byte sums by callable kind. [Lain networks](../scripts/analyze.lain) compute repeated returns, totals, dominant category, saved bytes and which hypothesis to test next. Ties for largest cost favor closures, then operators. The closure-specific recommendation requires closures to exceed the other two categories combined. The analyzer sees only numeric arguments. Replay runs outside the profiled graph.

[The expected output](../fixtures/expected.edn) is a stream of three EDN forms. The check script compares two fresh JVMs against that output, rejects an altered workload and checks an alternate branch with a known 106-byte synthetic trace.

## Capture another revision

Run each capture in a fresh, isolated JVM at the compiler checkout under test. The probe temporarily redefines a private constructor. Do not attach it to a shared editor or live user session. Set a new path outside the checkout for each output.

```bash
driver="$LAIN_DRIVER"
out=$(mktemp)
java -Xmx4g -XX:ActiveProcessorCount=2 -cp "$driver:$LAIN_CP" clojure.main \
  "$skill/scripts/capture-ddb.clj" >"$out" && echo "$out"
```

[Capture](../scripts/capture-ddb.clj) uses a prepared four-choice cursor. It verifies the 50-step answer and the final machine against an uninstrumented run. It records the last of three instrumented solves after warmup. Rows are `[callable-kind trace-local-application-id inclusive-thread-bytes]`. The flat application key comes from the live network. IDs are assigned in first-observed order and have meaning only within a trace. Exclude empty callbacks, work outside the constructor hook, setup and final graph size from this interpretation. These callbacks return effects before downstream scheduling in this fixture. Check nesting before adding measurements on another workload.

The pair comparator checks revisions for cleanliness and matches driver, JVM version, answer, workload and boundary. It assumes the checkout supplied the loaded compiler. Verify classpath and heap yourself. A fresh capture can vary due to compilation, allocation and scheduling. Use the paired performance harness for speed or savings claims. Replay is deterministic for fixed artifacts, rules and analyzer revision.

To extend the tool, first write one tiny witness whose answer is known. Capture missing observations at their source. Keep ordering and separate world identity if comparing distinct worlds. Add Lain logic, a counterexample and an expected report, then run against real traces in a separate process. Version the schema if the meaning of an event changes.

## Whole-solve allocation and live heap

From the compiler checkout, use Java 21 and the matching world-search driver.
The local reference pair is appfull 5669fc5 and driver 5231c03. Run in
isolated JVMs. The ledger wraps process-wide Vars and counts the owner
thread. The heap probe forces full GC and is unsuitable for timing.

```bash
cd "$candidate"
skill="$HOME/.codex/skills/lain-performance-research"
driver="$LAIN_DRIVER"
export PATH="$HOME/.local/opt/java21/bin:$PATH"
cp_lain="$driver:${LAIN_CLASSPATH:-$(clojure -Spath -A:test)}"
java -Xms512m -Xmx4g -XX:ActiveProcessorCount=2 -cp "$cp_lain" clojure.main "$skill/scripts/ddb-ledger.clj" > /tmp/solve.edn
java -cp "$cp_lain" clojure.main "$skill/scripts/read-ledger.clj" "$skill/fixtures/appfull.ledger.edn" /tmp/solve.edn
java -Xms512m -Xmx4g -XX:ActiveProcessorCount=2 -cp "$cp_lain" clojure.main "$skill/scripts/ddb-live.clj"
```

The ledger checks the answer and 50 steps. Exclusive bytes include
uninstrumented descendants. The sum must equal the traced allocation.
The range column records min and max calls in seven trials. Capture
varies with the JVM and scheduling. Replay of a frozen file is deterministic.
Check the graph buckets before blaming no-op writes. The heap script
advances 8 then 16 cursors sharing the same prepared root. It estimates
incremental live heap at step boundaries and excludes the shared root.
GC noise and sampling between steps limit precision. The last released
estimate uses held minus post-release heap. Avoid inferring peak RSS.

## Locate construction costs

With the same JVM, working directory and classpath as the ledger, run each
observer separately. These probes are research tools for the prepared
finite domain fixture. They use private Vars at 5669fc5 and driver 5231c03.

```bash
for probe in ddb-plans ddb-construction ddb-scale ddb-warm; do
  java -Xms512m -Xmx4g -XX:ActiveProcessorCount=2 -cp "$cp_lain" clojure.main "$skill/scripts/$probe.clj"
done
```

- ddb-plans reports plan index, reflected symbol aliases, calls, preparation
  bytes and invocation bytes. It checks full machine equality and stable
  counts across seven samples. Select the median by total allocation.
- ddb-construction records physical installs, IDs, temporary compiler views,
  ordered ports and graph versions. Plan numbers are local to the solve.
  Confirm the alias and body before comparing runs. The graph replay uses
  precomputed nodes, excluding wiring. The ID replay checks generated values
  against production for all captured keys. The allocation model uses a 128-character initial buffer as in c4c80be. Its columns are key formatting,
  text conversion or fallback, UTF-8 bytes, UUID creation, record wrapping,
  payload length and fallback count. The last two columns are diagnostics.
  Capture keeps intermediate graphs alive. Never use it to measure live heap.
- ddb-scale changes the number of ordered alternatives, always requiring
  the final value. The first four-choice measurement primes the JVM.
  Distinguish the fixed cost of reached continuations from the slope per
  additional rejected option. Check installation counts separately.
- ddb-warm measures reuse on the identical immutable cursor root. This
  diagnostic holds the finished plans outside the solve. It omits their
  original construction and changes their lifetime. It says nothing about
  fresh questions, late redefinition or the safety of a persistent cache.

## Test a post-construction representation

Use the construction probe before proposing a deletion. Its view rows
distinguish physical installer returns, distinct entries selected by the
runner, distinct callbacks actually called, and total events. A wrapper
may call a callback that was never selected directly. Untracked evaluations
have no matching installer return in the observation window. A zero count
on this run cannot establish that an edge is dead under later writes.

Run [ddb-compact](../scripts/ddb-compact.clj) from the compiler checkout
in the isolated JVM used above. Keep ddb-bank.clj beside the script.

```bash
java -Xms512m -Xmx4g -XX:ActiveProcessorCount=2 -cp "$cp_lain" clojure.main "$skill/scripts/ddb-compact.clj"
```

Compare plain and packed with the same 14 prepared plans. Fresh includes
plan construction. Compact and expand separately measure a whole bank.
The fact rows are in-process and retain opaque activations. The probe
checks reconstructed values, two semantic trace projections, the machine,
and a deliberately stale graph-only read after a child replaces an
activation. A stale result rules out graph-only dispatch in live networks.
Never use the experimental iterator in production. No global installation
or compiler modification is needed. Heap estimates use forced GC after
timing, with independently constructed banks sharing one cursor root.
Use the larger batch and repeat in fresh JVMs. Report variability.

## Test structural facts and nogood learning

Use the whole-solve classpath above with the embedded checkout at 30f72d5
and driver 5231c03. Run each command in its own JVM. The world probe
temporarily replaces process-wide Vars. Keep these probes out of live sessions.

```bash
run_probe() {
  java -Xms512m -Xmx3g -XX:ActiveProcessorCount=2 -cp "$cp_lain" clojure.main "$skill/scripts/$1.clj" "${@:2}"
}
run_probe ddb-nogoods
run_probe ddb-ledger chain > /tmp/chain.edn
run_probe read-ledger /tmp/chain.edn
run_probe ddb-world verify a b c d shape
run_probe ddb-world bench a b c d
run_probe ddb-world bench lf
run_probe ddb-world index
run_probe ddb-world seek
```

The nogood probe checks cold, online and replayed search. Compare both
orders and charge reduction to the experimental arm. Each cost pair gives
thread allocation in bytes and CPU in ns. A smaller logical rule table
does not measure live heap. Require coverage of the original finite domain,
the same root and valid evidence. A branch limit cannot establish exhaustion.

The ledger defaults to 50 steps and answer 4. Use chain for the 178-step
hypothesis question and deeper TTMS attribution. Read exclusive rows before
following nested costs. The world probe accepts a (compound slots), b
(inherited assignments), c (postings) or lf (Leapfrog), d (candidate reuse)
and shape (TTMS slot schema). Bench reports stock then candidate and paired
wins. Index and seek report cold then warm costs. Verify checks eight
questions. Use check instead of verify to also run seven suites. Run it
with no arms first and compare failure signatures. At the reference pair,
four existing TTMS assertions fail and check exits nonzero. Record those
failures. Only use the full comparison runner to evaluate production changes.

## Regress a finite goal before the first child

Use the same Java 21 classpath and run_probe function as the structural
facts probe. Use embedded checkout 422709e with driver 5231c03. The
adapter loads ddb-regress.lain next to ddb-regress.clj.

```bash
run_probe ddb-regress verify
run_probe ddb-regress normal
run_probe ddb-regress reverse
```

Each invocation checks five questions. The two measured runs rotate
solver order in opposite directions in fresh JVMs. Compare nil (stock),
singles (single-choice exclusions) and pairs (also forbid unsupported
neighboring decisions). Cost vectors contain allocated bytes and thread
CPU nanoseconds. The first rule derivation and query setup are separate.
Both accelerated arms pay for building the finite relation and running
the backward Lain fold on every timed solve. Neither reuses a previous
question's rules. Keep the source, fresh cursor and stock library together.
Do not install these rules in a live session. They carry no external
support and cannot survive changes to the question or its definitions.

## Regress numerical goals from application topology

Use the same Java 21 classpath and run_probe function as the structural
facts probe, embedded base ff76f76 and driver 5231c03. Run in separate
processes. The repair experiment temporarily replaces the AMB decision
function in its own JVM.

```bash
run_probe ddb-numeric verify
run_probe ddb-numeric datalog
run_probe ddb-numeric premises
run_probe ddb-numeric repair
run_probe ddb-numeric normal first
run_probe ddb-numeric reverse first
run_probe ddb-numeric normal
run_probe ddb-numeric reverse
run_probe ddb-regress verify
```

Check the first-answer and exhaustive runs separately. The former sets the
existing cursor test flag. Both include topology inspection and the backward
network in timed trials. The table comes from the current question only.
The AMB adapter maps values to indices using declared source order for the
same six fixtures. Never transplant such a table between arbitrary networks.
Inspect two-port counts. The paired arm includes an experimental recovery
for a stuck one-port strategy. A correct answer with that recovery says
nothing about the unmodified strategy's ability to consume pairs.

For new networks first verify operator identity, ordered arguments,
repeated ports, typed domains, source versions and goal ownership. Check
that an unsupported application can fall back to ordinary execution.
Compare observations of surviving children and validate every exclusion
against valid answers. Distinguish TTMS evidence, the AMB withdrawal
protocol and distributed premise management in hypothesis networks.

## Verify upstream choices

Use the Java 21 classpath and run_probe function above with World driver
5231c03. Allow room for the coordinator and two additional worker JVMs.
Keep ddb-upstream.clj, ddb-upstream.lain and ddb-amb.clj beside the driver
script. Run from the compiler checkout in a fresh process.

```bash
run_probe ddb-numeric datalog
run_probe ddb-numeric upstream
```

The children vector gives stock, shared exclusions, per-input exclusions
and the two branch counts. Compare both independent replays after removing
process IDs. Check the first-round counterexample, rejected invalid replies,
whole-table support, retained observations, ordered answers, and AMB
two-port interventions. The two workers share one host and exchange EDN
over pipes. Count duplicated branch work before considering speed claims.

## Solve a research question and compare strategies

Use the Java 21 classpath and run_probe helper above with World driver
b4dcdd0c0aa12dd9325a5e52f77e3e66d91b8f3f. The [research launcher](../scripts/ddb-default.clj) places structural
exclusions at upstream choices when it can derive them. Otherwise it keeps
ordinary World search. Pass a file containing one supported World question.
With no arguments it solves both Pythagorean triples. This entry point
leaves the installed language runtime unchanged.

```bash
run_probe ddb-default
run_probe ddb-default "$LAIN_DRIVER/examples/solve-cell.lain"
run_probe ddb-default "$LAIN_DRIVER/examples/open.lain"
run_probe ddb-default verify
run_probe ddb-default normal 9
run_probe ddb-default reverse 9
run_probe ddb-default first-control
```

Compare ordered answers, reflective observations, exact coverage by
static and learned exclusions and the opaque controls. Use the same
stopping rule for comparisons with AMB. Only compare common questions.
Costs include rule derivation per solve from a prepared cursor.

## Test local choices in a live stream

Use the [local choice experiment](../../../../propagators/doc/2026-12-31-ddb-local.md)
with World driver `3f3af141dd9774f1c3e3b67cb5c38fb09302b3f8` and the
research scripts from this branch. Run the evidence checks before
measuring. Compare the same live stream with inverse checks off and on.
Keep finite numeric replay separate because it omits empty revisions
and live receipt publication.

```bash
skill="$PWD/dev/skills/lain-performance-research"
run_probe ddb-default local check
run_probe ddb-default local bench normal 5
run_probe ddb-default local bench reverse 5
run_probe ddb-default local replay normal
run_probe ddb-default local replay reverse
```

For [adaptive inverse propagation](../../../../propagators/doc/2026-12-31-ddb-adaptive.md)
use the same pinned driver. The three modes rotate in both orders.
Choose a multiple of three trials to balance positions. Verify the
partial-coverage case as well as the fully pruned and nested chains.

```bash
run_probe ddb-default local adaptive "$skill/scripts/local-partial.lain"
run_probe ddb-default local bench normal 6
run_probe ddb-default local bench reverse 6
```

## Extend the hypothesis domain incrementally

Use the same pinned driver and launcher. From the experiment checkout,
set `skill="$PWD/dev/skills/lain-performance-research"` for the helper
above. The [incremental experiment](../scripts/ddb-incremental.clj)
measures a sequence of offers starting with an unsampled open model.
Run each order in a fresh JVM. These commands exercise fixed arithmetic
fixtures only and leave normal solver requests unchanged.

```bash
run_probe ddb-default incremental verify
run_probe ddb-default incremental normal 5
run_probe ddb-default incremental reverse 5
```

Append a case name to a timed command to limit the run to `first`, `chain`,
`hidden`, `independent` or `earlier`. A sample line gives case, round,
arm, thread bytes, thread CPU ns and elapsed ns. Compare `fresh` with
`delta` to measure the benefit of considering only new combinations.
Compare `delta` with `reuse` to isolate the extra effect of direct learned
nogoods. Each trace row gives tells, recoveries, hits and retained proofs
after one proposal. Verification checks actual TTMS evidence, ordered
answers, the first witness, changed premise versions and exhaustion.
Keep negative controls in place before expanding the eligible language.

## Share learned facts between two local JVMs

The [peer experiment](../scripts/ddb-sharing.clj) uses a prepared static
table in every arm. It compares a single cursor, two concurrent branches
and two staggered networks with and without delivery. Each trial starts
with fresh knowledge. Keep individual timings separate from the launcher
above. Use a fresh directory for the two stdout logs.

```bash
run_probe ddb-sharing verify
run_probe ddb-sharing normal > normal.edn
run_probe ddb-sharing reverse > reverse.edn
run_probe ddb-share-report normal.edn reverse.edn
```

Check both sender orders, duplicate and stale messages, partial exclusions
and the counterexample where local exhaustion would erase another worker's
valid answers. Only compare silent with relay to isolate sharing. A faster
staggered solve does not establish a speedup during concurrent execution.
