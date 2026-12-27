package com.zapla.tv;

import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;

/** Play listing texts under fastlane/: every app and language has them, within Play's limits. */
public class StoreListingTest {
    private static final String[] APPS = {"tv", "phone"};
    private static final String[] LANGS = {"tr-TR", "en-US"};

    private static File root() {
        File f = new File("").getAbsoluteFile();
        while (f != null && !new File(f, "fastlane").isDirectory()) f = f.getParentFile();
        assertTrue("fastlane folder", f != null);
        return new File(f, "fastlane");
    }

    private static String read(File f) throws Exception {
        assertTrue("missing " + f, f.isFile());
        String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        s = s.replace("\r\n", "\n");   // a Windows checkout turns line ends into CRLF; Play counts LF
        while (s.endsWith("\n")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static void within(File f, int max) throws Exception {
        String s = read(f);
        int n = s.codePointCount(0, s.length());
        assertTrue(f + " is empty", n > 0);
        assertTrue(f + " has " + n + " characters, limit " + max, n <= max);
    }

    @Test public void textsExistWithinLimits() throws Exception {
        for (String app : APPS) for (String lang : LANGS) {
            File d = new File(root(), app + "/metadata/android/" + lang);
            within(new File(d, "title.txt"), 30);
            within(new File(d, "short_description.txt"), 80);
            within(new File(d, "full_description.txt"), 4000);
            File[] logs = new File(d, "changelogs").listFiles();
            assertTrue(d + " has no changelog", logs != null && logs.length > 0);
            for (File l : logs) within(l, 500);
        }
    }

    @Test public void changelogMatchesNextVersionCode() throws Exception {
        String g = read(new File(root().getParentFile(), "build.gradle"));
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("zaplaVersionCode\\s*=\\s*(\\d+)").matcher(g);
        assertTrue(m.find());
        int next = Integer.parseInt(m.group(1)) + 1;   // the listing describes the next release
        for (String app : APPS) for (String lang : LANGS) {
            File log = new File(root(), app + "/metadata/android/" + lang + "/changelogs/" + next + ".txt");
            File now = new File(root(), app + "/metadata/android/" + lang + "/changelogs/" + (next - 1) + ".txt");
            assertTrue("no changelog for version " + next + " or " + (next - 1) + " in " + app + "/" + lang, log.isFile() || now.isFile());
        }
    }
}
