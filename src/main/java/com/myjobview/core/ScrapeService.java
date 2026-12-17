package com.myjobview.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.myjobview.ats.AtsClient;
import com.myjobview.ats.JobPosting;
import com.myjobview.ats.WorkdayClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/** Pulls every company's board, keeps software jobs in the Vancouver area / remote Canada, scores new ones. */
@Service
public class ScrapeService {
    private static final Logger log = LoggerFactory.getLogger(ScrapeService.class);
    /** A board still going after this long is stopped, so one slow server can't hold up the whole scrape. */
    private static final long BOARD_DEADLINE_MIN = 15;

    private final Db db;
    private final DiscoveryService discovery;
    private final ScoringService scoring;
    private final ResumeService resume;
    private final Progress progress;
    private final AppProperties props;
    private final ObjectMapper mapper = new ObjectMapper();

    public ScrapeService(Db db, DiscoveryService discovery, ScoringService scoring, ResumeService resume,
                         Progress progress, AppProperties props) {
        this.db = db;
        this.discovery = discovery;
        this.scoring = scoring;
        this.resume = resume;
        this.progress = progress;
        this.props = props;
    }

    public String scrapeAll() {
        List<Company> todo = db.companies().stream().filter(Company::enabled).filter(Company::hasBoard).toList();
        return run(todo);
    }

    public String scrapeIds(java.util.Collection<Long> ids) {
        return run(ids.stream().map(db::company).flatMap(Optional::stream).filter(Company::hasBoard).toList());
    }

    public String scrapeOne(long id) {
        return run(db.company(id).filter(Company::hasBoard).stream().toList());
    }

