package com.myjobview.core;

import com.fasterxml.jackson.databind.JsonNode;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Finds the website of companies that have none on file (many BC Tech directory entries list only a LinkedIn page,
 * or nothing). Candidates come from the LinkedIn slug, Clearbit's public company-name autocomplete, and the name
 * itself. A candidate is accepted only if its homepage shows the company name AND a second signal: a BC/Canada
 * mention, or overlap with the company's directory description. Parked / for-sale domains are rejected.
 */
@Component
public class WebsiteFinder {
    private static final Logger log = LoggerFactory.getLogger(WebsiteFinder.class);
    private static final List<String> TLDS = List.of("com", "ca", "io", "ai", "co", "tech", "app");
    private static final Pattern PARKED = Pattern.compile(
            "(domain (is|may be) for sale|buy this domain|this domain is parked|parked free|sedo|dan\\.com|hugedomains|afternic|"
                    + "godaddy\\.com/domainsearch|domain has expired|website is coming soon|future home of)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LOCAL = Pattern.compile(
            "(vancouver|british columbia|burnaby|richmond, ?bc|surrey|victoria, ?bc|kelowna|\\bB\\.?C\\.?\\b|canada|canadian)", Pattern.CASE_INSENSITIVE);
    /** Country-code TLDs that tech companies use generically (.io, .ai...) plus Canada's own. */
    private static final Set<String> OK_CC_TLDS = Set.of("ca", "io", "ai", "co", "me", "tv", "ly", "so", "gg", "sh", "to", "fm", "cc", "us", "app");
    private static final Set<String> STOP = Set.of("the", "and", "for", "with", "that", "our", "are", "from", "your", "into", "their",
            "this", "has", "have", "its", "all", "can", "more", "who", "will", "help", "helps", "through", "company", "based", "inc");
    /** Big platforms whose pages mention every company; never the company's own site. */
    private static final Set<String> NOT_A_COMPANY_SITE = Set.of("linkedin.com", "facebook.com", "instagram.com", "twitter.com", "x.com",
            "youtube.com", "crunchbase.com", "wikipedia.org", "google.com", "github.com", "medium.com", "angel.co", "wellfound.com",
            "eepurl.com", "mailchi.mp", "mailchimp.com", "linktr.ee", "forms.gle", "jotform.com", "bit.ly", "calendly.com", "wearebctech.com");

    private final Db db;
    private final Http http;
    private final Progress progress;
    private final AppProperties props;
    private Map<String, Hint> hints;

    record Hint(String linkedinSlug, String description, String directorySlug) {}
    public record Result(String domain, int score, String why) {}

    public WebsiteFinder(Db db, Http http, Progress progress, AppProperties props) {
        this.db = db;
        this.http = http;
        this.progress = progress;
        this.props = props;
    }

