# Manual dedicated-server test plan

**Future candidate only.** Conduct manual tests after offline qualification, using a new disposable server directory and backups of any representative worlds. No active world or existing server should be changed for first validation. Use Java 17 on Forge 47.4.29 and 47.4.32.

1. Start a clean Forge dedicated server with the qualified Compilium JAR and no upstream standalone optimization mods. Confirm startup, absence of client-only class resolution, no OpenGL/GLFW calls, no client config/key/HUD/CAIE initialization, and correct common Mixin selection.
2. Start and stop several times. Check config creation, modifications to restart-required options, server shutdown, datapack reload, dimension travel and player join/leave.
3. Join from an ordinary compatible client with no Compilium, then from a matching Compilium client. Verify both can join, disconnect and reconnect. Repeat client-with-Compilium / server-without-Compilium.
4. Generate a new world and load a backed-up representative copy of a modded save. Validate block-state equality/identity behavior, neighbor updates, block properties, collision/occlusion, redstone, inventories, mobs, registry entries, commands and data packs. Validate persistence by clean save, shutdown and reload.
5. Exercise large and sparse modded registries and registry synchronization. Validate stable IDs, registry freeze and lookup correctness. Exercise required/optional tag codecs and missing tags, concurrency-sensitive lookup and resource reload.
6. Run a reproducible load workload and observe tick time distribution, heap used/committed/max, GC and resource startup timing. Compare equivalent baseline/standalone/candidate configurations with identical Java flags. Keep player count, world seed, load and duration consistent. Never change gameplay mechanics to improve the metrics.
7. In disposable profiles, test each supported standalone upstream mod beside the candidate; verify integrated module selection is disabled before transforms. Reject unsupported duplicate renderer installations.
8. Record exact JAR checksums, mod list, server/client logs, startup and gameplay results, time and steps for reproduction. A loader failure, data corruption, crash, registry inconsistency or persistent tick regression blocks runtime qualification.
