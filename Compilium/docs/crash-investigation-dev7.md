# Crash investigation: reported dev.7 work

## Evidence and version identity

The supplied `latest.log` and `crash-2026-12-07_06.12.18-client.txt` were read without modifying them. The log identifies the loaded file as `compilium-1.0.0-dev.8.jar`, not dev.6. It reports Forge 47.4.29, Embeddium 0.3.31 and Oculus 1.8.0. The installed Compilium JAR and recovered `dist/compilium-1.0.0-dev.8.jar` both have SHA-256 `95240EAC80D334D1E96E0DBFDA3B2DEE5A008E5188811785025F472D803C97E3`. Historical `dist/compilium-1.0.0-dev.6.jar` has SHA-256 `4FD1D3FC17F5B635E2F58A1D5A14E68126412EBC1100562A872222B28525E96E`. The historical dev.6 JAR does not contain `StringSplitterMixin`; dev.7 and dev.8 do. Their refmaps lack the `widthProvider` field mapping. Thus the crash cannot be attributed to introduction in dev.6; this evidence identifies it in the later dev.7 and dev.8 artifacts.

The path originally supplied as the project directory contains older source, whereas the sibling `Compilium-git-integration` checkout contains the recovered later source and historical artifacts. Its existing uncommitted work must be preserved.

## Failure and cause

During client initialization, construction of Minecraft's font loads `net.minecraft.client.StringSplitter`. Mixin applies `compilium.mixins.json:StringSplitterMixin`. The causal chain is:

1. `MixinTransformerError`: unexpected critical transformation error.
2. `MixinApplyError`: Compilium's `StringSplitterMixin` failed during apply.
3. `InvalidMixinException`: `@Shadow` field `widthProvider` was not found on `net.minecraft.client.StringSplitter`, with `compilium.refmap.json` in use.

The production mixin class retained the development field name `widthProvider`; the production field is `f_92333_`. The affected shadow had no field entry in the packaged refmap. This directly identifies Compilium as the cause of this failure. Oculus and Embeddium were installed, but the exception does not establish either as the cause or establish a mixin conflict. The earlier Yggdrasil public-key and authentication errors are separate logged failures; the supplied evidence does not show them causing this fatal transformation error.

## Change and validation limits

`StringSplitterMixin` now accesses the field through a Mixin `@Accessor("widthProvider")`, allowing the Mixin annotation processor to emit the field mapping. The generated refmap from an offline Java compilation contains `widthProvider` mapped to `f_92333_:Lnet/minecraft/client/StringSplitter$WidthProvider;`. `verifyProductionJar` now checks that exact entry when the mixin is included. Required mixin validation was not globally weakened.

The earlier offline verification checked selected injection mappings and packaging, but did not verify this shadow against production mappings; development runs also use development names. A successful compile or refmap check does not apply the actual production transformations or validate the combined installed mod stack. The production JAR gate, other mixin targets and the user's exact startup sequence must be validated separately. The crash should not be called conclusively resolved until the developer repeats the affected startup with the new artifact and supplies the outcome. Additional defects after this first fatal failure remain possible.

## dev.10 evidence update

The only files in the supplied CompiliumLogs folder were last written 2026-12-07 06:12:18; the crash report identifies `compilium-1.0.0-dev.8.jar`. The supplied dev.9 candidate was written at 15:58 and commit bf8d9fe at 16:00 local time on the same date. No newer runtime evidence is present. The dev.8 `StringSplitter` missing shadow mapping remains the identified crash, and the dev.9 accessor correction has not been proven in a client launch.
