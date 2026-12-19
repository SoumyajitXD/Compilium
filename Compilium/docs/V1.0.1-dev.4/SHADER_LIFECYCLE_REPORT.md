# Rendering context boundaries

At 12:01:15 Oculus rejected Zepholume dev.1, fell back to ordinary rendering and loaded dev.2 Balanced. At 12:01:19 Ultra replaced Balanced. Pipeline recreation and worker restarts precede the first warm-up screenshot. This does not prove stale data caused fallback.

Local Oculus 1.8.0 PipelineManager bytecode has getVersionCounterForSodiumShaderReload and increments its integer counter. The optional reflection path now reads it for both enabled and disabled states. State and pipeline checks retire incompatible owners at tick start and presentation. World identity, dimension and policy changes retire the owner. Render distance, renderer and resource reloads reset windows and warm-up. Pause, GUI, focus loss and overlays interrupt sampling, reverse ownership and discard the crossing interval. Short interruptions preserve remaining warm-up. Long interruptions of at least 60 s restart it. Disconnect and reconnect replace ownership.

The ring closes its own active query before disposal and clears pending slots, issue time and EMA. The client resets timers and frame history on observed world, availability, shader, pipeline and distance boundaries. A runtime integer generation advances on creation and invalidation. Ownership and clearing enforce the boundary. Dev.3 fingerprints are excluded. Only recognized shader-off estimates can cross owners or renderer reloads. Shader learning stays local because counters cannot identify profiles across sessions.

If reflection fails, state and reload hooks remain. A silent same-state pipeline replacement without observable callbacks cannot be guaranteed detectable. No shader files changed. Confirm callbacks, worker restarts, query coexistence and visual fidelity manually.
