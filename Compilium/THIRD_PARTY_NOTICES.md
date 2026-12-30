# Third-Party Notices — Compilium V1.0.0

This document summarizes all third-party components, copyright notices, and licenses present in the Compilium V1.0.0 source tree and combined Forge JAR (`compilium-1.0.0.jar`).

## Summary Table

| Component | Location / Artifact | License | Copyright / Attribution |
| --- | --- | --- | --- |
| **Embeddium** | `genesis-renderer/` (`org.embeddedt.embeddium.*`, `me.jellysquid.mods.sodium.*`, `net.caffeinemc.mods.sodium.*`) | `LGPL-3.0-only` | embeddedt, NanoLive, CaffeineMC / JellySquid, Asek3, XFactHD, Pepper, CelestialAbyss, input-Here |
| **Reese's Sodium Options** | Options-screen UI portions in `genesis-renderer/` | `MIT` | Copyright © 2021 FlashyReese (`LICENSES/MIT-RSO.txt`) |
| **MixinExtras Forge 0.3.5** | Bundled via Jar-in-Jar (`META-INF/jarjar/mixinextras-forge-0.3.5.jar`) | `MIT` | Copyright © 2022–present LlamaLad7 (`LICENSES/MIT-MixinExtras.txt`) |
| **ASM `ClassReader`-derived parser** | `genesis-renderer/src/main/java/org/embeddedt/embeddium/taint/scanning/ClassConstantPoolParser.java` | `BSD-3-Clause` | Copyright © 2000–2011 INRIA, France Telecom (`LICENSES/BSD-3-Clause-INRIA.txt`) |
| **FastUtil `MergeSort`** | `genesis-renderer/src/main/java/me/jellysquid/mods/sodium/client/util/sorting/MergeSort.java` | `Apache-2.0` + CERN Notice | Copyright © 2002–2017 Sebastiano Vigna; Copyright © 1999 CERN |
| **Canvas `ShaderWorkarounds`** | `genesis-renderer/src/main/java/me/jellysquid/mods/sodium/client/gl/shader/ShaderWorkarounds.java` | `Apache-2.0` | Copyright © 2020 Grondag |
| **Iris-ported mipmap mixins** | `MipmapHelperMixin.java`, `SpriteContentsMixin.java` | `LGPL-3.0-only` | Ported from `IrisShaders/Iris` (`@author coderbot`) via Embeddium |
| **Immersive Engineering wire compat** | `ImmersiveConnectionRenderer.java` | `LGPL-3.0-only` | Originated from `malte0811/rubie`, distributed in Rubidium/Embeddium with permission |
| **Fabric Loom pom-finder logic** | `genesis-renderer/buildSrc/.../FabricApiModuleFinder.java` | `MIT` | Based on code from Fabric Loom |

## Reproduced Source Notices

### `ClassConstantPoolParser.java` (BSD-3-Clause)

```text
/***
 * This Class is derived from the ASM ClassReader
 * <p>
 * ASM: a very small and fast Java bytecode manipulation framework Copyright (c) 2000-2011 INRIA, France Telecom All
 * rights reserved.
 * <p>
 * Redistribution and use in source and binary forms, with or without modification, are permitted provided that the
 * following conditions are met: 1. Redistributions of source code must retain the above copyright notice, this list of
 * conditions and the following disclaimer. 2. Redistributions in binary form must reproduce the above copyright notice,
 * this list of conditions and the following disclaimer in the documentation and/or other materials provided with the
 * distribution. 3. Neither the name of the copyright holders nor the names of its contributors may be used to endorse
 * or promote products derived from this software without specific prior written permission.
 * <p>
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES,
 * INCLUDING, BUT NOT LIMITED TO THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
 * SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO THE IMPLIED WARRANTIES OF MERCHANTABILITY AND
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE
 * FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 * PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED
 * AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
```

### `MergeSort.java` (Apache-2.0 + CERN Permission Notice)

```text
/*
 * Copyright (C) 2002-2017 Sebastiano Vigna
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * For the sorting and binary search code:
 *
 * Copyright (C) 1999 CERN - European Organization for Nuclear Research.
 *
 *   Permission to use, copy, modify, distribute and sell this software and
 *   its documentation for any purpose is hereby granted without fee,
 *   provided that the above copyright notice appear in all copies and that
 *   both that copyright notice and this permission notice appear in
 *   supporting documentation. CERN makes no representations about the
 *   suitability of this software for any purpose. It is provided "as is"
 *   without expressed or implied warranty.
 */
```

### `ShaderWorkarounds.java` (Apache-2.0)

```text
// Copyright 2020 Grondag
//
//   Licensed under the Apache License, Version 2.0 (the "License");
//   you may not use this file except in compliance with the License.
//   You may obtain a copy of the License at
//
//       http://www.apache.org/licenses/LICENSE-2.0
//
//   Unless required by applicable law or agreed to in writing, software
//   distributed under the License is distributed on an "AS IS" BASIS,
//   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
//   See the License for the specific language governing permissions and
//   limitations under the License.
```


## Compilium V1.1.0-dev.1 source-integrated components

The development source includes selected adaptations of the following independently licensed projects. The upstream authors are credited here and in the source files. Inclusion implies no endorsement.

- **ImmediatelyFast** (RaphiMC/RK_01 and contributors, copyright 2023–2026), LGPL-3.0-or-later, from the supplied 1.5.7-SNAPSHOT+1.20.4 source. Includes adapted font lookup and dynamic vertex/index upload code under `com.soumyajit.compilium.upstream.immediatelyfast`. License in `META-INF/licenses/ImmediatelyFast-LGPL-3.0-or-later.txt`.
- **FerriteCore** (malte0811, copyright 2020), MIT, from the supplied 6.1.1 Minecraft 1.20.5 source. Includes adapted state cache, model resource location and optional model-list compaction code under `com.soumyajit.compilium.ferritecore`. License in `LICENSE-FerriteCore.txt` and `licenses/MIT-FerriteCore.txt` in the JAR; source archive `LICENSES/MIT-FerriteCore.txt`.
- **ModernFix** (embeddedt, copyright 2022), LGPL-3.0-or-later, from the supplied 5.28 release-line source. Includes selected registry, tag, cache and model transformations under `com.soumyajit.compilium.upstream.modernfix`. License in `licenses/ModernFix-LGPL-3.0-or-later.txt` in the JAR; source archive `LICENSES/ModernFix-LGPL-3.0-or-later.txt`.

These adaptations preserve component-level license terms. Full LGPL and GPL texts are included in the corresponding source and JAR license resources. Compilium does not advertise the three upstream mod IDs or include independent copies of their original mod JARs.

The corresponding development source contains the modified source, component-level notices, upstream modification records, and Gradle compilation and recombination instructions. See `BUILD_INSTRUCTIONS.md` for Java 17 build commands. This is an in-progress source integration and redistribution qualification remains pending.
