package org.embeddedt.embeddium.gradle.fabric.remapper;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;

import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;

public class DownloadOfficialMappingsTask {

    private static final Map<String, String> PINNED_CLIENT_MAPPINGS_SHA256 = Map.of(
        "1.20.1", "67bfc33ef0c7103f002d6ac134f8eddd3d67e2ce45d266e83816d1a2e2c9b01d"
    );

    private static final Map<String, String> PINNED_CLIENT_MAPPINGS_SHA1 = Map.of(
        "1.20.1", "6c48521eed01fe2e8ecdadbd5ae348415f3c47da"
    );

    public static void run(String targetVersion, File outputFile) throws IOException {
        URL url = new URL("https://launchermeta.mojang.com/mc/game/version_manifest_v2.json");
        JsonObject versionManifest;
        try (InputStream stream = url.openStream()) {
            versionManifest = (JsonObject) JsonParser.parseReader(new JsonReader(new InputStreamReader(stream, StandardCharsets.UTF_8)));
        }
        System.out.println("Downloaded launcher manifest.");
        var versionArray = versionManifest.getAsJsonArray("versions");
        URL targetURL = null;
        for (var element : versionArray) {
            if (element.getAsJsonObject().get("id").getAsJsonPrimitive().getAsString().equals(targetVersion)) {
                targetURL = new URL(element.getAsJsonObject().get("url").getAsJsonPrimitive().getAsString());
                break;
            }
        }
        if (targetURL == null) {
            throw new IllegalArgumentException("No version info found for " + targetVersion);
        }
        JsonObject targetManifest;
        try (InputStream stream = targetURL.openStream()) {
            targetManifest = (JsonObject) JsonParser.parseReader(new JsonReader(new InputStreamReader(stream, StandardCharsets.UTF_8)));
        }
        System.out.println("Downloaded " + targetVersion + " manifest.");
        JsonObject clientMappings = targetManifest.getAsJsonObject("downloads").getAsJsonObject("client_mappings");
        URL mappingsURL = new URL(clientMappings.getAsJsonPrimitive("url").getAsString());
        String manifestSha1 = clientMappings.getAsJsonPrimitive("sha1").getAsString().toLowerCase();

        String pinnedSha1 = PINNED_CLIENT_MAPPINGS_SHA1.get(targetVersion);
        if (pinnedSha1 != null && !pinnedSha1.equals(manifestSha1)) {
            throw new IOException("Mojang manifest client_mappings SHA-1 mismatch for " + targetVersion
                + ": expected pinned " + pinnedSha1 + ", got " + manifestSha1);
        }

        if (outputFile.getParentFile() != null) {
            outputFile.getParentFile().mkdirs();
        }
        File tempFile = new File(outputFile.getParentFile(), outputFile.getName() + ".tmp");
        try (InputStream is = mappingsURL.openStream()) {
            byte[] mappings = is.readAllBytes();
            System.out.println("Downloaded " + targetVersion + " mappings (" + mappings.length + " bytes).");
            verifyBytes(targetVersion, mappings, manifestSha1);
            Files.write(tempFile.toPath(), mappings);
            Files.move(tempFile.toPath(), outputFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(tempFile.toPath());
            throw e;
        }
    }

    public static void verifyExistingFile(String targetVersion, File file) throws IOException {
        if (!file.isFile()) {
            throw new IOException("Mappings file does not exist: " + file.getAbsolutePath());
        }
        byte[] bytes = Files.readAllBytes(file.toPath());
        String expectedSha1 = PINNED_CLIENT_MAPPINGS_SHA1.get(targetVersion);
        verifyBytes(targetVersion, bytes, expectedSha1);
    }

    private static void verifyBytes(String targetVersion, byte[] bytes, String expectedSha1) throws IOException {
        if (bytes.length == 0) {
            throw new IOException("Mappings file is empty for Minecraft " + targetVersion);
        }
        if (expectedSha1 != null) {
            String actualSha1 = digestHex("SHA-1", bytes);
            if (!expectedSha1.equalsIgnoreCase(actualSha1)) {
                throw new IOException("Mappings SHA-1 verification failed for " + targetVersion
                    + ": expected " + expectedSha1 + ", got " + actualSha1);
            }
        }
        String pinnedSha256 = PINNED_CLIENT_MAPPINGS_SHA256.get(targetVersion);
        if (pinnedSha256 != null) {
            String actualSha256 = digestHex("SHA-256", bytes);
            if (!pinnedSha256.equalsIgnoreCase(actualSha256)) {
                throw new IOException("Mappings SHA-256 verification failed for " + targetVersion
                    + ": expected " + pinnedSha256 + ", got " + actualSha256);
            }
        }
    }

    private static String digestHex(String algorithm, byte[] bytes) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance(algorithm);
            byte[] digest = md.digest(bytes);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("Missing digest algorithm " + algorithm, e);
        }
    }
}
