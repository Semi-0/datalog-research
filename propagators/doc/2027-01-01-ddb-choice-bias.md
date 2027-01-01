# Does learning from a conflict help with the next question?

Three independent research branches used the same Linux ARM64 alpha.3 solver. The experiment changes only the order of the alternatives in an opening choice frame. All numerical and hypothetical worlds still run through Lain. The diagnostic ranking adapters run in Clojure. No model or new reason layer is involved.

- [Individual Bayesian bias](https://github.com/Semi-0/lain-runtime-clojure/tree/cde0ea9dadcbdc84bdbfbaa896e731d0e3534080/dev/bias) gives each participant in a failed conjunction a negative observation. It rewards each participant in the returned answer.
- [Dependency-aware Bayesian bias](https://github.com/Semi-0/lain-runtime-clojure/tree/d4db0b72a1acf727d8b363827f5328be8aa1d11d/dev/bias) counts a joint failure only when the other literals already hold. Both Bayesian probes rank by seeded Beta draws. The observations are correlated and reflect prior search order.
- [Directional repair](https://github.com/Semi-0/lain-runtime-clojure/tree/6965ef01a4b2807131f10d29a0e32a10c8889c11/dev/bias) takes a failing path, substitutes each available value and prefers fewer remembered conflicts. It favors leaving an earlier choice intact when another edit already resolved the failure. It does not read the known winner.

## A counterexample to trusting history

Start x and y at 1 through 3. Record one ordinary search for x + y = 5. The first witness is [2 3]. Reuse that report only as advice. A new search may ask for 5 again, move to 6, or move to 2. A result from the old question cannot justify excluding any choice on the new question.

Median child worlds to the first answer from ten measured pairs per branch, or to exhaustion in the impossible case, follow below. The linked branches contain CPU time, cumulative allocated bytes in decimal MB, elapsed time, seeds and executable checks.

| Goal | Alpha.3 | Individual | Conditional | Directional |
| --- | ---: | ---: | ---: | ---: |
| 5 again | 8 | 3 | 3 | 2 |
| 6 | 12 | 6 | 7.5 | 4 |
| 2 | 2 | 10.5 | 8.5 | 11 |
| 7, impossible | 12 | 12 | 12 | 12 |
| Chain of three hypothetical functions | 3 | 3 | 3 | 3 |

Directional repair returned [3 2] on every repeated question. It cut median CPU from 78.73 to 47.81 ms and allocation from 97.12 to 59.90 MB. On the changed target 2 it increased CPU from 44.89 to 82.27 ms and allocation from 59.86 to 112.71 MB. The previous failure [1 1] had become the only answer. Conditional bias reduced the penalty relative to individual bias on this case, but both lost to ordinary declaration order. The chain had no prior learned conflicts and all three policies kept the same child count.

All 150 measured candidate searches and their paired controls satisfied the first-witness or exhaustion checks. Additional exhaustive checks preserved answer multiplicity and reflected root application topology. Discovery order, first witnesses and traces can change. General reflective equivalence has not been established. These are small, sequential experiments with fixed historical reports. They do not measure simultaneous choice, distributed convergence, or the cost of obtaining history. Reusing an already verified witness for an unchanged query would be a different baseline.

## Decision

Keep the released ordering. Test these policies against random permutations with no learned history before attributing the improvement to learning. Then vary history age, isolate conflicting subsets and compare over more seeds. Test whether a change of evidence should lower confidence in prior advice. No heuristic should acquire the power to reject a branch.

[Earlier asynchronous DDB experiments](2027-01-01-ddb-asynchronous-blockers.md) · [Open proposal for derivation provenance and model-assisted repair](2027-01-01-reasons-and-hypothetical-repair.md)
