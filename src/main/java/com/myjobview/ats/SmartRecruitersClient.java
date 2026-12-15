package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** https://developers.smartrecruiters.com/docs/posting-api */
@Component
public class SmartRecruitersClient implements AtsClient {
    private static final String API = "https://api.smartrecruiters.com/v1/companies/";
    private final Http http;

    public SmartRecruitersClient(Http http) { this.http = http; }

    @Override public String id() { return "smartrecruiters"; }
    @Override public boolean probeable() { return true; }
    @Override public String boardUrl(String slug) { return "https://jobs.smartrecruiters.com/" + slug; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        List<JobPosting> out = new ArrayList<>();
        int offset = 0, total;
        do {
            JsonNode root = http.getJson(API + slug + "/postings?limit=100&offset=" + offset);
            total = root.path("totalFound").asInt(0);
            for (JsonNode j : root.path("content")) {
                JsonNode l = j.path("location");
                String loc = l.path("fullLocation").asText("");
                if (loc.isBlank()) loc = String.join(", ", l.path("city").asText(""), l.path("region").asText(""), l.path("country").asText(""));
                boolean remote = l.path("remote").asBoolean(false);
                if (remote) loc += " (Remote)";
                out.add(new JobPosting(j.path("id").asText(), j.path("name").asText(), loc,
                        "https://jobs.smartrecruiters.com/" + slug + "/" + j.path("id").asText(),
                        null, Text.txt(j, "releasedDate"), remote));
            }
            offset += 100;
        } while (offset < total && offset < 3000);
        return out;
    }

    @Override
    public JobPosting withDescription(String slug, JobPosting p) throws Exception {
        JsonNode s = http.getJson(API + slug + "/postings/" + p.externalId()).path("jobAd").path("sections");
        StringBuilder sb = new StringBuilder();
        for (String k : new String[]{"jobDescription", "qualifications", "additionalInformation"}) {
            JsonNode sec = s.path(k);
            sb.append(sec.path("title").asText("")).append("\n").append(Text.htmlToText(sec.path("text").asText(""))).append("\n\n");
        }
        return p.withDescription(sb.toString().strip());
    }

    @Override
    public Optional<String> probe(String slug) throws Exception {
        // SmartRecruiters answers 200 for any slug, so only a board with postings counts as found.
        Http.Resp r = http.get(API + slug + "/postings?limit=1");
        if (!r.ok()) return Optional.empty();
        JsonNode root = http.mapper().readTree(r.body());
        if (root.path("totalFound").asInt(0) == 0) return Optional.empty();
        JsonNode first = root.path("content").path(0).path("company");
        return Optional.of(first.path("name").asText(""));
    }
}
