package com.myjobview.core;

import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Pattern;

/**
 * "Should I apply?" score, 0-100. No generative AI: rules + skill matching + one small embedding model.
 *
 *   skills      40  required skills you have (preferred ones count less; close substitutes get half credit)
 *   experience  20  "N+ years" asked vs. your years
 *   level       20  new grad / junior good, senior / staff bad
 *   similarity  15  how close the whole posting is to your resume (embedding cosine, or TF-IDF fallback)
 *   location     5  Vancouver area > remote Canada > elsewhere in BC
 *   then penalties for hard blockers (Master's/PhD required, French required, ...)
 */
@Service
public class ScoringService {

    public static final int W_SKILLS = 40, W_EXP = 20, W_LEVEL = 20, W_SIM = 15, W_LOC = 5;

    /** Skills that are close enough that knowing one gets half credit for the other. */
    private static final List<Set<String>> SUBSTITUTES = List.of(
            Set.of("React", "Vue", "Angular", "Svelte", "Next.js"),
            Set.of("PostgreSQL", "MySQL", "SQL Server", "Oracle DB", "SQLite"),
            Set.of("MongoDB", "DynamoDB", "Firebase", "Cassandra", "NoSQL"),
            Set.of("AWS", "GCP", "Azure"),
            Set.of("EC2", "Lambda", "S3", "RDS", "CloudWatch"),
            Set.of("Selenium", "Playwright", "Cypress"),
            Set.of("JUnit", "Jest", "Pytest", "Unit Testing"),
            Set.of("JavaScript", "TypeScript"),
            Set.of("Java", "Kotlin", "C#", "Scala"),
            Set.of("Node.js", "Express", "NestJS"),
            Set.of("Spring", ".NET", "Django", "Flask", "FastAPI", "Ruby on Rails", "Express", "NestJS", "Laravel"),
            Set.of("React Native", "Flutter", "iOS", "Android", "Expo"),
            Set.of("Kafka", "RabbitMQ"),
            Set.of("Monitoring", "CloudWatch"),
            Set.of("Test Automation", "Selenium", "Playwright", "Cypress")
    );

