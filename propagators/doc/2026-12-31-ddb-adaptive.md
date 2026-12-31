# Let structural facts prune before using an inverse

The [earlier experiment](2026-12-31-ddb-local.md) computed an inverse
for every supported chain. That cost extra work even when the structural
analysis had already isolated the only possible witness. This experiment
asks whether the same live questions can avoid that cost while preserving
the numeric and nested-chain savings.

## How a choice decides

The [adapter](../../dev/skills/lain-performance-research/scripts/ddb-local.clj)
still attaches coordinated World search from `choose` and the constraint.
No example needs an explicit solve. It recomputes coverage from the current
revision, before narrowing the proposal cursor to the latest offer.

1. For a named chain, check whether single-choice exclusions leave at most
   one label per family. If so, skip the inverse entirely. The existing
   proposer still validates the proofs, and the constraint network still
   has to establish the witness. This shortcut can only turn off extra work.
2. With partial coverage, [the Lain guard](../../dev/skills/lain-performance-research/scripts/ddb-adaptive.lain)
   asks whether an existing structural or learned proof matches this
   prefix and candidate in the current Situation. On a hit, the original
   chooser handles the proof. Only a miss reaches the inverse.
3. Without structural rows, use the inverse directly when the final
   family has a recognized additive alternative. The Lain continuation
   observes the named input and result cells in the current World. It
   computes the needed offset there, avoiding an extra permanent
   subtraction wire in every chain. A mismatch covers that one pivot
   under the current prefix and external TTMS evidence. Candidates
   without a recognized offset still require ordinary propagation.
4. The numeric bridge has no structural rows in these workloads. It uses
   the same live addition and inverse demand cells as the earlier trial.

The local guard never turns missing information into a lasting failure.
A new offer can change the coverage decision. The controls include a
late nested definition that supplies a witness after an earlier revision
had none. The hypotheses, original stage cells and their support remain
visible. The inverse for a chain now exists during a choice activation
instead of as a persistent cell in the sampled model.

## Why partial coverage matters

In [the four-stage case](../../dev/skills/lain-performance-research/scripts/local-partial.lain)
the input is 5, and the observed result is 15. The first and third
families can each add 1 or 10. The second can add 80 and later gains
the identity. The fourth can subtract 100 or 1.

Once the identity arrives, a structural proof excludes subtracting 100.
After adding 1 twice, the third stage carries 7. The remaining branch
would have to add 8, so the inverse rejects subtracting 1 before making
a child. Trying 10 at the third stage supplies 16 and the final subtraction
gives 15. This distinguishes partial coverage from a rule that disables
all inverse work as soon as any fact exists.

## Measurements

The three modes share the same question adapter. **Base** runs the current
incremental solver. **Always** uses the earlier inverse. **Adaptive** checks
coverage first. The ordinary chain calls three named networks. The nested
chain changes `(* x 2)` to `(+ (* x 2) 0)` in one alternative, preserving
its value while defeating the existing whole-chain arithmetic analysis.

Each triple reads **base / always / adaptive**. Costs are per-arm medians.

| Live question | Allocated MB | CPU ms | Elapsed ms | Child Worlds |
| --- | ---: | ---: | ---: | ---: |
| Sum | 985.4 / 873.4 / 874.0 | 633.4 / 570.0 / 572.4 | 641.0 / 578.4 / 578.5 | 12 / 8 / 8 |
| Ordinary chain | 930.2 / 958.9 / 930.2 | 595.2 / 613.8 / 593.0 | 603.0 / 620.1 / 604.3 | 9 / 9 / 9 |
| Nested middle | 2360.4 / 2026.8 / 2068.3 | 1503.8 / 1294.4 / 1331.2 | 1537.3 / 1315.5 / 1354.6 | 26 / 19 / 19 |
| Partial coverage | 1531.0 / 1521.2 / 1537.1 | 985.7 / 977.2 / 990.6 | 1005.1 / 995.2 / 1011.1 | 16 / 15 / 15 |

