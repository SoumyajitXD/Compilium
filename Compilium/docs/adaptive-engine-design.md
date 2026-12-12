## dev.11 update

Eight persistent locks prohibit adaptive action eligibility, without blocking user-configured manual values. Safety and shader restrictions still take priority. Active actions are revalidated on the next adaptive frame and revoked actions roll back; the production entity action tests cover locking mid-trial and preserving a subsequent temporary-scale edit. Multi-action, reload, migration and full runtime interactions remain incompletely qualified. The extra frame-level eligibility checks have not been benchmarked. The simulated laboratory is not a historical four-policy replay.

# Adaptive engine: dev.7 audit and design

## dev.9 safety audit

Permission is checked for every active action on every controller tick, including while a second action is under trial. If a permission is withdrawn, all actions roll back and the trial is discarded: changing the retained treatment would invalidate its baseline. This is a conservative safety change, not a measured performance improvement. Changes to settings or shader state are still dependent on the runtime reaching a controller tick; runtime qualification is required.

The existing synthetic laboratory's `DEV8_CAIE` label describes a simulated forecast-based policy, not the recovered crashfix runtime: it supplies an estimated untreated value and attaches a forecaster, whereas the runtime supplies no counterfactual. Older `DEV5`/`DEV6` labels are simulated variants of the current controller, not verified historical source. Do not describe their output as a comparison against recovered historical implementations. A valid four-policy comparison needs a separately preserved crashfix controller and replay of the same scenarios against the actual proposed controller; that work remains outstanding. Synthetic frame times are model inputs and outputs, not in-game measurements.

## Current implementation and limits

The recovered dev.6 source contains a thread-confined controller, motion-aware windowing, frame-time forecaster, workload signal classifier, contextual bandit, multi-action arbiter, safety supervisor and local learning store. Runtime actions include particle budgets, entity distance, cloud distance, section distance and entity shadows, as well as block-entity distance, texture animation and ambient ticks. Presence of an action class is not evidence that its hook works in the installed renderer, that its action is permitted, or that it improves performance. Each visual-quality action requires explicit authorization and a profile that allows quality reductions. Availability also depends on individual compatibility and API gates.

Windows reject insufficient samples, garbage collections, transitions, capped frame rates, unsuitable movement and ordering violations. Trials use baseline and post-change windows, cooldowns, quality and switching costs, conflict groups, safety rollback, and recovery hysteresis. The controller is experimental: workloads can change for reasons other than the intervention, so even a retained action does not prove causality. The predictor and measurements do not supply GPU timing or GPU utilization. The classifier reports signals rather than attributing a bottleneck: frame-time regime shifts alone do not establish chunk loading, and entity counts or particle rates do not establish a bound.

## dev.7 corrections

The live forecaster continues to observe frame intervals after an intervention. Its forecasts therefore cannot be treated as forecasts of an untreated world. Runtime trial windows now pass an unavailable counterfactual and use the measured pre-trial baseline instead. The forecast remains available for diagnostics. This avoids asserting a counterfactual that has not been established, but before/after comparisons still suffer confounding. Separately, diagnostic classification names now describe observed signals rather than claiming particle, entity, shader or chunk causation. This changes diagnostic wording, not action selection thresholds.

## Learning and open risks

The local store bounds entries and size, checks format, fingerprint, checksums and model version, and replaces a temporary file atomically where supported. Async reset generations prevent queued old snapshots from resurrecting cleared data. Older schema versions are accepted; timestamps and confidence are checked for validity but do not enforce an age limit. The fingerprint is not a complete graphics, shader, GPU and workload identity, and cannot guarantee that learned outcomes remain relevant after all environmental changes. Clock-safe expiry, a model/version migration policy, settings-change invalidation and robust hardware capability buckets require further work. The settings UI exposes a learning reset. No external AI service is needed.

The feature pipeline accepts unavailable GPU timing; GPU bottleneck classification must remain unavailable without reliable nonblocking measurements. The current forecast confidence and bandit scores are heuristics rather than calibrated causal probabilities. Chunk activity is not measured in the current runtime feature extraction. The overhead tracker records samples, but no real-game budget compliance or FPS improvement is established by source inspection.

## Qualification plan

Use repeatable traces to compare no adaptation, a simple threshold controller, the actual dev.6 policy and a proposed policy under identical inputs. Report time above frame budget, frame-time distributions, unnecessary visual reductions, oscillations, recovery delay, false classifications, decision cost and learning stability. Label generated traces synthetic and do not interpret them as Minecraft FPS measurements. Define instrumentation and decision overhead budgets only after measuring an appropriate reference machine and reporting percentile and allocation data. Pair synthetic tests with manual in-game, identical-scene trials across shader and mod combinations before claiming any performance benefit. Changes to observation, learning or actions must include rollback, permission, transition and stale-model tests.

Future modes should explicitly distinguish disabled, monitoring-only, quality-preserving, balanced, performance-priority and custom behavior; preserve existing settings during migration. Unknown capability or compatibility must prohibit the affected action. Do not infer runtime safety from an offline test.

## dev.10 update

The adaptive registry centralizes shader decisions for eight action families. Retained actions roll back on an ordered, comparable workload-context change. Manual entity or block-entity distance settings prohibit corresponding adaptive trials, avoiding attribution to a masked change. A rollback failure no longer leaves the trial marker set. Protected-setting state is modeled by the registry but is not yet connected to persistent settings or UI; it must not be advertised as a complete user protection feature. Optional dependency capability coverage remains partial.

The laboratory labels its current-controller variants SIM_STATIONARY, SIM_MOVEMENT, SIM_CONTEXTUAL and SIM_FORECAST. They are closed-loop synthetic simulations with assumed action effects, not historical releases, measured runtime outcomes, or a verified four-policy dev.9 comparison. A proper comparison needs separate processes based on bf8d9fe and the dev.10 source with a shared deterministic adapter. The existing font JMH lookup fixture does not insert misses as production does, and particle misses warm into hits; neither demonstrates production miss costs.
