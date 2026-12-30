# Flat GUR and Compiler 2 Application

Status: current architecture, 2026-09-12.

`propagators.gur` is the public flat-GUR facade. Compiler 2 application and
local-first lexical access emit deterministic declaration patches into the
active `Net`.

## Boundary

```clojure
{:compiler
 {:input '[compiler-state application-ast continuation]
  :output '[compiler-state result-cell-binding]
  :effect :declare-topology}

 :application
 {:input '[operator-cell context-cell argument-cells result-cell]
  :output '[flat-declaration-effects]
  :effect :extend-active-net}

 :runtime
 {:input '[Net scheduled-propagators]
  :output '[Net messages]
  :effect :propagate}}
```

The dependency direction is:

```clojure
'[[compiler.handlers -> runtime.application]
  [compiler.declarations -> runtime.application]
  [runtime.application -> model.env]
  [runtime.application -> propagators.gur]
  [model.env -> compound-object]
  [propagators.gur.flat -/> compiler-2]
  [scheduler -/> compiler-2]
  [tms -/> compiler-2]]
```

## Application protocol

Compiler callables are flat recursive closures whose body dispatches through a
Compiler 2 protocol. The protocol keeps primitive, closure, and constraint
topology extension explicit.

```clojure
(defprotocol ApplicationTopology
  (application-effects
    [application gur-context invocation-ids result-id]))

(deftype PrimitiveApplication [installer declaration]
  ApplicationTopology
  (application-effects [_ context invocation result-id]
    (primitive-application-effects
     installer declaration context invocation result-id)))

(deftype ClosureApplication
  [compile* declaration-id lexical-env-id closure-info]
  ApplicationTopology
  (application-effects [_ context invocation result-id]
    (closure-application-effects
     compile* declaration-id lexical-env-id closure-info
     context invocation result-id)))
```

Application installation is one same-network declaration:

```clojure
(gur/apply-closure-effect
 operator-id
 (into [context-id] argument-ids)
 result-id)
```

The effect has a stable semantic identity and named relations for operator,
arguments, context, frame, and result. Inspection reads those relations with
`application-topologies`; it does not require a parallel retained-application
object.

```text
operator cell
  -> flat GUR application
  -> concrete inbound arguments
  -> live scope frame
  -> compiled body topology
  -> concrete outbound values
  -> result cell
```

Unavailable and contradictory operator information waits in flat GUR. No
Compiler 2 operator classifier, unwrap layer, pending reader, child applied
network, or scheduler branch participates in readiness.

## Live compound environments

A frame ID identifies a scope. The compound owner stores one descriptor for
each qualified local and one entry for the frame itself. A closure captures
the parent frame ID. Nested closures may share the same owner while their
bindings remain independently addressable.

```clojure
(env/p:declare-canonical-local 'x frame-id value-id)
```

The installer declares the slot `[frame-id 'x]` on
`(env/owner network frame-id)`. Its descriptor points to `value-id`.
Inside a closure declaration the slot propagator is emitted once as an
effect. The caller installs that effect on the active network. Outside
this recording phase the installer returns the actual propagator ID to
schedule.

## Recursive lexical access

`env/p:lexical-access-local-first` observes `[frame-id :env/frame]` on the
owner. A declared local blocks parent traversal while its descriptor or
value is unavailable. Otherwise the reader follows `:parent-id` and looks
up the next frame’s owner. `env/p:binding-value` connects the cell named by
the descriptor to the answer. See the [environment API](compiler-2-environment-api.md)
for the current contract and a reflective read.

## Inspection and compatibility

Connected named topology is the application IR. Call graph, session repair,
retraction inspection, and TUI publishing traverse the same relations that
execute the call.

`gur/p:apply-closure` remains as a deprecated installer-shaped adapter over
`gur/apply-closure-effect`.

Historical retained-application, closure-frame, lexical-application, and
application-layer modules have no production callers and were deleted.

## Multi-repository delivery gap

`Semi-0/lain-compiler` is the canonical Compiler 2 repository. The extraction
renamed `propagators.compiler-2.*` namespaces to `propagators.compiler.*`. It
contains the language parser and AST, CPS compiler, compiler model, application
lowering, behavior compiler, call-graph and TMS operators, public compiler API,
tests, and compiler documentation. Its declared dependency is
`Semi-0/lain-infrastructure`.

The implementation originated in monorepo commit
`3eac0243745cf1a6a21495e4f6e77a5bbef5900d` on
`Semi-0/datalog-research`, branch
`codex/compiler-2-application-runtime-cleanup`. Its dependency-ordered
extraction has now published topic branches for infrastructure, the canonical
Compiler 2 repository, and runtime. None of these topic branches is described
as merged to `main`.

