package com.myjobview.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Shared HTTP helper. Says who we are (no browser disguise), asks each site's robots.txt before fetching (except for
 * boards the user listed in their own exceptions file), limits concurrent requests per host so we stay polite to each
 * job board, and retries transient failures (429 / 5xx / timeouts) with backoff.
 */
@Component
public class Http {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(Http.class);

    public Http(AppProperties props) {
        String f = props == null ? null : props.robotsExceptions();
        this.robotsExceptionsFile = f == null || f.isBlank() ? null : Path.of(f);
    }

    /** Product token that robots.txt groups can name. */
    public static final String PRODUCT = "myJobView";
    public static final String UA = PRODUCT + "/1.0 (personal job-search tool; reads public job postings)";
    /** Whole response, body included: HttpRequest.timeout only covers the wait for headers, and a trickling body would hang. */
    private static final int DEADLINE_SEC = 60;
    private static final long ROBOTS_TTL_MS = 24 * 3600_000L;
    /** robots.txt that could not be read (5xx, timeout): RFC 9309 says assume everything is disallowed; ask again soon. */
    private static final long ROBOTS_RETRY_MS = 10 * 60_000L;
    private static final int PER_HOST = 6;
    /** Hosts that rate-limit hard (HTTP 429) get fewer parallel requests. */
    private static final Map<String, Integer> STRICT_HOSTS = Map.of("wearebctech.com", 2, 
            "apply.workable.com", 1, "apply.careers.microsoft.com", 2, "www.google.com", 2, "jobs.apple.com", 3);
    /** Minimum gap between requests to hosts with tight per-minute limits (ms). */
    private static final Map<String, Long> MIN_GAP_MS = Map.of("apply.workable.com", 4000L);
    private final Map<String, Long> nextAllowed = new ConcurrentHashMap<>();

    /** Redirects are followed by hand (exchange), so each new URL is checked against its site's robots.txt first. */
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .sslContext(sslContext())
            .build();
    /** Only for robots.txt itself, which RFC 9309 says to follow through redirects. */
    private final HttpClient robotsClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .sslContext(client.sslContext())
            .build();
    private static final int MAX_REDIRECTS = 5;

    /**
     * The JDK's trusted roots plus the ones in resources/certs. Some public roots are newer than the JDK in use
     * (e.g. Sectigo's 2021 "Public Server Authentication Root R46/E46", used by ICBC and Scotiabank, are trusted by
     * macOS and browsers but missing from JDK 22). Only adds trust anchors; certificate checks stay on.
     */
    private static javax.net.ssl.SSLContext sslContext() {
        try {
            java.security.KeyStore ks = java.security.KeyStore.getInstance(
                    new java.io.File(System.getProperty("java.home"), "lib/security/cacerts"), (char[]) null);
            java.security.cert.CertificateFactory cf = java.security.cert.CertificateFactory.getInstance("X.509");
            var resolver = new org.springframework.core.io.support.PathMatchingResourcePatternResolver();
            for (var r : resolver.getResources("classpath:certs/*.pem")) {
                try (var in = r.getInputStream()) {
                    ks.setCertificateEntry("extra-" + r.getFilename(), cf.generateCertificate(in));
                }
            }
            var tmf = javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            var ctx = javax.net.ssl.SSLContext.getInstance("TLS");
            ctx.init(null, tmf.getTrustManagers(), null);
            return ctx;
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(Http.class).warn("Extra root certificates not loaded: {}", e.toString());
            try {
                return javax.net.ssl.SSLContext.getDefault();
            } catch (java.security.NoSuchAlgorithmException ex) {
                throw new IllegalStateException(ex);
            }
        }
    }
    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, Semaphore> hostLimits = new ConcurrentHashMap<>();
    /** Circuit breaker: hosts that kept answering 429 are skipped until this time (epoch ms). */
    private final Map<String, Long> blockedUntil = new ConcurrentHashMap<>();

    public record Resp(int status, String body, URI finalUri) {
        public boolean ok() { return status >= 200 && status < 300; }
    }

    /**
     * The site's robots.txt asks automated clients not to fetch this URL, or could not be read at all (server error,
     * timeout), which RFC 9309 says to treat as "disallow everything" until it can be read again.
     */
    public static class RobotsDisallowed extends IOException {
        private final boolean unreadable;
        public RobotsDisallowed(String url) { this(url, false); }
        public RobotsDisallowed(String url, boolean unreadable) {
            super(unreadable ? "robots.txt could not be read, so nothing is fetched from this site for now: " + url
                    : "robots.txt disallows " + url);
            this.unreadable = unreadable;
        }
        /** True when robots.txt was unreachable rather than saying no: worth trying again later. */
        public boolean unreadable() { return unreadable; }
    }

