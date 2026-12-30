package com.soumyajit.compilium.upstream.modernfix.util;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class RegistryListUtilTest {
    @Test
    void growsSequentiallyWithoutChangingLogicalSizeOrExistingIds() {
        ObjectList<Integer> actual = new ObjectArrayList<>(0);
        ObjectList<Integer> expected = new ObjectArrayList<>(0);
        for (int id = 0; id < 500; id++) {
            RegistryListUtil.setSizeSmart(actual, id + 1);
            expected.size(id + 1);
            assertEquals(expected, actual);
            actual.set(id, id);
            expected.set(id, id);
        }
        assertEquals(expected, actual);
    }

    @Test
    void sparseIdsAndShrinkPreserveVanillaListBehavior() {
        ObjectList<String> actual = new ObjectArrayList<>(0);
        RegistryListUtil.setSizeSmart(actual, 3);
        actual.set(0, "zero");
        actual.set(2, "two");
        RegistryListUtil.setSizeSmart(actual, 9);
        assertEquals(Arrays.asList("zero", null, "two", null, null, null, null, null, null), actual);
        RegistryListUtil.setSizeSmart(actual, 2);
        assertEquals(Arrays.asList("zero", null), actual);
        RegistryListUtil.setSizeSmart(actual, 4);
        assertEquals(Arrays.asList("zero", null, null, null), actual);
    }
}
