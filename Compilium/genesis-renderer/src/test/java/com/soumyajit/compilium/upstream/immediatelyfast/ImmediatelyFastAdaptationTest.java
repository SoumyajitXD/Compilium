package com.soumyajit.compilium.upstream.immediatelyfast;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ImmediatelyFastAdaptationTest {
    @Test
    void defaultAndUniformFontFollowSingleVanillaRename() {
        Object defaultFont = new Object();
        Object uniformFont = new Object();
        Object custom = new Object();
        var lookup = new FontLookupSnapshot<>(
                Map.of("default", defaultFont, "uniform", uniformFont, "custom", custom),
                Map.of("default", "uniform", "uniform", "custom"), "default", "uniform");
        assertSame(uniformFont, lookup.lookup("default"));
        assertSame(custom, lookup.lookup("uniform"));
        assertSame(custom, lookup.lookup("custom"));
        assertNull(lookup.lookup("unknown"));
    }

    @Test
    void missingRenameDestinationFallsBackToOriginalLookup() {
        var lookup = new FontLookupSnapshot<>(
                Map.of("default", new Object()), Map.of("default", "missing"), "default", "uniform");
        assertNull(lookup.lookup("default"));
        assertNull(lookup.lookup(null));
    }

    @Test
    void regeneratedLookupIsIndependentOfOldGeneration() {
        Object oldFont = new Object();
        Object newFont = new Object();
        Map<String, Object> fonts = new HashMap<>();
        fonts.put("default", oldFont);
        var old = new FontLookupSnapshot<>(fonts, Map.of(), "default", "uniform");
        fonts.put("default", newFont);
        var fresh = new FontLookupSnapshot<>(fonts, Map.of(), "default", "uniform");
        assertSame(oldFont, old.lookup("default"));
        assertSame(newFont, fresh.lookup("default"));
    }

    @Test
    void fontLookupSkipsNullEntriesAndSupportsReferenceIdentityFastPath() {
        String defaultId = new String("default");
        String uniformId = new String("uniform");
        Object defaultFont = new Object();
        Object uniformFont = new Object();
        Map<String, Object> fonts = new HashMap<>();
        fonts.put(defaultId, defaultFont);
        fonts.put(uniformId, uniformFont);
        fonts.put("broken", null);
        fonts.put(null, new Object());
        Map<String, String> renames = new HashMap<>();
        renames.put(null, "default");
        renames.put("uniform", null);
        var lookup = new FontLookupSnapshot<>(fonts, renames, defaultId, uniformId);
        assertSame(defaultFont, lookup.lookup(defaultId));
        assertSame(defaultFont, lookup.lookup(new String("default")));
        assertNull(lookup.lookup(uniformId));
        assertNull(lookup.lookup("broken"));
    }

    @Test
    void bufferReuseRequiresKnownAllocationDynamicUsageAndCompatibleVendor() {
        assertTrue(BufferUploadPolicy.supportsGpu("Intel"));
        assertTrue(BufferUploadPolicy.supportsGpu("NVIDIA Corporation"));
        assertFalse(BufferUploadPolicy.supportsGpu("Apple Inc."));
        assertFalse(BufferUploadPolicy.supportsGpu("apple silicon"));
        assertFalse(BufferUploadPolicy.supportsGpu(""));
        assertFalse(BufferUploadPolicy.supportsGpu("   "));
        assertFalse(BufferUploadPolicy.supportsGpu(null));
        assertFalse(BufferUploadPolicy.canReuse(true, true, -1, 1));
        assertFalse(BufferUploadPolicy.canReuse(true, true, 0, 0));
        assertFalse(BufferUploadPolicy.canReuse(true, true, 1024, 0));
        assertFalse(BufferUploadPolicy.canReuse(true, true, 1024, 2048));
        assertFalse(BufferUploadPolicy.canReuse(true, false, 1024, 512));
        assertFalse(BufferUploadPolicy.canReuse(false, true, 1024, 512));
        assertTrue(BufferUploadPolicy.canReuse(true, true, 1024, 512));
        assertTrue(BufferUploadPolicy.canReuse(true, true, 1024, 1024));
    }
}
