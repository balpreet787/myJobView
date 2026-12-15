package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** amazon.jobs has its own search JSON. Slug = location query, e.g. "Vancouver, British Columbia, Canada". */
@Component
public class AmazonClient implements AtsClient {
    private final Http http;

    public AmazonClient(Http http) { this.http = http; }

    @Override public String id() { return "amazon"; }
    @Override public String boardUrl(String slug) {
        return "https://www.amazon.jobs/en/search?loc_query=" + URLEncoder.encode(slug, StandardCharsets.UTF_8);
    }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        List<JobPosting> out = new ArrayList<>();
        String loc = URLEncoder.encode(slug, StandardCharsets.UTF_8);
        int offset = 0, hits;
        do {
            JsonNode root = http.getJson("https://www.amazon.jobs/en/search.json?base_query=&loc_query=" + loc
                    + "&country=CAN&result_limit=100&sort=recent&offset=" + offset);
            hits = root.path("hits").asInt(0);
            JsonNode jobs = root.path("jobs");
            if (jobs.isEmpty()) break;
            for (JsonNode j : jobs) {
                String desc = Text.htmlToText(j.path("description").asText(""))
                        + "\n\nBasic Qualifications\n" + Text.htmlToText(j.path("basic_qualifications").asText(""))
                        + "\n\nPreferred Qualifications\n" + Text.htmlToText(j.path("preferred_qualifications").asText(""));
                out.add(new JobPosting(j.path("id_icims").asText(j.path("id").asText()), j.path("title").asText(),
                        j.path("normalized_location").asText(j.path("location").asText("")),
                        "https://www.amazon.jobs" + j.path("job_path").asText(), desc,
                        Text.longDate(j.path("posted_date").asText(null)), false));
            }
            offset += 100;
        } while (offset < hits && offset < 2000);
        return out;
    }
}
