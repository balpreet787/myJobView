package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Component
public class WorkableClient implements AtsClient {
    private static final String API = "https://apply.workable.com/api/v1/widget/accounts/";
    private final Http http;

    public WorkableClient(Http http) { this.http = http; }

    @Override public String id() { return "workable"; }
    /**
     * Not used for slug guessing: Workable rate-limits after ~6 rapid requests and then blocks this client for a
     * long time, which made the real Workable boards fail. Boards linked from a company's careers page are still found.
     */
    @Override public boolean probeable() { return false; }
    @Override public String boardUrl(String slug) { return "https://apply.workable.com/" + slug; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        JsonNode root = http.getJson(API + slug + "?details=true");
        List<JobPosting> out = new ArrayList<>();
        for (JsonNode j : root.path("jobs")) {
            StringBuilder loc = new StringBuilder(String.join(", ", j.path("city").asText(""), j.path("state").asText(""), j.path("country").asText("")));
            for (JsonNode l : j.path("locations")) {
                loc.append("; ").append(String.join(", ", l.path("city").asText(""), l.path("region").asText(""), l.path("country").asText("")));
            }
            boolean remote = j.path("telecommuting").asBoolean(false);
            if (remote) loc.append(" (Remote)");
            out.add(new JobPosting(j.path("shortcode").asText(), j.path("title").asText(), loc.toString(),
                    j.path("url").asText(j.path("shortlink").asText()), Text.htmlToText(j.path("description").asText("")),
                    Text.txt(j, "published_on"), remote));
        }
        return out;
    }

    @Override
    public Optional<String> probe(String slug) throws Exception {
        Http.Resp r = http.get(API + slug);
        if (!r.ok() || !r.body().contains("\"jobs\"")) return Optional.empty();
        return Optional.of(http.mapper().readTree(r.body()).path("name").asText(""));
    }
}
