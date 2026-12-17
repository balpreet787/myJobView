package com.myjobview.core;

import com.myjobview.ats.AtsClient;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Figures out which job board (ATS) each company uses.
 * 1. If we know the company's website: load the homepage and careers pages and look for links/embeds of known boards.
 * 2. Otherwise (or if nothing found): guess slugs from the company name/domain and ask each board's API if it exists.
 */
@Service
public class DiscoveryService {
    private static final Logger log = LoggerFactory.getLogger(DiscoveryService.class);

    private record BoardPattern(String ats, Pattern p) {}

    private static final List<BoardPattern> PATTERNS = List.of(
            new BoardPattern("greenhouse", Pattern.compile("greenhouse\\.io/(?:embed/job_board(?:/js)?\\?for=)([A-Za-z0-9_-]+)")),
            new BoardPattern("greenhouse", Pattern.compile("boards-api\\.greenhouse\\.io/v1/boards/([A-Za-z0-9_-]+)")),
            new BoardPattern("greenhouse", Pattern.compile("(?:job-)?boards(?:\\.eu)?\\.greenhouse\\.io/([A-Za-z0-9_-]+)")),
            new BoardPattern("lever", Pattern.compile("jobs\\.lever\\.co/([A-Za-z0-9._-]+)")),
            new BoardPattern("lever", Pattern.compile("api\\.lever\\.co/v0/postings/([A-Za-z0-9._-]+)")),
            new BoardPattern("ashby", Pattern.compile("jobs\\.ashbyhq\\.com/([A-Za-z0-9._%-]+)")),
            new BoardPattern("ashby", Pattern.compile("posting-api/job-board/([A-Za-z0-9._-]+)")),
            new BoardPattern("smartrecruiters", Pattern.compile("(?:jobs|careers)\\.smartrecruiters\\.com/([A-Za-z0-9_-]+)")),
            // A link to one posting (apply.workable.com/j/CODE) redirects to apply.workable.com/<account>/j/CODE.
            new BoardPattern("workable-job", Pattern.compile("apply\\.workable\\.com/j/([A-Z0-9]{6,})")),
            new BoardPattern("workable", Pattern.compile("apply\\.workable\\.com/([A-Za-z0-9_-]+)")),
            new BoardPattern("workable", Pattern.compile("//([a-z0-9-]+)\\.workable\\.com")),
            new BoardPattern("recruitee", Pattern.compile("([a-z0-9-]+)\\.recruitee\\.com")),
            new BoardPattern("bamboohr", Pattern.compile("([a-z0-9-]+)\\.bamboohr\\.com")),
            new BoardPattern("workday", Pattern.compile("([a-z0-9-]+)\\.(wd\\d+)\\.myworkdayjobs\\.com/(?:[a-z]{2}-[A-Z]{2}/)?([A-Za-z0-9_-]+)")),
            new BoardPattern("oracle", Pattern.compile("([a-z0-9-]+\\.fa(?:\\.[a-z0-9-]+)?\\.oraclecloud\\.com)/hcmUI/CandidateExperience/[a-z]{2}(?:-[A-Z]{2})?/sites/([A-Za-z0-9_]+)")),
            new BoardPattern("jobvite", Pattern.compile("jobs\\.jobvite\\.com/(?:careers/)?([A-Za-z0-9_-]+)")),
            new BoardPattern("rippling", Pattern.compile("ats\\.rippling\\.com/(?:[a-z]{2}-[A-Z]{2}/)?(?:embed/)?([A-Za-z0-9_-]+)")),
            new BoardPattern("pinpoint", Pattern.compile("([a-z0-9-]+)\\.pinpointhq\\.com")),
            new BoardPattern("jazzhr", Pattern.compile("([a-z0-9-]+)\\.applytojob\\.com")),
            new BoardPattern("jazzhr", Pattern.compile("jazz\\.co/widgets/[a-z]+/create/([A-Za-z0-9_-]+)")),
            new BoardPattern("breezy", Pattern.compile("([a-z0-9-]+)\\.breezy\\.hr")),
            new BoardPattern("teamtailor", Pattern.compile("([a-z0-9-]+)\\.teamtailor\\.com")),
            new BoardPattern("adp", Pattern.compile("(?:recruitment\\.html|job-requisitions)\\?cid=([0-9a-f-]{36})(?:(?:&|&amp;|&#038;)ccId=([0-9_]+))?")),
            new BoardPattern("dayforce", Pattern.compile("jobs\\.dayforcehcm\\.com/[a-z]{2}-[A-Z]{2}/([A-Za-z0-9_-]+)/([A-Za-z0-9_-]+)")),
            new BoardPattern("dayforce", Pattern.compile("dayforcehcm\\.com/CandidatePortal/[a-z]{2}-[A-Z]{2}/([A-Za-z0-9_-]+)")),
            new BoardPattern("dayforce", Pattern.compile("dayforcehcm\\.com/api/geo/([A-Za-z0-9_-]+)/jobposting")),
            new BoardPattern("ukg", Pattern.compile("(recruiting2?\\.ultipro\\.(?:com|ca))/([A-Za-z0-9]+)/JobBoard/([0-9a-fA-F-]{36})"))
    );
    private static final Set<String> BAD_SLUGS = Set.of("embed", "api", "v1", "jobs", "www", "careers", "job", "apply",
            "static", "assets", "js", "css", "app", "widget", "en-us", "search", "login", "wday", "cdn", "assets-cdn",
            "scripts", "career", "embed-js", "go", "resources", "help", "jobs-api", "na", "eu", "tt");

