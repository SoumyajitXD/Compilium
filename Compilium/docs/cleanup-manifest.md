# Preservation and cleanup

No project artifacts, reference mods, logs or worlds were intentionally deleted. The user-specified directory is a different, older source tree; the recovered integration checkout contains uncommitted development work and dev.1–dev.8 JARs. Preserve all of them. A separate local snapshot under the chat workspace `work/integration-baseline` records the inspected sources and dist artifacts, but is not proof of an exact historical dev.6 source snapshot. Original crash logs and supplied logo are read-only inputs.

## dev.9 preservation

Historical distribution JARs and recorder results remain untracked in the integration checkout. Pre-clean build/libs JARs were copied to the chat workspace work/pre-clean-libs before the requested clean build. Original reference directories and crash logs were not changed. The source checkpoint is commit ed399aa; no remote push was performed.

## dev.10 preservation

The dev.9 and pre-clean dev.10 build/libs artifacts were copied to this chat's work/pre-clean-libs before clean. Historical dist and recorder results remain untouched and untracked. No remote push or game launch was performed.
