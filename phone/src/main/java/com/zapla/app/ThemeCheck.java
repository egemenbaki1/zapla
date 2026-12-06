package com.zapla.app;

import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Validates a {@code .sedirtema} archive on the phone before sending it to the TV:
 * checks paths, presence of {@code theme.json}, and Sedir's size limits (30 MB total, 20 MB per video).
 */
final class ThemeCheck {
    static final long MAX_TOTAL = 30_000_000L;
    static final long MAX_VIDEO = 20_000_000L;

    static final class Invalid extends Exception {
        Invalid(String message) { super(message); }
    }

    private ThemeCheck() { }

    static void check(InputStream zipStream, long fileBytes, boolean tr) throws Invalid, IOException {
        if (fileBytes > MAX_TOTAL) {
            throw new Invalid(tr ? "Tema 30 MB sınırını aşıyor" : "Theme exceeds the 30 MB limit");
        }
        long total = 0;
        boolean hasJson = false;
        byte[] buf = new byte[16384];
        try (ZipInputStream z = new ZipInputStream(zipStream)) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                String raw = e.getName();
                if (raw == null || raw.endsWith("/")) continue;
                if (raw.startsWith("__MACOSX/") || raw.endsWith(".DS_Store")) continue;
                if (raw.contains("\\") || raw.contains("..") || raw.startsWith("/") || raw.contains(":")) {
                    throw new Invalid((tr ? "Temada geçersiz dosya adı: " : "Invalid file name in theme: ") + raw);
                }
                if (!raw.equals("theme.json") && !raw.startsWith("media/")) {
                    throw new Invalid((tr ? "Yalnız theme.json ve media/ izinli: " : "Only theme.json and media/ are allowed: ") + raw);
                }
                long size = 0;
                int n;
                while ((n = z.read(buf)) > 0) {
                    size += n;
                    total += n;
                    if (total > MAX_TOTAL) {
                        throw new Invalid(tr ? "Açılmış tema boyutu 30 MB sınırını aşıyor" : "Unpacked theme exceeds the 30 MB limit");
                    }
                    if ((raw.endsWith(".mp4") || raw.endsWith(".webm")) && size > MAX_VIDEO) {
                        throw new Invalid(tr ? "Temadaki bir video 20 MB sınırını aşıyor" : "A video in the theme exceeds the 20 MB limit");
                    }
                }
                if (raw.equals("theme.json") && size > 0) hasJson = true;
            }
        }
        if (!hasJson) {
            throw new Invalid(tr ? "Geçerli bir .sedirtema değil (theme.json eksik)" : "Not a valid .sedirtema file (theme.json is missing)");
        }
    }
}
