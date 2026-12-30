package com.soumyajit.compilium.upstream.immediatelyfast;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ImmediatelyFastFontAtlasTest {
    @Test
    void resizesVanillaSizeWhenEnabled() {
        assertEquals(2048, FontAtlasPolicy.resolveSize(true, 256));
        assertEquals(2048F, FontAtlasPolicy.resolveSize(true, 256F));
        assertTrue(FontAtlasPolicy.isValidTextureSize(2048));
    }

    @Test
    void preservesVanillaSizeWhenDisabled() {
        assertEquals(256, FontAtlasPolicy.resolveSize(false, 256));
        assertEquals(256F, FontAtlasPolicy.resolveSize(false, 256F));
        assertTrue(FontAtlasPolicy.isValidTextureSize(256));
    }

    @Test
    void leavesUnrelatedConstantsUntouched() {
        assertEquals(512, FontAtlasPolicy.resolveSize(true, 512));
        assertEquals(128F, FontAtlasPolicy.resolveSize(true, 128F));
        assertFalse(FontAtlasPolicy.isValidTextureSize(1024));
    }
}
