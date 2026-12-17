package com.myjobview.core;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.Function;

/**
 * A few headless Chromium browsers for pages that need JavaScript.
 * Playwright objects must only be used on the thread that created them, so each browser lives on its own worker
 * thread and callers hand it work. Each task gets a fresh, isolated browser context. A browser that sits idle for a
 * couple of minutes is closed; it starts again on the next task.
 */
@Component
public class BrowserPool {
    private static final Logger log = LoggerFactory.getLogger(BrowserPool.class);
    /** The browser's own user agent (it says HeadlessChrome) plus our product token; read once from the browser. */
    private static volatile String browserUa;
    private static final long IDLE_MS = 120_000;
    /** After Chromium fails to start, wait this long before trying again (it can fail transiently, e.g. around sleep). */
    private static final long RETRY_MS = 5 * 60_000;

    private record Task<T>(Function<BrowserContext, T> fn, CompletableFuture<T> result, CompletableFuture<Void> started) {}

    private final BlockingQueue<Task<?>> queue = new LinkedBlockingQueue<>();
    private final List<Thread> workers = new ArrayList<>();
    private final boolean enabled;
    private volatile boolean stopping;
    private volatile String failure;
    private volatile long failedAt;

    private final Http http;

    public BrowserPool(AppProperties props, Http http) {
        this.http = http;
        this.enabled = props.browserEnabled();
        int n = Math.max(1, props.browserPages() == 0 ? 4 : props.browserPages());
        if (!enabled) return;
        for (int i = 0; i < n; i++) {
            Thread t = new Thread(this::work, "browser-" + i);
            t.setDaemon(true);
            t.start();
            workers.add(t);
        }
    }

    /** False when turned off in settings, or Chromium failed to start in the last few minutes. */
    public boolean available() {
        return enabled && (failure == null || System.currentTimeMillis() - failedAt > RETRY_MS);
    }

    public String failure() {
        return failure;
    }

