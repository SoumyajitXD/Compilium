# Developer test matrix

- [ ] Verify exact JAR, Java, Forge, driver, Oculus and pack versions. Record profile, target, permissions, protections, eight switches, cap, VSync, resolution, HUD history and both distances. Start with 16/16.
- [ ] Enable Advanced HUD and trace. Check full reasons and graph at multiple UI scales. Confirm 0.1% unavailable below 1000 and present at 1000 or more. Compare 15 s with a longer history.
- [ ] Compare Dev.3 and Dev.4 on copies of the same world, matched route, weather, time and camera. Alternate build order. Repeat each condition at least three times with equal warm-up and five-minute captures. Separate stationary, movement, new chunks, particles, crowded scenes and teleportation. Record distributions, GC, server delays and visual quality.
- [ ] Test shaders off, failed load, replacement, Balanced to Ultra, same-pack reload, disabled again, resource reload, distance 16 to 8 and back, dimension and reconnect. Verify generation, cleared GL values, warm-up and absence of cross-boundary rewards. Check clouds, fog, shadows, animated textures and chunk edges.
- [ ] Pause during trial, revoke permission and change protected settings. Confirm rollback and no stale ownership. Exercise caps and VSync separately. Confirm observation at low FPS when uncapped.
- [ ] Hold an unattainable 150 FPS target under stable Ultra load. Confirm unchanged target, no rapid retries, preserved quality budget and trial exhaustion. Check renewed eligibility after workload change. Investigate any fallback using trace timestamps and retain screenshots.
- [ ] Check the two self-taint reports disappear while actual Oculus modifications remain visible. Save redacted evidence and report regressions before any release.
