package com.noads.tv;

/** Compares a published version such as "1.10" with the installed version name. */
final class Version {
    private Version() {}

    static boolean isNewer(String candidate, String installed) {
        int[] a = parse(candidate);
        int[] b = parse(installed);
        if (a == null || b == null) return false;
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? a[i] : 0;
            int y = i < b.length ? b[i] : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    private static int[] parse(String s) {
        if (s == null || !s.matches("v?\\d{1,6}(\\.\\d{1,6})*")) return null;
        String[] parts = (s.startsWith("v") ? s.substring(1) : s).split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) out[i] = Integer.parseInt(parts[i]);
        return out;
    }
}
