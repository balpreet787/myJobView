package com.myjobview.core;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Rules for "is this a software job", "is it in the Vancouver area / remote Canada" and "what level is it". */
public final class JobFilters {
    private JobFilters() {}

    // ---------- role ----------

    private static final int CI = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;

    private static final Pattern ROLE_NOUN = Pattern.compile(
            "\\b(engineer|engineering|eng|develop+er|programmer|sde|swe|sdet|dev-?ops|sre|coder|tester|"
                    + "member of technical staff|mts|d[ée]veloppeu\\w*|programmeu\\w*|ing[ée]nieu\\w*)\\b", CI);
    /** Role nouns that mean software by themselves ("engineer" needs a software-ish word). */
    private static final Pattern SELF_SUFFICIENT = Pattern.compile(
            "\\b(develop+er|programmer|sde|swe|sdet|dev-?ops|sre|d[ée]veloppeu\\w*|programmeu\\w*|member of technical staff)\\b", CI);

    private static final Pattern SOFTWARE_HINT = Pattern.compile(
            "\\b(software|logiciels?|full[- ]?stack|front[- ]?end|back[- ]?end|web|mobile|ios|android|"
                    + "dev-?ops|sre|site reliability|fiabilit[ée]|platform|cloud|data|qa|quality|test|automation|application|applications|"
                    + "machine learning|ml|ai|llm|genai|agentic|analytics|infrastructure|security|game|gameplay|engine|tools?|graphics|rendering|"
                    + "embedded|firmware|systems|system development|api|integration|salesforce|java|python|react|node|\\.net|c\\+\\+|golang|"
                    + "rust|ruby|php|unity|unreal|blockchain|smart contract|database|reliability|build|release|"
                    + "computer vision|perception|robotics software|distributed|compiler|kernel|network software|ui|ux engineer|gpu|inference|"
                    + "product engineer|growth engineer|founding engineer)\\b", CI);

    /** Never software ICs, whatever else the title says. */
    private static final Pattern ROLE_EXCLUDE = Pattern.compile(
            "\\b(managers?|mgr\\.?|director|head of|vp|vice president|chief|president|gestionnaire|directeur|directrice|"
                    + "recruit\\w*|talent acquisition|account executive|technician|technicien|sales engineer|solutions? engineer|post-?sales|"
                    + "solutions? consultant|pre-?sales|field engineer|field applications?|support engineer|technical support|"
                    + "strategist|non-engineering|release train engineer|solutions? train engineer|scrum master|"
                    + "consulting (systems )?engineer|business development|sales development|customer success manager)\\b", CI);
    /** Non-software engineering domains; an explicit software word in the title overrides them. */
    private static final Pattern DOMAIN_EXCLUDE = Pattern.compile(
            "\\b(mechanical|m[ée]canique|electrical|[ée]lectrique|civil|structural|chemical|process engineer|manufacturing|hardware|mat[ée]riel|"
                    + "rf|analog|asic|fpga|pcb|sales|marketing|customer success|talent|geotechnical|environmental|biomedical|"
                    + "validation engineer|quality engineer - manufacturing|process|electronics?|power(?!\\s*(bi|apps|platform|automate|shell))|"
                    + "battery|optical|antenna|satellite|payload|egse|propulsion|gnc|guidance|aerospace|radar|controls|"
                    + "(?<!ai )applications engineer(ing)?|naval|industrial|industrialization|electromechanical|physical layer|design verification|"
                    + "(engineer i|engineer)\\s*[-–]\\s*design)\\b", CI);
    private static final Pattern EXPLICIT_SOFTWARE = Pattern.compile(
            "\\b(software|logiciels?|firmware|sdet|dev-?ops|full[- ]?stack|front[- ]?end|back[- ]?end|data engineer\\w*|"
                    + "machine learning|ml engineer|programmer|programmeu\\w*|web developer|mobile developer|ios|android)\\b", CI);
    /** QA roles are software roles even without "engineer": "Software QA Specialist", "QA Analyst". */
    private static final Pattern QA_ROLE = Pattern.compile(
            "\\b(qa|quality assurance|test automation)\\b.*\\b(analyst|specialist|tester|engineer|developer|automation|ii|i)\\b"
                    + "|\\b(software|automation|qa|manual|game|performance|load) tester\\b|\\bsoftware (dev )?qa\\b|\\bsoftware quality assurance\\b", CI);
    /** VFX/animation pipeline TDs write the studio's software (Python tools, pipeline services); other TDs are artists. */
    private static final Pattern PIPELINE_TD = Pattern.compile("\\bpipeline (td|technical director)\\b|\\btd (de )?pipeline\\b", CI);
    private static final Pattern NOT_IC = Pattern.compile("\\b(manager|supervisor|head of)\\b", CI);
    /** "Consultant, Java Back End Development": the work is software development even without an engineer noun. */
    private static final Pattern DEV_WORK = Pattern.compile(
            "(?:\\.net|\\b(?:java|python|back[- ]?end|front[- ]?end|full[- ]?stack|software|web|mobile|application|api)) development\\b", CI);
    /** "Team Lead, Software Development", "Supervisor - Software Development": people leads, not the ICs DEV_WORK means. */
    private static final Pattern LEADS = Pattern.compile("\\b(lead|leader|supervisor|superviseur\\w*|chef)\\b", CI);
    private static final Pattern EARLY = Pattern.compile("\\b(intern|internship|co-?op|coop|student|new grads?|stagiaire)\\b", CI);
    private static final Pattern EARLY_TECH = Pattern.compile(
            "\\b(software|computer|develop\\w*|programm\\w*|engineer|engineering|devops|qa|logiciel|machine learning)\\b", CI);
    private static final Pattern EARLY_NOT = Pattern.compile(
            "\\b(analyst|scientist|science|research\\w*|consultant|designer|design|operations|finance|actuarial)\\b", CI);
    /** "Engineer", "Engineer II", "Engineer - Payments" (Xero, TD); domain words are already excluded above. */
    private static final Pattern BARE_ENGINEER = Pattern.compile(
            "^\\s*((junior|intermediate|associate|graduate|jr\\.?)\\s+)?engineer(\\s+(i{1,3}|[1-3]))?\\s*([-–,(:].*)?$", CI);
    /** "Global Transaction Banking (GTB), Engineer I". */
    private static final Pattern ENGINEER_AFTER_ORG = Pattern.compile("^[^,]{0,60}\\),?\\s*engineer\\s+(i{1,3}|[1-3])\\b", CI);
    /** "Engineer, Asset Management" at a utility (FortisBC): a bare "Engineer" about the grid, not software. */
    private static final Pattern UTILITY_ENGINEER = Pattern.compile("\\b(asset management|substations?|transmission|gas|hydro|utility|utilities)\\b", CI);

