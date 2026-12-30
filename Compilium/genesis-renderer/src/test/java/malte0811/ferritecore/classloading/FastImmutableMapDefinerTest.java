package malte0811.ferritecore.classloading;

import com.google.common.collect.ImmutableMap;
import malte0811.ferritecore.ducks.FastMapStateHolder;
import malte0811.ferritecore.fastmap.FastMap;
import malte0811.ferritecore.fastmap.MockFMStateHolder;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class FastImmutableMapDefinerTest {
    private static final BooleanProperty FLAG = BooleanProperty.create("flag");
    private String originalPrefix;
    private String originalSuffix;

    @BeforeEach
    void captureDefaults() {
        originalPrefix = FastImmutableMapDefiner.GOOGLE_ACCESS_PREFIX;
        originalSuffix = FastImmutableMapDefiner.GOOGLE_ACCESS_SUFFIX;
        FastImmutableMapDefiner.resetForTesting();
    }

    @AfterEach
    void restoreDefaults() {
        FastImmutableMapDefiner.GOOGLE_ACCESS_PREFIX = originalPrefix;
        FastImmutableMapDefiner.GOOGLE_ACCESS_SUFFIX = originalSuffix;
        FastImmutableMapDefiner.resetForTesting();
    }

    private static FastMapStateHolder<String> sampleHolder() {
        Map<Property<?>, Comparable<?>> trueMap = Map.of(FLAG, true);
        Map<Property<?>, Comparable<?>> falseMap = Map.of(FLAG, false);
        Map<Map<Property<?>, Comparable<?>>, String> values = Map.of(trueMap, "on", falseMap, "off");
        FastMap<String> fastMap = new FastMap<>(List.of(FLAG), values, false);
        return new MockFMStateHolder<>(fastMap, fastMap.getIndexOf(trueMap));
    }

    @Test
    void readAccessClassBytesReportsMissingResourceClearly() {
        Exception failure = assertThrows(
                NullPointerException.class,
                () -> FastImmutableMapDefiner.readAccessClassBytes(
                        "com.google.common.collect.DoesNotExist",
                        "/missing-prefix/",
                        ".class_manual"
                )
        );
        assertTrue(failure.getMessage().contains("/missing-prefix/com/google/common/collect/DoesNotExist.class_manual"));
    }

    @Test
    void concurrentMakeMapWithTestClasspathIsSafeAndIdempotent() throws Exception {
        FastImmutableMapDefiner.GOOGLE_ACCESS_PREFIX = "/";
        FastImmutableMapDefiner.GOOGLE_ACCESS_SUFFIX = ".class";
        var holder = sampleHolder();
        var executor = Executors.newFixedThreadPool(4);
        try {
            Callable<ImmutableMap<Property<?>, Comparable<?>>> create = () -> {
                var map = FastImmutableMapDefiner.makeMap(holder);
                assertEquals(Map.of(FLAG, true), new HashMap<>(map));
                return map;
            };
            for (var future : executor.invokeAll(List.of(create, create, create, create))) {
                assertNotNull(future.get());
            }
            assertTrue(FastImmutableMapDefiner.isBridgeAvailable());
            assertFalse(FastImmutableMapDefiner.hasFailed());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void missingResourceFallsBackCleanlyViaTryMakeMap() {
        FastImmutableMapDefiner.GOOGLE_ACCESS_PREFIX = "/nonexistent-googleaccess/";
        FastImmutableMapDefiner.GOOGLE_ACCESS_SUFFIX = ".class_missing";
        // Direct byte read must still report the missing resource clearly.
        assertThrows(NullPointerException.class, () ->
                FastImmutableMapDefiner.readAccessClassBytes(
                        "com.google.common.collect.FerriteCoreImmutableMapAccess",
                        FastImmutableMapDefiner.GOOGLE_ACCESS_PREFIX,
                        FastImmutableMapDefiner.GOOGLE_ACCESS_SUFFIX));
        // On test classpath where bridge classes are already defined in ImmutableMap's loader,
        // tryMakeMap() must reuse them idempotently without throwing LinkageError.
        var holder = sampleHolder();
        assertNotNull(FastImmutableMapDefiner.tryMakeMap(holder));
        assertNotNull(FastImmutableMapDefiner.tryMakeMap(holder));
    }
}