    private static final Pattern GRAD_DEGREE_REQUIRED = Pattern.compile(
            "(master'?s|m\\.sc|msc|ph\\.?d|doctorate)[^.\\n]{0,60}(required|must)|(required|must have)[^.\\n]{0,40}(master'?s|ph\\.?d)", Pattern.CASE_INSENSITIVE);
    private static final Pattern BACHELOR = Pattern.compile("(bachelor'?s|b\\.sc|bsc|b\\.s\\.|undergraduate degree|degree in computer science)", Pattern.CASE_INSENSITIVE);
    private static final Pattern EQUIVALENT = Pattern.compile("(or equivalent|equivalent (practical |work )?experience|or related|diploma|or similar)", Pattern.CASE_INSENSITIVE);
    private static final Pattern FRENCH = Pattern.compile("(bilingual|fluent in french|french (is )?(required|mandatory|essential)|français)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CLEARANCE = Pattern.compile("(security clearance|secret clearance|reliability status|controlled goods)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CITIZEN = Pattern.compile("(canadian citizen(ship)?|must be a citizen|citizens only|permanent resident)", Pattern.CASE_INSENSITIVE);
    private static final Pattern NO_SPONSOR = Pattern.compile("(unable to sponsor|not (able to )?(provide |offer )?sponsor|no (visa )?sponsorship|without (the need for )?sponsorship)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CONTRACT = Pattern.compile("\\b(contract|temporary|fixed[- ]term|freelance|part[- ]time)\\b", Pattern.CASE_INSENSITIVE);

    private final SkillTaxonomy taxonomy;
    private final ResumeService resume;
    private final EmbeddingService embeddings;
    private volatile float[] resumeVector;
    private volatile Map<String, Double> resumeTf;

    public ScoringService(SkillTaxonomy taxonomy, ResumeService resume, EmbeddingService embeddings) {
        this.taxonomy = taxonomy;
        this.resume = resume;
        this.embeddings = embeddings;
    }

    /** Call after the resume changes. */
    public synchronized void refreshResume() {
        resumeVector = embeddings.embed(resume.text());
        resumeTf = Tfidf.termFreq(resume.text());
    }

    public record Result(int score, String verdict, Map<String, Object> breakdown, float[] jobVector) {}

    public Result score(String title, String description, String level, Double minYears, String locationType, float[] cachedJobVector) {
        return score(title, description, level, minYears, locationType, cachedJobVector, null);
    }

    /** 0 = posted in the last 3 months (or no date), 1 = 3+ months ago, 2 = 6+ months, 3 = over a year. */
    public static int ageBucket(String postedAt) {
        if (postedAt == null || postedAt.length() < 10) return 0;
        try {
            long days = java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(postedAt.substring(0, 10)), java.time.LocalDate.now());
            return days > 365 ? 3 : days > 180 ? 2 : days > 90 ? 1 : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    public Result score(String title, String description, String level, Double minYears, String locationType, float[] cachedJobVector,
                        String postedAt) {
        if (resumeTf == null) refreshResume();
        Profile p = resume.profile();
        Set<String> mine = resume.skills();
        String desc = description == null ? "" : description;
        Map<String, Object> b = new LinkedHashMap<>();
        List<String> reasons = new ArrayList<>();
        List<String> flags = new ArrayList<>();

        // ---- skills ----
        SkillTaxonomy.Sections sec = taxonomy.split(desc);
        Set<String> req = taxonomy.find(sec.required() + "\n" + title);
        Set<String> pref = taxonomy.find(sec.preferred());
        pref.removeAll(req);
        Set<String> other = taxonomy.find(sec.other());
        other.removeAll(req);
        other.removeAll(pref);
        boolean noHeadings = sec.required().isBlank() && sec.preferred().isBlank();
        if (noHeadings) { req.addAll(other); other.clear(); }
        // How much the posting tells us, counted before lists of alternatives are merged: "Java, Python or C++" names three.
        int reqNamed = req.size(), skillsNamed = req.size() + pref.size() + other.size();
        // "One of Java, Python or C++" is one requirement: knowing any of them meets it, and the rest aren't missing.
        Map<String, Double> share = new HashMap<>();
        List<String> alternativesMet = new ArrayList<>();
        int collapsed = alternatives(req, taxonomy.alternatives((noHeadings ? desc : sec.required()) + "\n" + title), mine, share, alternativesMet);
        alternatives(pref, taxonomy.alternatives(sec.preferred()), mine, share, alternativesMet);

        double have = 0, total = 0;
        List<String> matchedReq = new ArrayList<>(), missingReq = new ArrayList<>(), partialReq = new ArrayList<>();
        List<String> matchedPref = new ArrayList<>(), missingPref = new ArrayList<>();
        double wReq = noHeadings ? 0.8 : 1.0, wPref = 0.4, wOther = 0.25;
        for (String s : req) {
            double w = wReq * share.getOrDefault(s, 1.0);
            total += w;
            double c = credit(s, mine);
            have += w * c;
            if (c == 1) matchedReq.add(s); else if (c > 0) partialReq.add(s); else missingReq.add(s);
        }
        for (String s : pref) {
            double w = wPref * share.getOrDefault(s, 1.0);
            total += w;
            double c = credit(s, mine);
            have += w * c;
            if (c > 0) matchedPref.add(s); else missingPref.add(s);
        }
        for (String s : other) {
            total += wOther;
            have += wOther * credit(s, mine);
        }
        double skillScore;
        int jobSkillCount = skillsNamed;
        if (jobSkillCount == 0 || total == 0) skillScore = 0.6;
        else {
            skillScore = have / total;
            // Few skills listed = less evidence; pull toward neutral.
            if (jobSkillCount < 3) skillScore = 0.5 * skillScore + 0.5 * 0.6;
        }
        // How much the score can be trusted: a posting where we recognized only one or two skills scores on little evidence.
        String confidence = reqNamed >= 4 || jobSkillCount >= 6 ? "high" : jobSkillCount >= 3 ? "medium" : "low";
        b.put("confidence", confidence);
        b.put("skillCount", jobSkillCount);
        b.put("skills", Map.of(
                "score", round(skillScore),
                "matchedRequired", matchedReq, "partialRequired", partialReq, "missingRequired", missingReq,
                "matchedPreferred", matchedPref, "missingPreferred", missingPref, "alternativesMet", alternativesMet));
        if (!req.isEmpty()) reasons.add("Has " + matchedReq.size() + "/" + (req.size() - collapsed) + " required skills"
                + (partialReq.isEmpty() ? "" : " (+" + partialReq.size() + " close substitutes)"));
        if (!missingReq.isEmpty()) reasons.add("Missing: " + String.join(", ", missingReq.subList(0, Math.min(6, missingReq.size()))));
        if (!alternativesMet.isEmpty()) reasons.add("Not counted as missing (you know an alternative): "
                + String.join(", ", alternativesMet.subList(0, Math.min(6, alternativesMet.size()))));

        // ---- experience ----
        double expScore;
        if (minYears == null) {
            expScore = 0.75;
        } else {
            double gap = minYears - p.yearsExperience;
            expScore = gap <= 0 ? 1.0 : gap <= 1 ? 0.75 : gap <= 2 ? 0.45 : gap <= 3 ? 0.2 : 0.0;
            reasons.add("Asks for " + fmt(minYears) + "+ yrs (you: " + fmt(p.yearsExperience) + ")");
        }
        b.put("experience", mapOf("score", round(expScore), "required", minYears, "yours", p.yearsExperience));

        // ---- level ----
        String lvl = level == null ? "unspecified" : level;
        double lvlScore = switch (lvl) {
            case "new_grad", "junior" -> 1.0;
            case "unspecified" -> 0.7;
            case "intermediate" -> 0.5;
            case "intern" -> 0.3;
            case "senior" -> 0.1;
            default -> 0.0;
        };
        if (p.targetLevels.contains(lvl)) lvlScore = Math.max(lvlScore, 0.95);
        b.put("level", Map.of("score", round(lvlScore), "level", lvl));

        // ---- similarity ----
        float[] jobVec = cachedJobVector != null ? cachedJobVector : embeddings.embed(title + "\n" + desc);
        double simScore;
        String method;
        double raw;
        if (resumeVector != null && jobVec != null) {
            raw = EmbeddingService.cosine(resumeVector, jobVec);
            simScore = clamp((raw - 0.25) / 0.40);
            method = "embedding";
        } else {
            raw = Tfidf.cosine(resumeTf, Tfidf.termFreq(title + "\n" + desc));
            simScore = clamp((raw - 0.03) / 0.22);
            method = "tfidf";
        }
        b.put("similarity", Map.of("score", round(simScore), "raw", round(raw), "method", method));

        // ---- location ----
        double locScore = switch (locationType == null ? "" : locationType) {
            case "vancouver" -> 1.0;
            case "remote-canada" -> 0.9;
            case "bc" -> 0.6;
            case "canada" -> 0.4; // would mean relocating
            default -> 0.3;
        };
        b.put("location", Map.of("score", locScore, "type", String.valueOf(locationType)));

        // ---- total + penalties ----
        double total100 = W_SKILLS * skillScore + W_EXP * expScore + W_LEVEL * lvlScore + W_SIM * simScore + W_LOC * locScore;
        int penalty = 0;
        if (GRAD_DEGREE_REQUIRED.matcher(desc).find()) { penalty += 10; flags.add("Master's/PhD required"); }
        else if (BACHELOR.matcher(sec.required().isBlank() ? desc : sec.required()).find() && !EQUIVALENT.matcher(desc).find()) {
            penalty += 4; flags.add("Bachelor's degree listed with no 'or equivalent'");
        }
        if (FRENCH.matcher(desc).find()) { penalty += 8; flags.add("French / bilingual"); }
        if (CLEARANCE.matcher(desc).find()) flags.add("Security clearance");
        if (CITIZEN.matcher(desc).find()) flags.add("Citizenship / PR mentioned");
        if (NO_SPONSOR.matcher(desc).find()) {
            flags.add("No visa sponsorship");
            if (p.needsSponsorship) penalty += 40;
        }
        if (CONTRACT.matcher(title).find()) flags.add("Contract / temporary");
        // Old postings are often filled or "evergreen" pipelines that never close; don't let them top the list.
        int age = ageBucket(postedAt);
        if (age == 3) { penalty += 30; flags.add("Posted over a year ago"); }
        else if (age == 2) { penalty += 15; flags.add("Posted 6+ months ago"); }
        else if (age == 1) penalty += 5;
        b.put("ageBucket", age);
        int score = (int) Math.round(Math.max(0, Math.min(100, total100 - penalty)));
        // Thin evidence can still be worth a look, but shouldn't outrank well-evidenced matches.
        if ("low".equals(confidence)) score = Math.min(score, 76);
        // Senior titles shouldn't reach "apply" on keyword overlap alone.
        if (lvl.equals("staff")) score = Math.min(score, 30);
        if (lvl.equals("senior")) score = Math.min(score, 45);
        b.put("penalty", penalty);
        b.put("flags", flags);
        b.put("reasons", reasons);
        b.put("weights", Map.of("skills", W_SKILLS, "experience", W_EXP, "level", W_LEVEL, "similarity", W_SIM, "location", W_LOC));

        String verdict = score >= p.applyThreshold ? "apply" : score >= p.maybeThreshold ? "maybe" : "skip";
        return new Result(score, verdict, b, jobVec);
    }

    /**
     * Applies the posting's lists of alternatives to pool (its required or preferred skills). A list you know one item
     * of is met: the others leave pool (into met). A list you know none of counts once: only its best-matched item
     * keeps its weight (share 1, the others 0), though all stay listed as missing. Skills the posting also names on
     * their own are left alone. Returns how many items stopped counting as separate requirements.
     */
    static int alternatives(Set<String> pool, SkillTaxonomy.Alternatives alt, Set<String> mine,
                            Map<String, Double> share, List<String> met) {
        for (Set<String> g : alt.groups()) {
            List<String> in = g.stream().filter(pool::contains).toList();
            if (in.size() < 2) continue;
            String best = in.get(0);
            for (String s : in) if (credit(s, mine) > credit(best, mine)) best = s;
            boolean known = credit(best, mine) >= 1;
            for (String s : in) {
                if (s.equals(best) || alt.standalone().contains(s)) continue;
                if (known) {
                    // Other options you also know stay as matched skills; only the ones you lack leave.
                    if (credit(s, mine) < 1 && pool.remove(s)) met.add(s);
                } else {
                    share.putIfAbsent(s, 0.0);
                }
            }
            share.put(best, 1.0);
        }
        int collapsed = 0;
        for (String s : pool) if (share.getOrDefault(s, 1.0) == 0.0) collapsed++;
        return collapsed;
    }

    private static double credit(String skill, Set<String> mine) {
        if (mine.contains(skill)) return 1.0;
        for (Set<String> g : SUBSTITUTES) {
            if (g.contains(skill)) for (String m : mine) if (g.contains(m)) return 0.5;
        }
        return 0;
    }

    private static double clamp(double v) { return Math.max(0, Math.min(1, v)); }
    private static double round(double v) { return Math.round(v * 100) / 100.0; }
    private static String fmt(double v) { return v == Math.floor(v) ? String.valueOf((int) v) : String.valueOf(v); }

    private static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }
}