    public static boolean isSoftwareRole(String title) {
        if (title == null) return false;
        String t = title.strip();
        if (PIPELINE_TD.matcher(t).find() && !NOT_IC.matcher(t).find()) return true;
        if (ROLE_EXCLUDE.matcher(t).find()) return false;
        if (DOMAIN_EXCLUDE.matcher(t).find() && !EXPLICIT_SOFTWARE.matcher(t).find()) return false;
        if (QA_ROLE.matcher(t).find()) return true;
        if ((BARE_ENGINEER.matcher(t).matches() || ENGINEER_AFTER_ORG.matcher(t).find()) && !UTILITY_ENGINEER.matcher(t).find()) return true;
        if (EARLY.matcher(t).find() && EARLY_TECH.matcher(t).find() && !EARLY_NOT.matcher(t).find()) return true;
        if (DEV_WORK.matcher(t).find() && !LEADS.matcher(t).find()) return true;
        if (!ROLE_NOUN.matcher(t).find()) return false;
        if (SELF_SUFFICIENT.matcher(t).find()) return true;
        return SOFTWARE_HINT.matcher(t).find();
    }

    // ---------- location ----------

    /** BC city names that also exist elsewhere (Vancouver WA, Richmond VA/KY, Surrey UK...): only count without a foreign marker. */
    private static final Pattern METRO_TWIN = Pattern.compile("\\b(vancouver|richmond(?!\\s+hill)|surrey|delta|langley)\\b", CI);
    private static final Pattern METRO_VAN = Pattern.compile(
            "\\b(burnaby|coquitlam|port coquitlam|port moody|new westminster|"
                    + "maple ridge|pitt meadows|white rock|north van|west van|squamish|lower mainland|metro vancouver|"
                    + "greater vancouver)\\b", CI);
    private static final Pattern BC = Pattern.compile(
            "(british columbia|\\bB\\.?C\\.?\\b|\\bV\\d[A-Z] ?\\d[A-Z]\\d\\b|victoria,? ?(b|canada|ca\\b)|\\b(kelowna|kamloops|nanaimo|abbotsford|chilliwack|saanich|"
                    + "langford|colwood|esquimalt|prince george|vernon|penticton|cranbrook|courtenay|comox|campbell river|"
                    + "mission, ?(bc|canada)|whistler|fort st\\.? john|prince rupert|salmon arm|parksville|powell river|okanagan)\\b)", CI);
    /** Anywhere in Canada outside BC: used only for companies marked Canada-wide (big employers). */
    private static final Pattern CANADA_ANY = Pattern.compile(
            "\\b(canada|ontario|alberta|qu[eé]bec|manitoba|saskatchewan|nova scotia|new brunswick|newfoundland|"
                    + "prince edward island|toronto|waterloo|kitchener|ottawa|kanata|montr[eé]al|calgary|edmonton|winnipeg|halifax|"
                    + "mississauga|markham|saskatoon|regina|hamilton|gatineau|laval|burlington|oakville|vaughan|brampton|richmond hill|"
                    + "north york|scarborough|etobicoke|guelph|barrie|oshawa|sherbrooke|moncton|fredericton|longueuil|brossard|"
                    + "pointe-claire|sainte-anne-de-bellevue|london, ?on)\\b|, ?(ON|AB|QC|MB|SK|NS|NB|NL|PE)\\b"
                    + "|\\b[ABCEGHJ-NPRSTVXY]\\d[A-Z] ?\\d[A-Z]\\d\\b", CI);
    /** Canadian city names that also exist in the US / UK: ignored when the segment names another country. */
    private static final Pattern CANADA_TWIN = Pattern.compile("\\b(burlington|hamilton|london|laval|waterloo|vaughan|kingston|windsor)\\b", CI);
    private static final Pattern CAN_UPPER = Pattern.compile("\\bCAN\\b");
    private static final Pattern FOREIGN = Pattern.compile(
            "\\b(united states|usa?|u\\.s\\.|united kingdom|uk|england|australia|virginia|kentucky|california|utah|washington|"
                    + "wa|va|ky|ut|ny|tx|il|ga|nc|fl|oh|pa|md|dc)\\b", CI);
    private static final Pattern CANADA_MARK = Pattern.compile("\\b(canada|can|british columbia|bc)\\b|, ?(ON|AB|QC|MB|SK|NS|NB|NL|PE)\\b", CI);
    private static final Pattern CANADA = Pattern.compile("\\b(canada|can|canadian)\\b", CI);
    private static final Pattern REMOTE = Pattern.compile("\\b(remote|anywhere|distributed|work from home|wfh|virtual|home[- ]based)\\b", CI);
    /** "Remote, Global" / "Worldwide": open to Canada too. */
    private static final Pattern WORLDWIDE = Pattern.compile("\\b(global|worldwide|world-wide|anywhere|any location)\\b", CI);
    private static final Pattern NORTH_AMERICA = Pattern.compile("\\b(north america|americas|n\\.? america|amer|namer|noram)\\b", CI);
    /**
     * Places whose two-letter codes look like provinces: "Lima, LIM, PE" (Peru), "Amsterdam, NL, 1083 HP" (Netherlands
     * with its postcode), "Recife, PE" (Brazil). Unless the text also names Canada, they are not Canadian.
     */
    private static final Pattern PROVINCE_LOOKALIKE = Pattern.compile(
            "(?i:\\b(peru|per[uú]|lima|lim|netherlands|nederland|amsterdam|rotterdam|utrecht|eindhoven|the hague|den haag|brazil|brasil|recife)\\b)"
                    + "|\\b\\d{4} ?[A-Z]{2}\\b");
    private static final Pattern NAMES_CANADA = Pattern.compile(
            "\\b(canada|canadian|ontario|alberta|qu[eé]bec|manitoba|saskatchewan|nova scotia|new brunswick|newfoundland|prince edward island)\\b|\\bCAN\\b|, ?CA\\b", CI);
    /** Nothing but "Remote" (or "Anywhere"): where is up to the company. */
    private static final Pattern BARE_REMOTE = Pattern.compile(
            "\\(?\\s*(fully |100% )?(remote|anywhere|work from home|wfh)( job| position| first| - flexible)?\\s*\\)?", CI);
    /** "Software Developer - Remote Canada", "(Remote, Canada)" in the title. */
    private static final Pattern TITLE_REMOTE_CANADA = Pattern.compile("\\bremote\\b.{0,25}\\bcanada\\b|\\bcanada\\b.{0,25}\\bremote\\b", CI);
    /** A title naming BC or Vancouver: a posting listed only as "Remote" is for someone in BC. */
    private static final Pattern TITLE_BC = Pattern.compile("\\b(bc|british columbia|vancouver)\\b", CI);
    /** Canada in a title: "(CAN)" counts, "Can be remote" doesn't. */
    private static final Pattern TITLE_CANADA = Pattern.compile("(?i:\\b(canada|canadian)\\b)|\\bCAN\\b");

