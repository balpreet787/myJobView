package com.myjobview.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

/**
 * Shared HTTP helper. Limits concurrent requests per host so we stay polite to each job board,
 * and retries transient failures (429 / 5xx / timeouts) with backoff.
 */
@Component
public class Http {
    private static final String UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36";
    private static final int PER_HOST = 6;
    /** Hosts that rate-limit hard (HTTP 429) get fewer parallel requests. */
    private static final Map<String, Integer> STRICT_HOSTS = Map.of("wearebctech.com", 2, 
            "apply.workable.com", 1, "apply.careers.microsoft.com", 2, "www.google.com", 2, "jobs.apple.com", 3);
    /** Minimum gap between requests to hosts with tight per-minute limits (ms). */
    private static final Map<String, Long> MIN_GAP_MS = Map.of("apply.workable.com", 4000L);
    private final Map<String, Long> nextAllowed = new ConcurrentHashMap<>();

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .sslContext(sslContext())
            .build();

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

    public Resp get(String url) throws IOException, InterruptedException {
        return send(HttpRequest.newBuilder(URI.create(url)).GET(), url);
    }

    /** One attempt, short timeout, no retries: for probing guessed domains, most of which don't exist. */
    public Resp getQuick(String url) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).GET()
                .header("User-Agent", UA).header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
                .timeout(Duration.ofSeconds(8)).build();
        HttpResponse<String> r = client.send(req, HttpResponse.BodyHandlers.ofString());
        return new Resp(r.statusCode(), r.body(), r.uri());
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
                HttpResponse<String> r = client.send(req, HttpResponse.BodyHandlers.ofString());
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
            } catch (IOException e) {
                last = e;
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
