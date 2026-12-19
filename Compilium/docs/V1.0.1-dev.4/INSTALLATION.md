# Manual developer installation

1. Close the game. Back up the test instance, including configuration, world and compilium-learning.dat if present. Use an isolated Forge 1.20.1 client with Java 17. Match Forge 47.4.29 and Oculus 1.8.0 for comparison.
2. Check the SHA-256 against SHA256SUMS.txt. Use only the integrated compilium-1.0.1-dev.4.jar from development/V1.0.1-dev.4. Move the older Compilium copy out of the instance mods directory. Keep the historical archive intact. The renderer is bundled. Avoid duplicate Embeddium, Rubidium or Sodium installations.
3. Place Dev.4 in the test instance mods directory. Optional JVM flag -Dcompilium.caie.trace=true enables window records. Start manually and follow MANUAL_TEST_CHECKLIST.md. No installation or launch was performed during qualification.