    /** The posting lists no place beyond "Remote". */
    public static boolean isBareRemote(String location) {
        return location != null && BARE_REMOTE.matcher(location.strip()).matches();
    }

    /**
     * locationType plus what the title says: "Software Developer - Remote Canada" with "Toronto, ON" as the place is
     * open across Canada, and "BC, Senior Pipeline Engineer" listed only as "Remote" is for BC.
     */
    public static String locationType(String title, String location, boolean remoteFlag) {
        String lt = locationType(location, remoteFlag);
        if (title == null || rank(lt) >= rank("remote-canada")) return lt;
        if (TITLE_REMOTE_CANADA.matcher(title).find()) return "remote-canada";
        if (lt == null && isBareRemote(location) && (TITLE_BC.matcher(title).find() || TITLE_CANADA.matcher(title).find())) return "remote-canada";
        return lt;
    }

    /**
     * Returns "vancouver", "bc", "remote-canada", "canada" (on-site elsewhere in Canada; only kept for
     * Canada-wide companies) or null.
     * A posting listing several locations ("a; b • c | d") is judged per location and gets the best one.
     */
    public static String locationType(String location, boolean remoteFlag) {
        if (location == null) location = "";
        String best = null;
        for (String seg : location.split("\\s*(;|•|\\|)\\s*")) {
            String lt = segmentType(seg, remoteFlag);
            if (rank(lt) > rank(best)) best = lt;
        }
        // "Remote (United States | Canada)" only reads right as a whole.
        String whole = segmentType(location, remoteFlag);
        if (rank(whole) > rank(best) && !"vancouver".equals(whole) && !"bc".equals(whole)) best = whole;
        return best;
    }

