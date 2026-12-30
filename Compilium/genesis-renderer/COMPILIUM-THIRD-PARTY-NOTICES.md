# Third-Party Notices — Compilium V1.0.0

This document accompanies the Compilium V1.0.0 distribution (`compilium-1.0.0.jar`) and summarizes the third-party components, licenses, copyright notices, and source-availability terms for all bundled and derived code.

## License Overview

- **Compilium** (`com.soumyajit.compilium.*`): Licensed under **Apache-2.0**, Copyright (c) 2026 Soumyajit Biswas. Full text in `COMPILIUM-LICENSE`.
- **Embeddium / Sodium / Rubidium** (`me.jellysquid.mods.sodium.*`, `net.caffeinemc.mods.sodium.*`, `org.embeddedt.embeddium.*`): Licensed under **LGPL-3.0-only**. Full license texts in `COPYING` (GPL-3.0) and `COPYING.LESSER` (LGPL-3.0). Upstream credits: JellySquid and the CaffeineMC team, embeddedt, NanoLive, Asek3, XFactHD, Pepper, CelestialAbyss, and input-Here.
- **Reese's Sodium Options** (GUI/options screen portions): Licensed under **MIT**, Copyright (c) 2021 FlashyReese. Full text in `licenses/rso.txt`.
- **MixinExtras Forge 0.3.5** (bundled via Jar-in-Jar at `META-INF/jarjar/mixinextras-forge-0.3.5.jar`): Licensed under **MIT**, Copyright (c) 2022-present LlamaLad7. Full text in `LICENSE_MixinExtras` inside the nested JAR and reproduced below.
- **ASM `ClassReader`-derived parser** (`org/embeddedt/embeddium/taint/scanning/ClassConstantPoolParser.java`): Licensed under **BSD-3-Clause**, Copyright (c) 2000-2011 INRIA, France Telecom.
- **FastUtil `MergeSort`** (`me/jellysquid/mods/sodium/client/util/sorting/MergeSort.java`): Dual notice — **Apache-2.0**, Copyright (C) 2002-2017 Sebastiano Vigna, and **CERN permission notice**, Copyright (C) 1999 CERN.
- **Canvas `ShaderWorkarounds`** (`me/jellysquid/mods/sodium/client/gl/shader/ShaderWorkarounds.java`): Licensed under **Apache-2.0**, Copyright 2020 Grondag.
- **Iris-ported mipmap mixins** (`MipmapHelperMixin.java`, `SpriteContentsMixin.java`): Ported from `IrisShaders/Iris` (`@author coderbot`), licensed under **LGPL-3.0-only** via Embeddium.
- **Immersive Engineering wire compatibility** (`ImmersiveConnectionRenderer.java`): Originates from `malte0811/rubie`, distributed in Rubidium/Embeddium with permission under **LGPL-3.0**.

## Reproduced source notices

The following notices are reproduced from the corresponding source files. The complete Apache-2.0 text is supplied in COMPILIUM-LICENSE.


### ClassConstantPoolParser.java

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
 * INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
 * SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
 * SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
 * WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
 * OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */

```

### MergeSort.java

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
 *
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

### ShaderWorkarounds.java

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

### MixinExtras 0.3.5 (MIT)

```text
MIT License

Copyright (c) 2022-present LlamaLad7

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Compilium Modifications & Corresponding Source

Compilium V1.0.0 combines the Embeddium-derived LGPL-3.0-only renderer with Compilium's Apache-2.0 optimization, adaptive engine, configuration transaction, extras, and diagnostics modules. Modifications to the Embeddium-derived renderer include Compilium Video Settings integration, transaction-coordinated Apply handling, F3 renderer/adaptive/shader presentation, chunk-column snapshot cache invalidation, and compatibility gating.

Complete corresponding source and Gradle build scripts for V1.0.0 are provided in the release archive (`source/compilium-1.0.0-source.zip`). To rebuild from source with JDK 17:
`cd genesis-renderer && ./gradlew --no-daemon test reobfJar`




## Compilium V1.1.0-dev.1 source-integrated components

The development source includes selected adaptations of the following independently licensed projects. The upstream authors are credited here and in the source files. Inclusion implies no endorsement.

- **ImmediatelyFast** (RaphiMC/RK_01 and contributors, copyright 2023–2026), LGPL-3.0-or-later, from the supplied 1.5.7-SNAPSHOT+1.20.4 source. Includes adapted font lookup and dynamic vertex/index upload code under `com.soumyajit.compilium.upstream.immediatelyfast`. License in `META-INF/licenses/ImmediatelyFast-LGPL-3.0-or-later.txt`.
- **FerriteCore** (malte0811, copyright 2020), MIT, from the supplied 6.1.1 Minecraft 1.20.5 source. Includes adapted state cache, model resource location and optional model-list compaction code under `com.soumyajit.compilium.ferritecore`. License in `LICENSE-FerriteCore.txt` and `licenses/MIT-FerriteCore.txt` in the JAR; source archive `LICENSES/MIT-FerriteCore.txt`.
- **ModernFix** (embeddedt, copyright 2022), LGPL-3.0-or-later, from the supplied 5.28 release-line source. Includes selected registry, tag, cache and model transformations under `com.soumyajit.compilium.upstream.modernfix`. License in `licenses/ModernFix-LGPL-3.0-or-later.txt` in the JAR; source archive `LICENSES/ModernFix-LGPL-3.0-or-later.txt`.

These adaptations preserve component-level license terms. Full LGPL and GPL texts are included in the corresponding source and JAR license resources. Compilium does not advertise the three upstream mod IDs or include independent copies of their original mod JARs.

The corresponding development source contains the modified source, component-level notices, upstream modification records, and Gradle compilation and recombination instructions. See `BUILD_INSTRUCTIONS.md` for Java 17 build commands. This is an in-progress source integration and redistribution qualification remains pending.
