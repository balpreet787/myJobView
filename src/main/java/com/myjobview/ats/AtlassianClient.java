package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** atlassian.com publishes all listings as one JSON file. Slug is ignored. */
@Component
public class AtlassianClient implements AtsClient {
    private final Http http;

    public AtlassianClient(Http http) { this.http = http; }

    @Override public String id() { return "atlassian"; }
    @Override public String boardUrl(String slug) { return "https://www.atlassian.com/company/careers/all-jobs"; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        List<JobPosting> out = new ArrayList<>();
        for (JsonNode j : http.getJson("https://www.atlassian.com/endpoint/careers/listings")) {
            List<String> locs = new ArrayList<>();
            for (JsonNode l : j.path("locations")) locs.add(l.asText());
            String loc = String.join("; ", locs);
            String desc = Text.htmlToText(j.path("overview").asText("")) + "\n\n" + Text.htmlToText(j.path("responsibilities").asText(""))
                    + "\n\n" + Text.htmlToText(j.path("qualifications").asText(""));
            out.add(new JobPosting(j.path("id").asText(), j.path("title").asText(), loc,
                    "https://www.atlassian.com/company/careers/details/" + j.path("id").asText(), desc.strip(),
                    j.path("portalJobPost").path("updatedDate").asText(null), loc.toLowerCase().contains("remote")));
        }
        return out;
    }
}