    private static int rank(String lt) {
        if (lt == null) return 0;
        return switch (lt) { case "vancouver" -> 4; case "bc" -> 3; case "remote-canada" -> 2; case "canada" -> 1; default -> 0; };
    }

    private static String segmentType(String loc, boolean remoteFlag) {
        if (PROVINCE_LOOKALIKE.matcher(loc).find() && !NAMES_CANADA.matcher(loc).find()) return null;
        boolean foreign = FOREIGN.matcher(loc).find() && !CANADA_MARK.matcher(loc).find();
        if (METRO_VAN.matcher(loc).find() || (!foreign && METRO_TWIN.matcher(loc).find())) return "vancouver";
        if (!foreign && BC.matcher(loc).find()) return "bc";
        boolean remote = remoteFlag || REMOTE.matcher(loc).find();
        if (remote && (CANADA.matcher(loc).find() || NORTH_AMERICA.matcher(loc).find() || (!foreign && WORLDWIDE.matcher(loc).find()))) return "remote-canada";
        // Plain "Canada" (no city) almost always means remote anywhere in Canada.
        if (loc.trim().matches("(?i)(canada|can|ca|remote,? canada|canada,? remote|canada \\(remote\\))")) return "remote-canada";
        if (CAN_UPPER.matcher(loc).find()) return "canada";
        Matcher cm = CANADA_ANY.matcher(loc);
        while (cm.find()) if (!foreign || !CANADA_TWIN.matcher(cm.group()).matches()) return "canada";
        if (CANADA.matcher(loc).find() && !remote) return "canada";
        return null;
    }

    // ---------- level ----------

