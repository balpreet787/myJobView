package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Response;
import com.myjobview.core.BrowserPool;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Dayforce job boards (jobs.dayforcehcm.com/en-US/{namespace}/{board}). The board loads its postings from its own
 * search API after the page runs, so it is read by opening the public page in the headless browser and taking the
 * job list that page receives. Slug is "namespace" or "namespace|BOARD" (default CANDIDATEPORTAL).
 * Used by Kardium, Redlen, LTSA.
 */
@Component
public class DayforceClient implements AtsClient {
    private final BrowserPool browser;
    private final com.myjobview.core.Http http;
    private final ObjectMapper mapper = new ObjectMapper();

    public DayforceClient(BrowserPool browser, com.myjobview.core.Http http) {
        this.browser = browser;
        this.http = http;
    }

    @Override public String id() { return "dayforce"; }

    @Override
    public String boardUrl(String slug) {
        String[] p = slug.split("\\|");
        return "https://jobs.dayforcehcm.com/en-US/" + p[0] + "/" + (p.length > 1 ? p[1] : "CANDIDATEPORTAL");
    }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        String board = boardUrl(slug);
        http.checkRobots(board);
        String body = browser.run(ctx -> {
            Page page = ctx.newPage();
            Response r = page.waitForResponse(res -> res.url().contains("/jobposting/search") && res.status() == 200,
                    new Page.WaitForResponseOptions().setTimeout(30_000), () -> page.navigate(board));
            return r.text();
        }, 60);
        JsonNode d = mapper.readTree(body);
        List<JobPosting> out = new ArrayList<>();
        for (JsonNode j : d.path("jobPostings")) {
            List<String> locs = new ArrayList<>();
            for (JsonNode l : j.path("postingLocations")) {
                String city = l.path("cityName").asText(""), st = l.path("stateCode").asText(""), cc = l.path("isoCountryCode").asText("");
                locs.add(String.join(", ", List.of(city, st, cc).stream().filter(x -> !x.isBlank()).toList()));
            }
            boolean remote = j.path("hasVirtualLocation").asBoolean(false);
            String loc = String.join("; ", locs) + (remote ? " (Remote)" : "");
            String id = j.path("jobPostingId").asText();
            out.add(new JobPosting(id, j.path("jobTitle").asText("").strip(), loc, board + "/jobs/" + id,
                    Text.htmlToText(j.path("jobDescription").asText("").replace("\n", "<br>")),
                    Text.normalizeDate(j.path("postingStartTimestampUTC").asText(null)), remote));
        }
        return out;
    }
}
