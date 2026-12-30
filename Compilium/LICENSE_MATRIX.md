# Component license matrix

| Component | License from supplied source | Evidence / retained files |
|---|---|---|
| Compilium original | Apache-2.0 | LICENSE, NOTICE, COMPILIUM-LICENSE |
| Embedded Embeddium-derived renderer | LGPL-3.0-only with existing component-specific notices | genesis-renderer/COPYING, COPYING.LESSER, original source notices, LICENSES |
| ImmediatelyFast selected adaptations | LGPL-3.0-or-later | Exact upstream license at genesis-renderer/src/main/resources/META-INF/licenses/ImmediatelyFast-LGPL-3.0-or-later.txt; original source headers and modification notices |
| FerriteCore selected adaptations | MIT, Copyright (c) 2020 malte0811 | Source LICENSES/MIT-FerriteCore.txt; JAR licenses/MIT-FerriteCore.txt and LICENSE-FerriteCore.txt; adaptation headers |
| ModernFix selected adaptations | LGPL-3.0-or-later | Source LICENSES/ModernFix-LGPL-3.0-or-later.txt; JAR licenses/ModernFix-LGPL-3.0-or-later.txt; source notices and adaptation headers |
| Existing MixinExtras and renderer third-party material | Existing MIT/BSD/Apache and other component terms | Existing LICENSES and packaged notices; MixinExtras remains the existing declared bundled library |

The combined metadata declares Apache-2.0 AND LGPL-3.0-only AND LGPL-3.0-or-later AND MIT, with component attribution and corresponding source. The terms of individual components remain applicable. Existing LGPL/GPL license texts are provided, and BUILD_INSTRUCTIONS.md explains rebuilding and recombination from modified source. Relevant upstream source provenance manifests and modifications accompany the development source.

The technical notice/packaging review supports the current partial checkpoint. Final redistribution qualification needs review of all later integrated features, third-party derivations and final source correspondence. No external distribution or publication has been performed.