    /**
     * How the posting's opening describes the role itself: "seeking a Senior Software QA Specialist", "join us as a
     * Staff Engineer". Not other people: "work with a senior engineer", "report to a Senior Manager".
     */
    private static final Pattern SELF_LEVEL = Pattern.compile(
            "(?:^|\\b(\\p{L}+)\\s+)(?:a|an)\\s+(?:(?:experienced|highly[- ]skilled|skilled|talented|dynamic|motivated|passionate|driven|seasoned|hands-on|exceptional|strong|proven|accomplished)\\s+)*"
                    + "(senior|sr\\.?|lead|staff|principal)\\s+(?:[\\p{L}+#./&-]+\\s+){0,4}?"
                    + "(engineers?|developers?|specialists?|analysts?|scientists?|programmers?|architects?|consultants?|designers?|administrators?|testers?|sdets?)\\b",
            CI);
    private static final java.util.Set<String> NOT_SELF = java.util.Set.of(
            "to", "with", "alongside", "from", "by", "under", "beside", "and", "or", "of", "like", "shadow", "shadowing",
            "mentor", "mentored", "supporting", "support", "assist", "assisting", "help", "helping", "partner", "pair", "than");
    private static final Pattern NOT_ROLE_NEXT = Pattern.compile("^\\s*(manager|director|leadership|management|stakeholders?|vice|vp|executive)", CI);

    /** "senior" or "staff" when the posting's opening describes the role that way, else null. */
    static String selfDescribedLevel(String description) {
        if (description == null) return null;
        String head = description.length() > 1500 ? description.substring(0, 1500) : description;
        Matcher m = SELF_LEVEL.matcher(head);
        while (m.find()) {
            String before = m.group(1);
            if (before != null && NOT_SELF.contains(before.toLowerCase(Locale.ROOT))) continue;
            if (NOT_ROLE_NEXT.matcher(head.substring(m.end(2))).find()) continue;
            String w = m.group(2).toLowerCase(Locale.ROOT);
            return w.equals("staff") || w.equals("principal") ? "staff" : "senior";
        }
        return null;
    }

    public static String level(String title, String description, Double minYears) {
        String t = title == null ? "" : title.toLowerCase(Locale.ROOT).replace("member of technical staff", "mts");
        if (t.matches(".*\\b(intern|internship|co-?op|coop|student|summer|stagiaire|stage)\\b.*")) return "intern";
        if (t.matches(".*\\b(principal|principale|staff|distinguished|fellow|architect|architecte)\\b.*")) return "staff";
        if (t.matches(".*(\\b(senior|sr\\.?|lead|iii|iv|level 3|l3|expert|experienced)\\b|s[ée]nior).*")
                || t.matches(".*\\b(engineer|developer|programmer|scientist|analyst)\\s*[-–]?\\s*[3-9]\\b.*")) return "senior";
        if (t.matches(".*\\b(new grad|new graduate|graduate|university grad|entry[- ]level|early career|recent grad)\\b.*")) return "new_grad";
        boolean notJunior = t.matches(".*\\b(vice|associate (director|principal|partner))\\b.*");
        if (!notJunior && t.matches(".*\\b(junior|jr\\.?|associate|i|level 1|l1|engineer 1|developer 1|apprentice|trainee)\\b.*")) return "junior";
        if (t.matches(".*\\b(intermediate|interm[ée]diaire|mid|ii|level 2|l2|engineer 2|developer 2)\\b.*")) return "intermediate";
        // The title gave no level: trust how the posting's opening describes the role ("seeking a Senior ...").
        String self = selfDescribedLevel(description);
        if (self != null) return self;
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
            "(\\d{1,2})\\s*(?:\\+|plus|or more|or greater)?\\s*(?:(?:-|–|to)\\s*(\\d{1,2})\\s*)?\\+?\\s*(?:years?|yrs?)(?:'|’)?\\s*(?:of\\s+)?"
                    + "(?:[a-z/,+#.\\- ]{0,60}?)(?:experience|exp\\b|industry|professional|working|in\\s)",
            Pattern.CASE_INSENSITIVE);
    /** Requirement phrasings that need no "experience" word: "5+ years", "at least 5 years", "0-2 years of", "5 years and above". */
    private static final Pattern YEARS_STRONG = Pattern.compile(
            "(?:(?:at least|minimum(?: of)?|min\\.?)\\s+(\\d{1,2})\\s*\\+?\\s*(?:years?|yrs?))"
                    + "|(?:(\\d{1,2})\\s*(?:\\+|or more|plus)\\s*(?:years?|yrs?)(?!\\s+(?:of age|old|in a row)))"
                    + "|(?:(\\d{1,2})\\s*(?:-|–|to)\\s*\\d{1,2}\\s*(?:years?|yrs?)(?=\\s*(?:of\\b|experience|exp\\b|in\\s|working)))"
                    + "|(?:(\\d{1,2})\\s*(?:years?|yrs?)\\s+(?:and|or)\\s+(?:above|more|greater))",
            Pattern.CASE_INSENSITIVE);
    private static final String[] NUMBER_WORDS = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten"};

