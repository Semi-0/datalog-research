# Compare two checkouts

Use trusted checkouts of the embedded Lain compiler and runtime with Java 21,
Python 3.10+ and the Heuristic world-search driver. The verified driver
revision is 5231c03. The host needs enough memory for concurrent JVMs.
The runner never commits, pushes or merges. It runs code from both trees.
Raw records stay in a unique directory outside them. Review logs before sharing.

## Setup

Set the driver directory containing search/adapter.clj and the classpath
for the test alias. Use the same dependencies on both sides. Source roots
in the classpath must be relative to each checkout. Rebuild the classpath
after dependency changes. Local defaults can be saved as plain text in
~/.config/lain-perf/driver and ~/.config/lain-perf/classpath.

```bash
export LAIN_DRIVER="$heuristic/experiments/world-search"
export LAIN_CLASSPATH="$(cd "$baseline" && clojure -Spath -A:test)"
export PATH="$HOME/.codex/skills/lain-performance-research/scripts:$PATH"
lain-perf "$baseline" "$candidate"
lain-perf "$baseline" "$candidate" --full --jobs 2
```

A checkout of this skill can run scripts/lain-perf directly. Each job can
use a 5 GiB heap. On a dedicated large machine, increase --jobs to run more
production test groups concurrently. Timed trials run after the checks.
Use --out with a new directory for a permanent record.

## Evidence

Both modes check the eight finite and hypothetical search fixtures, compare
selected trace fields event by event, exercise sibling writes and lexical
inspection, run seven focused suites, capture exclusive allocation ledgers,
and measure six workloads. The negative control intentionally removes
reverse adjacency. Full mode also compares production namespaces, rejects
changed failure signatures and lower passing counts, and tests the saved
first-triple decision tree. A non-green baseline remains non-green.

Read the revision and dirty flags in manifest.json, then the comparison
in report.md. Review performance independently. An increase may be noise
or a regression. The CSV files contain individual-arm medians and the
median of paired changes. The two order columns show JVM variability.
The ledger measures thread allocation during a prepared solve. It omits
startup and does not measure live heap. See [the probes](deterministic-tools.md)
for additional diagnosis. Production line totals cover propagators/**/*.clj.
Inspect other production roots separately if modified. A nonzero exit
requires inspection of the stage log and stderr. Re-run failed comparisons
in a new directory after correcting the cause.
