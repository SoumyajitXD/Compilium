package com.soumyajit.compilium.ferritecore;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class FerriteCoreDeduplicationTest {
    @Test
    void faceSturdyPreservesEveryBooleanAndCanonicalizesEquivalentArrays() {
        boolean[] original = new boolean[18];
        original[11] = true;
        boolean[] canonical = FaceSturdyDeduplicator.canonicalize(original);
        assertArrayEquals(original, canonical);
        assertSame(canonical, FaceSturdyDeduplicator.canonicalize(original.clone()));
        boolean[] distinct = original.clone();
        distinct[1] = true;
        assertNotSame(canonical, FaceSturdyDeduplicator.canonicalize(distinct));
        assertArrayEquals(distinct, FaceSturdyDeduplicator.canonicalize(distinct));
        assertFalse(canonical[1]);
    }

    @Test
    void variantsPreserveValueAndOnlyShareEqualStrings() {
        String variant = new String("facing=north,lit=true");
        String canonical = VariantDeduplicator.canonicalize(variant);
        assertEquals(variant, canonical);
        assertSame(canonical, VariantDeduplicator.canonicalize(new String(variant)));
        String other = "facing=south,lit=true";
        assertEquals(other, VariantDeduplicator.canonicalize(other));
        assertNotSame(canonical, VariantDeduplicator.canonicalize(other));
    }

    @Test
    void concurrentFaceSturdyLookupsAndVariantLookupsAreConsistent() throws Exception {
        var executor = Executors.newFixedThreadPool(4);
        try {
            boolean[] expected = new boolean[18];
            Arrays.fill(expected, true);
            boolean[] canonical = FaceSturdyDeduplicator.canonicalize(expected);
            String variant = VariantDeduplicator.canonicalize(new String("ferrite=concurrent"));
            Callable<Void> verify = () -> {
                for (int i = 0; i < 500; i++) {
                    assertSame(canonical, FaceSturdyDeduplicator.canonicalize(expected.clone()));
                    assertSame(variant, VariantDeduplicator.canonicalize(new String(variant)));
                }
                return null;
            };
            for (var future : executor.invokeAll(List.of(verify, verify, verify, verify))) {
                future.get();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void deduplicatorsRemainBoundedAndSupportExplicitClear() {
        FaceSturdyDeduplicator.clear();
        VariantDeduplicator.clear();
        try {
            for (int i = 0; i < 4200; i++) {
                boolean[] bits = new boolean[13];
                for (int b = 0; b < bits.length; b++) {
                    bits[b] = ((i >>> b) & 1) != 0;
                }
                FaceSturdyDeduplicator.canonicalize(bits);
            }
            assertTrue(FaceSturdyDeduplicator.size() <= 4096);
            FaceSturdyDeduplicator.clear();
            assertEquals(0, FaceSturdyDeduplicator.size());

            // Keep strong references briefly so WeakHashMap entries are live when testing cap.
            var strongVariants = new java.util.ArrayList<String>(8300);
            for (int i = 0; i < 8300; i++) {
                String s = VariantDeduplicator.canonicalize(new String("v=" + i));
                strongVariants.add(s);
            }
            assertTrue(VariantDeduplicator.size() <= 8192);
            VariantDeduplicator.clear();
            assertEquals(0, VariantDeduplicator.size());
        } finally {
            FaceSturdyDeduplicator.clear();
            VariantDeduplicator.clear();
        }
    }
}
