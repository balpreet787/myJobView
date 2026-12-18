package com.myjobview.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.myjobview.ats.AtsClient;
import com.myjobview.core.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

@RestController
@RequestMapping("/api")
public class ApiController {
    private static final Set<String> STATUSES = Set.of("new", "saved", "applied", "interview", "offer", "rejected", "hidden");
    /** Statuses of a job you haven't applied to (yet). */
    private static final Set<String> BEFORE_APPLYING = Set.of("new", "saved", "hidden");

    private final Db db;
    private final Runner runner;
    private final Progress progress;
    private final DiscoveryService discovery;
    private final ScrapeService scrape;
    private final ResumeService resume;
    private final ScoringService scoring;
    private final WebsiteFinder websites;
    private final JobDocs docs;
    private final ObjectMapper mapper = new ObjectMapper();

    public ApiController(Db db, Runner runner, Progress progress, DiscoveryService discovery, ScrapeService scrape,
                         ResumeService resume, ScoringService scoring, WebsiteFinder websites, JobDocs docs) {
        this.websites = websites;
        this.docs = docs;
        this.db = db;
        this.runner = runner;
        this.progress = progress;
        this.discovery = discovery;
        this.scrape = scrape;
        this.resume = resume;
        this.scoring = scoring;
    }

    // ---------- status ----------

    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>(progress.snapshot());
        m.put("companies", db.companyCount());
        m.put("companiesWithBoard", db.jdbc().queryForObject("SELECT COUNT(*) FROM company WHERE ats IS NOT NULL AND ats<>'none'", Integer.class));
        m.put("activeJobs", db.jdbc().queryForObject("SELECT COUNT(*) FROM job WHERE active=1", Integer.class));
        m.put("lastRuns", db.jdbc().queryForList("SELECT kind, started_at, ended_at, summary FROM run_log ORDER BY id DESC LIMIT 5"));
        return m;
    }

    @PostMapping("/run/{kind}")
    public ResponseEntity<?> run(@PathVariable String kind, @RequestParam(defaultValue = "false") boolean force,
                                 @RequestParam(required = false) String status) {
        boolean ok = switch (kind) {
            case "refresh" -> runner.fullRefresh();
            case "websites" -> runner.findWebsites(force);
            case "crawl" -> runner.crawlCareers(status == null ? null : java.util.Set.of(status.split(",")));
            case "discover" -> runner.submit("discover", () -> discovery.discoverAll(force));
            case "scrape" -> runner.submit("scrape", scrape::scrapeAll);
            case "rescore" -> runner.submit("rescore", scrape::rescoreAll);
            default -> throw new IllegalArgumentException("unknown task " + kind);
        };
        return ok ? ResponseEntity.accepted().body(Map.of("started", kind))
                : ResponseEntity.status(409).body(Map.of("error", "Another task is running"));
    }

    // ---------- jobs ----------

    /** Active jobs plus anything you've tracked (even after the posting closes). No descriptions, to keep it light. */
    @GetMapping("/jobs")
    public List<Map<String, Object>> jobs() {
        List<Map<String, Object>> rows = db.jdbc().queryForList("""
                SELECT j.id, j.title, j.location, j.location_type, j.url, j.posted_at, j.first_seen, j.last_seen, j.active,
                       j.level, j.min_years, j.score, j.verdict, j.status, j.starred, j.notes, j.follow_up, j.status_at, j.salary, j.docs_dir IS NOT NULL AS has_docs,
                       j.breakdown, c.id AS company_id, c.name AS company, c.category AS company_category, c.ats, c.no_layoffs AS company_no_layoffs
                FROM job j JOIN company c ON c.id = j.company_id
                WHERE j.active=1 OR j.status NOT IN ('new','hidden') OR j.docs_dir IS NOT NULL
                ORDER BY j.score DESC""");
        for (Map<String, Object> r : rows) {
            Object b = r.remove("breakdown");
            if (b != null) {
                try {
                    Map<?, ?> bd = mapper.readValue(b.toString(), Map.class);
                    Map<String, Object> slim = new LinkedHashMap<>();
                    slim.put("reasons", bd.get("reasons"));
                    slim.put("flags", bd.get("flags"));
                    slim.put("confidence", bd.get("confidence"));
                    Object sk = bd.get("skills");
                    if (sk instanceof Map<?, ?> skm) {
                        slim.put("missingRequired", skm.get("missingRequired"));
                        slim.put("matchedRequired", skm.get("matchedRequired"));
                        slim.put("partialRequired", skm.get("partialRequired"));
                        slim.put("matchedPreferred", skm.get("matchedPreferred"));
                        slim.put("skillScore", skm.get("score"));
                        // Every skill the posting asks for, so the list's search finds "react" etc., and how many
                        // required skills were detected at all (a score built on 1-2 skills is weak evidence).
                        List<Object> all = new ArrayList<>();
                        int required = 0;
                        for (String k : List.of("matchedRequired", "partialRequired", "missingRequired", "matchedPreferred", "missingPreferred", "alternativesMet")) {
                            if (skm.get(k) instanceof List<?> l) {
                                all.addAll(l);
                                if (k.endsWith("Required")) required += l.size();
                            }
                        }
                        slim.put("skills", all);
                        slim.put("evidence", required);
                    }
                    r.put("summary", slim);
                } catch (Exception ignored) {
                }
            }
        }
        return rows;
    }

    @GetMapping("/jobs/{id}")
    public Map<String, Object> job(@PathVariable long id) throws Exception {
        Map<String, Object> r = db.jdbc().queryForMap("""
                SELECT j.*, c.name AS company, c.domain AS company_domain, c.category AS company_category, c.no_layoffs AS company_no_layoffs
                FROM job j JOIN company c ON c.id=j.company_id WHERE j.id=?""", id);
        r.remove("embedding");
        Object b = r.get("breakdown");
        if (b != null) r.put("breakdown", mapper.readValue(b.toString(), Map.class));
        return r;
    }

    // ---------- your documents for a job (data/applications/"Company - Title"/) ----------

    @GetMapping("/jobs/{id}/docs")
    public Map<String, Object> docs(@PathVariable long id) throws Exception {
        return docs.list(id);
    }

    @PostMapping("/jobs/{id}/docs/{kind}")
    public Map<String, Object> uploadDoc(@PathVariable long id, @PathVariable String kind, @RequestParam("file") MultipartFile file) throws Exception {
        return docs.save(id, kind, file);
    }

    @GetMapping("/jobs/{id}/docs/file")
    public ResponseEntity<?> docFile(@PathVariable long id, @RequestParam String name) throws Exception {
        java.nio.file.Path p = docs.file(id, name);
        String type = java.nio.file.Files.probeContentType(p);
        if (name.endsWith(".txt") || name.endsWith(".md")) type = "text/plain; charset=utf-8";
        return ResponseEntity.ok()
                .header("Content-Type", type == null ? "application/octet-stream" : type)
                .header("Content-Disposition", org.springframework.http.ContentDisposition.inline().filename(name, java.nio.charset.StandardCharsets.UTF_8).build().toString())
                .body(new org.springframework.core.io.FileSystemResource(p));
    }

    @PostMapping("/jobs/{id}/docs/reveal")
    public Map<String, Object> revealDocs(@PathVariable long id) throws Exception {
        docs.reveal(id);
        return Map.of("ok", true);
    }

    @PatchMapping("/jobs/{id}")
    public Map<String, Object> updateJob(@PathVariable long id, @RequestBody Map<String, Object> body) throws Exception {
        if (body.containsKey("status")) {
            String s = String.valueOf(body.get("status"));
            if (!STATUSES.contains(s)) throw new IllegalArgumentException("bad status " + s);
            List<String> was = db.jdbc().queryForList("SELECT status FROM job WHERE id=?", String.class, id);
            String before = was.isEmpty() ? null : was.get(0);
            db.jdbc().update("UPDATE job SET status=?, status_at=? WHERE id=?", s, "new".equals(s) ? null : Text.now(), id);
            // A follow-up belongs to an application: applying sets one a week out, and moving the job back (or closing
            // it) drops it. A request that sets followUp itself decides on its own.
            if (!body.containsKey("followUp") && before != null && !before.equals(s)) {
                if ("applied".equals(s) && BEFORE_APPLYING.contains(before))
                    db.jdbc().update("UPDATE job SET follow_up=? WHERE id=?", java.time.LocalDate.now().plusDays(7).toString(), id);
                else if (BEFORE_APPLYING.contains(s) || "rejected".equals(s))
                    db.jdbc().update("UPDATE job SET follow_up=NULL WHERE id=?", id);
            }
        }
        if (body.containsKey("notes")) db.jdbc().update("UPDATE job SET notes=? WHERE id=?", body.get("notes"), id);
        if (body.containsKey("followUp")) db.jdbc().update("UPDATE job SET follow_up=? WHERE id=?", Db.blankToNull((String) body.get("followUp")), id);
        if (body.containsKey("starred")) db.jdbc().update("UPDATE job SET starred=? WHERE id=?", Boolean.TRUE.equals(body.get("starred")) ? 1 : 0, id);
        return job(id);
    }

    // ---------- companies ----------

    @GetMapping("/companies")
    public List<Map<String, Object>> companies() {
        return db.jdbc().queryForList("""
                SELECT c.id, c.name, c.domain, c.category, c.source, c.ats, c.ats_slug, c.discovery, c.careers_url, c.enabled,
                       c.discovered_at, c.scraped_at, c.last_error, c.jobs_total, c.jobs_matched, c.canada_wide, c.no_layoffs, c.board_status,
                       (SELECT COUNT(*) FROM job j WHERE j.company_id=c.id AND j.active=1) AS active_jobs
                FROM company c ORDER BY c.name COLLATE NOCASE""");
    }

    public record CompanyIn(String name, String domain, String category, String ats, String slug, Boolean enabled, Boolean canadaWide) {}

    @PostMapping("/companies")
    public ResponseEntity<?> addCompany(@RequestBody CompanyIn in) {
        if (in.name() == null || in.name().isBlank()) return ResponseEntity.badRequest().body(Map.of("error", "name required"));
        String ats = Db.blankToNull(in.ats());
        boolean ok = db.insertCompany(in.name().trim(), in.domain(), in.category() == null ? "manual" : in.category(), "manual",
                ats, Db.blankToNull(in.slug()), ats == null ? null : "manual");
        if (!ok) return ResponseEntity.status(409).body(Map.of("error", "A company with that name already exists"));
        Long id = db.jdbc().queryForObject("SELECT id FROM company WHERE norm_name=?", Long.class, Text.normName(in.name()));
        // Find its board and pull jobs right away.
        runner.submit("add " + in.name(), () -> {
            if (in.domain() == null || in.domain().isBlank()) {
                db.company(id).flatMap(websites::find).ifPresent(r ->
                        db.jdbc().update("UPDATE company SET domain=?, website_checked_at=? WHERE id=?", r.domain(), Text.now(), id));
            }
            if (ats == null) discovery.discoverOne(id);
            return scrape.scrapeOne(id);
        });
        return ResponseEntity.ok(Map.of("id", id));
    }

    @PutMapping("/companies/{id}")
    public Map<String, Object> updateCompany(@PathVariable long id, @RequestBody CompanyIn in) {
        Company c = db.company(id).orElseThrow();
        db.updateCompany(id, in.name() == null ? c.name() : in.name(), in.domain() == null ? c.domain() : in.domain(),
                in.category() == null ? c.category() : in.category(), in.ats() == null ? c.ats() : in.ats(),
                in.slug() == null ? c.atsSlug() : in.slug(), in.enabled() == null ? c.enabled() : in.enabled());
        if (in.canadaWide() != null) {
            db.jdbc().update("UPDATE company SET canada_wide=? WHERE id=?", in.canadaWide() ? 1 : 0, id);
            if (!in.canadaWide()) db.jdbc().update("UPDATE job SET active=0 WHERE company_id=? AND location_type='canada' AND status='new'", id);
        }
        if (in.enabled() != null && !in.enabled()) db.jdbc().update("UPDATE job SET active=0 WHERE company_id=? AND status='new'", id);
        return Map.of("ok", true);
    }

    @DeleteMapping("/companies/{id}")
    public Map<String, Object> deleteCompany(@PathVariable long id) {
        db.deleteCompany(id);
        return Map.of("ok", true);
    }

    @PostMapping("/companies/{id}/discover")
    public ResponseEntity<?> rediscover(@PathVariable long id) {
        db.jdbc().update("UPDATE company SET ats=NULL, ats_slug=NULL WHERE id=?", id);
        boolean ok = runner.submit("discover one", () -> discovery.discoverOne(id) + " | " + scrape.scrapeOne(id));
        return ok ? ResponseEntity.accepted().build() : ResponseEntity.status(409).body(Map.of("error", "busy"));
    }

    /** Looks for the company's website without saving it (the edit dialog's "Find website" button). */
    @GetMapping("/companies/{id}/website")
    public Map<String, Object> findWebsite(@PathVariable long id) {
        Company c = db.company(id).orElseThrow();
        return websites.find(c).<Map<String, Object>>map(r -> Map.of("domain", r.domain(), "score", r.score(), "why", r.why()))
                .orElse(Map.of());
    }

    @PostMapping("/companies/{id}/scrape")
    public ResponseEntity<?> scrapeCompany(@PathVariable long id) {
        boolean ok = runner.submit("scrape one", () -> scrape.scrapeOne(id));
        return ok ? ResponseEntity.accepted().build() : ResponseEntity.status(409).body(Map.of("error", "busy"));
    }

    @GetMapping("/ats")
    public List<String> atsList() {
        return List.of("greenhouse", "lever", "ashby", "smartrecruiters", "workable", "recruitee", "bamboohr", "workday", "amazon",
                "eightfold", "apple", "oracle", "successfactors", "jobvite", "rippling", "pinpoint", "atlassian", "avature", "google", "jazzhr", "breezy", "teamtailor", "adp", "dayforce", "ukg", "site", "none");
    }

    // ---------- profile / resume ----------

    @GetMapping("/profile")
    public Map<String, Object> profile() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("profile", resume.profile());
        m.put("detectedSkills", resume.detectedSkills());
        m.put("skills", resume.skills());
        m.put("allSkills", resume.allTaxonomySkills());
        m.put("resumeChars", resume.text().length());
        return m;
    }

    @PutMapping("/profile")
    public Map<String, Object> saveProfile(@RequestBody Profile p) throws Exception {
        resume.saveProfile(p);
        runner.submit("rescore", scrape::rescoreAll);
        return profile();
    }

    @PostMapping("/resume")
    public Map<String, Object> uploadResume(@RequestParam("file") MultipartFile file) throws Exception {
        resume.saveResume(file.getBytes());
        runner.submit("rescore", scrape::rescoreAll);
        return profile();
    }

    // ---------- stats ----------

    @GetMapping("/stats")
    public Map<String, Object> stats() throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("byVerdict", db.jdbc().queryForList("SELECT verdict, COUNT(*) n FROM job WHERE active=1 GROUP BY verdict"));
        m.put("byStatus", db.jdbc().queryForList("SELECT status, COUNT(*) n FROM job GROUP BY status"));
        m.put("byLevel", db.jdbc().queryForList("SELECT level, COUNT(*) n FROM job WHERE active=1 GROUP BY level ORDER BY n DESC"));
        m.put("newPerDay", db.jdbc().queryForList(
                "SELECT substr(first_seen,1,10) day, COUNT(*) n FROM job WHERE first_seen >= date('now','-30 day') GROUP BY day ORDER BY day"));
        m.put("appliedPerWeek", db.jdbc().queryForList(
                "SELECT strftime('%Y-%W', status_at) week, COUNT(*) n FROM job WHERE status IN ('applied','interview','offer','rejected') AND status_at IS NOT NULL GROUP BY week ORDER BY week"));
        m.put("topCompanies", db.jdbc().queryForList("""
                SELECT c.name, COUNT(*) n, SUM(CASE WHEN j.verdict='apply' THEN 1 ELSE 0 END) apply
                FROM job j JOIN company c ON c.id=j.company_id WHERE j.active=1
                GROUP BY c.id ORDER BY apply DESC, n DESC LIMIT 15"""));
        // Which missing skills show up most in jobs that are otherwise a decent fit? = what to learn next.
        Map<String, Integer> missing = new HashMap<>();
        for (String b : db.jdbc().queryForList(
                "SELECT breakdown FROM job WHERE active=1 AND level IN ('new_grad','junior','intermediate','unspecified') AND breakdown IS NOT NULL",
                String.class)) {
            Map<?, ?> bd = mapper.readValue(b, Map.class);
            Object sk = bd.get("skills");
            if (sk instanceof Map<?, ?> skm && skm.get("missingRequired") instanceof List<?> l) {
                for (Object s : l) missing.merge(String.valueOf(s), 1, Integer::sum);
            }
        }
        m.put("topMissingSkills", missing.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(15)
                .map(e -> Map.of("skill", e.getKey(), "n", e.getValue())).toList());
        return m;
    }

    @ExceptionHandler(java.nio.file.NoSuchFileException.class)
    public ResponseEntity<?> missing(java.nio.file.NoSuchFileException e) {
        return ResponseEntity.status(404).body(Map.of("error", "Not found: " + e.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<?> bad(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }
}
