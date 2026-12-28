package com.noads.tv;

/** Decides which network requests belong to ad servers. */
final class Hosts {
    private static final String[] AD_HOSTS = {
            "doubleclick.net", "googlesyndication.com", "googleadservices.com", "2mdn.net"
    };

    private Hosts() {}

    static boolean under(String host, String domain) {
        return host != null && (host.equals(domain) || host.endsWith("." + domain));
    }

    static boolean isAd(String host, String path) {
        for (String d : AD_HOSTS) if (under(host, d)) return true;
        return under(host, "youtube.com") && path != null
                && (path.startsWith("/pagead/") || path.startsWith("/api/stats/ads"));
    }
}
