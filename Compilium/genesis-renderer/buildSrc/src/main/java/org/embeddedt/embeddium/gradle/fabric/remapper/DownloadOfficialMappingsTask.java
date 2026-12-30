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
import java.util.HexFormat;

public class DownloadOfficialMappingsTask {

    private static final String MAPPINGS_1_20_1_SHA256 = "67bfc33ef0c7103f002d6ac134f8eddd3d67e2ce45d266e83816d1a2e2c9b01d";

    public static void verify(String targetVersion, File file) throws IOException {
        if (!"1.20.1".equals(targetVersion)) {
            throw new IOException("No pinned official mappings digest for Minecraft " + targetVersion);
        }
        try {
            String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file.toPath())));
            if (!MAPPINGS_1_20_1_SHA256.equals(actual)) {
                throw new IOException("Official mappings SHA-256 mismatch for " + file);
            }
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 unavailable", e);
        }
    }

    public static void run(String targetVersion, File outputFile) throws IOException {
        URL url = new URL("https://launchermeta.mojang.com/mc/game/version_manifest_v2.json");
        JsonObject versionManifest;
        try(InputStream stream = url.openStream()) {
           versionManifest = (JsonObject)JsonParser.parseReader(new JsonReader(new InputStreamReader(stream, StandardCharsets.UTF_8)));
        }
        System.out.println("Downloaded launcher manifest.");
        var versionArray = versionManifest.getAsJsonArray("versions");
        URL targetURL = null;
        for(var element : versionArray) {
            if(element.getAsJsonObject().get("id").getAsJsonPrimitive().getAsString().equals(targetVersion)) {
                targetURL = new URL(element.getAsJsonObject().get("url").getAsJsonPrimitive().getAsString());
                break;
            }
        }
        if(targetURL == null) {
            throw new IllegalArgumentException("No version info found for " + targetVersion);
        }
        JsonObject targetManifest;
        try(InputStream stream = targetURL.openStream()) {
            targetManifest = (JsonObject)JsonParser.parseReader(new JsonReader(new InputStreamReader(stream, StandardCharsets.UTF_8)));
        }
        System.out.println("Downloaded " + targetVersion + " manifest.");
        URL mappingsURL = new URL(targetManifest.getAsJsonObject("downloads").getAsJsonObject("client_mappings").getAsJsonPrimitive("url").getAsString());
        File temporary = File.createTempFile("embeddium-mappings-", ".tmp", outputFile.getParentFile());
        try {
            try (InputStream is = mappingsURL.openStream()) {
                Files.copy(is, temporary.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            verify(targetVersion, temporary);
            Files.move(temporary.toPath(), outputFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            System.out.println("Downloaded and verified " + targetVersion + " mappings.");
        } finally {
            Files.deleteIfExists(temporary.toPath());
        }
    }
}
