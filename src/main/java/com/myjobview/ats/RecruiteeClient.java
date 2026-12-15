package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Component
public class RecruiteeClient implements AtsClient {
    private final Http http;

    public RecruiteeClient(Http http) { this.http = http; }

    @Override public String id() { return "recruitee"; }
    @Override public boolean probeable() { return true; }
    @Override public String boardUrl(String slug) { return "https://" + slug + ".recruitee.com"; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        JsonNode root = http.getJson("https://" + slug + ".recruitee.com/api/offers/");
        List<JobPosting> out = new ArrayList<>();
        for (JsonNode j : root.path("offers")) {
            if (!"published".equalsIgnoreCase(j.path("status").asText("published"))) continue;
            String loc = j.path("location").asText("");
            if (loc.isBlank()) loc = j.path("city").asText("") + ", " + j.path("country").asText("");
            boolean remote = j.path("remote").asBoolean(false);
            if (remote) loc += " (Remote)";
            String desc = Text.htmlToText(j.path("description").asText("")) + "\n\nRequirements\n" + Text.htmlToText(j.path("requirements").asText(""));
            out.add(new JobPosting(j.path("id").asText(), j.path("title").asText(), loc,
                    j.path("careers_url").asText(), desc, Text.txt(j, "published_at"), remote));
        }
        return out;
    }

    @Override
    public Optional<String> probe(String slug) throws Exception {
        try {
            Http.Resp r = http.get("https://" + slug + ".recruitee.com/api/offers/");
            if (!r.ok() || !r.body().contains("\"offers\"")) return Optional.empty();
            return Optional.of("");
        } catch (java.io.IOException e) {
            return Optional.empty(); // unknown subdomain
        }
    }
}
