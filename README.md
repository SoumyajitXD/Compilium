# Compilium

**Compilium** is a lightweight performance mod for Minecraft Java Edition, focused on smoother frame pacing, lower runtime overhead, and practical optimisations that improve real gameplay rather than merely inflating an FPS counter.

> **Status:** Early development. No stable public release is available yet.

## Project goals

- Improve frame-time consistency and responsiveness.
- Keep background work and memory overhead low.
- Prefer measurable, evidence-based optimisations.
- Preserve compatibility with the wider Minecraft mod ecosystem.
- Keep configuration understandable and reversible.

## Development principles

Compilium aims to stay focused. Features should justify their own cost, avoid unnecessary abstraction, and degrade safely when an optimisation cannot be applied.

## Licence

Original Compilium code is licensed under the **Apache License 2.0** (Copyright © 2026 Soumyajit Biswas; see [`LICENSE`](LICENSE)).

The integrated renderer under [`Compilium/genesis-renderer`](Compilium/genesis-renderer) incorporates **Embeddium**-, **Rubidium**-, and **Sodium**-derived components licensed under **LGPL-3.0-only**, alongside other third-party components under MIT, BSD-3-Clause, and Apache-2.0 licenses. See [`Compilium/LICENSING.md`](Compilium/LICENSING.md) and [`Compilium/THIRD_PARTY_NOTICES.md`](Compilium/THIRD_PARTY_NOTICES.md) for exact licensing boundaries and notices.

## Disclaimer

Compilium is an independent community project and is not affiliated with or endorsed by Mojang Studios or Microsoft.
