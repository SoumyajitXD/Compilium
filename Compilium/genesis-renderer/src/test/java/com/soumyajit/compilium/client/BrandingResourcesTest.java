package com.soumyajit.compilium.client;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

final class BrandingResourcesTest {
    private static final String GUI_LOGO = "assets/compilium/textures/gui/logo.png";
    private static final String APPROVED_JPEG_HASH = "a5953cf78ff6e52bea1c33e8755202c8f7256d8eb669e886ff31b848796ef207";
    private static final String RUNTIME_PNG_HASH = "22cf8b9c3cac2c3901be8b4ef764c8199769a736da97c0d293b8b671b85ae27b";

    @Test
    void videoSettingsScreenOmitsOverlappingBottomLeftLogoBlit() throws Exception {
        Path screen = Path.of("src/main/java/org/embeddedt/embeddium/gui/EmbeddiumVideoOptionsScreen.java");
        String source = Files.readString(screen);
        assertTrue(source.contains("new ResourceLocation(\"compilium\", \"textures/gui/logo.png\")"));
        assertTrue(source.contains("int LOGO_SIZE = 80;"));
        assertFalse(source.contains("gfx.blit(LOGO_LOCATION,"),
                "Bottom-left logo watermark overlaps chat lines in Video Settings");
    }

    @Test
    void processedRuntimeTextureIsUniqueAndDecodable() throws Exception {
        byte[] texture = uniqueResource(GUI_LOGO);
        assertEquals(RUNTIME_PNG_HASH, sha256(texture));
        assertArrayEquals(Files.readAllBytes(Path.of("src/main/resources", GUI_LOGO)), texture);
        var image = ImageIO.read(new ByteArrayInputStream(texture));
        assertNotNull(image);
        assertEquals(80, image.getWidth());
        assertEquals(80, image.getHeight());
        assertFalse(image.getColorModel().hasAlpha(), "Approved logo has an opaque background");
    }

    @Test
    void existingModListArtworkRemainsTheApprovedOriginal() throws Exception {
        byte[] artwork = uniqueResource("compilium-logo.jpg");
        assertEquals(APPROVED_JPEG_HASH, sha256(artwork));
        var image = ImageIO.read(new ByteArrayInputStream(artwork));
        assertNotNull(image);
        assertEquals(1024, image.getWidth());
        assertEquals(1024, image.getHeight());
        String metadata = Files.readString(Path.of("src/main/resources/META-INF/mods.toml"));
        assertEquals(2, metadata.lines().filter(line -> line.equals("logoFile=\"compilium-logo.jpg\"")).count());
    }

    private static byte[] uniqueResource(String path) throws Exception {
        var matches = Collections.list(BrandingResourcesTest.class.getClassLoader().getResources(path));
        assertEquals(1, matches.size(), "Expected a single processed resource for " + path);
        try (var stream = matches.get(0).openStream()) {
            return stream.readAllBytes();
        }
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
