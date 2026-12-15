package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** https://developers.ashbyhq.com/docs/public-job-posting-api */
@Component
public class AshbyClient implements AtsClient {
    private static final String API = "https://api.ashbyhq.com/posting-api/job-board/";
    private final Http http;

    public AshbyClient(Http http) { this.http = http; }

    @Override public String id() { return "ashby"; }
    @Override public boolean probeable() { return true; }
    @Override public String boardUrl(String slug) { return "https://jobs.ashbyhq.com/" + slug; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        JsonNode root = http.getJson(API + slug);
        List<JobPosting> out = new ArrayList<>();
        for (JsonNode j : root.path("jobs")) {
            if (j.has("isListed") && !j.path("isListed").asBoolean(true)) continue;
            StringBuilder loc = new StringBuilder(j.path("location").asText(""));
            for (JsonNode s : j.path("secondaryLocations")) {
                loc.append("; ").append(s.path("location").asText(""));
            }
            String desc = j.path("descriptionPlain").asText("");
            if (desc.isBlank()) desc = Text.htmlToText(j.path("descriptionHtml").asText(""));
            boolean remote = j.path("isRemote").asBoolean(false) || "Remote".equalsIgnoreCase(j.path("workplaceType").asText(""));
            out.add(new JobPosting(j.path("id").asText(), j.path("title").asText(), loc.toString(),
                    j.path("jobUrl").asText(), desc, Text.txt(j, "publishedAt"), remote));
        }
        return out;
    }

    @Override
    public Optional<String> probe(String slug) throws Exception {
        Http.Resp r = http.get(API + slug);
        if (!r.ok() || !r.body().contains("\"jobs\"")) return Optional.empty();
        return Optional.of("");
    }
}
