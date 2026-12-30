package com.soumyajit.compilium.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.soumyajit.compilium.config.CompiliumConfigSchema;
import com.soumyajit.compilium.mixin.UpstreamFeaturePolicy;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

final class V110Rc1CompatAndLocalizationTest {

    private static final Path RESOURCES = Path.of("src/main/resources");
    private static final Path COMPILIUM_JAVA = Path.of("src/compilium/java");
    private static final Pattern TRANSLATABLE_PATTERN = Pattern.compile("Component\\.translatable\\(\"([^\"]+)\"");

    @Test
    void compatibilityMatrixEvaluatesCleanlyAcrossStandaloneAndCombinedConfigs() {
        List<boolean[]> matrix = List.of(
                // oculus, iris, modernFix, ferriteCore, immediatelyFast
                new boolean[]{false, false, false, false, false}, // clean standalone
                new boolean[]{true,  false, false, false, false}, // oculus only
                new boolean[]{false, true,  false, false, false}, // iris only
                new boolean[]{false, false, true,  false, false}, // modernFix only
                new boolean[]{false, false, false, true,  false}, // ferriteCore only
                new boolean[]{false, false, false, false, true},  // immediatelyFast only
                new boolean[]{true,  false, true,  true,  true}   // all combined
        );

        for (boolean[] row : matrix) {
            boolean oculus = row[0];
            boolean iris = row[1];
            boolean modernFix = row[2];
            boolean ferriteCore = row[3];
            boolean immediatelyFast = row[4];

            Set<String> loaded = new java.util.HashSet<>();
            if (oculus) loaded.add("oculus");
            if (iris) loaded.add("iris");
            if (modernFix) loaded.add("modernfix");
            if (ferriteCore) loaded.add("ferritecore");
            if (immediatelyFast) loaded.add("immediatelyfast");

            UpstreamFeaturePolicy policy = new UpstreamFeaturePolicy(new java.util.Properties(), true, loaded);

            assertEquals(!modernFix, policy.enabled("com.soumyajit.compilium.upstream.modernfix.mixin.perf.tag_id_caching.TagEntryMixin"),
                    "ModernFix gating mismatch for " + loaded);
            assertEquals(!ferriteCore, policy.enabled("com.soumyajit.compilium.ferritecore.mixin.blockstatecache.FaceSturdyCacheMixin"),
                    "FerriteCore gating mismatch for " + loaded);
            assertEquals(!immediatelyFast, policy.enabled("com.soumyajit.compilium.upstream.immediatelyfast.mixin.FastFontLookupMixin"),
                    "ImmediatelyFast gating mismatch for " + loaded);
            assertEquals(!(immediatelyFast || oculus || iris),
                    policy.enabled("com.soumyajit.compilium.upstream.immediatelyfast.mixin.FastBufferUploadMixin"),
                    "FastBufferUploadMixin gating mismatch for " + loaded);
        }
    }

    @Test
    void allMixinConfigsParseWithValidRefmapsAndPlugins() throws IOException {
        List<String> configs = List.of(
                "compilium.mixins.json",
                "compilium.ferritecore.mixins.json",
                "compilium.immediatelyfast.mixins.json",
                "compilium.modernfix.mixins.json",
                "embeddium.mixins.json"
        );
        for (String name : configs) {
            Path p = RESOURCES.resolve(name);
            assertTrue(Files.exists(p), "Missing mixin config: " + p);
            JsonObject obj = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals("embeddium-refmap.json", obj.get("refmap").getAsString(), "Unexpected refmap in " + name);
            assertTrue(obj.has("plugin") && !obj.get("plugin").getAsString().isBlank(), "Missing plugin in " + name);
            assertTrue(obj.has("package") && !obj.get("package").getAsString().isBlank(), "Missing package in " + name);
        }
    }

    @Test
    void compiliumLocalizationHasZeroMissingKeysAndValidValues() throws IOException {
        Path enUsPath = RESOURCES.resolve("assets/compilium/lang/en_us.json");
        assertTrue(Files.exists(enUsPath), "Missing en_us.json");
        JsonObject enUs = JsonParser.parseString(Files.readString(enUsPath, StandardCharsets.UTF_8)).getAsJsonObject();
        assertTrue(enUs.size() >= 130, "Expected comprehensive en_us.json key set");

        for (Map.Entry<String, JsonElement> entry : enUs.entrySet()) {
            String key = entry.getKey();
            assertFalse(key.isBlank(), "Blank localization key");
            String val = entry.getValue().getAsString();
            assertFalse(val.isBlank(), "Blank translation value for key " + key);
            assertFalse(val.contains("compilium.option."), "Raw option key leak in value for " + key);
        }

        // Verify every Component.translatable("compilium.*") in src/compilium/java resolves in en_us.json
        if (Files.isDirectory(COMPILIUM_JAVA)) {
            try (var stream = Files.walk(COMPILIUM_JAVA)) {
                for (Path file : stream.filter(p -> p.toString().endsWith(".java")).toList()) {
                    String src = Files.readString(file, StandardCharsets.UTF_8);
                    Matcher m = TRANSLATABLE_PATTERN.matcher(src);
                    while (m.find()) {
                        String key = m.group(1);
                        if (key.startsWith("compilium.") || key.startsWith("key.compilium.") || key.startsWith("key.categories.compilium")) {
                            assertTrue(enUs.has(key), "Missing translation key '" + key + "' referenced in " + file);
                        }
                    }
                }
            }
        }
    }

    @Test
    void schemaDefaultsSatisfyNumericBoundsAndValidation() {
        Map<String, Object> defaults = CompiliumConfigSchema.defaultsMap();
        assertDoesNotThrow(() -> CompiliumConfigSchema.validate(defaults));
        for (CompiliumConfigSchema.SettingDefinition def : CompiliumConfigSchema.definitions()) {
            if (def.type() == CompiliumConfigSchema.ValueType.INT || def.type() == CompiliumConfigSchema.ValueType.DOUBLE) {
                double val = ((Number) def.defaultValue()).doubleValue();
                assertTrue(Double.isFinite(val), "Non-finite default for " + def.key());
                assertTrue(val >= def.minValue() && val <= def.maxValue(),
                        "Default " + val + " out of bounds [" + def.minValue() + ", " + def.maxValue() + "] for " + def.key());
            }
        }
    }
}
