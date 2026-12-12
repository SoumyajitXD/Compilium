package com.soumyajit.compilium.mixin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.soumyajit.compilium.config.CompiliumConfig;
import net.minecraftforge.common.ForgeConfigSpec;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class CompiliumMixinVerificationTest {

    private static final List<String> REJECTED_MIXINS = List.of(
            "ParticleLightPositionMixin",
            "EntityRendererCacheMixin",
            "BlockEntityRenderOptimizerMixin",
            "BlockEntityRendererCacheMixin",
            "EntityLightProbeMixin",
            "EntityShadowPosMixin"
    );

    private static final List<String> EXPECTED_DEV8_CONFIG_PATHS = List.of(
            "general.developmentDiagnostics",
            "general.profile",
            "adaptive.targetFps",
            "general.overlay",
            "optimization.skipEmptyParticleBuckets",
            "optimization.particleProviderCache",
            "optimization.entityCullingNoAlloc",
            "optimization.blockEntityDistanceNoAlloc",
            "optimization.fontWidthCache",
            "optimization.stringSplitterWidthNoAlloc",
            "optimization.stringSplitterExtendedNoAlloc",
            "optimization.entityNameTagNoAlloc",
            "adaptive.enabled",
            "adaptive.persistLearning",
            "adaptive.allowExploration",
            "adaptive.maxQualityBudgetOverride",
            "adaptive.tailLatencyWeightOverride",
            "adaptive.allowDiagnosticThrottling",
            "adaptive.allowAmbientParticles",
            "adaptive.minimumAmbientParticleBudget",
            "adaptive.allowEntityDistance",
            "adaptive.minimumEntityDistance",
            "adaptive.allowCloudDistance",
            "adaptive.minimumCloudChunks",
            "adaptive.allowSectionDistance",
            "adaptive.minimumSectionScale",
            "adaptive.allowEntityShadows",
            "adaptive.allowBlockEntityDistance",
            "adaptive.minimumBlockEntityScale",
            "adaptive.allowTextureAnimations",
            "adaptive.maxTextureAnimationInterval",
            "adaptive.allowAmbientTicks",
            "adaptive.minimumAmbientTickScale",
            "rendering.limitCosmeticParticles",
            "rendering.cosmeticParticleBudget"
    );

    @Test
    void mixinsJsonParsesCleanlyAndAllListedClientMixinsExistWithoutRejectedMixins() throws Exception {
        Path mixinsJsonPath = Path.of("src/main/resources/compilium.mixins.json");
        assertTrue(Files.isRegularFile(mixinsJsonPath), "Missing " + mixinsJsonPath.toAbsolutePath());

        String rawJson = Files.readString(mixinsJsonPath, StandardCharsets.UTF_8);
        JsonObject root = JsonParser.parseString(rawJson).getAsJsonObject();

        assertTrue(root.get("required").getAsBoolean());
        assertEquals("com.soumyajit.compilium.mixin", root.get("package").getAsString());
        assertEquals("com.soumyajit.compilium.mixin.CompiliumMixinPlugin", root.get("plugin").getAsString());

        JsonArray clientMixins = root.getAsJsonArray("client");
        assertNotNull(clientMixins);
        assertFalse(clientMixins.isEmpty());

        Path mixinDir = Path.of("src/compilium/java/com/soumyajit/compilium/mixin");
        assertTrue(Files.isDirectory(mixinDir), "Missing " + mixinDir.toAbsolutePath());

        Set<String> listed = new HashSet<>();
        for (JsonElement element : clientMixins) {
            String mixinName = element.getAsString();
            assertFalse(mixinName.isBlank());
            assertTrue(listed.add(mixinName), "Duplicate mixin entry: " + mixinName);

            Path sourceFile = mixinDir.resolve(mixinName + ".java");
            assertTrue(Files.isRegularFile(sourceFile),
                    "Listed client mixin missing source file: " + sourceFile.toAbsolutePath());
        }

        for (String rejected : REJECTED_MIXINS) {
            assertFalse(listed.contains(rejected), "Rejected mixin must not be listed: " + rejected);
            assertFalse(Files.exists(mixinDir.resolve(rejected + ".java")),
                    "Rejected mixin source file must not exist: " + rejected);
        }
    }

    @Test
    void compiliumConfigDefinesAllExpectedDev8Keys() throws Exception {
        Set<String> definedPaths = new HashSet<>();
        for (Field field : CompiliumConfig.class.getFields()) {
            if (ForgeConfigSpec.ConfigValue.class.isAssignableFrom(field.getType())) {
                ForgeConfigSpec.ConfigValue<?> value = (ForgeConfigSpec.ConfigValue<?>) field.get(null);
                assertNotNull(value, "Null config value for field " + field.getName());
                definedPaths.add(String.join(".", value.getPath()));
            }
        }

        for (String expectedKey : EXPECTED_DEV8_CONFIG_PATHS) {
            assertTrue(definedPaths.contains(expectedKey),
                    "Missing expected dev.8 config key: " + expectedKey);
        }
    }
}
