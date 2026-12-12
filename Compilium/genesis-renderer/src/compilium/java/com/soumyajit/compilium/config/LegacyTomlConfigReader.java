package com.soumyajit.compilium.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lightweight, deterministic TOML reader for migrating legacy Dev.16/Dev.17
 * {@code compilium-client.toml} files into the authoritative Compilium store.
 */
public final class LegacyTomlConfigReader {
    private LegacyTomlConfigReader() { }

    public static Map<String, Object> readFile(Path path) throws IOException {
        return parse(Files.readString(path, StandardCharsets.UTF_8));
    }

    public static Map<String, Object> parse(String content) throws IOException {
        if (content == null) {
            throw new IOException("Null TOML content");
        }
        Map<String, Object> flat = new LinkedHashMap<>();
        String currentSection = "";
        String[] lines = content.split("\\r?\\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = stripComment(lines[i]).trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                String section = line.substring(1, line.length() - 1).trim();
                if (section.isEmpty() || section.startsWith("[") || section.endsWith("]")) {
                    throw new IOException("Invalid TOML section header at line " + (i + 1) + ": " + line);
                }
                currentSection = section;
                continue;
            }
            int eq = line.indexOf('=');
            if (eq <= 0) {
                throw new IOException("Invalid TOML entry at line " + (i + 1) + ": " + line);
            }
            String rawKey = line.substring(0, eq).trim();
            if (rawKey.startsWith("\"") && rawKey.endsWith("\"") && rawKey.length() >= 2) {
                rawKey = rawKey.substring(1, rawKey.length() - 1);
            }
            String fullKey = currentSection.isEmpty() ? rawKey : currentSection + "." + rawKey;
            String rawVal = line.substring(eq + 1).trim();
            if (rawVal.startsWith("[") && !hasClosingBracket(rawVal)) {
                StringBuilder combined = new StringBuilder(rawVal);
                while (++i < lines.length) {
                    String nextPart = stripComment(lines[i]).trim();
                    if (!nextPart.isEmpty()) {
                        combined.append(' ').append(nextPart);
                    }
                    if (hasClosingBracket(combined.toString())) {
                        break;
                    }
                }
                rawVal = combined.toString();
            }
            flat.put(fullKey, parseValue(rawVal, i + 1));
        }
        return flat;
    }

    private static boolean hasClosingBracket(String s) {
        boolean inQuote = false;
        char quoteChar = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inQuote) {
                if (c == '\\') {
                    i++;
                } else if (c == quoteChar) {
                    inQuote = false;
                }
            } else {
                if (c == '"' || c == '\'') {
                    inQuote = true;
                    quoteChar = c;
                } else if (c == ']') {
                    return true;
                }
            }
        }
        return false;
    }

    private static String stripComment(String line) {
        boolean inQuote = false;
        char quoteChar = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (inQuote) {
                if (c == '\\') {
                    i++;
                } else if (c == quoteChar) {
                    inQuote = false;
                }
            } else {
                if (c == '"' || c == '\'') {
                    inQuote = true;
                    quoteChar = c;
                } else if (c == '#') {
                    return line.substring(0, i);
                }
            }
        }
        return line;
    }

    private static Object parseValue(String raw, int lineNum) throws IOException {
        if (raw.isEmpty()) {
            throw new IOException("Empty TOML value at line " + lineNum);
        }
        if ("true".equals(raw)) return Boolean.TRUE;
        if ("false".equals(raw)) return Boolean.FALSE;
        if ((raw.startsWith("\"") && raw.endsWith("\"") && raw.length() >= 2)
                || (raw.startsWith("'") && raw.endsWith("'") && raw.length() >= 2)) {
            return unescape(raw.substring(1, raw.length() - 1));
        }
        if (raw.startsWith("[") && raw.endsWith("]")) {
            return parseArray(raw.substring(1, raw.length() - 1).trim(), lineNum);
        }
        try {
            if (raw.indexOf('.') >= 0 || raw.indexOf('e') >= 0 || raw.indexOf('E') >= 0) {
                return Double.parseDouble(raw);
            }
            return Integer.parseInt(raw);
        } catch (NumberFormatException ex) {
            throw new IOException("Invalid TOML value at line " + lineNum + ": " + raw, ex);
        }
    }

    private static List<String> parseArray(String inner, int lineNum) throws IOException {
        if (inner.isEmpty()) return List.of();
        List<String> items = new ArrayList<>();
        int i = 0;
        while (i < inner.length()) {
            while (i < inner.length() && (Character.isWhitespace(inner.charAt(i)) || inner.charAt(i) == ',')) {
                i++;
            }
            if (i >= inner.length()) break;
            char quote = inner.charAt(i);
            if (quote != '"' && quote != '\'') {
                throw new IOException("Expected quoted string in TOML array at line " + lineNum);
            }
            i++;
            StringBuilder sb = new StringBuilder();
            boolean closed = false;
            while (i < inner.length()) {
                char c = inner.charAt(i++);
                if (c == '\\' && quote == '"' && i < inner.length()) {
                    sb.append(inner.charAt(i++));
                } else if (c == quote) {
                    closed = true;
                    break;
                } else {
                    sb.append(c);
                }
            }
            if (!closed) {
                throw new IOException("Unterminated string in TOML array at line " + lineNum);
            }
            items.add(sb.toString());
        }
        return List.copyOf(items);
    }

    private static String unescape(String s) {
        if (s.indexOf('\\') < 0) return s;
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                switch (n) {
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case '\\' -> sb.append('\\');
                    case '"' -> sb.append('"');
                    default -> sb.append(n);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