    private static String normalizeYears(String d) {
        String s = d.replace(' ', ' ').replace(' ', ' ').replace(' ', ' ');
        for (int i = 0; i < NUMBER_WORDS.length; i++)
            s = s.replaceAll("(?i)\\b" + NUMBER_WORDS[i] + "\\b(?=\\s*(?:\\(\\d+\\)\\s*)?(?:\\+|or more|plus|-|–|to|\\s)*\\s*(?:years?|yrs?)\\b)", String.valueOf(i));
        return s.replaceAll("(?i)\\b(\\d{1,2})\\s*\\(\\d{1,2}\\)", "$1"); // "two (2) years" -> "2 years"
    }

    /**
     * Years of experience the posting asks for: the FIRST requirement mentioned. (Taking the smallest number anywhere
     * let side clauses like "1+ year of GenAI" make 5+ year roles look junior.)
     */
    public static Double minYears(String description) {
        if (description == null) return null;
        String s = normalizeYears(description);
        int bestPos = Integer.MAX_VALUE;
        Integer best = null;
        Matcher m = YEARS.matcher(s);
        while (m.find()) {
            int a = Integer.parseInt(m.group(1));
            if (a <= 20 && m.start() < bestPos && !s.regionMatches(true, m.start(), "18 years of age", 0, 15)) { bestPos = m.start(); best = a; }
        }
        Matcher n = YEARS_STRONG.matcher(s);
        while (n.find()) {
            for (int g = 1; g <= 4; g++) {
                if (n.group(g) == null) continue;
                int a = Integer.parseInt(n.group(g));
                if (a <= 20 && n.start() < bestPos) { bestPos = n.start(); best = a; }
            }
        }
        return best == null ? null : (double) best;
    }

    // ---------- salary ----------
    private static final String NUM = "(\\d{1,3}(?:[,\\u00a0 ]\\d{3})+(?:\\.\\d{1,2})?|\\d+(?:\\.\\d{1,2})?)\\s?([kK])?";
    private static final String CUR = "(?:(CAD|CDN|USD|US|CA|C)\\s?)?\\$\\s?";
    private static final Pattern SAL_RANGE = Pattern.compile(CUR + NUM + "\\s*(?:CAD|USD|CDN)?\\s*(?:-|–|—|to|and)\\s*"
            + "(?:(?:CAD|CDN|USD|US|CA|C)\\s?)?\\$?\\s?" + NUM + "(?:\\s?(CAD|USD|CDN))?", CI);
    private static final Pattern SAL_SINGLE = Pattern.compile("(?:salary|compensation|pay|wage|rate)[^$.\\n]{0,40}?" + CUR + NUM, CI);
    private static final Pattern SAL_BAD = Pattern.compile("million|billion|\\bbn\\b|funding|raised|revenue|valuation|series [a-e]"
            + "|assets under|\\bAUM\\b|stipend|reimburs|allowance|401", CI);
    private static final Pattern SAL_CONTEXT = Pattern.compile("salary|pay|compensation|wage|range|base", CI);
    private static final Pattern SAL_STRONG = Pattern.compile("salary|base pay|pay range|compensation range", CI);
    private static final Pattern HOURLY = Pattern.compile("per hour|/\\s?h(?:ou)?r|hourly|an hour", CI);
    private static final Pattern MONTHLY = Pattern.compile("per month|/\\s?mo(?:nth)?\\b|monthly|a month", CI);
    private static final Pattern USD = Pattern.compile("\\bUSD?\\b");
    private static final Pattern US_BEFORE = Pattern.compile("\\bUSA?\\b|\\bUSD\\b|U\\.S\\.|United States|\\bUS\\$");
    private static final Pattern CAD = Pattern.compile("\\bCAD\\b|\\bCDN\\b|\\bCA\\b");
    // "CAD 95,000" and "95,000 CAD" (Amazon, Intel, Xero) mean "$95,000": markCurrency adds the $ the patterns above expect.
    private static final String AMT = "\\d{1,3}(?:[,\\u00a0 ]\\d{3})+(?:\\.\\d{1,2})?|\\d+(?:\\.\\d{1,2})?";
    private static final Pattern ANY_CODE = Pattern.compile("\\b(CAD|CDN|USD)\\b");
    private static final Pattern CODE_BEFORE = Pattern.compile("\\b(CAD|CDN|USD)\\s?(?=\\d)");
    /** Not already marked ("$95,000", "$ 95,000") and not the tail of a number ("140 000"). */
    private static final String UNMARKED = "(?<![\\d$.,])(?<!\\$[\\s\\u00a0])(?<!\\d[\\u00a0 ])";
    private static final String SEP = "\\s*(?:-|–|—|(?i:to|and))\\s*";
    /** "60,000 - 80,000 CAD", and "39,900 - 57,000 - 74,100 CAD" (minimum, midpoint, maximum: the midpoint is dropped). */
    private static final Pattern CODE_AFTER_RANGE = Pattern.compile(
            UNMARKED + "(" + AMT + ")(" + SEP + ")(?:(?:" + AMT + ")" + SEP + ")?(" + AMT + ")(?=\\s?(?:CAD|CDN|USD)\\b)");
    private static final Pattern CODE_AFTER = Pattern.compile(UNMARKED + "(" + AMT + ")(?=\\s?(?:CAD|CDN|USD)\\b)");
    /** One figure with no "salary" nearby, made clear by its currency and period: Amazon's "118,600.00 CAD Annually". */
    private static final Pattern SAL_SINGLE_CODE = Pattern.compile("\\$\\s?" + NUM + "\\s?(CAD|CDN|USD)\\b\\s*"
            + "(annually|per year|per annum|a year|yearly|/\\s?y(?:ea)?r\\b|hourly|per hour|an hour|/\\s?h(?:ou)?r\\b)", CI);
    // Postings that give a US range and a Canadian one: "Canada Pay Range $40—$52", "$106,675 - $138,050 for Canada".
    private static final Pattern CANADA_WORD = Pattern.compile("(?i:canad|british columbia)"
            + "|\\b(?:CAD|CDN|BC|B\\.C|Vancouver|Toronto|Ontario|Montr[eé]al|Qu[eé]bec|Alberta|Calgary|Edmonton|Ottawa|Waterloo)\\b");
    private static final Pattern US_WORD = Pattern.compile("\\b(?:USA?|USD|U\\.S|(?i:united states))\\b");
    /** A place right after the figures: "for Canada", "in the US", "(United States)". Not "• For Canada based hires:", which starts the next line. */
    private static final Pattern PLACE_AFTER = Pattern.compile(
            "\\s{0,2}(?:(?:for|in)\\s+(?:the\\s+)?|\\(\\s*)((?i:canad)\\w*|USA?\\b(?!\\$)|U\\.S\\b|(?i:united states))");
    private static final Pattern USD_CODE = Pattern.compile("^US\\b|\\bUSD\\b");

