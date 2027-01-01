# Does learning during a cold search help?

**Keep alpha.3's ordering.** Directional repair saved one child world across the entire first-answer suite. CPU was essentially unchanged. Neither Bayesian policy improved the mean child count over initially identical random ordering. This extends the [cross-question experiment](../2027-01-01-ddb-choice-bias.md) with no historical advice.

## Measurements

Mean of nine scored suite totals per arm on Linux ARM64. Each total adds one fresh solve per snapshot. CPU is current-thread milliseconds and MB is cumulative allocated bytes divided by 1,000,000. These numbers exclude compilation, query discovery, output publication, GC threads and JVM startup. They cannot establish retained heap size or parallel speedup.

| Ordering | First CPU ms | MB | Children | All CPU ms | MB | Children |
|---|---:|---:|---:|---:|---:|---:|
| alpha.3 |2772.5|4060.3|170|4106.9|6010.5|380|
| Uniform random on alpha.3 |2815.5|4097.1|172.67|4139.7|6029.7|380|
| Individual Bayes |2808.1|4089.0|172.67|4145.3|6030.6|380|
| Conditional Bayes |2808.8|4093.1|172.67|4146.2|6030.6|380|
| Directional repair |2774.8|4058.0|169|4137.1|6030.4|380|

[Per-case results](comparison.csv) include recoveries, structural or learned skips and median costs. Worlds count actual child tells, excluding the root and pruned proposals. First stops at a witness or exhaustion, including pending cases. All checks every answer with multiplicity and pending paths. Among 35 fixtures there are eight historical finite predicates, 14 additional numerical and hypothetical controls and 13 live scenarios. Two initial stages have no question. The other 48 snapshots cover recursive, partial, missing, nested, shared, independent, chained, multi-observation and collaborative hypotheses. Live inputs are replayed up to each stage. The solver gets nil prior every time, including on later stages. This isolates within-search learning. It does not measure reuse between updates, distributed workers, or the cost of building the network.

### What changed during search

The diagnostic adapter reranks the untried values immediately before each Lain ddb:propose. Its evidence comes from that continuation's conflicts, learned clauses and answers. It checks permutation equality. Only the released solver can prune, build a world or validate a witness. Stock has no wrapper. Other timings include the hook, copying named evidence and assertions. Small timing differences are inconclusive. The random arm uses independent uniform Beta(1,1) draws without replacement and the same deterministic seed per frame as the Bayesian arms. Directional repair starts in declaration order. All arms retain normal structural inference and hard nogood learning.

- Individual ranking penalizes each member of a failed conjunction. Against random it used fewer children in 16 of 432 first-answer pairs, more in 12 and equal counts in 404. The net saving was zero. In the agent's 4096-seed control, penalizing x=1 together with y=1 reduced the frequency of trying y=1 first from 2060 to 1266 even after x changed to 2. That can suppress the only solution of x+y=3.
- Conditional ranking penalizes a member only if all other literals match. In the finite control all 42 penalized candidates were already logically blocked. None of the 294 eligible candidates received a penalty. A hard exclusion can already stop a proposal before a child is made. All 432 first-answer child counts tied random, even though skip counts sometimes changed.
- Directional repair uses a recent conflicting path as an anchor. It kept the same first witnesses as stock. It reduced the opaque chain from 14 to 11 children and sum5 from 8 to 6. It increased multiple from 10 to 14 because it tried b=2 before the necessary b=1 after moving to a=2. The remaining 45 snapshots tied. On the ordinary arithmetic hypo-net chain all arms built three children with zero recoveries.
- Full enumeration tied on child counts in every paired comparison. Discovery order can change. Across 432 first-answer trials per arm, the randomized policies returned a different valid first witness in 130. The checks include answer paths, winning premises, soundness of learned clauses against known answers and unchanged reflected application topology on the input state. They do not prove trace equivalence or correctness on arbitrary programs.

### Original AMB control

The archived TTMS premise-retraction enumerator takes a single shared three-port domain. We shuffle that domain once per trial before preparation. Subsequent withdrawals follow its existing deterministic policy. It has no child worlds. Only the eight three-input predicates support this matched exhaustive comparison. The older boolean formulas use and/or where alpha.3 uses data:pick with equivalent finite truth tables. AMB ran separately on an older evaluator. Different implementations and timing boundaries preclude attributing the difference entirely to ordering.

| Eight predicates, all answers | CPU ms | MB | Children |
|---|---:|---:|---:|
| Shuffled-domain AMB |2682.4|4346.6|—|
| alpha.3 |976.2|1473.7|134|
| Uniform random on alpha.3 |990.5|1482.9|134|
| Individual |990.6|1483.4|134|
| Conditional |990.8|1483.4|134|
| Directional |986.9|1482.2|134|

## Reproduce

Run python3 summarize.py here to validate record counts and regenerate the CSV. Raw job files contain case, stage, all?, mode, round, bytes, CPU ns, tells, recoveries, skips, intercepted proposals, proposals with multiple options after evidence, original answer order flag and tree hash. Stock bypasses instrumentation. AMB rows contain predicate, round, bytes, CPU ns, logical clauses and domain. Rounds 0, 4 and 8 are excluded across both harnesses. The three release JVMs each warm up for one suite and measure three. The AMB JVM runs all 12 rounds sequentially. Fixture order alternates and alpha.3 arm order rotates.

For fresh measurements use a copy of this folder. Set P to the unpacked Linux ARM64 v0.1.0-alpha.3 package, LAB to research/hypothetical-computation in [lain-lang at 9b72528](https://github.com/Semi-0/lain-lang/tree/9b725285671ef21a1883b6e22e319c8d46e28b5f/research/hypothetical-computation) and ROOT to a directory with three runtime checkouts. Use absolute paths and export these variables. The archived lab supplies fixtures only.

| Checkout under ROOT | Revision and agent tests |
|---|---|
| lain-ddb-probability-alpha3 | [0257006](https://github.com/Semi-0/lain-runtime-clojure/tree/0257006/dev/bias) |
| lain-ddb-priority-alpha3 | [e2d9a85](https://github.com/Semi-0/lain-runtime-clojure/tree/e2d9a85/dev/bias) |
| lain-ddb-repair-alpha3 | [20c07f7](https://github.com/Semi-0/lain-runtime-clojure/tree/20c07f7/dev/bias) |

Run the following on suitable disjoint CPU pairs. The run script renames policy namespaces in a temporary directory to load them together.

```bash
taskset -c 5,15 bash run 0 4 >job0.edn &
taskset -c 6,16 bash run 4 8 >job1.edn &
taskset -c 7,17 bash run 8 12 >job2.edn &
wait
```

For the separate AMB replay set DRIVER to experiments/world-search at heuristic c5df62b and ARCHIVE to datalog-research 809c8ac. Use Java 21.

```bash
here=$PWD
(cd "$ARCHIVE" && taskset -c 5,15 java -XX:ActiveProcessorCount=2 -Xms512m -Xmx4g \
  -cp "$DRIVER:$(clojure -Spath -A:test)" clojure.main "$here/amb.clj") >amb.edn
python3 summarize.py
```
