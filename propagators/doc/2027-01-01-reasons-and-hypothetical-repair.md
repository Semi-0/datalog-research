# How could Lain explain a failure to a repair agent?

Research proposal, 1 January 2027. No new runtime behavior or language API is introduced here.

A learned nogood tells a solver which decisions conflict under a set of assumptions. A repair agent also needs to know how those decisions produced the observation. Could Lain expose just enough of that derivation to suggest a useful next experiment?

## A small example

Suppose a network must return 15 for input 5. The selected transform doubles its argument and the selected finish subtracts two. The constraint receives 8.

| Step | Evidence an inspector could follow |
| --- | --- |
| Input | The observation of 5 and its source revision |
| First application | The activation of double that consumed 5 and 2 and produced 10 |
| Second application | The activation of subtract that consumed 10 and 2 and produced 8 |
| Conflict | The check relating that particular 8 to the independently supported requirement of 15 |

The topology shows possible paths. A reason identifies the actual contributions used in this run. A propagator ID alone cannot distinguish two firings of the same operator, sibling applications or different speculative worlds. A cell can also have several independent justifications for the same value.

A symbolic repair procedure might compute a residual of seven. A language model could suggest replacing the final operation with addition by five. That passes this observation. A second observation, such as requiring 18 for input 6, would reject it. Keep the requirements fixed while testing a candidate. Questioning a requirement is a separate proposal for its owner.

## A possible representation

Preserve the distinction between premises that justify a value, revisions that establish when the evidence applies, and the derivation that produced it. The following illustrative facts describe one activation. Names stand for identities scoped to a world and revision.

```clojure
[:fired-in 'activation-42 'world-7]
[:activated 'activation-42 'subtract]
[:consumed 'activation-42 0 'reading-10]
[:consumed 'activation-42 1 'constant-2]
[:produced-by 'reading-8 'activation-42]
```

Derive stable topology from the existing reflective network wherever possible. Investigate sharing immutable derivations by reference and reconstructing the relevant slice on demand. A full history embedded in each value could dominate allocation. Repeated activations, feedback, merges and multiple supports require separate tests. A missing derivation should be reported as unknown. Do not invent a cause from adjacency.

## From contradiction to a possible next world

1. Start at the conflicting observations and trace the contributing activations, premise identities and revisions. Preserve the difference between joint causes and alternative explanations.
2. Let a symbolic procedure, person or model propose one or more coherent edits. If two edits each repair a conflict independently, applying both can recreate it. Rank proposals by expected improvement, learned bias or cost without excluding logically possible alternatives.
3. Evaluate each candidate in a separate immutable child situation. Keep external effects isolated. Treat generated source as untrusted and expose only explicitly permitted evidence to external services.
4. Check the original requirements and independent counterexamples. Keep observations, proof scope and failed attempts available to the inspector. A model's confidence cannot justify pruning. A successful test establishes only the behavior it checked.

## What would make this worthwhile?

Compare topology alone, dependency evidence and activation-level explanations on the same recorded failures with fixed proposal budgets. Measure verified repairs, invalid suggestions, newly introduced failures, CPU, cumulative allocation and retained history. First use deterministic simulated proposers. Check stale observations, retractions, changed closure bodies and sibling worlds. Test whether a reader can still inspect an old conclusion after compaction.

Open questions include which derivations can be reconstructed without replaying effects, which transformations preserve unaffected computation, and when tentative edits can safely be committed to a shared live world.

[Related experiments on autonomous choices, temporal proofs and concurrent publication](2027-01-01-ddb-asynchronous-blockers.md)