    private final Db db;
    private final Http http;
    private final Map<String, AtsClient> clients;
    private final List<AtsClient> probeOrder;
    private final Progress progress;
    private final AppProperties props;
    private final CareersCrawler crawler;

    public DiscoveryService(Db db, Http http, List<AtsClient> clients, Progress progress, AppProperties props,
                            CareersCrawler crawler) {
        this.crawler = crawler;
        this.db = db;
        this.http = http;
        this.progress = progress;
        this.props = props;
        this.clients = new HashMap<>();
        clients.forEach(c -> this.clients.put(c.id(), c));
        List<String> order = List.of("greenhouse", "lever", "ashby", "workable", "smartrecruiters", "recruitee", "bamboohr");
        this.probeOrder = order.stream().map(this.clients::get).filter(Objects::nonNull).toList();
    }

    /** Discover boards for companies that don't have one yet (or were checked long ago). Runs in the caller's thread. */
    public String discoverAll(boolean force) {
        Instant cutoff = Instant.now().minus(props.rediscoverAfterDays(), ChronoUnit.DAYS);
        List<Company> todo = db.companies().stream()
                .filter(Company::enabled)
                .filter(c -> !c.hasBoard())
                .filter(c -> force || c.discoveredAt() == null || Instant.parse(c.discoveredAt()).isBefore(cutoff))
                .filter(c -> !"known-none".equals(c.discovery()))
                .toList();
        return run(todo);
    }

    public String discoverIds(java.util.Collection<Long> ids) {
        return run(ids.stream().map(db::company).flatMap(Optional::stream).toList());
    }

    public String discoverOne(long companyId) {
        return run(db.company(companyId).stream().toList());
    }

    private String run(List<Company> todo) {
        return run(todo, this::discover, "Finding job boards for ", null);
    }

    private interface Step { boolean apply(Company c) throws Exception; }

