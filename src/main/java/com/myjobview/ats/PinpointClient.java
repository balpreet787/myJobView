package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Pinpoint ATS: {slug}.pinpointhq.com/postings.json. Used by Article. */
@Component
public class PinpointClient implements AtsClient {
    private final Http http;

    public PinpointClient(Http http) { this.http = http; }

    @Override public String id() { return "pinpoint"; }
    @Override public boolean probeable() { return true; }
    @Override public String boardUrl(String slug) { return "https://" + slug + ".pinpointhq.com"; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        List<JobPosting> out = new ArrayList<>();
        for (JsonNode j : http.getJson(boardUrl(slug) + "/postings.json").path("data")) {
            JsonNode l = j.path("location");
            String loc = String.join(", ", l.path("city").asText(l.path("name").asText("")), l.path("province").asText(""));
            boolean remote = "remote".equalsIgnoreCase(j.path("workplace_type").asText(""));
            if (remote) loc += " (Remote)";
            String desc = Text.htmlToText(j.path("description").asText(""))
                    + "\n\n" + j.path("key_responsibilities_header").asText("Responsibilities") + "\n" + Text.htmlToText(j.path("key_responsibilities").asText(""))
                    + "\n\n" + j.path("skills_knowledge_expertise_header").asText("Requirements") + "\n" + Text.htmlToText(j.path("skills_knowledge_expertise").asText(""));
            out.add(new JobPosting(j.path("id").asText(), j.path("title").asText(), loc, j.path("url").asText(),
                    desc.strip(), null, remote));
        }
        return out;
    }

    @Override
    public Optional<String> probe(String slug) throws Exception {
        try {
            Http.Resp r = http.get(boardUrl(slug) + "/postings.json");
            if (!r.ok() || !r.body().contains("\"data\"")) return Optional.empty();
            return Optional.of("");
        } catch (java.io.IOException e) {
            return Optional.empty();
        }
    }
}
