package com.myjobview.core;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.WaitUntilState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Opens a company's website in a real (headless) browser, the way a person would: homepage, then the careers link,
 * then "view open positions". Boards that only appear after JavaScript runs (embedded Greenhouse/Rippling widgets,
 * iframes, XHR calls) show up in the rendered page or in its network requests. When no known board is found but the
 * careers page itself lists jobs, that page is used directly (ats "site").
 * Sites that put up a bot check (e.g. Cloudflare's "Just a moment") are skipped, not worked around.
 */
@Component
public class CareersCrawler {
    private static final Logger log = LoggerFactory.getLogger(CareersCrawler.class);

    /** ats/slug/page as for DiscoveryService.Found. ats is null when no board was found; page is then the best careers page seen (or null). */
    public record Result(String ats, String slug, String page, String note) {
        public boolean found() { return ats != null; }
    }

    /** One posting as read off a rendered page (JSON-LD or a job-looking link). */
    /** section: a role written out on the careers page itself (no page of its own); description is that block's text. */
    public record PageJob(String title, String url, String location, String date, String description, boolean section) {}

    private static final Pattern CAREERS_TEXT = Pattern.compile("(?i)\\b(careers?|jobs|join (us|our team|the team)|work (with|for) us|we'?re hiring|open (positions|roles)|opportunities)\\b");
    private static final Pattern CAREERS_HREF = Pattern.compile("(?i)/(careers?|jobs|join(-us)?|work-with-us|opportunities|open-positions|available-positions|job-vacancies|vacancies|openings|positions|job-openings|current-openings)(/|$|\\?|#|\\.html?)|//(careers|jobs)\\.");
    private static final Pattern OPENINGS_TEXT = Pattern.compile("(?i)\\b((view|see|browse|explore|search|show|find)( all)?( our)?( open| current| available| latest)? (job |career )?(positions|roles|jobs|openings|opportunities|vacancies|careers)|(open|available) (positions|roles|jobs)|current (openings|opportunities|positions|vacancies|jobs)|job (openings|opportunities|board|listings|postings)|all (jobs|openings|positions)|apply now)\\b");
    /** On a careers page, links named after a BC office ("Vancouver", "Burnaby") usually lead to that office's openings. */
    private static final Pattern BC_OFFICE_TEXT = Pattern.compile("(?i)^\\s*(vancouver|burnaby|richmond|surrey|victoria|kelowna|north vancouver|british columbia|canada)\\s*$");
    /** Job systems we can't read (yet). Named in the company's status so you know where to look. */
    private static final Map<String, Pattern> UNSUPPORTED = new LinkedHashMap<>();
    static {
        UNSUPPORTED.put("Taleo", Pattern.compile("taleo\\.net"));
        UNSUPPORTED.put("iCIMS", Pattern.compile("\\.icims\\.com"));
        UNSUPPORTED.put("UKG", Pattern.compile("ukg\\.net|rec\\.pro\\.ukg"));
        UNSUPPORTED.put("Paycor", Pattern.compile("paycor\\.com"));
        UNSUPPORTED.put("Paylocity", Pattern.compile("recruiting\\.paylocity\\.com"));
        UNSUPPORTED.put("Collage", Pattern.compile("collage\\.co/jobs|hire\\.collage"));
        UNSUPPORTED.put("HRM Direct", Pattern.compile("hrmdirect\\.com"));
        UNSUPPORTED.put("Njoyn", Pattern.compile("njoyn\\.com"));
        UNSUPPORTED.put("Dover", Pattern.compile("app\\.dover\\.(io|com)|jobs\\.dover\\."));
        UNSUPPORTED.put("Personio", Pattern.compile("\\.jobs\\.personio\\.(de|com)"));
        UNSUPPORTED.put("Zoho Recruit", Pattern.compile("zohorecruit\\.|recruit\\.zoho"));
        UNSUPPORTED.put("Keka", Pattern.compile("\\.keka\\.com/careers"));
        UNSUPPORTED.put("Freshteam", Pattern.compile("freshteam\\.com/jobs"));
        UNSUPPORTED.put("JobAdder", Pattern.compile("jobadder\\.com"));
        UNSUPPORTED.put("Wellfound", Pattern.compile("wellfound\\.com/company/[^\"'/]+/jobs"));
        UNSUPPORTED.put("LinkedIn only", Pattern.compile("linkedin\\.com/(company/[^\"'/]+/jobs|jobs/view)"));
        UNSUPPORTED.put("Indeed only", Pattern.compile("indeed\\.com/(cmp/[^\"'/]+/jobs|viewjob|job/)"));
    }
    private static final Pattern NO_OPENINGS = Pattern.compile("(?i)no (current |open )?(openings|positions|vacancies|job openings|opportunities|roles)( available)?|not (currently )?hiring|there are (currently )?no (open )?(positions|openings|jobs|roles)|we don.t have any (open )?(positions|openings|roles)|check back (later|soon)|no jobs (available|found|at this time)|no (reviewed )?public openings|jobs found: 0|no open roles|no positions (are )?available");
    private static final Pattern EMAIL_ONLY = Pattern.compile("(?i)(send|email|submit|forward)[^.\\n]{0,60}(resume|cv)[^\\n]{0,80}@[a-z0-9.-]+\\.[a-z]{2,}");
    /** A careers/jobs/hr mailbox linked from a careers page that lists nothing: "send us your resume". */
    private static final Pattern JOBS_EMAIL = Pattern.compile("(?i)mailto:(careers?|jobs?|hr|hiring|recruit\\w*|talent|people|apply)@");
    private static final Pattern PARKED = Pattern.compile("(?i)(is parked free|domain (is|may be) for sale|buy this domain|this domain is for sale|parkingcrew|sedoparking|domain has expired|get this domain)");
    private static final Pattern SKIP_HOST = Pattern.compile("(?i)((linkedin|facebook|twitter|x|instagram|youtube|glassdoor|indeed|tiktok|medium|github)\\.com|linktr\\.ee|linkin\\.bio)$");
    /** Words that show up in job titles of any kind, used to tell a job list from a page of other links. */
    static final Pattern JOBISH = Pattern.compile("(?i)\\b(engineer|developer|programmer|manager|designer|analyst|specialist|coordinator|intern|internship|co-?op|lead|director|associate|technician|technologist|scientist|representative|executive|administrator|architect|consultant|officer|accountant|artist|producer|animator|tester|qa|support|operator|assistant|advisor|head of|vp)\\b");
    private static final Pattern NOT_A_JOB = Pattern.compile("(?i)^(careers?|jobs|apply( now)?|learn more|read more|view (all|more|details|job)|see (all|more)|open positions|all jobs|join us|back|next|previous|home|contact( us)?|about( us)?|blog|news)$");

    private static final String LINKS_JS = """
            () => [...document.querySelectorAll('a[href]')].map(a => ({href: a.href, text: (a.innerText || a.getAttribute('aria-label') || '').trim().replace(/\\s+/g, ' ').slice(0, 120)}))
            """;

    /** JSON-LD JobPostings first; otherwise links that look like individual postings, with the text of their row/card. */
    static final String JOBS_JS = """
            () => {
              const GENERIC = /^(learn more|read more|more info|more|details|full description|job description|position details|continue reading|view( job| details| position| role| opening)?|see( the)? (details|more|role|position)|apply( now| here| today)?|find out more|>|→)\\s*[→>›»]?$/i;
              const out = [];
              const JOBISH = /\\b(engineers?|developers?|programmer|manager|designer|analyst|specialist|coordinator|intern|internship|co-?op|lead|director|associate|technician|technologist|scientists?|representative|executive|administrator|architect|consultant|officer|accountant|artist|producer|animator|tester|qa|operator|assistant|advisor|head of|strategist|researcher)\\b/i;
              const ld = [];
              for (const s of document.querySelectorAll('script[type="application/ld+json"]')) {
                try { const j = JSON.parse(s.textContent); for (const x of [].concat(j['@graph'] || j)) if (x && x['@type'] === 'JobPosting') ld.push(x); } catch (e) {}
              }
              const locOf = x => [].concat(x.jobLocation || []).map(l => { const a = (l && l.address) || {}; return [a.addressLocality, a.addressRegion, a.addressCountry && (a.addressCountry.name || a.addressCountry)].filter(Boolean).join(', '); }).filter(Boolean).join('; ')
                + (x.jobLocationType === 'TELECOMMUTE' ? ' (Remote)' : '');
              for (const x of ld) out.push({title: x.title || '', url: x.url || location.href, location: locOf(x), date: x.datePosted || null, description: x.description || null});
              if (out.length) return out;
              const here = location.href.split('#')[0];
              const seen = new Set();
              for (const a of document.querySelectorAll('a[href]')) {
                const href = a.href.split('#')[0];
                if (!/^https?:/.test(href) || href === here || seen.has(href)) continue;
                let lines = (a.innerText || '').split('\\n').map(x => x.trim()).filter(Boolean);
                const generic = lines.length > 0 && GENERIC.test(lines[0]);
                const sameHost = new URL(href).host === location.host;
                // "Apply now" / "Job description" buttons on the company's own site lead to postings whatever the URL says.
                if (!/job|career|position|opening|role|vacanc|posting|apply|requisition|recruit|hiring/i.test(href) && !(generic && sameHost)) continue;
                if (/blog|news|article|story|press|event|podcast|webinar|linkedin\\.com|facebook\\.com|twitter\\.com|instagram\\.com|mailto:/i.test(href)) continue;
                if (/\\.pdf$/i.test(href) && !/job|position|posting|career|role/i.test(href + ' ' + lines.join(' '))) continue;
                // The row/card around the link usually also holds location/department; stop before it holds other jobs.
                let box = a;
                while (box.parentElement && box.parentElement.querySelectorAll('a[href]').length <= 3 && box.parentElement.innerText.length < 400) box = box.parentElement;
                // "Learn more" / "Apply" buttons: the posting's title is the card's heading (or the URL's last part).
                if (!lines.length || generic) {
                  const h = box !== a && box.querySelector('h1,h2,h3,h4,h5,strong');
                  const slug = decodeURIComponent(href.replace(/[?#].*$/, '').replace(/\\/$/, '').split('/').pop() || '');
                  const t = h ? h.innerText.trim().split('\\n')[0] : slug.replace(/\\.(html?|php|aspx?|pdf)$/i, '').replace(/[-_]+/g, ' ').replace(/\\s+(job\\s+)?(posting|description)(\\s+\\d{4})?\\s*$/i, '').trim()
                    // a URL slug: drop a leading posting number ("66608-machine-learning-engineer") and capitalize
                    .replace(/^\\d+\\s+/, '').replace(/^[a-z0-9 .,&/()+#-]+$/, x => x.replace(/\\b[a-z]/g, c => c.toUpperCase()));
                  lines = t ? [t] : [];
                }
                if (!lines.length || lines[0].length < 4 || lines[0].length > 120) continue;
                seen.add(href);
                out.push({title: lines[0], url: href, location: (box.innerText || '').trim(), date: null, description: null});
              }
              if (out.some(o => JOBISH.test(o.title))) return out;
              out.length = 0;
              // Jobs written out on the careers page itself (a heading per role, details below it, maybe an anchor or
              // an email/form to apply). Only on pages that say they are hiring.
              const body = document.body ? document.body.innerText : '';
              if (!/(open|current|available) (positions|roles|opportunities|openings|jobs|job postings)|we('re| are) (currently )?(hiring|looking for)|now hiring|job (openings|postings|opportunities)|join (our|the) team|careers? (opportunities|openings)/i.test(body)) return out;
              const base = location.href.split('#')[0];
              const heads = [...document.querySelectorAll('h1,h2,h3,h4,h5,h6,summary,button[aria-expanded],[role=heading]')]
                .filter(h => !h.closest('nav,header,footer,a') && h.offsetParent !== null);
              const titled = heads.filter(h => { const t = (h.innerText || '').trim().replace(/\\s+/g, ' ');
                return t.length >= 4 && t.length <= 90 && t.split(' ').length <= 12 && JOBISH.test(t) && !/[?!]$|^(why|how|what|our|meet|life|the team|about|work|build|join|become|help|learn|explore|discover)\\b|resources|\\b(team|benefits|culture|values|process|blog)$/i.test(t); });
              for (const h of titled) {
                const title = h.innerText.trim().replace(/\\s+/g, ' ');
                // The block that belongs to this role: grow while it holds no other role heading.
                let box = h;
                while (box.parentElement && box.parentElement !== document.body && titled.filter(o => box.parentElement.contains(o)).length === 1 && box.parentElement.innerText.length < 6000) box = box.parentElement;
                let text = box === h ? '' : box.innerText;
                if (box === h) { // flat layout: heading, then siblings up to the next heading
                  for (let n = h.nextElementSibling; n && !/^H[1-6]$/.test(n.tagName) && !titled.some(o => n.contains(o)); n = n.nextElementSibling) text += '\\n' + n.innerText;
                  text = title + '\\n' + text;
                }
                if (text.trim().length < title.length + 40 || /linkedin\\.com\\/in\\//.test(box.innerHTML)) continue; // a bare label, or a team bio
                const id = h.id || box.id || title.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '');
                out.push({title, url: base + '#' + id, location: text.slice(0, 600), date: null, description: text.slice(0, 20000), section: true});
              }
              return out;
            }
            """;

    /** Description, location and date from a posting page. */
    static final String DETAIL_JS = """
            () => {
              for (const s of document.querySelectorAll('script[type="application/ld+json"]')) {
                try {
                  for (const x of [].concat(JSON.parse(s.textContent)['@graph'] || JSON.parse(s.textContent))) {
                    if (x && x['@type'] === 'JobPosting') {
                      const loc = [].concat(x.jobLocation || []).map(l => { const a = (l && l.address) || {}; return [a.addressLocality, a.addressRegion, a.addressCountry && (a.addressCountry.name || a.addressCountry)].filter(Boolean).join(', '); }).filter(Boolean).join('; ');
                      return {title: x.title || '', url: location.href, location: loc + (x.jobLocationType === 'TELECOMMUTE' ? ' (Remote)' : ''), date: x.datePosted || null, description: x.description || ''};
                    }
                  }
                } catch (e) {}
              }
              const main = document.querySelector('main, article, [role=main], .job-description, #job-description') || document.body;
              return {title: document.title, url: location.href, location: null, date: null, description: (main.innerText || '').slice(0, 30000)};
            }
            """;

    private final BrowserPool pool;
    private final Http http;

    public CareersCrawler(BrowserPool pool, Http http) {
        this.pool = pool;
        this.http = http;
    }

    public boolean available() {
        return pool.available();
    }

    public Result crawl(String domain) {
        String d = domain.replaceFirst("^https?://", "").replaceFirst("/.*$", "");
        try {
            return pool.run(ctx -> crawlIn(ctx, d), 120);
        } catch (Exception e) {
            log.debug("crawl {} failed: {}", d, e.toString());
            return new Result(null, null, null, "browser error: " + e);
        }
    }

    private Result crawlIn(BrowserContext ctx, String domain) {
        Page page = ctx.newPage();
        List<String> requests = Collections.synchronizedList(new ArrayList<>());
        page.onRequest(r -> requests.add(r.url()));
        String root = rootDomain(domain);

        List<String> queue = new ArrayList<>(List.of("https://" + domain));
        Set<String> visited = new HashSet<>();
        Map<String, Integer> depth = new HashMap<>(Map.of("https://" + domain, 0));
        List<String> careersPages = new ArrayList<>();
        boolean phenom = false;
        String phenomPage = null;
        boolean homeLoaded = false;
        String unsupported = null;

        for (int i = 0; i < queue.size() && visited.size() < 8; i++) {
            String url = queue.get(i);
            if (!visited.add(url.split("#")[0])) continue;
            int level = depth.getOrDefault(url, 1);
            requests.clear();
            if (!open(page, url)) continue;
            if (blocked(page)) return new Result(null, null, null, "bot-check");
            String finalUrl = page.url();
            if (level == 0) {
                homeLoaded = true;
                if (parked(page)) return new Result(null, null, null, "parked");
            }
            // A "careers" URL that just lands back on the homepage isn't a careers page.
            boolean isHome = stripUrl(finalUrl).equals(stripUrl("https://" + domain)) || stripUrl(finalUrl).equals(stripUrl(queue.get(0)));
            if (level > 0 && !isHome && !careersPages.contains(finalUrl) && careersLike(page)) careersPages.add(finalUrl);

            String haystack = page.content() + "\n" + String.join("\n", requests) + "\n" + finalUrl + "\n"
                    + String.join("\n", page.frames().stream().map(f -> f.url()).toList());
            Optional<DiscoveryService.Found> f = DiscoveryService.match(haystack, finalUrl);
            if (f.isPresent()) return new Result(f.get().ats(), f.get().slug(), finalUrl, "found on " + finalUrl);
            // SAP SuccessFactors career sites (jobs2web): the site's own host is the board.
            if (haystack.contains("jobs2web") || haystack.contains("j2w.") && haystack.contains("successfactors")) {
                String h = host(finalUrl);
                if (h != null) return new Result("successfactors", h, finalUrl, "SuccessFactors site " + h);
            }
            if (!phenom && haystack.contains("phenompeople")) { phenom = true; phenomPage = finalUrl; }
            if (unsupported == null) {
                for (Map.Entry<String, Pattern> e : UNSUPPORTED.entrySet()) {
                    // LinkedIn/Indeed links on a homepage are just social links; only count them on careers pages.
                    if (level == 0 && e.getKey().endsWith("only")) continue;
                    if (e.getValue().matcher(haystack).find()) { unsupported = e.getKey(); break; }
                }
            }

            if (level >= 2) continue;
            List<Map<String, String>> links = links(page);
            List<String[]> scored = new ArrayList<>();
            for (Map<String, String> a : links) {
                String href = a.getOrDefault("href", ""), text = a.getOrDefault("text", "");
                if (!href.startsWith("http")) continue;
                String host = host(href);
                if (host == null || SKIP_HOST.matcher(host).find()) continue;
                // A link straight to a known board counts as found (some sites only link out).
                Optional<DiscoveryService.Found> lf = DiscoveryService.match(href, finalUrl);
                if (lf.isPresent()) return new Result(lf.get().ats(), lf.get().slug(), finalUrl, "linked from " + finalUrl);
                boolean sameSite = host.equals(root) || host.endsWith("." + root);
                // Off-site links are followed only when they clearly lead to the openings (e.g. a parent
                // company's career site such as ILM -> join.disneycareers.com).
                if (!sameSite && !OPENINGS_TEXT.matcher(text).find()) continue;
                int score = 0;
                if (level == 0) {
                    if (CAREERS_TEXT.matcher(text).find()) score += text.length() < 25 ? 10 : 5;
                    if (CAREERS_HREF.matcher(href).find()) score += 6;
                    if (OPENINGS_TEXT.matcher(text).find()) score += 4;
                } else {
                    if (OPENINGS_TEXT.matcher(text).find()) score += 10;
                    if (BC_OFFICE_TEXT.matcher(text).find()) score += 8;
                    if (CAREERS_HREF.matcher(href).find() && !stripUrl(href).equals(stripUrl(finalUrl))) score += 3;
                }
                if (score > 0) scored.add(new String[]{href, String.valueOf(score)});
            }
            scored.sort((x, y) -> Integer.parseInt(y[1]) - Integer.parseInt(x[1]));
            int added = 0;
            for (String[] s : scored) {
                if (added >= (level == 0 ? 3 : 2)) break;
                String href = s[0];
                if (visited.contains(href.split("#")[0]) || queue.contains(href)) continue;
                queue.add(href);
                depth.put(href, level + 1);
                added++;
            }
            if (level == 0 && added == 0) { // no careers link on the homepage: try the usual paths
                for (String p : List.of("/careers", "/jobs")) {
                    String u = "https://" + domain + p;
                    if (!queue.contains(u)) { queue.add(u); depth.put(u, 1); }
                }
            }
        }

        if (phenom) return new Result(null, null, phenomPage, "phenom");

        // No known board. If a careers page lists jobs itself, use that page as the board.
        String best = null;
        int bestCount = 0;
        for (String cp : careersPages) {
            if (!open(page, cp)) continue;
            int n = (int) extract(page).stream().filter(j -> looksLikeJob(j.title())).count();
            if (n > bestCount) { best = cp; bestCount = n; }
        }
        if (best != null) return new Result("site", best, best, bestCount + " job links on " + best);

        // Nothing to scrape. Say why, so the company list can show it.
        String first = careersPages.isEmpty() ? null : careersPages.get(0);
        if (!homeLoaded && careersPages.isEmpty()) return new Result(null, null, null, "site-down");
        if (unsupported != null) return new Result(null, null, first, "unsupported:" + unsupported);
        if (careersPages.isEmpty()) return new Result(null, null, null, "no-careers-page");
        String status = "careers-page-unreadable";
        for (String cp : careersPages) {
            if (!open(page, cp)) continue;
            String text;
            try { text = (String) page.evaluate("() => document.body ? document.body.innerText : ''"); } catch (Exception e) { continue; }
            if (NO_OPENINGS.matcher(text).find()) { status = "no-openings"; break; }
            if (EMAIL_ONLY.matcher(text).find()) status = "email-only";
            else if (status.equals("careers-page-unreadable") && JOBS_EMAIL.matcher(page.content()).find()) status = "email-only";
        }
        return new Result(null, null, first, status);
    }

    private static final Pattern NOT_FOUND = Pattern.compile("(?i)\\b404\\b|page not found|not be found|doesn.t exist|does not exist|no page set|page (is )?lost");
    private static final Pattern CAREERS_WORDS = Pattern.compile("(?i)career|\\bjobs?\\b|hiring|vacanc|positions?\\b|openings?\\b|recruit|join (our|the) team|work (with|for) us|résumé|resume");

    /** A page we reached through a "careers" link that is really a careers page: not a 404 shown with HTTP 200, not a contact form. */
    private static boolean careersLike(Page page) {
        try {
            String text = (String) page.evaluate("() => document.body ? document.body.innerText : ''");
            if (text.length() < 1500 && NOT_FOUND.matcher(page.title() + "\n" + text).find()) return false;
            return CAREERS_WORDS.matcher(text).find();
        } catch (Exception e) {
            return true;
        }
    }

    private static String stripUrl(String u) {
        return u.replaceFirst("^https?://(www\\.)?", "").replaceFirst("[#?].*$", "").replaceFirst("/+$", "").toLowerCase(Locale.ROOT);
    }

    private static boolean parked(Page page) {
        try {
            String t = (String) page.evaluate("() => (document.title + ' ' + (document.body ? document.body.innerText.slice(0, 3000) : ''))");
            return PARKED.matcher(t).find() || page.url().contains("/lander");
        } catch (Exception e) {
            return false;
        }
    }

    /** Postings listed on a careers page (ats "site"). */
    public List<PageJob> listJobs(String url) throws Exception {
        http.checkRobots(url);
        return pool.run(ctx -> {
            Page page = ctx.newPage();
            if (!open(page, url)) throw new IllegalStateException("could not load " + url);
            if (blocked(page)) throw new IllegalStateException("bot check on " + url);
            return extract(page);
        }, 60);
    }

    /** Full text, location and date from one posting's page. */
    public PageJob detail(String url) throws Exception {
        http.checkRobots(url);
        return pool.run(ctx -> {
            Page page = ctx.newPage();
            if (!open(page, url)) throw new IllegalStateException("could not load " + url);
            return toJob(page.evaluate(DETAIL_JS));
        }, 60);
    }

    static boolean looksLikeJob(String title) {
        if (title == null) return false;
        String t = title.strip();
        int words = t.split("\\s+").length;
        return words >= 1 && words <= 14 && !NOT_A_JOB.matcher(t).matches() && JOBISH.matcher(t).find();
    }

    /** Loads url in the page; false when it failed, returned an error, or the site's robots.txt disallows it. */
    private boolean open(Page page, String url) {
        try {
            if (!http.robotsAllow(url)) return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        try {
            com.microsoft.playwright.Response r = page.navigate(url, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
            if (r != null && r.status() >= 400) return false; // 404 "careers" guesses are not careers pages
        } catch (Exception e) {
            return false;
        }
        try { // the browser follows redirects itself: don't use a page robots.txt keeps us out of
            if (!page.url().equals(url) && !http.robotsAllow(page.url())) return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (RuntimeException ignored) { }
        try {
            page.waitForLoadState(LoadState.NETWORKIDLE, new Page.WaitForLoadStateOptions().setTimeout(7000));
        } catch (Exception ignored) { }
        try { // lazy-loaded job widgets often wait until they scroll into view
            page.evaluate("() => window.scrollTo(0, document.body.scrollHeight)");
            page.waitForTimeout(1200);
        } catch (Exception ignored) { }
        return true;
    }

    private static boolean blocked(Page page) {
        try {
            String title = page.title().toLowerCase(Locale.ROOT);
            if (title.contains("just a moment") || title.contains("attention required") || title.contains("access denied")) return true;
            String html = page.content();
            return html.contains("challenges.cloudflare.com") || html.contains("cf-chl-") || html.contains("captcha-delivery.com");
        } catch (Exception e) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, String>> links(Page page) {
        try {
            return (List<Map<String, String>>) page.evaluate(LINKS_JS);
        } catch (Exception e) {
            return List.of();
        }
    }

    @SuppressWarnings("unchecked")
    private static List<PageJob> extract(Page page) {
        try {
            List<Object> raw = (List<Object>) page.evaluate(JOBS_JS);
            List<PageJob> out = new ArrayList<>();
            for (Object o : raw) out.add(toJob(o));
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    @SuppressWarnings("unchecked")
    private static PageJob toJob(Object o) {
        Map<String, Object> m = (Map<String, Object>) o;
        return new PageJob(str(m.get("title")), str(m.get("url")), str(m.get("location")), str(m.get("date")), str(m.get("description")),
                Boolean.TRUE.equals(m.get("section")));
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }

    static String host(String url) {
        try {
            String h = URI.create(url.replace(" ", "%20")).getHost();
            return h == null ? null : h.toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return null;
        }
    }

    /** "careers.example.co.uk" -> "example.co.uk", "www.example.com" -> "example.com". Good enough for same-site checks. */
    static String rootDomain(String host) {
        String[] p = host.toLowerCase(Locale.ROOT).split("\\.");
        if (p.length <= 2) return host.toLowerCase(Locale.ROOT);
        String last2 = p[p.length - 2] + "." + p[p.length - 1];
        boolean twoPartTld = p[p.length - 2].matches("co|com|org|net|gov|ac|edu") && p[p.length - 1].length() == 2;
        return twoPartTld ? p[p.length - 3] + "." + last2 : last2;
    }
}
