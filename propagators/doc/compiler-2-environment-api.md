# Compiler 2 live environment API

A lexical frame has a stable cell ID. Its entries live on a compound object
whose owner may be shared by multiple frames. Pass the frame ID to compiler,
session, extension and closure APIs. A materialized map cannot replace it.

## Modules

`propagators.compiler-2.model.env` is a thin facade over four modules:

| Module | Responsibility |
| --- | --- |
| `env.binding` | binding descriptors, slot keys, stable node identities |
| `env.index` | frame and binding addresses for compilation and inspection |
| `env.access` | flat-GUR local-first lookup and binding-value projection |
| `env.topology` | root/child frames and canonical local slot declarations |

Generic flat GUR, compound objects, cells, TMS, and scheduling remain outside
this boundary.

## Declaration

Environment construction declares topology and returns every propagator that
must be scheduled:

```clojure
(env/declare-root network environment-id bindings)
;; => {:net Net :env NodeId :props [NodeId]}

(env/declare-child network parent-id child-id bindings)
;; => {:net Net :env NodeId :props [NodeId]}
```

Bindings are declaration data:

```clojure
[['+ primitive-plus]
 ['x (env/cell-binding x-id)]]
```

Compiler bootstrap uses `default-bindings`, `dependency-bindings`, or
`tms-bindings`, declares one deterministic root, then compiles with its
environment ID. Temporal behavior bindings have been removed.

## Slot topology

Call `(env/owner network frame-id)` to locate the compound object.
Root and session frames own their entries. A top-level application starts
a new owner. Nested applications closing over that frame reuse its owner.
The keys keep each lexical identity distinct.

| Slot on the owner | Contents |
| --- | --- |
| `[frame-id :env/frame]` | `{:parent-id parent-id :locals #{...}}` with a nil parent at the root |
| `[frame-id 'x]` | A descriptor `{:binding/type :cell :binding/id value-id}` |

The parent points to the captured frame. Traverse these links to inspect
ancestry. There are no separate depth or scope-chain propagators. The old
path from a bare symbol through a nested `:value` slot has been removed.
This change applies to compiler environments only. Ordinary compound objects
continue to use their declared keys.

A reflective reader that already knows which frame binds a name can use the
same slot API as any other compound object. Given a live network and frame,
this returns the bound cell ID when the descriptor is available.

```clojure
(let [owner (env/owner network frame-id)
      [ref props g] (obj/install-slot-access network [frame-id 'x] owner
                                             (ids/new-node-id))
      settled (nb/run-propagators g props)]
  (env/binding-id (net/network-cell-strongest settled ref)))
```

Here `obj`, `ids`, `nb` and `net` refer to `propagators.datastructures.compound-object`,
`propagators.ids`, `propagators.network-builder` and `propagators.network`.
Send updates to the returned value cell. Do not overwrite the descriptor.
When the binding is pending, retain the installed network and observe the
reference cell. Multiple distinct descriptors for the same key can conflict.
The address index also records the current declaration for direct compilation.

## Lexical access

The compiler uses the indexed canonical cell when it can resolve the name.
For a live parent walk, install these two propagators in order, passing the
network returned by the first installer into the second. Schedule both sets
of returned propagator IDs.

```clojure
(env/p:lexical-access-local-first 'x frame-id binding-answer-id)
(env/p:binding-value binding-answer-id value-answer-id)
```

A reader waits for frame metadata. A declared local blocks traversal even
while its descriptor or its value is pending. A frame missing the name
continues the lookup at its parent. The second propagator connects the
addressed cell to the answer, so a later value wakes existing consumers.
Replacing a parent result with a new shadowing declaration after propagation
would require retraction. Declare local names before evaluating the body.

## Runtime ownership

Sessions store:

```clojure
{:program/net Net
 :program/env NodeId
 :program/props [NodeId]}
```

Session extensions and sub-environments declare deterministic child frames.
Closures capture an environment ID and compile their body below that live
frame. Behavior closures use same-network topology and include their closure
declaration tuple in stable application identities.

## Removed representations

The following materialized or compatibility APIs were removed after production
caller searches reached zero:

```clojure
#{extend-env
  sub-env
  enter-scope
  bind-at
  bind
  bind-local
  bind-locals
  lookup
  lookup-entry
  scope-id
  scope-chain
  externalize-env
  import-environment
  import-environment-topology
  p:sub-env
  p:lexical-access
  p:access-binding}
```

Deprecated synchronous, predicate, and legacy Compiler 2 adapters that existed
only to accept those values were removed with them. Historical documents may
describe those paths; this page is the current environment contract.