    /** Throws RobotsDisallowed when the site's robots.txt does not let us fetch url. */
    public void checkRobots(String url) throws IOException, InterruptedException {
        if (robotsAllow(url)) return;
        URI u = URI.create(url);
        RobotsEntry e = robots.get(u.getScheme().toLowerCase(Locale.ROOT) + "://" + u.getRawAuthority().toLowerCase(Locale.ROOT));
        throw new RobotsDisallowed(url, e != null && e.rules() == RobotsTxt.DISALLOW_ALL);
    }

    private record RobotsEntry(RobotsTxt rules, long expires) {}
    private final Map<String, RobotsEntry> robots = new ConcurrentHashMap<>();
    private final Map<String, ReentrantLock> robotsLocks = new ConcurrentHashMap<>();

    /** Whether the site's robots.txt lets us fetch url (read once per site and cached for a day). */
    public boolean robotsAllow(String url) throws InterruptedException {
        URI u = URI.create(url);
        if (u.getHost() == null || u.getScheme() == null) return true;
        if (robotsExempt(u)) return true;
        String origin = u.getScheme().toLowerCase(Locale.ROOT) + "://" + u.getRawAuthority().toLowerCase(Locale.ROOT);
        RobotsEntry e = robots.get(origin);
        if (e == null || e.expires() < System.currentTimeMillis()) {
            ReentrantLock lock = robotsLocks.computeIfAbsent(origin, k -> new ReentrantLock());
            lock.lockInterruptibly();
            try {
                e = robots.get(origin);
                if (e == null || e.expires() < System.currentTimeMillis()) {
                    e = fetchRobots(origin);
                    robots.put(origin, e);
                }
            } finally {
                lock.unlock();
            }
        }
        String path = (u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath())
                + (u.getRawQuery() == null ? "" : "?" + u.getRawQuery());
        return e.rules().allows(path);
    }

