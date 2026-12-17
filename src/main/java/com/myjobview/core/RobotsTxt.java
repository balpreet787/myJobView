package com.myjobview.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * One site's robots.txt, read as RFC 9309 says: use the group that names our product token (or the "*" group when
 * none does); the longest matching rule wins and Allow wins a tie; "*" matches anything and a final "$" ends the path.
 * Python's robotparser, by contrast, takes the first matching line, which wrongly blocks sites that write
 * "Disallow: /" followed by "Allow: /api/jobs".
 */
public final class RobotsTxt {
    private record Rule(boolean allow, String path, Pattern regex) {}

    public static final RobotsTxt ALLOW_ALL = new RobotsTxt(List.of());
    public static final RobotsTxt DISALLOW_ALL = new RobotsTxt(List.of(rule(false, "/")));

    private final List<Rule> rules;

    private RobotsTxt(List<Rule> rules) { this.rules = rules; }

    public static RobotsTxt parse(String text, String productToken) {
        String token = productToken.toLowerCase(Locale.ROOT);
        List<Rule> mine = new ArrayList<>(), star = new ArrayList<>();
        boolean namesUs = false, groupMine = false, groupStar = false, inRules = false;
        for (String raw : text.split("\\r\\n|\\r|\\n")) {
            int hash = raw.indexOf('#');
            String line = (hash >= 0 ? raw.substring(0, hash) : raw).strip();
            int colon = line.indexOf(':');
            if (colon <= 0) continue;
            String key = line.substring(0, colon).strip().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).strip();
            if (key.equals("user-agent")) {
                // A user-agent line after rules starts a new group; consecutive ones share the group that follows.
                if (inRules) { groupMine = false; groupStar = false; inRules = false; }
                String ua = value.toLowerCase(Locale.ROOT);
                int slash = ua.indexOf('/');
                if (slash >= 0) ua = ua.substring(0, slash);
                ua = ua.strip();
                if (ua.equals(token)) { groupMine = true; namesUs = true; }
                if (ua.equals("*")) groupStar = true;
            } else if (key.equals("allow") || key.equals("disallow")) {
                inRules = true;
                if (value.isEmpty()) continue; // "Disallow:" with no path blocks nothing
                Rule r = rule(key.equals("allow"), value);
                if (groupMine) mine.add(r);
                if (groupStar) star.add(r);
            }
            // Other lines (sitemap, crawl-delay, host) neither start nor end a group.
        }
        return new RobotsTxt(namesUs ? mine : star);
    }

    /** pathAndQuery is the URL's raw path plus "?query" if it has one. */
    public boolean allows(String pathAndQuery) {
        String p = pathAndQuery == null || pathAndQuery.isEmpty() ? "/" : normalize(pathAndQuery);
        if (p.equals("/robots.txt")) return true;
        Rule best = null;
        for (Rule r : rules) {
            if (!r.regex.matcher(p).lookingAt()) continue;
            int len = r.path.length(), bestLen = best == null ? -1 : best.path.length();
            if (len > bestLen || (len == bestLen && r.allow && !best.allow)) best = r;
        }
        return best == null || best.allow;
    }

    private static Rule rule(boolean allow, String path) {
        String norm = normalize(path);
        boolean anchored = norm.endsWith("$");
        String body = anchored ? norm.substring(0, norm.length() - 1) : norm;
        StringBuilder re = new StringBuilder();
        String[] parts = body.split("\\*", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) re.append(".*");
            if (!parts[i].isEmpty()) re.append(Pattern.quote(parts[i]));
        }
        if (anchored) re.append('$');
        return new Rule(allow, norm, Pattern.compile(re.toString(), Pattern.DOTALL));
    }

    /**
     * Percent-encoding as RFC 9309 compares it: non-ASCII as UTF-8 %XX, %XX of unreserved characters decoded, other
     * %xx upper-cased, so "/caf%C3%A9", "/café" and "/caf%c3%a9" are the same path.
     */
    static String normalize(String s) {
        StringBuilder out = new StringBuilder(s.length());
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < bytes.length; i++) {
            int b = bytes[i] & 0xff;
            if (b == '%' && i + 2 < bytes.length && hex(bytes[i + 1]) >= 0 && hex(bytes[i + 2]) >= 0) {
                int v = hex(bytes[i + 1]) * 16 + hex(bytes[i + 2]);
                if (unreserved(v)) out.append((char) v);
                else out.append('%').append(Character.toUpperCase((char) bytes[i + 1])).append(Character.toUpperCase((char) bytes[i + 2]));
                i += 2;
            } else if (b >= 0x80) {
                out.append('%').append(String.format("%02X", b));
            } else {
                out.append((char) b);
            }
        }
        return out.toString();
    }

    private static int hex(byte c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        return -1;
    }

    private static boolean unreserved(int c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.' || c == '_' || c == '~';
    }
}
