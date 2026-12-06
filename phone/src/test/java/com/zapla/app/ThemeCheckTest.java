package com.zapla.app;

import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class ThemeCheckTest {
    private static byte[] zipOf(Object... pairs) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(b)) {
            for (int i = 0; i < pairs.length; i += 2) {
                z.putNextEntry(new ZipEntry((String) pairs[i]));
                z.write((byte[]) pairs[i + 1]);
                z.closeEntry();
            }
        }
        return b.toByteArray();
    }

    @Test public void validThemeArchivePasses() throws Exception {
        byte[] data = zipOf(
                "theme.json", "{\"format\":1}".getBytes(StandardCharsets.UTF_8),
                "media/wall.jpg", new byte[]{1, 2, 3});
        ThemeCheck.check(new ByteArrayInputStream(data), data.length, false);
    }

    @Test public void macMetadataIsIgnored() throws Exception {
        byte[] data = zipOf(
                "__MACOSX/._theme.json", new byte[]{0},
                ".DS_Store", new byte[]{0},
                "theme.json", "{\"format\":1}".getBytes(StandardCharsets.UTF_8));
        ThemeCheck.check(new ByteArrayInputStream(data), data.length, false);
    }

    @Test public void missingThemeJsonIsRejected() throws Exception {
        byte[] data = zipOf("media/wall.jpg", new byte[]{1, 2, 3});
        try {
            ThemeCheck.check(new ByteArrayInputStream(data), data.length, false);
            fail("expected ThemeCheck.Invalid");
        } catch (ThemeCheck.Invalid expected) { }
    }

    @Test public void pathTraversalAndUnexpectedFilesAreRejected() throws Exception {
        byte[] traversal = zipOf("theme.json", "{}".getBytes(StandardCharsets.UTF_8), "../evil", new byte[]{1});
        try {
            ThemeCheck.check(new ByteArrayInputStream(traversal), traversal.length, false);
            fail("expected traversal rejection");
        } catch (ThemeCheck.Invalid expected) { }

        byte[] extra = zipOf("theme.json", "{}".getBytes(StandardCharsets.UTF_8), "script.sh", new byte[]{1});
        try {
            ThemeCheck.check(new ByteArrayInputStream(extra), extra.length, false);
            fail("expected extra file rejection");
        } catch (ThemeCheck.Invalid expected) { }
    }

    @Test public void fileOverThirtyMbIsRejectedBeforeReadingZip() throws Exception {
        byte[] data = zipOf("theme.json", "{}".getBytes(StandardCharsets.UTF_8));
        try {
            ThemeCheck.check(new ByteArrayInputStream(data), ThemeCheck.MAX_TOTAL + 1, false);
            fail("expected size limit rejection");
        } catch (ThemeCheck.Invalid expected) { }
    }

    @Test public void videoOverTwentyMbIsRejected() throws Exception {
        byte[] bigVideo = new byte[(int) ThemeCheck.MAX_VIDEO + 1];
        byte[] data = zipOf(
                "theme.json", "{}".getBytes(StandardCharsets.UTF_8),
                "media/loop.mp4", bigVideo);
        try {
            ThemeCheck.check(new ByteArrayInputStream(data), data.length, false);
            fail("expected video size limit rejection");
        } catch (ThemeCheck.Invalid expected) { }
    }
}
