package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** https://developers.greenhouse.io/job-board.html */
@Component
public class GreenhouseClient implements AtsClient {
    private static final String API = "https://boards-api.greenhouse.io/v1/boards/";
    private final Http http;

    public GreenhouseClient(Http http) { this.http = http; }

    @Override public String id() { return "greenhouse"; }
    @Override public boolean probeable() { return true; }
    @Override public String boardUrl(String slug) { return "https://job-boards.greenhouse.io/" + slug; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        JsonNode root = http.getJson(API + slug + "/jobs?content=true");
        List<JobPosting> out = new ArrayList<>();
        for (JsonNode j : root.path("jobs")) {
            String loc = j.path("location").path("name").asText("");
            // Multi-office postings often list every office in "offices"; fold them in so location filtering sees them.
            StringBuilder offices = new StringBuilder();
            for (JsonNode o : j.path("offices")) {
                String n = o.path("location").asText(o.path("name").asText(""));
                if (!n.isBlank() && !loc.contains(n)) offices.append("; ").append(n);
            }
            String posted = Text.txt(j, "first_published");
            if (posted == null) posted = Text.txt(j, "updated_at");
            out.add(new JobPosting(j.path("id").asText(), j.path("title").asText(), loc + offices,
                    j.path("absolute_url").asText(), Text.htmlToText(j.path("content").asText("")), posted,
                    loc.toLowerCase().contains("remote")));
        }
        return out;
    }

    @Override
    public Optional<String> probe(String slug) throws Exception {
        Http.Resp r = http.get(API + slug);
        if (!r.ok()) return Optional.empty();
        return Optional.of(http.mapper().readTree(r.body()).path("name").asText(""));
    }
}