    /** Companies with no website that weren't checked in the last N days (or ever). Returns ids that got one. */
    public List<Long> findMissing(boolean force) {
        String sql = "SELECT * FROM company WHERE enabled=1 AND (domain IS NULL OR domain='')"
                + (force ? "" : " AND (website_checked_at IS NULL OR website_checked_at < datetime('now', '-" + props.rediscoverAfterDays() + " day'))");
        List<Company> todo = db.jdbc().query(sql, (rs, i) -> db.company(rs.getLong("id")).orElseThrow());
        progress.setTotal(todo.size());
        progress.message("Finding websites for " + todo.size() + " companies");
        List<Long> found = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger n = new AtomicInteger();
        Semaphore sem = new Semaphore(12);
        try (ExecutorService ex = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Company c : todo) {
                ex.submit(() -> {
                    try {
                        sem.acquire();
                        try {
                            Optional<Result> r = find(c);
                            if (r.isPresent()) {
                                db.jdbc().update("UPDATE company SET domain=?, website_checked_at=?, discovered_at=NULL WHERE id=?", r.get().domain(), Text.now(), c.id());
                                // A guessed slug from before is weaker than a careers-page scan of the real site: look again.
                                db.jdbc().update("UPDATE company SET ats='none', ats_slug=NULL WHERE id=? AND discovery='not-found'", c.id());
                                found.add(c.id());
                                log.info("Website for {}: {} ({})", c.name(), r.get().domain(), r.get().why());
                                n.incrementAndGet();
                            } else {
                                db.jdbc().update("UPDATE company SET website_checked_at=? WHERE id=?", Text.now(), c.id());
                            }
                        } finally {
                            sem.release();
                            progress.step();
                        }
                    } catch (Exception e) {
                        log.debug("website search failed for {}: {}", c.name(), e.toString());
                    }
                    return null;
                });
            }
        }
        log.info("Websites: found {} of {}", n.get(), todo.size());
        return found;
    }

    public Optional<Result> find(Company c) {
        Hint hint = hints().get(Text.normName(c.name()));
        // The BC Tech member profile lists the company's own website: the most reliable source when there is one.
        Optional<Result> fromDirectory = fromDirectory(hint);
        if (fromDirectory.isPresent()) return fromDirectory;
        Result best = null;
        for (String domain : candidates(c, hint)) {
            Result r = verify(domain, c.name(), hint);
            if (r != null && (best == null || r.score() > best.score())) best = r;
            if (best != null && best.score() >= 8) break; // strong enough; stop probing
        }
        return Optional.ofNullable(best);
    }

    /** Website field of the company's wearebctech.com member profile, if it is a live, non-parked site. */
    Optional<Result> fromDirectory(Hint hint) {
        if (hint == null || hint.directorySlug() == null || hint.directorySlug().isBlank()) return Optional.empty();
        try {
            Http.Resp r = http.get("https://wearebctech.com/members/member-directory/name/" + hint.directorySlug() + "/");
            if (!r.ok()) return Optional.empty();
            org.jsoup.nodes.Element a = org.jsoup.Jsoup.parse(r.body()).selectFirst(".cn-link.website a.url[href], .link.website a[href]");
            if (a == null) return Optional.empty();
            String host = java.net.URI.create(a.attr("href").trim().replace(" ", "")).getHost();
            if (host == null) return Optional.empty();
            host = host.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
            String h = host;
            if (NOT_A_COMPANY_SITE.stream().anyMatch(h::endsWith) || !h.contains(".")) return Optional.empty();
            // Listed sites can be dead or parked since the profile was written.
            Http.Resp site;
            try { site = http.getQuick("https://" + host); } catch (Exception e) { site = http.getQuick("http://" + host); }
            if (!site.ok() || site.body() == null || site.body().length() < 300) return Optional.empty();
            if (PARKED.matcher(site.body()).find()) return Optional.empty();
            return Optional.of(new Result(site.finalUri().getHost().toLowerCase(Locale.ROOT).replaceFirst("^www\\.", ""), 10, "BC Tech directory profile"));
        } catch (Exception e) {
            log.debug("directory profile {} failed: {}", hint.directorySlug(), e.toString());
            return Optional.empty();
        }
    }

    /** Ordered most-likely first. */
    List<String> candidates(Company c, Hint hint) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        String core = Text.normName(c.name());
        String plain = c.name().replaceAll("\\(.*?\\)", " ").toLowerCase(Locale.ROOT).replaceAll("&", "and").replaceAll("[^a-z0-9]", "");
        // 1. The LinkedIn slug is the most specific clue (e.g. "mars-discovery-district", not just "MaRS").
        if (hint != null && !hint.linkedinSlug().isBlank()) {
            String s = hint.linkedinSlug().toLowerCase(Locale.ROOT).replaceAll("-(inc|ltd|corp|canada|bc)$", "");
            for (String stem : List.of(s.replaceAll("[^a-z0-9]", ""), s.replaceAll("[^a-z0-9-]", ""))) {
                if (stem.length() >= 3) for (String tld : TLDS) out.add(stem + "." + tld);
            }
        }
        // 2. Clearbit suggestions whose name matches ours.
        try {
            JsonNode arr = http.getJson("https://autocomplete.clearbit.com/v1/companies/suggest?query="
                    + URLEncoder.encode(c.name().replaceAll("\\(.*?\\)", "").trim(), StandardCharsets.UTF_8));
            for (JsonNode s : arr) {
                String sn = Text.normName(s.path("name").asText(""));
                String d = s.path("domain").asText("");
                if (!d.isBlank() && !sn.isBlank() && (sn.equals(core) || (core.length() >= 5 && (sn.startsWith(core) || core.startsWith(sn)) && sn.length() >= 4))) out.add(d);
            }
        } catch (Exception ignored) { }
        // 3. The name itself with common TLDs.
        List<String> stems = new ArrayList<>();
        stems.add(plain);
        stems.add(core);
        if (!core.isBlank()) { stems.add(core + "tech"); stems.add(core + "inc"); stems.add("get" + core); stems.add(core + "hq"); }
        for (String stem : stems) {
            if (stem.length() < 3) continue;
            for (String tld : TLDS) out.add(stem + "." + tld);
        }
        out.removeIf(d -> NOT_A_COMPANY_SITE.stream().anyMatch(d::endsWith));
        return new ArrayList<>(out).subList(0, Math.min(out.size(), 40));
    }

    /** Fetches the homepage and scores how sure we are it belongs to this company. Null = rejected. */
    Result verify(String domain, String companyName, Hint hint) {
        Http.Resp r;
        try {
            r = http.getQuick("https://" + domain);
            if (!r.ok()) r = http.getQuick("https://www." + domain);
        } catch (Exception e) {
            try { r = http.getQuick("https://www." + domain); } catch (Exception e2) { return null; }
        }
        if (!r.ok() || r.body() == null || r.body().length() < 300) return null;
        String host = r.finalUri().getHost().toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
        if (NOT_A_COMPANY_SITE.stream().anyMatch(host::endsWith)) return null;
        // Another country's domain (.in, .uk, .de...) is almost never a BC company's site.
        String tld = host.substring(host.lastIndexOf('.') + 1);
        if (tld.length() == 2 && !OK_CC_TLDS.contains(tld)) return null;
        Document doc = Jsoup.parse(r.body());
        String title = (doc.title() + " " + doc.select("meta[property=og:site_name]").attr("content")).toLowerCase(Locale.ROOT);
        String text = doc.text();
        if (PARKED.matcher(text).find() && text.length() < 3000) return null;

        String core = Text.normName(companyName);
        String titleNorm = title.replaceAll("[^a-z0-9]", "");
        String textNorm = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        String hostStem = host.replaceAll("\\.[a-z.]+$", "").replaceAll("[^a-z0-9]", "");
        int score = 0;
        List<String> why = new ArrayList<>();
        boolean nameInTitle = core.length() >= 3 && titleNorm.contains(core);
        boolean nameInText = core.length() >= 3 && textNorm.contains(core);
        if (nameInTitle) { score += 4; why.add("name in title"); }
        else if (nameInText) { score += 2; why.add("name on page"); }
        else return null; // the page must name the company
        String stem = hostStem.replaceFirst("^(the|get|try|use|go|join|hello|meet|weare|its|my)(?=.{3,})", "");
        boolean domainMatch = core.length() <= 5
                // Short names: exact, or name + a generic suffix ("atlas" must not match "atlassian").
                ? stem.matches(Pattern.quote(core) + "(hq|app|inc|tech|technologies|labs|ai|io|co|corp|group|ca|canada|software|systems|"
                        + "health|bio|energy|studio|studios|games|digital|data|cloud|global|solutions)?")
                : stem.startsWith(core) || (core.startsWith(stem) && stem.length() >= 4) || hostStem.contains(core);
        boolean local = LOCAL.matcher(text).find();
        if (domainMatch) { score += 2; why.add("domain matches name"); }
        if (local) { score += 2; why.add("mentions BC/Canada"); }
        // A site whose domain doesn't look like the name has to at least say it's in BC/Canada.
        if (!domainMatch && !local) return null;
        if (hint != null && !hint.description().isBlank()) {
            double overlap = overlap(hint.description(), text);
            if (overlap >= 0.25) { score += 4; why.add(String.format("matches directory description (%.0f%%)", overlap * 100)); }
            else if (overlap >= 0.12) { score += 2; why.add(String.format("partly matches description (%.0f%%)", overlap * 100)); }
            else score -= 2; // we know what the company does and this page doesn't look like it
        }
        // Name alone isn't enough: common words ("Atlas", "Nova") appear on many sites.
        if (score < 6) return null;
        // Short names ("Pilot", "MaRS", "ethos") collide with big unrelated companies: demand local + description evidence.
        // The domain must look like the name, plus either a BC/Canada mention or a strong description match.
        if (core.length() <= 5) {
            boolean strongDesc = hint != null && !hint.description().isBlank() && overlap(hint.description(), text) >= 0.30;
            if (!domainMatch || !(local || strongDesc)) return null;
        }
        return new Result(host, score, String.join(", ", why));
    }

    /** Share of the description's meaningful words that also appear on the page. */
    static double overlap(String description, String page) {
        Set<String> d = words(description), p = words(page);
        if (d.isEmpty()) return 0;
        long hit = d.stream().filter(p::contains).count();
        return (double) hit / d.size();
    }

    private static Set<String> words(String s) {
        Set<String> out = new HashSet<>();
        for (String w : s.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (w.length() >= 4 && !STOP.contains(w)) out.add(w.endsWith("s") ? w.substring(0, w.length() - 1) : w);
        }
        return out;
    }

    private synchronized Map<String, Hint> hints() {
        if (hints != null) return hints;
        Map<String, Hint> m = new HashMap<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new ClassPathResource("seed/company_hints.csv").getInputStream(), StandardCharsets.UTF_8))) {
            r.readLine();
            String line;
            while ((line = r.readLine()) != null) {
                List<String> f = SeedLoader.parseCsv(line);
                if (f.size() >= 3) m.put(Text.normName(f.get(0)), new Hint(f.get(1), f.get(2), f.size() >= 4 ? f.get(3) : ""));
            }
        } catch (Exception e) {
            log.warn("company_hints.csv not loaded: {}", e.toString());
        }
        return hints = m;
    }
}
