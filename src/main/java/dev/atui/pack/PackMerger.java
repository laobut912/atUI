package dev.atui.pack;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Smart resource pack merger combining external third-party packs (Nexo, ItemsAdder, Oraxen,
 * CraftEngine, or custom ZIPs) with atUI's generated assets without clobbering font providers,
 * sprite atlases, or {@code pack.mcmeta} overlays.
 */
public final class PackMerger {

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();

    public record MergeReport(
            List<String> mergedSources,
            int importedEntries,
            int mergedJsonFiles,
            List<String> warnings
    ) {
        public static final MergeReport EMPTY = new MergeReport(List.of(), 0, 0, List.of());
    }

    public record MergeResult(Map<String, byte[]> entries, MergeReport report) {}

    private PackMerger() {}

    public static MergeResult merge(
            Map<String, byte[]> atUiEntries,
            List<ExternalPackDetector.DetectedPack> externalPacks,
            Logger logger
    ) {
        if (externalPacks == null || externalPacks.isEmpty()) {
            return new MergeResult(atUiEntries, MergeReport.EMPTY);
        }

        Map<String, byte[]> combined = new LinkedHashMap<>();
        List<String> mergedSources = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int importedEntries = 0;
        int mergedJsonFiles = 0;

        // 1. Import all external packs in deterministic order
        for (ExternalPackDetector.DetectedPack ext : externalPacks) {
            if (!ext.zipExists() || !Files.isRegularFile(ext.zipPath())) {
                continue;
            }
            try (ZipFile zf = new ZipFile(ext.zipPath().toFile())) {
                int countFromZip = 0;
                Enumeration<? extends ZipEntry> entries = zf.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry ze = entries.nextElement();
                    if (ze.isDirectory()) continue;
                    String name = normalizeZipName(ze.getName());
                    if (name == null) continue;

                    byte[] bytes;
                    try (InputStream is = zf.getInputStream(ze)) {
                        bytes = is.readAllBytes();
                    }

                    if (combined.containsKey(name)) {
                        byte[] mergedJson = trySmartJsonMerge(name, combined.get(name), bytes);
                        if (mergedJson != null) {
                            combined.put(name, mergedJson);
                            mergedJsonFiles++;
                        } else {
                            combined.put(name, bytes);
                        }
                    } else {
                        combined.put(name, bytes);
                    }
                    countFromZip++;
                }
                importedEntries += countFromZip;
                mergedSources.add(ext.source() + " (" + countFromZip + " files)");
            } catch (IOException ex) {
                String warn = "Could not read external pack '" + ext.source() + "': " + ex.getMessage();
                warnings.add(warn);
                if (logger != null) {
                    logger.warning(warn);
                }
            }
        }

        if (mergedSources.isEmpty()) {
            return new MergeResult(atUiEntries, new MergeReport(List.of(), 0, 0, List.copyOf(warnings)));
        }

        // 2. Overlay atUI's entries cleanly on top with smart JSON merging
        for (Map.Entry<String, byte[]> entry : atUiEntries.entrySet()) {
            String name = entry.getKey();
            byte[] atUiBytes = entry.getValue();
            if (combined.containsKey(name)) {
                byte[] smart = trySmartJsonMerge(name, combined.get(name), atUiBytes);
                if (smart != null) {
                    combined.put(name, smart);
                    mergedJsonFiles++;
                } else {
                    if (name.contains("/boss_bar/")) {
                        warnings.add("External pack also overrides " + name + " — atUI kept its transparent channel sprite.");
                    }
                    combined.put(name, atUiBytes);
                }
            } else {
                combined.put(name, atUiBytes);
            }
        }

