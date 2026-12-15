package com.myjobview.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/** Runs long tasks (discovery, scraping, rescoring) one at a time in the background, plus the schedule. */
@Component
public class Runner {
    private static final Logger log = LoggerFactory.getLogger(Runner.class);

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "myjobview-worker");
        t.setDaemon(true);
        return t;
    });
    private final Progress progress;
    private final SeedLoader seed;
    private final DiscoveryService discovery;
    private final ScrapeService scrape;
    private final Db db;
    private final AppProperties props;
    private final WebsiteFinder websites;

    public Runner(Progress progress, SeedLoader seed, DiscoveryService discovery, ScrapeService scrape, Db db, AppProperties props,
                  WebsiteFinder websites) {
        this.websites = websites;
        this.progress = progress;
        this.seed = seed;
        this.discovery = discovery;
        this.scrape = scrape;
        this.db = db;
        this.props = props;
    }

    /** Returns false if another task is already running. */
    public boolean submit(String name, Supplier<String> task) {
        if (progress.busy()) return false;
        worker.submit(() -> {
            if (!progress.tryStart(name, 0)) return;
            String summary;
            long t = System.currentTimeMillis();
            try {
                summary = task.get();
            } catch (Exception e) {
                log.error("{} failed", name, e);
                summary = name + " failed: " + e;
            }
            summary += " (" + (System.currentTimeMillis() - t) / 1000 + "s)";
            db.jdbc().update("INSERT INTO run_log(kind, started_at, ended_at, summary) VALUES (?,?,?,?)",
                    name, java.time.Instant.ofEpochMilli(t).toString(), Text.now(), summary);
            progress.finish(summary);
        });
        return true;
    }

    public boolean fullRefresh() {
        return submit("refresh", () -> {
            websites.findMissing(false);
            String a = discovery.discoverAll(false);
            String b = scrape.scrapeAll();
            return a + " | " + b;
        });
    }

    /** Find websites for companies that have none, then look for job boards on the ones found and pull their jobs. */
    public boolean findWebsites(boolean force) {
        return submit("websites", () -> {
            java.util.List<Long> found = websites.findMissing(force);
            if (found.isEmpty()) return "Websites: none found";
            String d = discovery.discoverIds(found);
            String s = scrape.scrapeAll();
            return "Websites: found " + found.size() + " | " + d + " | " + s;
        });
    }

    /** Open every company with a website but no board in a headless browser, then pull jobs from what it finds. */
    public boolean crawlCareers() { return crawlCareers(null); }

    public boolean crawlCareers(java.util.Set<String> statuses) {
        return submit("crawl", () -> {
            java.util.List<Long> found = discovery.crawlMissing(statuses);
            if (found.isEmpty()) return "Browser crawl: no new boards";
            return "Browser crawl: found " + found.size() + " boards | " + scrape.scrapeIds(found);
        });
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStart() throws Exception {
        seed.load();
        Integer jobs = db.jdbc().queryForObject("SELECT COUNT(*) FROM job", Integer.class);
        if (props.bootstrapOnStart() && (jobs == null || jobs == 0)) {
            log.info("Empty database: running first discovery + scrape in the background. Open http://localhost:8080");
            fullRefresh();
        }
    }

    @Scheduled(cron = "${myjobview.refresh-cron}")
    public void scheduled() {
        log.info("Scheduled refresh");
        fullRefresh();
    }
}
