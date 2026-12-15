package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** Breezy HR: {slug}.breezy.hr/json lists postings; descriptions come from each posting page. */
@Component
public class BreezyClient implements AtsClient {
    private final Http http;

    public BreezyClient(Http http) { this.http = http; }

    @Override public String id() { return "breezy"; }
    @Override public String boardUrl(String slug) { return "https://" + slug + ".breezy.hr"; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        Http.Resp r = http.get(boardUrl(slug) + "/json");
        if (!r.ok() || !r.body().trim().startsWith("[")) throw new java.io.IOException("HTTP " + r.status() + " for " + boardUrl(slug));
        List<JobPosting> out = new ArrayList<>();
        for (JsonNode j : http.mapper().readTree(r.body())) {
            List<String> locs = new ArrayList<>();
            boolean remote = false;
            JsonNode all = j.path("locations").isArray() && !j.path("locations").isEmpty() ? j.path("locations") : null;
            for (JsonNode l : all == null ? List.of(j.path("location")) : (Iterable<JsonNode>) all::elements) {
                String name = l.path("name").asText("");
                if (name.isBlank()) name = String.join(", ", l.path("city").asText(""), l.path("state").path("name").asText(""), l.path("country").path("name").asText("")).replaceAll("^(, )+|(, )+$", "");
                if (l.path("is_remote").asBoolean(false)) { remote = true; name += " (Remote)"; }
                if (!name.isBlank()) locs.add(name);
            }
            out.add(new JobPosting(j.path("id").asText(), j.path("name").asText(), String.join("; ", locs),
                    j.path("url").asText(), null, Text.normalizeDate(j.path("published_date").asText(null)), remote));
        }
        return out;
    }

    @Override
    public JobPosting withDescription(String slug, JobPosting p) throws Exception {
        Element d = Jsoup.parse(http.get(p.url()).body(), p.url()).selectFirst(".description");
        return p.withDescription(d == null ? "" : Text.htmlToText(d.html()));
    }
}
