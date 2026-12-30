package malte0811.ferritecore.classloading;

import com.google.common.base.Preconditions;
import com.google.common.collect.ImmutableMap;
import malte0811.ferritecore.ducks.FastMapStateHolder;
import net.minecraft.world.level.block.state.properties.Property;
import org.apache.commons.io.IOUtils;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Helper to define classes in the com.google.common.collect package without issues due to jar signing and classloaders.
 *
 * <p>Offline verification covers Guava 31.1-jre package-private ABI compatibility, {@code .class_manual} resource
 * layout matching {@code genesis-renderer/build.gradle.kts}, idempotent class definition (avoiding duplicate-define
 * {@link LinkageError} on partial failure retries), and safe fallback publication. Live ModLauncher runtime verification
 * is still required for Forge 47.4.32 {@code TransformingClassLoader} / JPMS {@code privateLookupIn} openness and
 * {@code reobfJar} handling of {@code googleimpl}.</p>
 */
public class FastImmutableMapDefiner {
    private static final Logger LOGGER = LoggerFactory.getLogger("Compilium/FerriteCore");
    private static final Object INIT_LOCK = new Object();

    public static volatile String GOOGLE_ACCESS_PREFIX = "/googleaccess/";
    public static volatile String GOOGLE_ACCESS_SUFFIX = ".class_manual";

    private static volatile MethodHandles.Lookup cachedPrivateLookup;
    private static volatile MethodHandle cachedConstructor;
    private static volatile Throwable cachedFailure;

    private static MethodHandles.Lookup getPrivateLookup() throws IllegalAccessException {
        MethodHandles.Lookup lookup = cachedPrivateLookup;
        if (lookup != null) {
            return lookup;
        }
        synchronized (INIT_LOCK) {
            lookup = cachedPrivateLookup;
            if (lookup == null) {
                lookup = MethodHandles.privateLookupIn(ImmutableMap.class, MethodHandles.lookup());
                cachedPrivateLookup = lookup;
            }
            return lookup;
        }
    }

    /**
     * Initializes the MethodHandle for the constructor of FastMapEntryImmutableMap(FastMapStateHolder).
     * Caches both success and terminal failure to avoid repeated retries causing duplicate-class LinkageError.
     */
    private static MethodHandle getConstructor() {
        MethodHandle ctor = cachedConstructor;
        if (ctor != null) {
            return ctor;
        }
        Throwable priorFailure = cachedFailure;
        if (priorFailure != null) {
            throw new IllegalStateException("FastImmutableMapDefiner previously failed to initialize", priorFailure);
        }
        synchronized (INIT_LOCK) {
            ctor = cachedConstructor;
            if (ctor != null) {
                return ctor;
            }
            priorFailure = cachedFailure;
            if (priorFailure != null) {
                throw new IllegalStateException("FastImmutableMapDefiner previously failed to initialize", priorFailure);
            }
            try {
                // Define access bridges in ImmutableMap's defining classloader before loading googleimpl subclasses.
                defineInAppClassloader("com.google.common.collect.FerriteCoreEntrySetAccess");
                defineInAppClassloader("com.google.common.collect.FerriteCoreImmutableMapAccess");
                defineInAppClassloader("com.google.common.collect.FerriteCoreImmutableCollectionAccess");
                Class<?> map = Class.forName(
                        "malte0811.ferritecore.fastmap.immutable.FastMapEntryImmutableMap",
                        true,
                        FastImmutableMapDefiner.class.getClassLoader()
                );
                MethodHandles.Lookup lookup = MethodHandles.lookup();
                ctor = lookup.findConstructor(map, MethodType.methodType(void.class, FastMapStateHolder.class));
                cachedConstructor = ctor;
                return ctor;
            } catch (Throwable failure) {
                cachedFailure = failure;
                LOGGER.error("Failed to initialize FerriteCore Guava ImmutableMap bridge; property map compaction will fall back to vanilla ImmutableMap", failure);
                if (failure instanceof Error error) {
                    throw error;
                }
                throw new IllegalStateException("Failed to initialize FastImmutableMapDefiner", failure);
            }
        }
    }

    @SuppressWarnings("unchecked")
    public static ImmutableMap<Property<?>, Comparable<?>> makeMap(FastMapStateHolder<?> state) {
        try {
            return (ImmutableMap<Property<?>, Comparable<?>>) getConstructor().invoke(state);
        } catch (Error e) {
            throw e;
        } catch (Throwable x) {
            throw new RuntimeException(x);
        }
    }

    /**
     * Attempts to create a compact property map, returning {@code null} if bridge initialization fails so callers
     * can safely fall back to the vanilla {@link ImmutableMap}.
     */
    @Nullable
    public static ImmutableMap<Property<?>, Comparable<?>> tryMakeMap(FastMapStateHolder<?> state) {
        if (cachedFailure != null) {
            return null;
        }
        try {
            return makeMap(state);
        } catch (RuntimeException | LinkageError ignored) {
            // Failure already logged once in getConstructor() when cachedFailure is recorded.
            return null;
        }
    }

    public static boolean isBridgeAvailable() {
        return cachedConstructor != null && cachedFailure == null;
    }

    public static boolean hasFailed() {
        return cachedFailure != null;
    }

    /** Reads raw bridge bytecode using the configured prefix and suffix. */
    static byte[] readAccessClassBytes(String name, String prefix, String suffix) throws Exception {
        String resourcePath = prefix + name.replace('.', '/') + suffix;
        try (InputStream byteInput = FastImmutableMapDefiner.class.getResourceAsStream(resourcePath)) {
            Preconditions.checkNotNull(byteInput, "Failed to find class bytes for " + name + " at " + resourcePath);
            byte[] bytes = IOUtils.toByteArray(byteInput);
            Preconditions.checkState(bytes.length > 0, "Empty class bytes for " + name + " at " + resourcePath);
            return bytes;
        }
    }

    /** Resets cached initialization state; intended strictly for isolated unit tests. */
    static void resetForTesting() {
        synchronized (INIT_LOCK) {
            cachedConstructor = null;
            cachedFailure = null;
            cachedPrivateLookup = null;
        }
    }

    private static void defineInAppClassloader(String name) throws Exception {
        MethodHandles.Lookup privateLookup = getPrivateLookup();
        // Idempotent check: avoid duplicate-class LinkageError if already defined in ImmutableMap's loader.
        try {
            Class<?> existing = privateLookup.findClass(name);
            Preconditions.checkState(existing.getClassLoader() == ImmutableMap.class.getClassLoader(),
                    "Bridge class %s loaded by unexpected classloader %s", name, existing.getClassLoader());
            return;
        } catch (ClassNotFoundException | IllegalAccessException ignored) {
            // Not yet defined in ImmutableMap's classloader/package; define it below.
        }
        byte[] classBytes = readAccessClassBytes(name, GOOGLE_ACCESS_PREFIX, GOOGLE_ACCESS_SUFFIX);
        Class<?> loaded = privateLookup.defineClass(classBytes);
        Preconditions.checkState(loaded.getClassLoader() == ImmutableMap.class.getClassLoader(),
                "Bridge class %s defined in unexpected classloader %s (expected %s)",
                name, loaded.getClassLoader(), ImmutableMap.class.getClassLoader());
    }
}
