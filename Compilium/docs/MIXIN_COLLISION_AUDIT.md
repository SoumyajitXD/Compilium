# Mixin collision audit

Compilium has no production Mixin configuration and does not transform
Minecraft, Forge, Embeddium, or Oculus classes.

The retired entity, block-entity, and particle experiments were removed after
regression or insufficient-evidence findings. A new render Mixin requires a
fresh target-specific collision review, source-level render-path analysis,
representative runtime evidence, and controlled A/B benefit before it can be
considered for production.
