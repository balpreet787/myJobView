package com.myjobview.core;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.parser.Parser;

import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Text {
    private Text() {}

    /** HTML to plain text, keeping line breaks at block elements so requirement sections can be split later. */
    public static String htmlToText(String html) {
        if (html == null || html.isBlank()) return "";
        // Some vendors (Greenhouse) send entity-escaped HTML.
        if (html.contains("&lt;") && !html.contains("<p")) html = Parser.unescapeEntities(html, false);
        Document doc = Jsoup.parse(html);
        doc.outputSettings().prettyPrint(false);
        doc.select("br").after("\\n");
        doc.select("p,li,h1,h2,h3,h4,h5,h6,div,tr,ul,ol").before("\\n");
        doc.select("li").prepend("• ");
        String s = doc.text().replace("\\n", "\n");
        s = s.replaceAll("[ \\t\\x0B\\f\\r]+", " ").replaceAll(" *\n *", "\n").replaceAll("\n{3,}", "\n\n");
        return s.strip();
    }

    /** Lowercase, strip accents, legal suffixes and punctuation: "Arc'teryx Equipment Inc." -> "arcteryxequipment". */
    public static String normName(String name) {
        String n = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        n = n.replaceAll("\\(.*?\\)", " ");
        n = n.replaceAll("\\b(inc|ltd|llc|corp|corporation|limited|technologies|technology|software|systems|labs|co|company|group|canada|b\\.?c\\.?)\\b\\.?", " ");
        n = n.replaceAll("[^a-z0-9]", "");
        return n.isEmpty() ? name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "") : n;
    }

    public static String now() {
        return Instant.now().toString();
    }

    private static final Pattern DAYS_AGO = Pattern.compile("(\\d+)\\+?\\s+Days?\\s+Ago", Pattern.CASE_INSENSITIVE);

    /** Workday style "Posted 3 Days Ago" / "Posted Today" -> ISO date. */
    public static String relativeToIso(String s) {
        if (s == null) return null;
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String l = s.toLowerCase(Locale.ROOT);
        if (l.contains("today")) return today.toString();
        if (l.contains("yesterday")) return today.minusDays(1).toString();
        Matcher m = DAYS_AGO.matcher(s);
        if (m.find()) return today.minusDays(Long.parseLong(m.group(1))).toString();
        return null;
    }

    /** Epoch millis -> ISO instant string. */
    private static final java.util.List<DateTimeFormatter> LOOSE_DATES = java.util.List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd hh:mm a", Locale.ENGLISH),       // Atlassian
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.ENGLISH), // Recruitee
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH),              // SuccessFactors
            DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH));

    /**
     * Job systems report posting dates in many formats. Normalizes to an ISO instant ("2026-11-20T01:25:55Z")
     * or ISO date ("2026-11-25") so they sort and display consistently. Returns null when unparseable.
     */
    public static String normalizeDate(String s) {
        if (s == null || s.isBlank()) return null;
        String t = s.trim().replaceAll("\\s+", " ");
        try { return java.time.OffsetDateTime.parse(t).toInstant().toString(); } catch (Exception ignored) { }
        try { return Instant.parse(t).toString(); } catch (Exception ignored) { }
        try { return java.time.ZonedDateTime.parse(t, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toString(); } catch (Exception ignored) { }
        try { return LocalDate.parse(t).toString(); } catch (Exception ignored) { }
        try { return java.time.LocalDateTime.parse(t).toInstant(ZoneOffset.UTC).toString(); } catch (Exception ignored) { }
        for (DateTimeFormatter f : LOOSE_DATES) {
            try { return java.time.LocalDateTime.parse(t, f).toInstant(ZoneOffset.UTC).toString(); } catch (Exception ignored) { }
            try { return LocalDate.parse(t, f).toString(); } catch (Exception ignored) { }
        }
        return null;
    }

    public static String epochMs(long ms) {
        return ms <= 0 ? null : Instant.ofEpochMilli(ms).toString();
    }

    /** "November 24, 2026" -> "2026-11-24". */
    public static String longDate(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return LocalDate.parse(s.trim().replaceAll("\\s+", " "), DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)).toString();
        } catch (Exception e) {
            return null;
        }
    }

    public static String txt(com.fasterxml.jackson.databind.JsonNode n, String field) {
        if (n == null) return null;
        com.fasterxml.jackson.databind.JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }
}
