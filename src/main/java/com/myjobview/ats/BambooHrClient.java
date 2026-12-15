package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Component
public class BambooHrClient implements AtsClient {
    private final Http http;

    public BambooHrClient(Http http) { this.http = http; }

    @Override public String id() { return "bamboohr"; }
    @Override public boolean probeable() { return true; }
    @Override public String boardUrl(String slug) { return "https://" + slug + ".bamboohr.com/careers"; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        JsonNode root = http.getJson("https://" + slug + ".bamboohr.com/careers/list");
        List<JobPosting> out = new ArrayList<>();
        for (JsonNode j : root.path("result")) {
            JsonNode l = j.path("location");
            JsonNode al = j.path("atsLocation");
            String loc = String.join(", ", l.path("city").asText(""), l.path("state").asText(al.path("state").asText("")),
                    al.path("country").asText(""));
            boolean remote = j.path("isRemote").asBoolean(false) || "remote".equalsIgnoreCase(j.path("locationType").asText(""));
            if (remote) loc += " (Remote)";
            String id = j.path("id").asText();
            out.add(new JobPosting(id, j.path("jobOpeningName").asText(), loc,
                    "https://" + slug + ".bamboohr.com/careers/" + id, null, null, remote));
        }
        return out;
    }

    @Override
    public JobPosting withDescription(String slug, JobPosting p) throws Exception {
        JsonNode jo = http.getJson("https://" + slug + ".bamboohr.com/careers/" + p.externalId() + "/detail")
                .path("result").path("jobOpening");
        return new JobPosting(p.externalId(), p.title(), p.location(), p.url(),
                Text.htmlToText(jo.path("description").asText("")), Text.txt(jo, "datePosted"), p.remote());
    }

    @Override
    public Optional<String> probe(String slug) throws Exception {
        try {
            Http.Resp r = http.get("https://" + slug + ".bamboohr.com/careers/list");
            // Unknown accounts redirect to bamboohr.com's marketing site.
            if (!r.ok() || !r.finalUri().getHost().startsWith(slug + ".") || !r.body().trim().startsWith("{")) return Optional.empty();
            return Optional.of("");
        } catch (java.io.IOException e) {
            return Optional.empty();
        }
    }
}