Relative to base, median paired CPU fell 10.1% for the sum and 12.3%
for the nested chain. Allocation fell 11.3% and 12.4%, respectively.
For the ordinary chain, paired CPU moved by −0.8% with a range from
−4.7% to +0.9%. Allocation moved by less than 0.1%. The ordinary
chain looks neutral at this sample size. Its previous extra cost
disappeared in both run orders.

This is a tradeoff. Against always computing the inverse, the adaptive
version saved 3.0% of allocation and 3.6% of CPU on the ordinary chain.
On the nested chain it used 2.0% more allocation and 1.6% more CPU.
On the partial case it avoided one child but cost 0.4% more allocation
and 0.5% more CPU than base. The guard checks the proof before delegating
to the existing chooser, which validates it again. The measurements
include both checks and do not isolate their individual costs.

The [raw samples](2026-12-31-ddb-adaptive.csv) use Linux ARM64, Java 21,
three JVM processors and a 4 GiB maximum heap. Two fresh JVMs rotated the
three modes in opposite orders, each with two warmup rounds and six
measured rounds per workload. Every arm ran first, second and third equally
often. Times cover one fresh live question from parsing through all offers,
sampling, solving, receipt publication and formatting through the first
witness. Shared library preparation, JVM startup, file IO and printing
are outside the timer. MB means one million bytes cumulatively allocated
on the executing thread. These are whole streams and do not measure
retained heap or the cost of one activation.

## Verification and reproduction

The [controls](../../dev/skills/lain-performance-research/scripts/ddb-local-check.clj)
compared answers and status on each revision against fresh replay, then
compared the final console value and timestamped support. All 144 measured
runs reproduced their own untimed traces. The numeric baseline uses the
same experimental domain bridge as the other modes. For timings of the separate
finite numeric solver, see the earlier experiment.

In untimed runs, the observer counted calls to the choice network that
uses the inverse. The ordinary chain went from one call to zero. The
sum used five in each version, and the nested chain used eight. In the
partial case, structural facts covered two of four proposals. The guard
sent exactly the other two to the inverse. One mismatched the required
offset of 8. The other matched −1 and produced the witness
`[one identity ten minus-one]`. An independent proof lookup asserted
that no structurally covered candidate reached the adaptive inverse.

The tests also checked World identity and current TTMS evidence,
inspected the stage cells and their producers, reversed the numeric
order, and tested invalid inputs, unresolved questions and a late
implementation after structural pruning. Standard input stayed open
when the three example files produced their witnesses. The screening
comparison matched eight search fixtures and selected traces, seven
focused suites and the reflective fork checks. Its ordinary benchmarks
bypass these research scripts. The production compiler, runtime and
kernel are unchanged. The full production suite was outside this run.

Use the embedded compiler on this branch based on
`66e8530112a898b26217c43f3d12424c562d9474` and
[Heuristic at 3f3af14](https://github.com/Semi-0/heuristic/tree/3f3af141dd9774f1c3e3b67cb5c38fb09302b3f8/experiments/world-search)
in a sibling directory. Run from the datalog-research checkout.

```bash
scripts=dev/skills/lain-performance-research/scripts
driver=../heuristic/experiments/world-search
cp="$driver:$(clojure -Srepro -Spath -A:test)"
run_local_choice() {
  java -Xms512m -Xmx4g -XX:ActiveProcessorCount=3 -cp "$cp" clojure.main \
    "$scripts/ddb-default.clj" local "$@"
}
run_local_choice adaptive "$scripts/local-sum.lain"
run_local_choice adaptive "$scripts/local-chain.lain"
run_local_choice adaptive "$scripts/local-partial.lain"
run_local_choice check
run_local_choice bench normal 6
run_local_choice bench reverse 6
```

For live input use `run_local_choice adaptive -`. The unqualified
`local` experiment retains its original behavior. The research launcher
and the public runtime keep their previous defaults.

This experiment covers append-only inputs, one scalar constraint, small
integer arithmetic and the first witness. Only the final named stage
uses a chain inverse. A whole-chain shortcut based on singleton
exclusions is sufficient but can miss coverage that requires combining
several pairwise proofs. Neither arbitrary inversion nor decentralized
scheduling is established here.