    static String markCurrency(String t) {
        t = CODE_BEFORE.matcher(t).replaceAll("$1 \\$");
        t = CODE_AFTER_RANGE.matcher(t).replaceAll("\\$$1$2\\$$3");
        return CODE_AFTER.matcher(t).replaceAll("\\$$1");
    }

    /**
     * The pay range a posting states, e.g. "$120k–$160k", "$40–$50/hr", "$150k–$190k USD"; null when none is stated.
     * When it gives ranges for both the US and Canada, the Canadian one.
     */
    public static String salary(String desc) {
        if (desc == null || (desc.indexOf('$') < 0 && !ANY_CODE.matcher(desc).find())) return null;
        String t = markCurrency(desc.replaceAll("<[^>]+>", " "));
        String salary = null, fallback = null, canadaFallback = null;
        int lastEnd = 0, payEnd = -1;
        Matcher m = SAL_RANGE.matcher(t);
        while (m.find()) {
            String lead = words(t, Math.max(lastEnd, m.start() - 80), m.start());
            Matcher label = PLACE_AFTER.matcher(t).region(m.end(), Math.min(t.length(), m.end() + 30));
            String place = label.lookingAt() ? label.group(1) : null;
            lastEnd = place == null ? m.end() : label.end();  // "for the US" belongs to this range, not to the next one's lead
            double a = num(m.group(2), m.group(3)), b = num(m.group(4), m.group(5));
            if (m.group(3) != null && m.group(5) == null && b < 1000) b *= 1000;
            if (m.group(5) != null && m.group(3) == null && a < 1000) a *= 1000;
            if (b < a) continue;
            String ctx = t.substring(Math.max(0, m.start() - 80), Math.min(t.length(), m.end() + 40));
            String near = t.substring(Math.max(0, m.start() - 40), Math.min(t.length(), m.end() + 15));
            if (SAL_BAD.matcher(near).find() && !SAL_STRONG.matcher(ctx).find()) continue;
            String after = t.substring(m.end(), Math.min(t.length(), m.end() + 25));
            String unit;
            if (HOURLY.matcher(after).find() || (a < 300 && b < 300)) {
                if (a < 12 || b > 300) continue;
                unit = "/hr";
            } else if (MONTHLY.matcher(after).find()) {
                if (a < 1500 || b > 30000) continue;
                unit = "/mo";
            } else {
                if (a < 25000 || a > 600000 || b > 900000) continue;
                unit = "";
            }
            String cur = (m.group(1) == null ? "" : m.group(1)) + " " + (m.group(6) == null ? "" : m.group(6)) + " "
                    + words(t, m.end(), m.end() + 12);
            String before = t.substring(Math.max(0, m.start() - 60), m.start());
            boolean cad = CAD.matcher(cur).find(), canada = cad || inCanada(lead, place);
            boolean usd = canada ? USD_CODE.matcher(cur).find() && !cad
                    : (USD.matcher(cur).find() || US_BEFORE.matcher(before).find()) && !cad;
            String s = money(a, unit) + "–" + money(b, unit) + unit + (usd ? " USD" : "");
            // A list of ranges by location is pay throughout, though only its first line is near the word "salary"
            boolean pay = SAL_CONTEXT.matcher(ctx).find() || (payEnd >= 0 && m.start() - payEnd < 200);
            if (pay) payEnd = m.end();
            if (pay && canada) return s;
            if (pay && salary == null) salary = s;
            if (canada && canadaFallback == null) canadaFallback = s;
            if (fallback == null) fallback = s;
        }
        if (salary != null) return salary;
        if (canadaFallback != null) return canadaFallback;
        if (fallback != null) return fallback;
        Matcher one = SAL_SINGLE.matcher(t);
        while (one.find()) {
            double a = num(one.group(2), one.group(3));
            String after = t.substring(one.end(), Math.min(t.length(), one.end() + 25));
            boolean hourly = HOURLY.matcher(after).find() || a < 300;
            if (hourly && a >= 12 && a <= 300) return money(a, "/hr") + "/hr";
            if (!hourly && a >= 25000 && a <= 600000) return money(a, "");
        }
        Matcher coded = SAL_SINGLE_CODE.matcher(t);
        while (coded.find()) {
            double a = num(coded.group(1), coded.group(2));
            String usd = coded.group(3).toUpperCase(Locale.ROOT).equals("USD") ? " USD" : "";
            boolean hourly = HOURLY.matcher(coded.group(4)).find();
            if (hourly && a >= 12 && a <= 300) return money(a, "/hr") + "/hr" + usd;
            if (!hourly && a >= 25000 && a <= 600000) return money(a, "") + usd;
        }
        return null;
    }

