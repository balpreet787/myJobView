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

    // ---------- splitting a job description into required / preferred ----------

    private static final Pattern PREFERRED_HEAD = Pattern.compile(
            "(?im)^\\W*(nice[- ]to[- ]haves?|bonus( points)?|preferred( qualifications| skills)?|pluses|it'?s a plus|"
                    + "would be (great|nice|a plus)|extra credit|desirable|assets?|good to have|even better|"
                    + "what (would|will) make you stand out|ways to stand out|preferred experience)\\b.*$");
    private static final Pattern REQUIRED_HEAD = Pattern.compile(
            "(?im)^\\W*(requirements|qualifications|minimum qualifications|basic qualifications|required( skills| qualifications)?|"
                    + "must[- ]haves?|what you('|’)?ll need|what you need|what you bring|what we('|’)?re looking for|"
                    + "who you are|you have|about you|skills( and|&) experience|your experience|you might be a fit|"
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
