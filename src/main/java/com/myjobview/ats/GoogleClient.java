package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Google Careers renders results server-side inside AF_initDataCallback({key: 'ds:1', ... data: [...]}).
 * Each job is a positional array: 0 id, 1 title, 3 responsibilities, 4 qualifications, 9 locations, 10 about, 12 [postedEpochSec].
 * Slug = location to search, e.g. "Canada".
 */
@Component
public class GoogleClient implements AtsClient {
    private static final String BASE = "https://www.google.com/about/careers/applications/jobs/results/";
    private static final Pattern DATA = Pattern.compile("AF_initDataCallback\\(\\{key: 'ds:1', hash: '[^']*', data:(.*?), sideChannel: \\{\\}\\}\\);</script>", Pattern.DOTALL);
    private final Http http;

    public GoogleClient(Http http) { this.http = http; }

    @Override public String id() { return "google"; }
    @Override public String boardUrl(String slug) { return BASE + "?location=" + URLEncoder.encode(slug, StandardCharsets.UTF_8); }

    /**
     * Google's robots.txt lets tools read a results page but not "page=" (any page, even the first), so instead of
     * paging we run a few narrow searches and read the first 20 results of each: early and mid career, and the
     * newest software and developer roles. Canada has about 50 postings in all; these cover the software ones.
     */
    private static final List<String> SEARCHES = List.of("&target_level=EARLY&sort_by=date", "&target_level=MID&sort_by=date",
            "&q=software&sort_by=date", "&q=developer&sort_by=date", "&sort_by=date");

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        java.util.Map<String, JobPosting> byId = new java.util.LinkedHashMap<>();
        for (String search : SEARCHES) {
            String url = boardUrl(slug) + search;
            Http.Resp r = http.get(url);
            if (!r.ok()) throw new java.io.IOException("HTTP " + r.status() + " for " + url);
            Matcher m = DATA.matcher(r.body());
            if (!m.find()) throw new java.io.IOException("Google careers page format changed (no ds:1 data)");
            JsonNode jobs = http.mapper().readTree(m.group(1)).path(0);
            if (!jobs.isArray() || jobs.isEmpty()) continue;
            for (JsonNode j : jobs) {
                String id = j.path(0).asText(), title = j.path(1).asText();
                List<String> locs = new ArrayList<>();
                for (JsonNode l : j.path(9)) locs.add(l.path(0).asText());
                String desc = Text.htmlToText(j.path(10).path(1).asText("")) + "\n\nResponsibilities\n"
                        + Text.htmlToText(j.path(3).path(1).asText("")) + "\n\n"
                        + Text.htmlToText(j.path(4).path(1).asText(""));
                String loc = String.join("; ", locs);
                long posted = j.path(12).path(0).asLong(0);
                String slugTitle = title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
                byId.putIfAbsent(id, new JobPosting(id, title, loc, BASE + id + "-" + slugTitle, desc.strip(),
                        posted > 0 ? Text.epochMs(posted * 1000) : null, loc.toLowerCase(Locale.ROOT).contains("remote")));
            }
        }
        return new ArrayList<>(byId.values());
    }
}
