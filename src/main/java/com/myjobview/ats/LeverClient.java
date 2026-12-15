package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** https://github.com/lever/postings-api */
@Component
public class LeverClient implements AtsClient {
    private static final String API = "https://api.lever.co/v0/postings/";
    private final Http http;

    public LeverClient(Http http) { this.http = http; }

    @Override public String id() { return "lever"; }
    @Override public boolean probeable() { return true; }
    @Override public String boardUrl(String slug) { return "https://jobs.lever.co/" + slug; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        JsonNode root = http.getJson(API + slug + "?mode=json");
        List<JobPosting> out = new ArrayList<>();
        for (JsonNode j : root) {
            JsonNode cat = j.path("categories");
            StringBuilder loc = new StringBuilder(cat.path("location").asText(""));
            for (JsonNode l : cat.path("allLocations")) {
                if (!loc.toString().contains(l.asText())) loc.append("; ").append(l.asText());
            }
            StringBuilder desc = new StringBuilder(j.path("descriptionPlain").asText(""));
            for (JsonNode list : j.path("lists")) {
                desc.append("\n\n").append(list.path("text").asText("")).append("\n")
                        .append(Text.htmlToText(list.path("content").asText("")));
            }
            desc.append("\n\n").append(j.path("additionalPlain").asText(""));
            String wt = j.path("workplaceType").asText("");
            out.add(new JobPosting(j.path("id").asText(), j.path("text").asText(), loc.toString(),
                    j.path("hostedUrl").asText(), desc.toString().strip(), Text.epochMs(j.path("createdAt").asLong()),
                    "remote".equalsIgnoreCase(wt)));
        }
        return out;
    }

    @Override
    public Optional<String> probe(String slug) throws Exception {
        Http.Resp r = http.get(API + slug + "?mode=json&limit=1");
        if (!r.ok() || !r.body().trim().startsWith("[")) return Optional.empty();
        return Optional.of("");
    }
}