    private String run(List<Company> todo, Step step, String what, List<Long> foundIds) {
        progress.setTotal(todo.size());
        progress.message(what + todo.size() + " companies");
        AtomicInteger found = new AtomicInteger();
        Semaphore sem = new Semaphore(Math.max(4, props.concurrency()));
        try (ExecutorService ex = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Company c : todo) {
                ex.submit(() -> {
                    try {
                        sem.acquire();
                        try {
                            if (step.apply(c)) {
                                found.incrementAndGet();
                                if (foundIds != null) foundIds.add(c.id());
                            }
                        } finally {
                            sem.release();
                        }
                    } catch (Exception e) {
                        log.debug("discover {} failed: {}", c.name(), e.toString());
                    } finally {
                        progress.step();
                    }
                    return null;
                });
            }
        }
        String s = "Discovery: found boards for " + found.get() + " of " + todo.size() + " companies checked";
        log.info(s);
        return s;
    }

    boolean discover(Company c) throws Exception {
        // 1. careers page scan
        if (c.domain() != null && !c.domain().isBlank()) {
            Optional<Found> f = scanSite(c.domain()).flatMap(x -> resolve(x, c));
            if (f.isPresent()) {
                db.setBoard(c.id(), f.get().ats, f.get().slug, "careers-page", f.get().page);
                return true;
            }
        }
        // 2. the careers page in a real browser (boards that only appear after JavaScript runs)
        String careersPage = null, status = null;
        if (c.domain() != null && !c.domain().isBlank() && crawler.available()) {
            CareersCrawler.Result r = crawler.crawl(c.domain());
            if (saveCrawl(c, r)) return true;
            careersPage = r.page();
            status = statusOf(r);
        }
        // 3. slug guessing
        for (String slug : candidates(c)) {
            for (AtsClient client : probeOrder) {
                if (!client.probeable()) continue;
                Optional<String> name;
                try {
                    name = client.probe(slug);
                } catch (Exception e) {
                    continue;
                }
                if (name.isEmpty()) continue;
                if (!name.get().isBlank() && !namesMatch(name.get(), c.name())) continue;
                if (!hasCanadianPosting(client, slug)) continue;
                db.setBoard(c.id(), client.id(), slug, "slug-guess", null);
                return true;
            }
        }
        db.setBoard(c.id(), "none", null, "not-found", careersPage != null ? careersPage : c.domain() == null ? null : "https://" + c.domain());
        db.setBoardStatus(c.id(), status);
        return false;
    }

    /** The crawler's reason for "no board", or null when it doesn't know (browser error). */
    private static String statusOf(CareersCrawler.Result r) {
        String n = r.note();
        if (n == null || n.startsWith("browser error")) return null;
        // A board was seen but rejected (e.g. a recruiter's Workable account): the careers page itself had nothing we use.
        if (n.startsWith("found on") || n.startsWith("linked from") || n.contains("job links on")) return "careers-page-unreadable";
        return n.equals("phenom") ? "careers-page-unreadable" : n;
    }

    /** Saves what the browser found. Returns true when it was a board we can scrape. */
    private boolean saveCrawl(Company c, CareersCrawler.Result r) {
        if ("phenom".equals(r.note()) && r.page() != null) {
            Optional<Found> f = phenom(java.net.URI.create(r.page()));
            if (f.isPresent()) {
                db.setBoard(c.id(), f.get().ats, f.get().slug, "browser", f.get().page);
                return true;
            }
            return false;
        }
        if (!r.found()) return false;
        if ("workable-job".equals(r.ats())) {
            Optional<Found> w = resolve(new Found(r.ats(), r.slug(), r.page()), c);
            if (w.isEmpty()) return false;
            r = new CareersCrawler.Result(w.get().ats, w.get().slug, r.page(), r.note());
        }
        if (clients.get(r.ats()) == null) return false;
        db.setBoard(c.id(), r.ats(), r.slug(), "browser", r.page());
        log.info("Browser found {} board for {}: {} ({})", r.ats(), c.name(), r.slug(), r.note());
        return true;
    }

    /**
     * Opens every company that has a website but no board in the headless browser (skipping the plain-HTTP scan and
     * slug guessing, which already ran). Returns the ids of companies where a board was found.
     */
    public List<Long> crawlMissing() { return crawlMissing(null); }

    /** statuses: only companies whose last no-board reason is one of these ("unchecked" = none recorded yet); null = all. */
    public List<Long> crawlMissing(Set<String> statuses) {
        if (!crawler.available()) throw new IllegalStateException("Headless browser is turned off or failed to start");
        Set<Long> only = statuses == null ? null : new HashSet<>(db.jdbc().queryForList(
                "SELECT id FROM company WHERE (board_status IS NULL AND ?) OR board_status IN (SELECT value FROM json_each(?))", Long.class,
                statuses.contains("unchecked"), new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(statuses).toString()));
        List<Company> todo = db.companies().stream()
                .filter(Company::enabled)
                .filter(c -> !c.hasBoard())
                .filter(c -> c.domain() != null && !c.domain().isBlank())
                .filter(c -> only == null || only.contains(c.id()))
                .filter(c -> !"known-none".equals(c.discovery()))
                .toList();
        List<Long> found = Collections.synchronizedList(new ArrayList<>());
        String s = run(todo, c -> {
            CareersCrawler.Result r = crawler.crawl(c.domain());
            if (saveCrawl(c, r)) return true;
            db.setBoard(c.id(), "none", null, "not-found", r.page());
            db.setBoardStatus(c.id(), statusOf(r));
            return false;
        }, "Opening careers pages in a browser for ", found);
        log.info("Browser crawl: {}", s);
        return found;
    }

    record Found(String ats, String slug, String page) {}

    private Optional<Found> scanSite(String domain) {
        String d = domain.replaceFirst("^https?://", "").replaceFirst("/.*$", "");
        List<String> pages = new ArrayList<>(List.of("https://" + d, "https://" + d + "/careers", "https://" + d + "/jobs"));
        Set<String> visited = new HashSet<>();
        for (int i = 0; i < pages.size() && i < 7; i++) {
            String url = pages.get(i);
            if (!visited.add(url)) continue;
            Http.Resp r;
            try {
                r = http.get(url);
            } catch (Exception e) {
                continue;
            }
            if (!r.ok() || r.body() == null) continue;
            Optional<Found> f = match(r.body(), url);
            if (f.isPresent()) return f;
            if (r.body().contains("phenompeople")) {
                f = phenom(r.finalUri());
                if (f.isPresent()) return f;
            }
            // Follow links that look like careers pages (same site or careers.* subdomain), max a few.
            if (i == 0) {
                Document doc = Jsoup.parse(r.body(), r.finalUri().toString());
                for (Element a : doc.select("a[href]")) {
                    String href = a.absUrl("href");
                    String text = (a.text() + " " + href).toLowerCase(Locale.ROOT);
                    if (href.startsWith("http") && (text.contains("career") || text.contains("join us") || text.contains("jobs") || text.contains("join our team") || text.contains("work with us"))) {
                        f = match(href, url); // the link itself might point at the board
                        if (f.isPresent()) return f;
                        if (!pages.contains(href) && pages.size() < 7) pages.add(href);
                    }
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Phenom career sites (many big employers) are a front-end over Workday/SuccessFactors/etc. Their /widgets
     * search API returns each job's applyUrl, which points at the real ATS.
     */
    private Optional<Found> phenom(java.net.URI page) {
        String path = page.getPath() == null ? "" : page.getPath();
        Matcher lm = Pattern.compile("^/([a-z]{2,6})/([a-z]{2})(?:/|$)").matcher(path);
        String country = "global", lang = "en", prefix = "";
        if (lm.find()) { country = lm.group(1); lang = lm.group(2); prefix = "/" + country + "/" + lang; }
        String origin = page.getScheme() + "://" + page.getHost();
        String body = """
                {"lang":"%s_%s","deviceType":"desktop","country":"%s","pageName":"search-results","ddoKey":"refineSearch",
                 "from":0,"jobs":true,"counts":true,"all_fields":["country","city"],"size":10,"jdsource":"facets",
                 "pageId":"page20","siteType":"external","keywords":"","global":true,"selected_fields":{"country":["Canada"]}}
                """.formatted(lang, country, country);
        try {
            Http.Resp r = http.postJson(origin + "/widgets", body);
            if (!r.ok()) return Optional.empty();
            return match(r.body().replace("\\/", "/"), origin + prefix);
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    /**
     * Turns a link to a single posting into the company's board where the vendor needs a lookup for that. The account
     * must carry the company's name: careers pages sometimes link to a recruiting agency's board, which also lists
     * other clients' jobs.
     */
    Optional<Found> resolve(Found f, Company c) {
        if (!"workable-job".equals(f.ats)) return Optional.of(f);
        try {
            Http.Resp r = http.get("https://apply.workable.com/j/" + f.slug);
            // Open posting: /<account>/j/CODE. Closed posting: /<account>/?not_found=true. Either way the account shows.
            Matcher m = Pattern.compile("^/([A-Za-z0-9_-]+)(?:/|$)").matcher(r.finalUri().getPath());
            if (!m.find() || m.group(1).equals("j") || BAD_SLUGS.contains(m.group(1).toLowerCase(Locale.ROOT))) {
                log.info("Workable job {} for {} did not lead to a board (HTTP {}, {})", f.slug, c.name(), r.status(), r.finalUri());
                return Optional.empty();
            }
            String account = m.group(1);
            if (!namesMatch(account.replace('-', ' '), c.name()) && !candidates(c).contains(account.toLowerCase(Locale.ROOT))) {
                log.info("Workable job {} for {} belongs to another account ({}), likely a recruiter", f.slug, c.name(), account);
                return Optional.empty();
            }
            return Optional.of(new Found("workable", account, f.page));
        } catch (Exception e) {
            log.info("Workable job {} for {} not resolved: {}", f.slug, c.name(), e.toString());
            return Optional.empty();
        }
    }

    static Optional<Found> match(String html, String page) {
        for (BoardPattern bp : PATTERNS) {
            Matcher m = bp.p.matcher(html);
            while (m.find()) {
                String slug;
                if (bp.ats.equals("oracle")) {
                    slug = m.group(1) + "|" + m.group(2);
                } else if (bp.ats.equals("ukg")) {
                    slug = m.group(1) + "|" + m.group(2) + "|" + m.group(3);
                } else if (bp.ats.equals("adp") || bp.ats.equals("dayforce")) {
                    String extra = m.groupCount() > 1 ? m.group(2) : null;
                    if (BAD_SLUGS.contains(m.group(1).toLowerCase(Locale.ROOT))) continue;
                    slug = m.group(1) + (extra == null || extra.equalsIgnoreCase("CANDIDATEPORTAL") ? "" : "|" + extra);
                } else if (bp.ats.equals("workday")) {
                    String site = m.group(3);
                    if (BAD_SLUGS.contains(site.toLowerCase(Locale.ROOT))) continue;
                    slug = m.group(1) + "|" + m.group(2) + "|" + site;
                } else {
                    slug = m.group(1).replaceAll("[.]$", "");
                    // "__assets__" and similar are the vendor's own script folders, not a company's board (Xperi).
                    if (BAD_SLUGS.contains(slug.toLowerCase(Locale.ROOT)) || slug.length() < 2 || slug.startsWith("_")) continue;
                }
                return Optional.of(new Found(bp.ats, slug, page));
            }
        }
        return Optional.empty();
    }

    static List<String> candidates(Company c) {
        LinkedHashSet<String> s = new LinkedHashSet<>();
        String base = c.name().replaceAll("\\(.*?\\)", " ").replaceAll("&", "and").trim();
        String plain = base.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        s.add(plain);
        s.add(Text.normName(c.name()));
        String words = base.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", "").trim().replaceAll("\\s+", "-");
        s.add(words);
        String stripped = base.toLowerCase(Locale.ROOT)
                .replaceAll("\\b(inc|ltd|llc|corp|corporation|limited|technologies|technology|software|systems|labs|group|canada)\\b\\.?", " ")
                .replaceAll("[^a-z0-9 ]", "").trim().replaceAll("\\s+", "-");
        s.add(stripped);
        s.add(stripped.replace("-", ""));
        if (c.domain() != null && !c.domain().isBlank()) {
            String host = c.domain().toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
            String root = host.contains(".") ? host.substring(0, host.indexOf('.')) : host;
            s.add(root);
        }
        s.removeIf(x -> x == null || x.length() < 3);
        return new ArrayList<>(s);
    }

    /**
     * A guessed slug like "atlas" or "alpha" often belongs to a different company with the same name. Every company in
     * our list is in BC, so a real board has at least one Canadian posting. Boards with no postings at all are rejected
     * too (nothing to scrape); they get re-checked on the next rediscovery.
     */
    private static boolean hasCanadianPosting(AtsClient client, String slug) {
        try {
            for (com.myjobview.ats.JobPosting p : client.list(slug)) {
                String loc = p.location() == null ? "" : p.location();
                if (JobFilters.locationType(loc, p.remote()) != null) return true;
                if (loc.matches("(?i).*\\b(canada|ontario|alberta|quebec|toronto|montreal|calgary|ottawa|waterloo)\\b.*")) return true;
            }
        } catch (Exception e) {
            return false;
        }
        return false;
    }

    static boolean namesMatch(String boardName, String companyName) {
        String a = Text.normName(boardName), b = Text.normName(companyName);
        if (a.isEmpty() || b.isEmpty()) return true;
        return a.contains(b) || b.contains(a);
    }

    public AtsClient client(String ats) {
        return clients.get(ats);
    }
}
