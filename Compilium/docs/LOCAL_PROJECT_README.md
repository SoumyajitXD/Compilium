# Compilium — performance beyond the renderer

Compilium is a client-side performance companion for Minecraft Java. It is not a Sodium or Embeddium replacement: Forge 1.20.1 requires Embeddium, and a future Fabric build will require Sodium.

The project targets the remaining client bottlenecks around a renderer foundation: frame-time consistency, safe unnecessary work, and evidence-backed experiments. It does not market unmeasured FPS claims or bundle another renderer.

## Current state

`1.0.0` is currently a client-only Forge 1.20.1 research build that requires Embeddium. Its entity, block-entity, and particle experiments were removed after profiling and controlled trials did not establish a safe, repeatable benefit. It contains only bounded local development diagnostics and benchmark support; it makes no production performance claim and is not release-ready.

See [architecture](ARCHITECTURE.md), [research](PERFORMANCE_RESEARCH.md), [benchmarking](BENCHMARKING.md), and [compatibility](COMPATIBILITY.md).

## Development

Use Java 17 and run `./gradlew.bat clean build`. The development client resolves Embeddium `0.3.31+mc1.20.1` from Modrinth Maven, but the built JAR contains no Embeddium code.
