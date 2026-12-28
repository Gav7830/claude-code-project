package com.noads.tv;

/** Run: javac -d /tmp/vt app/src/main/java/com/noads/tv/Version.java test/VersionTest.java && java -cp /tmp/vt com.noads.tv.VersionTest */
public class VersionTest {
    public static void main(String[] a) {
        check(true, "v1.1", "1.0");
        check(true, "v1.10", "1.9");
        check(true, "v2", "1.9.9");
        check(false, "v1.1", "1.1");
        check(false, "v1.1.0", "1.1");
        check(false, "v1.0", "1.1");
        check(false, "nightly", "1.1");
        check(false, null, "1.1");
        System.out.println("all passed");
    }

    private static void check(boolean want, String tag, String installed) {
        if (Version.isNewer(tag, installed) != want) throw new AssertionError(tag + " vs " + installed);
    }
}
