package com.soumyajit.compilium.ferritecore;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Standalone object-graph fixture. Counts distinct retained value objects
 * under equal input loads; timings cover allocation and canonicalization.
 */
public final class FerriteMemoryFixture {
    private static final int COUNT = 100_000;

    private FerriteMemoryFixture() {
    }

    public static void main(String[] args) {
        boolean deduplicate = args.length == 1 && args[0].equals("deduplicate");
        System.out.println("mode,trial,elapsed_ns,distinct_arrays,distinct_strings,checksum");
        for (int trial = -3; trial < 7; trial++) {
            boolean[][] arrays = new boolean[COUNT][];
            String[] variants = new String[COUNT];
            long start = System.nanoTime();
            for (int i = 0; i < COUNT; i++) {
                boolean[] shape = new boolean[18];
                int pattern = i % 64;
                for (int bit = 0; bit < 6; bit++) {
                    shape[bit] = (pattern & (1 << bit)) != 0;
                }
                String variant = new String("variant=" + pattern);
                arrays[i] = deduplicate ? FaceSturdyDeduplicator.canonicalize(shape) : shape;
                variants[i] = deduplicate ? VariantDeduplicator.canonicalize(variant) : variant;
            }
            long elapsed = System.nanoTime() - start;
            Set<boolean[]> arrayIdentities = Collections.newSetFromMap(new IdentityHashMap<>());
            Set<String> stringIdentities = Collections.newSetFromMap(new IdentityHashMap<>());
            long checksum = 0;
            for (int i = 0; i < COUNT; i++) {
                arrayIdentities.add(arrays[i]);
                stringIdentities.add(variants[i]);
                for (boolean value : arrays[i]) {
                    checksum += value ? 1 : 0;
                }
                checksum += variants[i].hashCode();
            }
            if (trial >= 0) {
                System.out.printf("%s,%d,%d,%d,%d,%d%n",
                        deduplicate ? "deduplicate" : "vanilla-value-fixture",
                        trial, elapsed, arrayIdentities.size(), stringIdentities.size(), checksum);
            }
        }
    }
}