    private String run(List<Company> todo) {
        progress.setTotal(todo.size());
        progress.message("Pulling jobs from " + todo.size() + " job boards");
        AtomicInteger newJobs = new AtomicInteger(), kept = new AtomicInteger(), errors = new AtomicInteger();
        Semaphore sem = new Semaphore(Math.max(4, props.concurrency() / 2));
        try (ExecutorService ex = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Company c : todo) {
                ex.submit(() -> {
                    try {
                        sem.acquire();
                        try {
                            int[] r = scrapeWithDeadline(c);
                            kept.addAndGet(r[0]);
                            newJobs.addAndGet(r[1]);
                        } finally {
                            sem.release();
                        }
                    } catch (Exception e) {
                        errors.incrementAndGet();
                    } finally {
                        progress.step();
                    }
                    return null;
                });
            }
        }
        int aged = rescoreAged();
        String s = "Scrape: " + todo.size() + " boards, " + kept.get() + " matching jobs (" + newJobs.get() + " new), "
                + errors.get() + " boards failed" + (aged > 0 ? ", " + aged + " rescored for age" : "");
        log.info(s);
        return s;
    }

    private int[] scrapeWithDeadline(Company c) throws Exception {
        FutureTask<int[]> task = new FutureTask<>(() -> scrape(c));
        Thread.ofVirtual().name("scrape-" + c.id()).start(task);
        try {
            return task.get(BOARD_DEADLINE_MIN, TimeUnit.MINUTES);
        } catch (TimeoutException e) {
            task.cancel(true); // interrupts its network waits; the jobs from the last good scrape stay as they were
            log.info("{}: stopped after {} minutes", c.name(), BOARD_DEADLINE_MIN);
            db.markScraped(c.id(), 0, 0, "Stopped after " + BOARD_DEADLINE_MIN + " minutes (board too slow); jobs kept from the last scrape");
            throw e;
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception ex ? ex : e;
        }
    }

    /** Returns {matched, new}. */
    int[] scrape(Company c) throws Exception {
        AtsClient client = discovery.client(c.ats());
        if (client == null) return new int[]{0, 0};
        List<JobPosting> all;
        try {
            all = client.list(c.atsSlug());
        } catch (Http.RobotsDisallowed e) {
            if (e.unreadable()) { // robots.txt unreachable right now: a failed board, try again next time
                db.markScraped(c.id(), 0, 0, e.getMessage());
                throw e;
            }
            // The site asks automated clients not to read this board: don't, and stop listing what we read before.
            db.markScraped(c.id(), 0, 0, "Not read: the site's robots.txt asks automated tools not to (" + e.getMessage() + ")");
            db.deactivateMissing(c.id(), Set.of());
            return new int[]{0, 0};
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            db.markScraped(c.id(), 0, 0, msg);
            // Board deleted (404) or showing an HTML page instead of the API: the company has closed its board
            // (no openings). Treat as empty rather than failed; its careers page still points here.
            if (msg.contains("HTTP 404") || msg.startsWith("Unexpected character ('<'")) {
                String shortMsg = msg.replaceAll("\\s+", " ");
                if (shortMsg.length() > 80) shortMsg = shortMsg.substring(0, 80);
                db.markScraped(c.id(), 0, 0, "Board closed / no openings right now (" + shortMsg + ")");
                db.deactivateMissing(c.id(), Set.of());
                return new int[]{0, 0};
            }
            throw e;
        }
        Map<String, Long> existing = db.jobIdsByExternal(c.id());
        List<String> exclude = resume.profile().excludeTitleKeywords.stream().map(s -> s.toLowerCase(Locale.ROOT)).toList();
        Set<Long> seen = new HashSet<>();
        int matched = 0, added = 0;
        for (JobPosting p : all) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException("stopped"); // past the deadline
            if (p.title() == null) continue;
            if (!p.title().equals(p.title().strip()))
                p = new JobPosting(p.externalId(), p.title().strip(), p.location(), p.url(), p.description(), p.postedAt(), p.remote());
            if (!JobFilters.isSoftwareRole(p.title())) continue;
            String lt = p.title().toLowerCase(Locale.ROOT);
            if (exclude.stream().anyMatch(lt::contains)) continue;
            try {
                if (WorkdayClient.locationUnknown(p)) { // list said "2 Locations" or nothing: read it from the posting
                    p = client.withDescription(c.atsSlug(), p);
                }
                String locType = JobFilters.locationType(p.title(), p.location(), p.remote());
                // A BC-headquartered company's posting listed only as "Remote" is remote from here (Mogo).
                if (locType == null && "hq".equals(c.category()) && JobFilters.isBareRemote(p.location())) locType = "remote-canada";
                if (locType == null || ("canada".equals(locType) && !c.canadaWide())) continue;
                matched++;
                Long id = existing.get(p.externalId());
                if (id != null) {
                    if (db.touchJob(id, p.title(), p.location(), locType, p.url(), p.postedAt())) rescoreJob(id);
                    seen.add(id);
                    continue;
                }
                if (p.description() == null) p = client.withDescription(c.atsSlug(), p);
                Double years = JobFilters.minYears(p.description());
                String level = JobFilters.level(p.title(), p.description(), years);
                long newId = db.insertJob(c.id(), p.externalId(), p.title(), p.location(), locType, p.url(),
                        p.description(), p.postedAt(), level, years);
                seen.add(newId);
                added++;
                ScoringService.Result r = scoring.score(p.title(), p.description(), level, years, locType, null, p.postedAt());
                db.saveScore(newId, r.score(), r.verdict(), mapper.writeValueAsString(r.breakdown()), EmbeddingService.toBytes(r.jobVector()));
                db.jdbc().update("UPDATE job SET salary=? WHERE id=?", JobFilters.salary(p.description()), newId);
            } catch (InterruptedException e) {
                throw e; // past the deadline: stop before deactivateMissing sees a partial list
            } catch (Exception e) {
                log.debug("{}: posting {} failed: {}", c.name(), p.externalId(), e.toString());
            }
        }
        db.deactivateMissing(c.id(), seen);
        db.markScraped(c.id(), all.size(), matched, null);
        return new int[]{matched, added};
    }

    /** Re-score every active or tracked job (after resume/profile changes). Reuses stored embeddings. */
    public String rescoreAll() {
        resume.reload();
        scoring.refreshResume();
        List<Map<String, Object>> rows = db.jdbc().queryForList(
                "SELECT id, title, description, location, location_type, level, min_years, embedding, posted_at FROM job WHERE active=1 OR status<>'new'");
        progress.setTotal(rows.size());
        progress.message("Re-scoring " + rows.size() + " jobs");
        for (Map<String, Object> row : rows) {
            try {
                rescoreRow(row);
            } catch (Exception e) {
                log.debug("rescore failed: {}", e.toString());
            }
            progress.step();
        }
        return "Rescored " + rows.size() + " jobs";
    }

    /** A posting was retitled ("Software Engineer" -> "Senior Software Engineer"): recompute its level and score. */
    private void rescoreJob(long id) {
        try {
            db.jdbc().queryForList("SELECT id, title, description, location, location_type, level, min_years, embedding, posted_at FROM job WHERE id=?", id)
                    .forEach(row -> {
                        try { rescoreRow(row); } catch (Exception e) { log.debug("rescore {} failed: {}", id, e.toString()); }
                    });
        } catch (Exception e) {
            log.debug("rescore {} failed: {}", id, e.toString());
        }
    }

    private static final java.util.regex.Pattern AGE_BUCKET = java.util.regex.Pattern.compile("\"ageBucket\":(\\d)");

    /** Rescores active jobs whose posting has since crossed an age step (3, 6, 12 months), so the age penalty stays current. */
    private int rescoreAged() {
        int n = 0;
        for (Map<String, Object> row : db.jdbc().queryForList(
                "SELECT id, posted_at, breakdown FROM job WHERE active=1 AND posted_at IS NOT NULL AND breakdown IS NOT NULL")) {
            java.util.regex.Matcher m = AGE_BUCKET.matcher((String) row.get("breakdown"));
            int stored = m.find() ? Integer.parseInt(m.group(1)) : 0;
            if (stored != ScoringService.ageBucket((String) row.get("posted_at"))) {
                rescoreJob(((Number) row.get("id")).longValue());
                n++;
            }
        }
        return n;
    }

    private void rescoreRow(Map<String, Object> row) throws Exception {
        String title = (String) row.get("title"), desc = (String) row.get("description");
        Double years = JobFilters.minYears(desc);
        String level = JobFilters.level(title, desc, years);
        float[] vec = EmbeddingService.fromBytes((byte[]) row.get("embedding"));
        ScoringService.Result r = scoring.score(title, desc, level, years, (String) row.get("location_type"), vec, (String) row.get("posted_at"));
        long id = ((Number) row.get("id")).longValue();
        db.jdbc().update("UPDATE job SET level=?, min_years=?, salary=? WHERE id=?", level, years, JobFilters.salary(desc), id);
        db.saveScore(id, r.score(), r.verdict(), mapper.writeValueAsString(r.breakdown()),
                vec == null ? EmbeddingService.toBytes(r.jobVector()) : null);
    }
}
