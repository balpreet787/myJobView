package com.myjobview.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Rules for "is this a software job", "is it in the Vancouver area / remote Canada" and "what level is it". */
public final class JobFilters {
    private JobFilters() {}

    // ---------- role ----------

    private static final Pattern ROLE_NOUN = Pattern.compile(
            "\\b(engineer|engineering|developer|programmer|sde|swe|sdet|devops|sre|coder)\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern SOFTWARE_HINT = Pattern.compile(
            "\\b(software|developer|programmer|sde|swe|sdet|full[- ]?stack|front[- ]?end|back[- ]?end|web|mobile|ios|android|"
                    + "devops|sre|site reliability|platform|cloud|data|qa|quality|test|automation|application|applications|"
                    + "machine learning|ml|ai|infrastructure|security|game|gameplay|engine|tools?|graphics|rendering|"
                    + "embedded|firmware|systems|api|integration|salesforce|java|python|react|node|\\.net|c\\+\\+|golang|"
                    + "rust|ruby|php|unity|unreal|blockchain|smart contract|database|reliability|build|release|"
                    + "computer vision|perception|robotics software|distributed|compiler|kernel|network software|ui|ux engineer)\\b",
            Pattern.CASE_INSENSITIVE);

    /** Engineering jobs that aren't software, and non-IC roles. */
    private static final Pattern EXCLUDE = Pattern.compile(
            "\\b(mechanical|electrical|civil|structural|chemical|process engineer|manufacturing|hardware|rf engineer|"
                    + "analog|asic|fpga|pcb|sales|solutions? engineer|pre-?sales|sales engineer|field engineer|"
                    + "customer success|support engineer|technical support|recruit\\w*|talent|manager|director|head of|"
                    + "vp|vice president|chief|president|marketing|account executive|technician|geotechnical|"
                    + "environmental|biomedical engineer|process|quality engineer - manufacturing|validation engineer)\\b",
            Pattern.CASE_INSENSITIVE);

    public static boolean isSoftwareRole(String title) {
        if (title == null) return false;
        String t = title.toLowerCase(Locale.ROOT);
        if (EXCLUDE.matcher(t).find()) {
            // "Software Engineering Manager" etc. stay out; but "Engineer, Quality Assurance" is fine.
            return false;
        }
        if (!ROLE_NOUN.matcher(t).find()) return false;
        // "developer" and "programmer" are software by themselves; "engineer" needs a software-ish word.
        if (t.matches(".*\\b(developer|programmer|sde|swe|sdet|devops|sre)\\b.*")) return true;
        return SOFTWARE_HINT.matcher(t).find();
    }

    // ---------- location ----------

