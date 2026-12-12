package com.scada.models;

import java.util.Locale;

/**
 * Immutable view object representing an inspection photo or PDF stored as an {@code nt:file}
 * node in the SCADA DAM tree ({@code /content/dam/scada/<assetId>/<fileName>}).
 */
public class DamAssetItem {

    private final String name;
    private final String path;
    private final String mimeType;

    public DamAssetItem(String name, String path, String mimeType) {
        this.name = name == null ? "" : name;
        this.path = path == null ? "" : path;
        this.mimeType = (mimeType == null || mimeType.isBlank())
            ? inferMimeType(this.name)
            : mimeType;
    }

    public String getName() {
        return name;
    }

    public String getPath() {
        return path;
    }

    public String getMimeType() {
        return mimeType;
    }

    public boolean isImage() {
        String lowerMime = mimeType.toLowerCase(Locale.ROOT);
        if (lowerMime.startsWith("image/")) {
            return true;
        }
        String lowerName = name.toLowerCase(Locale.ROOT);
        return lowerName.endsWith(".png")
            || lowerName.endsWith(".jpg")
            || lowerName.endsWith(".jpeg")
            || lowerName.endsWith(".gif")
            || lowerName.endsWith(".webp")
            || lowerName.endsWith(".svg");
    }

    public boolean isPdf() {
        String lowerMime = mimeType.toLowerCase(Locale.ROOT);
        if ("application/pdf".equals(lowerMime)) {
            return true;
        }
        return name.toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    static String inferMimeType(String fileName) {
        if (fileName == null) {
            return "application/octet-stream";
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (lower.endsWith(".gif")) {
            return "image/gif";
        }
        if (lower.endsWith(".webp")) {
            return "image/webp";
        }
        if (lower.endsWith(".svg")) {
            return "image/svg+xml";
        }
        if (lower.endsWith(".pdf")) {
            return "application/pdf";
        }
        return "application/octet-stream";
    }
}