    private RobotsEntry fetchRobots(String origin) throws InterruptedException {
        long now = System.currentTimeMillis();
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(origin + "/robots.txt")).GET()
                    .header("User-Agent", UA).header("Accept", "text/plain, */*;q=0.5").timeout(Duration.ofSeconds(10)).build();
            HttpResponse<String> r = within(robotsClient.sendAsync(req, HttpResponse.BodyHandlers.ofString()), 20, origin + "/robots.txt");
            int s = r.statusCode();
            if (s >= 200 && s < 300) {
                String body = r.body() == null ? "" : r.body();
                if (body.length() > 512_000) body = body.substring(0, 512_000); // RFC 9309: parse at least 500 KiB
                return new RobotsEntry(RobotsTxt.parse(body, PRODUCT), now + ROBOTS_TTL_MS);
            }
            // 4xx (no robots.txt, or too many redirects): no restrictions.
            if (s < 500) return new RobotsEntry(RobotsTxt.ALLOW_ALL, now + ROBOTS_TTL_MS);
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
            // unreachable: same as 5xx below
        }
        return new RobotsEntry(RobotsTxt.DISALLOW_ALL, now + ROBOTS_RETRY_MS);
    }

    /**
     * Boards the user chose to read even though their robots.txt asks tools not to: URL prefixes, one per line, in the
     * file named by myjobview.robots-exceptions (lines starting with # are comments). It is the user's own file, in
     * data/, which is never committed; without it every site's robots.txt is followed. Read again when it changes.
     */
    private final Path robotsExceptionsFile;
    private record Exceptions(long modified, List<String> prefixes) {}
    private volatile Exceptions exceptions = new Exceptions(Long.MIN_VALUE, List.of());

    private boolean robotsExempt(URI u) {
        if (robotsExceptionsFile == null) return false;
        long modified;
        try {
            modified = Files.getLastModifiedTime(robotsExceptionsFile).toMillis();
        } catch (IOException e) {
            modified = -1; // no file: no exceptions
        }
        Exceptions ex = exceptions;
        if (ex.modified() != modified) {
            List<String> lines = List.of();
            if (modified >= 0) {
                try {
                    lines = Files.readAllLines(robotsExceptionsFile);
                } catch (IOException e) {
                    log.warn("Could not read {}: {}", robotsExceptionsFile, e.toString());
                }
            }
            ex = new Exceptions(modified, exceptionPrefixes(lines));
            exceptions = ex;
            if (!ex.prefixes().isEmpty()) log.info("Not asking robots.txt for these boards ({}): {}", robotsExceptionsFile, ex.prefixes());
        }
        return underAny(u, ex.prefixes());
    }

    /** The URL prefixes in an exceptions file, skipping blank lines and # comments. */
    static List<String> exceptionPrefixes(List<String> lines) {
        List<String> out = new ArrayList<>();
        for (String line : lines) {
            String s = line.strip();
            if (s.isEmpty() || s.startsWith("#")) continue;
            try {
                URI u = URI.create(s);
                if (u.getScheme() == null || u.getHost() == null) throw new IllegalArgumentException("not a full URL");
                out.add(prefixKey(u));
            } catch (IllegalArgumentException e) {
                log.warn("Ignoring robots.txt exception \"{}\": {}", s, e.getMessage());
            }
        }
        return List.copyOf(out);
    }

    /** scheme://host[:port]/path with scheme and host lowercased; the query is left out. */
    private static String prefixKey(URI u) {
        String path = u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath();
        return u.getScheme().toLowerCase(Locale.ROOT) + "://" + u.getRawAuthority().toLowerCase(Locale.ROOT) + path;
    }

    /** Whether u is under one of the prefixes. A prefix ends at a path segment: /ABC covers /ABC/x but not /ABCD. */
    static boolean underAny(URI u, List<String> prefixes) {
        if (prefixes.isEmpty() || u.getScheme() == null || u.getRawAuthority() == null) return false;
        String k = prefixKey(u);
        for (String p : prefixes) {
            if (k.equals(p) || k.startsWith(p.endsWith("/") ? p : p + "/")) return true;
        }
        return false;
    }

    /** Waits for a whole response (body included) for at most sec seconds. */
    private static <T> HttpResponse<T> within(CompletableFuture<HttpResponse<T>> f, int sec, String url) throws IOException, InterruptedException {
        try {
            return f.get(sec, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            f.cancel(true);
            throw new HttpTimeoutException("no complete response within " + sec + "s from " + url);
        } catch (InterruptedException e) {
            f.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException io) throw io;
            throw new IOException(e.getCause());
        }
    }

    /**
     * Sends req and follows up to five redirects, checking each new URL against its site's robots.txt before fetching
     * it (RobotsDisallowed if it may not be). Like the JDK's own redirect handling, https never goes on to http, and
     * 301/302/303 after a POST continue as a GET. All hops together get at most sec seconds.
     */
    private <T> HttpResponse<T> exchange(HttpRequest req, HttpResponse.BodyHandler<T> handler, int sec, String url)
            throws IOException, InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(sec);
        for (int hop = 0; ; hop++) {
            int left = (int) Math.max(1, TimeUnit.NANOSECONDS.toSeconds(deadline - System.nanoTime()));
            HttpResponse<T> r = within(client.sendAsync(req, handler), left, url);
            int s = r.statusCode();
            if (s != 301 && s != 302 && s != 303 && s != 307 && s != 308) return r;
            if (hop == MAX_REDIRECTS) throw new IOException("too many redirects from " + url);
            String loc = r.headers().firstValue("Location").orElse("").strip();
            if (loc.isEmpty()) return r;
            URI next;
            try {
                next = req.uri().resolve(loc);
            } catch (IllegalArgumentException e) {
                return r;
            }
            String scheme = next.getScheme() == null ? "" : next.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("https") && !(scheme.equals("http") && req.uri().getScheme().equalsIgnoreCase("http"))) return r;
            checkRobots(next.toString());
            boolean sameMethod = s == 307 || s == 308 || req.method().equals("GET") || req.method().equals("HEAD");
            HttpRequest.Builder nb = HttpRequest.newBuilder(req, (k, v) -> sameMethod || !k.equalsIgnoreCase("Content-Type")).uri(next);
            if (!sameMethod) nb.GET();
            req = nb.build();
        }
    }

    public Resp get(String url) throws IOException, InterruptedException {
        return send(HttpRequest.newBuilder(URI.create(url)).GET(), url);
    }

    /** One attempt, short timeout, no retries: for probing guessed domains, most of which don't exist. */
    public Resp getQuick(String url) throws IOException, InterruptedException {
        checkRobots(url);
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).GET()
                .header("User-Agent", UA).header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
                .timeout(Duration.ofSeconds(8)).build();
        HttpResponse<String> r = exchange(req, HttpResponse.BodyHandlers.ofString(), 15, url);
        return new Resp(r.statusCode(), r.body(), r.uri());
    }

    /** A binary file (a posting published as a PDF), at most maxBytes. */
    public byte[] getBytes(String url, int maxBytes) throws IOException, InterruptedException {
        checkRobots(url);
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).GET().header("User-Agent", UA).timeout(Duration.ofSeconds(30)).build();
        HttpResponse<byte[]> r = exchange(req, HttpResponse.BodyHandlers.ofByteArray(), DEADLINE_SEC, url);
        if (r.statusCode() < 200 || r.statusCode() >= 300) throw new IOException("HTTP " + r.statusCode() + " for " + url);
        byte[] b = r.body();
        return b.length > maxBytes ? new byte[0] : b;
    }

    public Resp postJson(String url, String json) throws IOException, InterruptedException {
        return send(HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)), url);
    }

    public JsonNode getJson(String url) throws IOException, InterruptedException {
        Resp r = get(url);
        if (!r.ok()) throw new IOException("HTTP " + r.status() + " for " + url);
        return mapper.readTree(r.body());
    }

    public JsonNode postJsonForJson(String url, String json) throws IOException, InterruptedException {
        Resp r = postJson(url, json);
        if (!r.ok()) throw new IOException("HTTP " + r.status() + " for " + url);
        return mapper.readTree(r.body());
    }

    public ObjectMapper mapper() { return mapper; }

    private Resp send(HttpRequest.Builder b, String url) throws IOException, InterruptedException {
        checkRobots(url);
        String host = URI.create(url).getHost();
        Semaphore sem = hostLimits.computeIfAbsent(host == null ? "" : host, h -> new Semaphore(STRICT_HOSTS.getOrDefault(h, PER_HOST)));
        HttpRequest req = b.header("User-Agent", UA)
                .header("Accept", "application/json, text/html;q=0.9, */*;q=0.8")
                .timeout(Duration.ofSeconds(25)).build();
        String hostKey = host == null ? "" : host;
        Long until = blockedUntil.get(hostKey);
        if (until != null && until > System.currentTimeMillis()) {
            throw new IOException("HTTP 429 (" + hostKey + " is rate-limiting us; pausing requests to it for a few minutes)");
        }
        IOException last = null;
        boolean rateLimited = false;
        int timeouts = 0;
        for (int attempt = 0; attempt < 5; attempt++) {
            long wait = 0;
            sem.acquire();
            Long gap = MIN_GAP_MS.get(hostKey);
            if (gap != null) { // holding the host's only permit, so this spacing is exact
                long waitMs = nextAllowed.getOrDefault(hostKey, 0L) - System.currentTimeMillis();
                if (waitMs > 0) Thread.sleep(waitMs);
                nextAllowed.put(hostKey, System.currentTimeMillis() + gap);
            }
            try {
                HttpResponse<String> r = exchange(req, HttpResponse.BodyHandlers.ofString(), DEADLINE_SEC, url);
                if (r.statusCode() == 429 || r.statusCode() >= 500) {
                    last = new IOException("HTTP " + r.statusCode());
                    rateLimited = r.statusCode() == 429;
                    wait = r.headers().firstValue("Retry-After").map(v -> {
                        try { return Math.min(30, Long.parseLong(v.trim())) * 1000L; } catch (NumberFormatException e) { return 0L; }
                    }).orElse(0L);
                } else {
                    blockedUntil.remove(hostKey);
                    return new Resp(r.statusCode(), r.body(), r.uri());
                }
            } catch (RobotsDisallowed e) { // a redirect into a part of a site we may not read: retrying won't change that
                throw e;
            } catch (IOException e) {
                last = e;
                // A server too slow to answer within the deadline twice won't do better on a third try.
                if (e instanceof HttpTimeoutException && ++timeouts >= 2) throw e;
            } finally {
                sem.release();
            }
            if (attempt < 4) Thread.sleep(Math.max(wait, 1500L << attempt)); // 1.5s, 3s, 6s, 12s
        }
        // Still 429 after all retries: stop hammering this host for a while (fail fast instead of waiting 20s+ per call).
        if (rateLimited) blockedUntil.put(hostKey, System.currentTimeMillis() + 10 * 60_000L);
        throw last;
    }
}
