package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Rippling ATS public board API. Used by D-Wave and many startups. */
@Component
public class RipplingClient implements AtsClient {
    private static final String API = "https://api.rippling.com/platform/api/ats/v1/board/";
    private final Http http;

    public RipplingClient(Http http) { this.http = http; }

    @Override public String id() { return "rippling"; }
    @Override public boolean probeable() { return true; }
    @Override public String boardUrl(String slug) { return "https://ats.rippling.com/" + slug + "/jobs"; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        List<JobPosting> out = new ArrayList<>();
        for (JsonNode j : http.getJson(API + slug + "/jobs")) {
            String loc = j.path("workLocation").path("label").asText("");
            out.add(new JobPosting(j.path("uuid").asText(), j.path("name").asText(), loc, j.path("url").asText(),
                    null, null, loc.toLowerCase().contains("remote")));
        }
        return out;
    }

    @Override
    public JobPosting withDescription(String slug, JobPosting p) throws Exception {
        JsonNode d = http.getJson(API + slug + "/jobs/" + p.externalId());
        JsonNode desc = d.path("description");
        String text = Text.htmlToText(desc.path("role").asText("")) + "\n\n" + Text.htmlToText(desc.path("company").asText(""));
        StringBuilder locs = new StringBuilder();
        for (JsonNode l : d.path("workLocations")) locs.append(locs.isEmpty() ? "" : "; ").append(l.asText());
        return new JobPosting(p.externalId(), p.title(), locs.isEmpty() ? p.location() : locs.toString(), p.url(),
                text.strip(), Text.txt(d, "createdOn"), p.remote());
    }

    @Override
    public Optional<String> probe(String slug) throws Exception {
        Http.Resp r = http.get(API + slug + "/jobs");
        if (!r.ok() || !r.body().trim().startsWith("[")) return Optional.empty();
        return Optional.of("");
    }
}
