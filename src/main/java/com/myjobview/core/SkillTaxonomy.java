package com.myjobview.core;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Loads skills.txt and finds skills in free text. */
@Component
public class SkillTaxonomy {

    public record Skill(String name, String category, List<Pattern> patterns) {}

    private final List<Skill> skills = new ArrayList<>();

    public SkillTaxonomy() throws Exception {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new ClassPathResource("skills.txt").getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                line = line.strip();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] p = line.split("\\|");
                if (p.length < 3) continue;
                List<Pattern> pats = new ArrayList<>();
                for (String alias : p[2].split(",")) {
                    String a = alias.strip();
                    if (a.isEmpty()) continue;
                    boolean cs = a.startsWith("=");
                    if (cs) a = a.substring(1);
                    // Boundaries that also respect symbols in names like C++, C#, .NET, Node.js
                    String rx = "(?<![A-Za-z0-9+#])" + Pattern.quote(a) + "(?![A-Za-z0-9+#]|\\.[A-Za-z])";
                    if (a.equalsIgnoreCase("java")) rx = "(?<![A-Za-z0-9+#])java(?![A-Za-z0-9+#]|\\s*script)";
                    pats.add(cs ? Pattern.compile(rx) : Pattern.compile(rx, Pattern.CASE_INSENSITIVE));
                }
                skills.add(new Skill(p[0].strip(), p[1].strip(), pats));
            }
        }
    }

    public List<Skill> all() { return skills; }

    /** Canonical skill names found in the text, in taxonomy order. */
    public LinkedHashSet<String> find(String text) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (text == null || text.isBlank()) return out;
        for (Skill s : skills) {
            for (Pattern p : s.patterns()) {
                if (p.matcher(text).find()) { out.add(s.name()); break; }
            }
        }
        return out;
    }

    public String category(String skill) {
        for (Skill s : skills) if (s.name().equals(skill)) return s.category();
        return "other";
    }

    // ---------- lists of alternatives ("one of Java, Python or C++") ----------

    /**
     * groups: skills a posting offers as alternatives (same category, listed together with "or", "such as", "one of"...),
     * where knowing any one of them meets the requirement. standalone: skills also named outside such a list.
     */
    public record Alternatives(List<Set<String>> groups, Set<String> standalone) {}

    /** Sentences and bullets; "e.g. Java" and "i.e. Go" don't end a sentence. */
    private static final Pattern UNIT_SPLIT = Pattern.compile("\\n|(?<=[.!?;])(?<!e\\.g\\.)(?<!i\\.e\\.)\\s+(?=[A-Z])");
    /** What may sit between two items of one list: commas, "or", "and", "and/or", "&", brackets. */
    private static final Pattern LIST_GAP = Pattern.compile("(?i)[\\s,/()&:]*(?:(?:and/or|or|and)[\\s,/()&:]*)?");
    private static final Pattern OR_GAP = Pattern.compile("(?i)\\b(or|and/or)\\b");
    private static final Pattern AND_GAP = Pattern.compile("(?i)\\band\\b(?!/)");
    /** Words that introduce a list of options: "such as", "one or more of the following:", "e.g.". */
    private static final Pattern LEAD_CUE = Pattern.compile(
            "(?i)\\b(such as|e\\.g\\.?|eg|one of|one or more|at least one|any of|either|including|for example|for instance|(?<!would |'d |’d )like)\\b[^.;]*$");
    /** "Java, Python, or similar". */
    private static final Pattern TRAILING_CUE = Pattern.compile(
            "(?i)^[\\s,]*(or|and/or)\\s+(similar|equivalent|other|another|comparable|related|any)\\b");

    private record Mention(int start, int end, String name, String category) {}

    public Alternatives alternatives(String text) {
        List<Set<String>> groups = new ArrayList<>();
        Set<String> standalone = new HashSet<>();
        if (text == null || text.isBlank()) return new Alternatives(groups, standalone);
        for (String unit : UNIT_SPLIT.split(text)) {
            List<List<Mention>> slots = slots(unit);
            int i = 0;
            while (i < slots.size()) {
                // A run: items with nothing but list punctuation and conjunctions between them.
                int j = i;
                while (j + 1 < slots.size() && gap(unit, slots.get(j), slots.get(j + 1)).length() <= 20
                        && LIST_GAP.matcher(gap(unit, slots.get(j), slots.get(j + 1))).matches()) j++;
                List<List<Mention>> run = slots.subList(i, j + 1);
                for (List<List<Mention>> piece : pieces(unit, run)) {
                    boolean options = false;
                    if (piece.size() > 1) {
                        int s = piece.get(0).get(0).start(), e = piece.get(piece.size() - 1).get(0).end();
                        for (int k = 0; k + 1 < piece.size() && !options; k++) options = OR_GAP.matcher(gap(unit, piece.get(k), piece.get(k + 1))).find();
                        if (!options) options = LEAD_CUE.matcher(unit.substring(Math.max(0, s - 50), s)).find();
                        if (!options) options = TRAILING_CUE.matcher(unit.substring(e, Math.min(unit.length(), e + 30))).find();
                    }
                    Map<String, Set<String>> byCategory = new LinkedHashMap<>();
                    for (List<Mention> slot : piece) for (Mention m : slot) byCategory.computeIfAbsent(m.category(), c -> new LinkedHashSet<>()).add(m.name());
                    for (Set<String> names : byCategory.values()) {
                        if (options && names.size() > 1) groups.add(names);
                        else standalone.addAll(names);
                    }
                }
                i = j + 1;
            }
        }
        return new Alternatives(groups, standalone);
    }

    /** Skill mentions in order; mentions of the same text ("C/C++" is C and C++) share a slot, overlapped ones are dropped. */
    private List<List<Mention>> slots(String unit) {
        List<Mention> all = new ArrayList<>();
        for (Skill s : skills) {
            for (Pattern p : s.patterns()) {
                Matcher m = p.matcher(unit);
                while (m.find()) all.add(new Mention(m.start(), m.end(), s.name(), s.category()));
            }
        }
        all.sort(Comparator.comparingInt(Mention::start).thenComparing(m -> -(m.end() - m.start())));
        List<List<Mention>> slots = new ArrayList<>();
        for (Mention m : all) {
            List<Mention> last = slots.isEmpty() ? null : slots.get(slots.size() - 1);
            if (last != null && last.get(0).start() == m.start() && last.get(0).end() == m.end()) {
                if (last.stream().noneMatch(x -> x.name().equals(m.name()))) last.add(m);
            } else if (last == null || m.start() >= last.get(0).end()) {
                slots.add(new ArrayList<>(List.of(m)));
            }
        }
        return slots;
    }

    private static String gap(String unit, List<Mention> a, List<Mention> b) {
        return unit.substring(a.get(0).end(), b.get(0).start());
    }

    /** "Java and Python, or Go": a list with both "and" and "or" is cut at the "and"s (Java | Python, or Go). */
    private static List<List<List<Mention>>> pieces(String unit, List<List<Mention>> run) {
        boolean hasOr = false, hasAnd = false;
        for (int k = 0; k + 1 < run.size(); k++) {
            String g = gap(unit, run.get(k), run.get(k + 1));
            hasOr |= OR_GAP.matcher(g).find();
            hasAnd |= AND_GAP.matcher(g).find() && !OR_GAP.matcher(g).find();
        }
        if (!(hasOr && hasAnd)) return List.of(run);
        List<List<List<Mention>>> out = new ArrayList<>();
        int from = 0;
        for (int k = 0; k + 1 < run.size(); k++) {
            String g = gap(unit, run.get(k), run.get(k + 1));
            if (AND_GAP.matcher(g).find() && !OR_GAP.matcher(g).find()) { out.add(run.subList(from, k + 1)); from = k + 1; }
        }
        out.add(run.subList(from, run.size()));
        return out;
    }

    // ---------- splitting a job description into required / preferred ----------

    private static final Pattern PREFERRED_HEAD = Pattern.compile(
            "(?im)^\\W*(nice[- ]to[- ]haves?|bonus( points)?|preferred( qualifications| skills)?|pluses|it'?s a plus|"
                    + "would be (great|nice|a plus)|extra credit|desirable|assets?|good to have|even better|"
                    + "(desired|beneficial|value[- ]add|extra) (qualifications|requirements|skills|experience)|"
                    + "what (would|will) make you stand out|ways to stand out|preferred experience)\\b.*$");
    private static final Pattern REQUIRED_HEAD = Pattern.compile(
            "(?im)^\\W*(requirements|qualifications|required( skills| qualifications)?|"
                    // "Minimum requirements", "Job requirements", "Key qualifications"; not "Travel requirements"
                    + "(minimum|basic|job|key|core|essential|role|position|candidate|your) (requirements|qualifications)|"
                    + "must[- ]haves?|what you('|’)?ll need|what you need|what you bring|what we('|’)?re looking for|"
                    + "who you are|you have|about you|((technical|essential) )?skills ?(and|&) ?(experience|qualifications|requirements)|"
                    + "your experience|experience requirements|you might be a fit|"
                    + "what you('|’)?ll bring|we('|’)?d love to hear from you if|you('|’)?re a good fit)\\b.*$");
    private static final Pattern OTHER_HEAD = Pattern.compile(
            "(?im)^\\W*(benefits|perks|what we offer|compensation|salary|about us|about the company|why join|our values|"
                    + "equal opportunity|what('|’)?s in it for you|the pay|pay range|life at)\\b.*$");

    public record Sections(String required, String preferred, String other) {}

    /** Best-effort split; if no headings are found everything goes to "other". */
    public Sections split(String desc) {
        if (desc == null) return new Sections("", "", "");
        StringBuilder req = new StringBuilder(), pref = new StringBuilder(), other = new StringBuilder();
        StringBuilder cur = other;
        for (String line : desc.split("\n")) {
            if (line.length() < 90) {
                if (PREFERRED_HEAD.matcher(line).find()) cur = pref;
                else if (REQUIRED_HEAD.matcher(line).find()) cur = req;
                else if (OTHER_HEAD.matcher(line).find()) cur = other;
            }
            // Inline cues inside a bullet: "Bonus: experience with Go"
            if (cur == req && line.toLowerCase(Locale.ROOT).matches(".*\\b(nice to have|a plus|bonus|preferred)\\b.*")) {
                pref.append(line).append('\n');
                continue;
            }
            cur.append(line).append('\n');
        }
        return new Sections(req.toString(), pref.toString(), other.toString());
    }

    public static int count(Pattern p, String s) {
        Matcher m = p.matcher(s);
        int n = 0;
        while (m.find()) n++;
        return n;
    }
}