    /** Whether a range without "CAD" is labelled as the pay in Canada: by the place just after it, else the nearest place before it. */
    private static boolean inCanada(String lead, String placeAfter) {
        if (placeAfter != null) return placeAfter.toLowerCase(Locale.ROOT).startsWith("canad");
        return lastAt(CANADA_WORD, lead) > lastAt(US_WORD, lead);
    }

    /** t from {@code from} to {@code to}, widened so neither end cuts a word: "CAN" must not be read as "CA". */
    private static String words(String t, int from, int to) {
        to = Math.min(t.length(), to);
        from = Math.max(0, Math.min(from, to));  // "(US$ 95,000…": the next range can start inside the last one's label
        while (from > 0 && from < t.length() && Character.isLetter(t.charAt(from - 1)) && Character.isLetter(t.charAt(from))) from--;
        while (to > 0 && to < t.length() && Character.isLetter(t.charAt(to - 1)) && Character.isLetter(t.charAt(to))) to++;
        return t.substring(from, to);
    }

    private static int lastAt(Pattern p, String s) {
        int at = -1;
        for (Matcher m = p.matcher(s); m.find(); ) at = m.start();
        return at;
    }

    private static double num(String n, String k) {
        double v = Double.parseDouble(n.replaceAll("[,\\u00a0 ]", ""));
        return k != null ? v * 1000 : v;
    }

    private static String money(double v, String unit) {
        if (unit.isEmpty()) return "$" + Math.round(v / 1000) + "k";
        return v == Math.floor(v) ? "$" + (long) v : "$" + String.format(Locale.ROOT, "%.2f", v);
    }
}