        MergeReport report = new MergeReport(
                List.copyOf(mergedSources),
                importedEntries,
                mergedJsonFiles,
                List.copyOf(warnings)
        );
        return new MergeResult(combined, report);
    }

    private static byte[] trySmartJsonMerge(String path, byte[] baseBytes, byte[] overlayBytes) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.equals("pack.mcmeta")) {
            return mergePackMcmeta(baseBytes, overlayBytes);
        }
        if (lower.startsWith("assets/") && lower.contains("/font/") && lower.endsWith(".json")) {
            return mergeJsonArrayField(baseBytes, overlayBytes, "providers");
        }
        if (lower.startsWith("assets/") && lower.contains("/atlases/") && lower.endsWith(".json")) {
            return mergeJsonArrayField(baseBytes, overlayBytes, "sources");
        }
        return null;
    }

    private static byte[] mergeJsonArrayField(byte[] baseBytes, byte[] overlayBytes, String arrayKey) {
        try {
            JsonElement e1 = JsonParser.parseString(new String(baseBytes, StandardCharsets.UTF_8));
            JsonElement e2 = JsonParser.parseString(new String(overlayBytes, StandardCharsets.UTF_8));
            if (!e1.isJsonObject() || !e2.isJsonObject()) {
                return null;
            }
            JsonObject o1 = e1.getAsJsonObject();
            JsonObject o2 = e2.getAsJsonObject();
            if (!o1.has(arrayKey) || !o2.has(arrayKey)
                    || !o1.get(arrayKey).isJsonArray() || !o2.get(arrayKey).isJsonArray()) {
                return null;
            }
            JsonArray merged = new JsonArray();
            for (JsonElement item : o1.getAsJsonArray(arrayKey)) {
                merged.add(item);
            }
            for (JsonElement item : o2.getAsJsonArray(arrayKey)) {
                merged.add(item);
            }
            JsonObject out = o1.deepCopy();
            out.add(arrayKey, merged);
            return GSON.toJson(out).getBytes(StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static byte[] mergePackMcmeta(byte[] externalBytes, byte[] atUiBytes) {
        try {
            JsonObject ext = JsonParser.parseString(new String(externalBytes, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject atui = JsonParser.parseString(new String(atUiBytes, StandardCharsets.UTF_8)).getAsJsonObject();

            JsonObject merged = atui.deepCopy();
            JsonObject mergedPack = merged.has("pack") && merged.get("pack").isJsonObject()
                    ? merged.getAsJsonObject("pack")
                    : new JsonObject();

            if (ext.has("pack") && ext.get("pack").isJsonObject()) {
                JsonObject extPack = ext.getAsJsonObject("pack");
                if (extPack.has("min_format") && extPack.get("min_format").isJsonPrimitive()
                        && mergedPack.has("min_format")) {
                    int minFmt = Math.min(extPack.get("min_format").getAsInt(), mergedPack.get("min_format").getAsInt());
                    mergedPack.addProperty("min_format", minFmt);
                }
                if (extPack.has("max_format") && extPack.get("max_format").isJsonPrimitive()
                        && mergedPack.has("max_format")) {
                    int maxFmt = Math.max(extPack.get("max_format").getAsInt(), mergedPack.get("max_format").getAsInt());
                    mergedPack.addProperty("max_format", maxFmt);
                }
            }
            int effectiveMin = mergedPack.has("min_format") && mergedPack.get("min_format").isJsonPrimitive()
                    ? mergedPack.get("min_format").getAsInt()
                    : 65;
            int effectiveMax = mergedPack.has("max_format") && mergedPack.get("max_format").isJsonPrimitive()
                    ? mergedPack.get("max_format").getAsInt()
                    : 120;
            if (effectiveMin < 65) {
                mergedPack.addProperty("pack_format", effectiveMin);
                JsonArray supported = new JsonArray();
                supported.add(effectiveMin);
                supported.add(effectiveMax);
                mergedPack.add("supported_formats", supported);
            } else {
                mergedPack.remove("supported_formats");
                mergedPack.remove("pack_format");
            }
            merged.add("pack", mergedPack);

            // Preserve external pack overlays (e.g. Nexo/ItemsAdder multi-version overlays)
            if (ext.has("overlays") && ext.get("overlays").isJsonObject()) {
                JsonObject extOverlays = ext.getAsJsonObject("overlays");
                if (extOverlays.has("entries") && extOverlays.get("entries").isJsonArray()) {
                    JsonArray entries = new JsonArray();
                    for (JsonElement e : extOverlays.getAsJsonArray("entries")) {
                        entries.add(e);
                    }
                    if (merged.has("overlays") && merged.get("overlays").isJsonObject()
                            && merged.getAsJsonObject("overlays").has("entries")) {
                        for (JsonElement e : merged.getAsJsonObject("overlays").getAsJsonArray("entries")) {
                            entries.add(e);
                        }
                    }
                    JsonObject overlayObj = new JsonObject();
                    overlayObj.add("entries", entries);
                    merged.add("overlays", overlayObj);
                }
            }

            return GSON.toJson(merged).getBytes(StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String normalizeZipName(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.replace('\\', '/');
        while (clean.startsWith("/")) {
            clean = clean.substring(1);
        }
        if (clean.isEmpty() || clean.contains("..") || clean.startsWith("__MACOSX/")) {
            return null;
        }
        return clean;
    }
}
