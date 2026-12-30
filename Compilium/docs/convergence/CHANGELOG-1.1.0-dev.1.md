# Compilium V1.1.0-dev.1 — development checkpoint

- Created isolated source from verified V1.0.3-dev.1 recovery archive. Previous candidate preserved.
- Extracted physical-client initialization from the common mod entrypoint. Added a side-separated renderer compatibility entrypoint and early renderer plugin side check.
- Source-integrated two ImmediatelyFast transformations, three FerriteCore transformations (one default disabled), and eight ModernFix transformations across six feature groups.
- Introduced early restart-only selection for the three modules, atomic group toggles, physical-side restrictions, per-component standalone precedence and Oculus/Iris upload guard.
- Extended Advanced HUD optimization diagnostics with group-selection status. Preserved existing Minimal/Detailed displays and CAIE behavior.
- Added focused helper, policy and class-linkage regression coverage and isolated synthetic benchmarks.
- Preserved upstream license terms, exact available source fingerprints and modification records.
- Built two byte-identical engineering JARs with Java 17. Integrated regression count is now 426. Full component parity and runtime qualification remain pending.

**Status: partially integrated.** The local engineering JAR is not an offline-qualified installation candidate.