    private static final Pattern METRO_VAN = Pattern.compile(
            "\\b(vancouver|burnaby|richmond|surrey|coquitlam|port coquitlam|port moody|new westminster|delta|langley|"
                    + "maple ridge|pitt meadows|white rock|north van|west van|squamish|lower mainland|metro vancouver|"
                    + "greater vancouver)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern BC = Pattern.compile(
            "(british columbia|\\bB\\.?C\\.?\\b|victoria,? ?(b|canada|ca\\b)|\\b(kelowna|kamloops|nanaimo|abbotsford|chilliwack|saanich|"
                    + "langford|colwood|esquimalt|prince george|vernon|penticton|cranbrook|courtenay|comox|campbell river|"
                    + "mission, ?(bc|canada)|whistler|fort st\\.? john|prince rupert|salmon arm|parksville|powell river)\\b)", Pattern.CASE_INSENSITIVE);
    /** Anywhere in Canada outside BC: used only for companies marked Canada-wide (big employers). */
    private static final Pattern CANADA_ANY = Pattern.compile(
            "\\b(canada|ontario|alberta|qu[eé]bec|manitoba|saskatchewan|nova scotia|new brunswick|newfoundland|"
                    + "prince edward island|toronto|waterloo|kitchener|ottawa|montr[eé]al|calgary|edmonton|winnipeg|halifax|"
                    + "mississauga|markham|saskatoon|regina|hamilton|gatineau|laval|burlington|oakville|vaughan|"
                    + "london, ?on)\\b|, ?(ON|AB|QC|MB|SK|NS|NB|NL|PE)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern US_VANCOUVER = Pattern.compile(
            "vancouver,?\\s*(wa\\b|washington|united states|usa?\\b)|\\bwa\\b.*vancouver", Pattern.CASE_INSENSITIVE);
    private static final Pattern CANADA = Pattern.compile("\\b(canada|can|canadian)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern REMOTE = Pattern.compile("\\b(remote|anywhere|distributed|work from home|wfh|virtual)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern NORTH_AMERICA = Pattern.compile("\\b(north america|americas|n\\.? america|amer)\\b", Pattern.CASE_INSENSITIVE);

    /**
     * Returns "vancouver", "bc", "remote-canada", "canada" (on-site elsewhere in Canada; only kept for
     * Canada-wide companies) or null.
     * A posting listing several locations is kept if any of them qualifies.
     */
    public static String locationType(String location, boolean remoteFlag) {
        if (location == null) location = "";
        String loc = location;
        boolean usVan = US_VANCOUVER.matcher(loc).find();
        if (METRO_VAN.matcher(loc).find() && !(usVan && !BC.matcher(loc).find() && countMatches(METRO_VAN, loc) == 1)) return "vancouver";
        if (BC.matcher(loc).find()) return "bc";
        boolean remote = remoteFlag || REMOTE.matcher(loc).find();
        if (remote && (CANADA.matcher(loc).find() || NORTH_AMERICA.matcher(loc).find())) return "remote-canada";
        // Plain "Canada" (no city) almost always means remote anywhere in Canada.
        if (loc.trim().matches("(?i)(canada|can|ca|remote,? canada|canada,? remote|canada \\(remote\\))")) return "remote-canada";
        if (CANADA_ANY.matcher(loc).find()) return "canada";
        return null;
    }

    private static int countMatches(Pattern p, String s) {
        Matcher m = p.matcher(s);
        int n = 0;
        while (m.find()) n++;
        return n;
    }

    // ---------- level ----------

    public static String level(String title, String description, Double minYears) {
        String t = title == null ? "" : title.toLowerCase(Locale.ROOT);
        if (t.matches(".*\\b(intern|internship|co-?op|coop|student|summer)\\b.*")) return "intern";
        if (t.matches(".*\\b(principal|staff|distinguished|fellow|architect)\\b.*")) return "staff";
        if (t.matches(".*\\b(senior|sr\\.?|lead|iii|iv|level 3|l3|l4|l5)\\b.*")) return "senior";
        if (t.matches(".*\\b(new grad|new graduate|graduate|university grad|entry[- ]level|early career|recent grad)\\b.*")) return "new_grad";
        if (t.matches(".*\\b(junior|jr\\.?|associate|i|level 1|l1|engineer 1|developer 1|apprentice|trainee)\\b.*")) return "junior";
        if (t.matches(".*\\b(intermediate|mid|ii|level 2|l2|engineer 2|developer 2)\\b.*")) return "intermediate";
        String d = description == null ? "" : description.toLowerCase(Locale.ROOT);
        if (d.matches("(?s).*\\b(new grad|new graduate|recent graduate|entry[- ]level|early[- ]career)\\b.*")) return "new_grad";
        if (minYears != null) {
            if (minYears <= 1) return "junior";
            if (minYears <= 3) return "intermediate";
            if (minYears >= 5) return "senior";
            return "intermediate";
        }
        return "unspecified";
    }

    // ---------- years of experience ----------

    private static final Pattern YEARS = Pattern.compile(
            "(\\d{1,2})\\s*(?:\\+|plus)?\\s*(?:(?:-|–|to)\\s*(\\d{1,2})\\s*)?\\+?\\s*(?:years?|yrs?)(?:'|’)?\\s*(?:of\\s+)?"
                    + "(?:[a-z/,+#.\\- ]{0,60}?)(?:experience|exp\\b|industry|professional|working|in\\s)",
            Pattern.CASE_INSENSITIVE);

    /**
     * Smallest "N+ years of experience" mentioned in the requirements, ignoring absurd values.
     * Uses the smallest so "3+ years (5+ preferred)" counts as 3.
     */
    public static Double minYears(String description) {
        if (description == null) return null;
        Matcher m = YEARS.matcher(description);
        List<Integer> found = new ArrayList<>();
        while (m.find()) {
            int a = Integer.parseInt(m.group(1));
            if (a > 0 && a <= 20) found.add(a);
        }
        if (found.isEmpty()) return null;
        return (double) found.stream().mapToInt(Integer::intValue).min().getAsInt();
    }
}
