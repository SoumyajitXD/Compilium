# Compilium V2 Architecture Discovery

## Architecture verdict

**V2 DIRECTION NOT YET PROVEN**

There is no selected production optimisation and no V2 implementation in this
workstream. The old generic render-hook architecture is retired: entity and
block-entity dispatcher pre-checks regressed, particle admission lacked safe
evidence, and no renderer optimisation remains enabled.

## Current V2 position

Compilium should be treated as an evidence and compatibility framework until a
representative workload proves a narrow gap. It retains useful local
benchmarking, profiling, diagnostics, compatibility, and rollback
infrastructure, but does not get a product category or feature merely from
theoretical opportunity.

V2 measurement is being redesigned around a neutral recorder JAR which is
separate from Compilium production code and present unchanged in independently
provisioned CONTROL-A, CONTROL-B, and TREATMENT instances. Until that protocol
has produced accepted Phase-C trials, the existing source-loaded toggle data
cannot establish either an A/A noise floor or a Compilium A/B effect.

The following directions are hypotheses, not candidates: Forge integration
overhead, integrated-server burst/frame-pacing work, and non-render client
amortisation. Each requires a repeated workload-specific hotspot, a clear
owner, an ecosystem-gap audit, semantics-preserving invariants, and an
isolated CONTROL/TREATMENT result.

## Candidate-selection gate

| Candidate | Workload frequency | Measured cost | Expected gain | Compatibility risk | Existing overlap | Testability | Verdict |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Forge event/capability/registry caching | Unknown | Not measured | Unknown | Medium | Unknown | Potentially deterministic | Do not select |
| Client burst amortisation | Unknown | Not measured | Unknown | High: can defer required work | Unknown | Requires frame-pacing and correctness tests | Do not select |
| Integrated-server scheduling | Unknown | Mixed JFR is contaminated by entry/I/O | Unknown | High: world semantics | Lithium/Radium family likely relevant | Requires exact behavioural checks | Do not select |
| Renderer, entity, block-entity, particle, lightmap paths | Negative/insufficient historical evidence | See release validation | None justified | High | Established renderer stack | Poor with shaders | Rejected |

No candidate satisfies the material, safe, common, non-overlapping, and
testable gate. The primary candidate is therefore **none**. Do not implement
an optimisation next.

## Dependency recommendation

**Undecided pending a selected architecture.** Embeddium remains mandatory in
the current artifact because that is its declared supported baseline. Do not
make it optional or split the artifact until a proven V2 candidate demonstrates
that it operates independently of Embeddium and has an equally safe support
contract.

## Compatibility strategy

Compilium must detect and disable any candidate whose owned surface is already
handled by an established optimiser. It must never Mixin into Embeddium
internals. Unknown/modded behavior stays fail-open; a collision or incomplete
state contract is a rejection, not a reason to add a compatibility switch.

## Workstream status

The supplied checkout has no Git repository, so an `architecture-v2` branch
cannot be created here. This document is the local V2 workstream marker; no
history was rewritten or pushed.