    /**
     * Runs fn in a fresh browser context on a browser thread and waits for it. timeoutSec counts from when a browser
     * picks the task up, not from when it was queued.
     */
    public <T> T run(Function<BrowserContext, T> fn, int timeoutSec) throws Exception {
        if (!available()) throw new IllegalStateException("Browser not available" + (failure == null ? "" : ": " + failure));
        CompletableFuture<T> f = new CompletableFuture<>();
        CompletableFuture<Void> started = new CompletableFuture<>();
        queue.put(new Task<>(fn, f, started));
        try {
            started.get();
            return f.get(timeoutSec, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception ex ? ex : e;
        } catch (TimeoutException e) {
            f.cancel(true);
            throw e;
        }
    }

    private void work() {
        Playwright pw = null;
        Browser browser = null;
        while (!stopping) {
            Task<?> task;
            try {
                task = queue.poll(IDLE_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                break;
            }
            if (task == null) { // idle: free the memory
                if (pw != null) { close(pw); pw = null; browser = null; }
                continue;
            }
            if (task.result.isDone()) continue; // caller already gave up
            task.started.complete(null);
            try {
                for (int attempt = 0; ; attempt++) {
                    if (browser == null || !connected(browser)) {
                        if (pw != null) close(pw);
                        pw = null;
                        browser = null;
                        installChromium();
                        pw = Playwright.create(new Playwright.CreateOptions().setEnv(NO_DOWNLOAD));
                        browser = pw.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
                        if (failure != null) log.info("Headless browser is working again");
                        failure = null;
                    }
                    Throwable err = runTask(task, browser);
                    if (err == null) break;
                    // The driver process died (e.g. killed while the Mac slept). isConnected() can still say true,
                    // so go by the error: drop this browser and run the task once more on a fresh one.
                    if (driverGone(err)) {
                        log.info("Headless browser driver died ({}); starting a new one", firstLine(err));
                        close(pw);
                        pw = null;
                        browser = null;
                        if (attempt == 0) continue;
                    }
                    task.result.completeExceptionally(err);
                    break;
                }
            } catch (Throwable e) {
                if (pw == null || browser == null) {
                    failure = e.getMessage() == null ? e.toString() : e.getMessage().lines().findFirst().orElse(e.toString());
                    failedAt = System.currentTimeMillis();
                    log.warn("Headless browser could not start (will retry in {} min): {}", RETRY_MS / 60_000, failure);
                    queue.forEach(q -> { q.started.complete(null); q.result.completeExceptionally(e); });
                    queue.clear();
                }
                task.result.completeExceptionally(e);
                if (pw != null && (browser == null || !connected(browser))) close(pw);
                if (browser == null || !connected(browser)) { pw = null; browser = null; }
            }
        }
        if (pw != null) close(pw);
    }

    /** Runs the task; completes its result on success and returns the error (without completing) on failure. */
    private <T> Throwable runTask(Task<T> task, Browser browser) {
        BrowserContext ctx = null;
        try {
            ctx = browser.newContext(new Browser.NewContextOptions()
                    .setUserAgent(userAgent(browser)).setLocale("en-CA").setViewportSize(1366, 900).setJavaScriptEnabled(true));
            ctx.setDefaultTimeout(15_000);
            ctx.setDefaultNavigationTimeout(20_000);
            // Images, fonts and video aren't needed to find links and job lists. Pages, and the data their scripts
            // load, are only fetched where the site's robots.txt allows it.
            ctx.route("**/*", r -> {
                String type = r.request().resourceType();
                if (type.equals("image") || type.equals("media") || type.equals("font")) r.abort();
                else if ((type.equals("document") || type.equals("xhr") || type.equals("fetch")) && !robotsAllow(r.request().url())) r.abort("blockedbyclient");
                else r.resume();
            });
            task.result.complete(task.fn.apply(ctx));
            return null;
        } catch (Throwable e) {
            return e;
        } finally {
            if (ctx != null) try { ctx.close(); } catch (Exception ignored) { }
        }
    }

    private boolean robotsAllow(String url) {
        try {
            return http.robotsAllow(url);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IllegalArgumentException e) { // not a URL java.net.URI accepts; nothing to check it against
            return true;
        }
    }

    private static String userAgent(Browser browser) {
        String ua = browserUa;
        if (ua == null) {
            try (BrowserContext probe = browser.newContext()) {
                ua = probe.newPage().evaluate("() => navigator.userAgent") + " " + Http.PRODUCT + "/1.0";
            }
            browserUa = ua;
        }
        return ua;
    }

    private static final java.util.regex.Pattern DRIVER_GONE = java.util.regex.Pattern.compile(
            "(?i)pipe closed|connection closed|driver|browser has been closed|browser closed|target closed|has been disconnected");

    private static boolean driverGone(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) if (t.getMessage() != null && DRIVER_GONE.matcher(t.getMessage()).find()) return true;
        return false;
    }

    private static String firstLine(Throwable e) {
        return e.getMessage() == null ? e.toString() : e.getMessage().lines().findFirst().orElse(e.toString());
    }

    private static final java.util.Map<String, String> NO_DOWNLOAD = java.util.Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1");
    private static volatile boolean installed;

    /**
     * Playwright.create() would download Chromium, Firefox and WebKit. Only Chromium is used, so install just that
     * (a no-op once it's there) and tell create() to skip its own download.
     */
    private static synchronized void installChromium() throws Exception {
        ensureDriverDir();
        if (installed) return;
        ProcessBuilder pb = com.microsoft.playwright.impl.driver.Driver.ensureDriverInstalled(NO_DOWNLOAD, false).createProcessBuilder();
        pb.command().addAll(List.of("install", "chromium"));
        pb.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        int code = pb.start().waitFor();
        if (code != 0) throw new IllegalStateException("'playwright install chromium' exited with " + code);
        installed = true;
    }

    /** isConnected() itself throws once the driver process is gone. */
    private static boolean connected(Browser b) {
        try { return b.isConnected(); } catch (Exception e) { return false; }
    }

    /**
     * Playwright normally unpacks its driver (a Node.js runtime + scripts) into a fresh temp folder under /var/folders.
     * macOS deletes files there that haven't been touched for about 3 days, so a server left running for days loses
     * its driver and every browser task fails with "pipe closed" (seen Dec 14). Keep the driver in a cache folder
     * macOS doesn't clean instead, and put it back if anything removed it.
     */
    private static void ensureDriverDir() throws Exception {
        String version = Playwright.class.getPackage().getImplementationVersion();
        java.nio.file.Path dir = java.nio.file.Path.of(System.getProperty("user.home"), "Library", "Caches", "myjobview",
                "playwright-driver-" + (version == null ? "current" : version));
        java.nio.file.Path node = dir.resolve(System.getProperty("os.name").toLowerCase().contains("windows") ? "node.exe" : "node");
        java.nio.file.Path cli = dir.resolve("package").resolve("cli.js");
        if (!java.nio.file.Files.isExecutable(node) || !java.nio.file.Files.exists(cli)) {
            log.info("Installing the headless browser driver into {}", dir);
            java.nio.file.Files.createDirectories(dir);
            com.microsoft.playwright.impl.driver.jar.DriverJar.installDriverTo(dir);
        }
        // Read once, by the first Driver.ensureDriverInstalled(); later re-installs go to the same folder.
        System.setProperty("playwright.cli.dir", dir.toString());
    }

    private static void close(Playwright pw) {
        try { pw.close(); } catch (Exception ignored) { }
    }

    @PreDestroy
    public void shutdown() {
        stopping = true;
        workers.forEach(Thread::interrupt);
    }
}
