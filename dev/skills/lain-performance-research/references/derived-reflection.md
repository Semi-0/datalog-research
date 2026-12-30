# Deriving a reflective view from declarations

During compilation of `((network [x y] (* (+ x y) 4)) 1 2)`, deferring
application installation hid three nested applications from immediate
inspection even though the answer was 12. The declaration buffer still
contained ordered argument bindings, operator, context and result IDs,
and the propagator declaration with activation and ports. The application
key alone does not establish that an application exists.

Compare a pending view with an eager oracle at each declaration boundary.
Exercise the real accessors, including enumeration, lookup by result,
activation and both directions of adjacency. Try `((network [x] (+ x x)) 3)`
to expose loss of repeated arguments. Adjacency sets cannot recover port
order. Check unknown IDs, earlier snapshots, siblings, rebinding, late
writes, repeated installation, invalid inputs, observers, and actual execution.
Inspecting the pending view must not schedule work, publish messages or
change the original snapshot. A derived read alone does not prove execution
or update semantics.

Measure the cost of constructing and querying the derived view, including
an inspection-heavy workload. Do not silently drop intermediate access,
use a global cache or duplicate a mutable shadow graph. If the abstraction
cannot preserve a required operation, isolate the failed hypothesis and
try a smaller optimization.

## A counterexample to test on every candidate

Create an application in a recording view with empty operator, argument,
and result cells. From that snapshot fork two evaluations. In the first,
supply a callable that adds one, then supply 4. In the second, supply 8
before the callable. Require results 5 and 9 and verify that the original
snapshot still has empty cells. Check both the operator and argument
output-neighbor sets for the application ID. In the first experiment a
read projection supplied valid topology, a propagator and a graph node,
yet both writes produced nothing. Wiring reverse edges repaired the
witness. A derived neighbor accessor must also support scheduler discovery.
The regression test is named
`reflective-closure-view-reacts-to-late-writes-on-independent-forks`.