The monorepo commit cannot be copied wholesale into `lain-compiler`. Its files
cross the established extraction boundaries:

```clojure
{:implemented-in
 {:monorepo {:repository "Semi-0/datalog-research"
             :commit "3eac0243745cf1a6a21495e4f6e77a5bbef5900d"}
  :infrastructure-repository
  {:repository "Semi-0/lain-infrastructure"
   :branch "codex/flat-gur-default"
   :commit "4df5523f709289854e44676a91f10a96b68603f5"
   :port-status :published}
  :compiler-repository
  {:repository "Semi-0/lain-compiler"
   :branch "codex/compiler-2-flat-gur-application"
   :commit "3ec0685c638a5ff36b8e458a1133fc9945f05282"
   :port-status :published}
  :runtime-repository
  {:repository "Semi-0/lain-runtime-clojure"
   :branch "codex/compiler-2-flat-gur-runtime"
   :commit "e3d726c45a82b3cfb3a00ccd5855ffae6db5d5c2"
   :port-status :published}
  :tui-repository
  {:repository "Semi-0/wired"
   :branch "codex/compiler-2-flat-gur-tui"
   :port-status :blocked-uncommitted}}

 :required-port-boundaries
 {:lain-infrastructure '#{propagators.gur
                          propagators.install
                          shared-builder-tests}
  :lain-compiler '#{compiler-language
                    compiler-cps
                    compiler-model
                    compiler-lowering
                    compiler-operators
                    compiler-tests
                    compiler-documentation}
  :lain-runtime-clojure '#{compiler-runtime
                           compiler-session
                           runtime-tests}
  :wired '#{compiler-tui
            tui-tests}
  :datalog-research '#{graph-demos
                       research-documents}}

 :delivery-state
 {:ownership-classification :complete
  :history-preserving-port :partial
  :cross-repository-verification :failed-at-wired
  :published-through :lain-runtime-clojure}}
```

The published compiler port passed 70 standalone test vars under a three-second
per-test guard. The runtime port passed its 135-test standalone inventory under
the same guard. The `wired` verification exposed two integration gaps:

1. Its semantic graph adapters delegate to runtime inspection that does not yet
   interpret callable-wrapped flat-GUR declarations and application names in the
   form expected by the existing TUI trace views.
2. Existing TUI consumers expect selected values from compound outputs, while
   several calls now expose accessor compounds or `nothing`. This affects
   linked-list projection, block targets and watches, slider arithmetic, and
   web-client routing.

The exploratory runtime inspection fix was reverted because it would have
expanded the port into a new runtime design. `wired` remains uncommitted and
unpushed. Completing it requires a separate ownership decision for runtime
semantic inspection and compound-result projection; weakening or deleting its
integration tests would not prove the port.

## Known limitation: dictionary-backed cell protocols

The network-diff mechanism described below is historical and has been
superseded by [direct compiler declaration effects](../../doc/declaration-effects.md).
The compiler now records declarations as they are made. Arbitrary dictionary
mutation remains outside the declaration contract; the clock limitation below
is not resolved by this change.

Compiler 2 lowers a topology assembled in a temporary `Net` with
`runtime.topology-effects/network-diff`. The lowering preserves new cells,
propagators, lexical names, and cell messages. It does not preserve arbitrary
network-dictionary entries.

The experimental `clock-in` primitive exposes this limit. Its installer marks
the selected output with `event/mark-protocol-cell`, which stores the cell ID in
the `:pi/event-cells` network dictionary. The flat topology diff drops that
dictionary update:

```text
clock installer
  -> mark temporary output as an event-protocol cell
  -> lower temporary Net to bounded flat effects
  -> event-cell dictionary declaration is omitted
  -> active Net receives event content in an unmarked cell
  -> auto-output/block-premise selects the ordinary display route
  -> TUI display remains nothing
```

Live inspection reproduced an event-bearing clock result for which
`event/protocol-cell?` was false, followed by an empty block-result display
source. Deterministic clock ticks therefore do not appear in the versioned TUI.
Editing the clock interval waits for the same unavailable display value.

This is a limitation of the experimental clock integration, not evidence
against flat application or recursive lexical access. The reliable clock
contracts remain covered: clock updates are source-aware event facts, and a
retracted block disables its subscription. The unsupported event-to-TUI
crossing is retained as the deprecated diagnostic function
`loaded-clock-display-result` rather than as a release gate.

Fixing the crossing robustly requires a separately reviewed representation for
dictionary-backed protocol declarations. Extending the fixed flat-GUR kernel,
generic cell protocol, or scheduler remains outside this refactor boundary.
