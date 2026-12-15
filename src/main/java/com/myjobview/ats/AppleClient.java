package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * jobs.apple.com renders search results server-side with the data embedded as
 * window.__staticRouterHydrationData = JSON.parse("..."). Slug = Apple location id, e.g. "vancouver-VAN".
 */
@Component
public class AppleClient implements AtsClient {
    private static final Pattern HYDRATION = Pattern.compile("window\\.__staticRouterHydrationData\\s*=\\s*JSON\\.parse\\(\"(.*?)\"\\);", Pattern.DOTALL);
    private final Http http;

    public AppleClient(Http http) { this.http = http; }

    @Override public String id() { return "apple"; }
    @Override public String boardUrl(String slug) { return "https://jobs.apple.com/en-ca/search?location=" + slug; }

    private JsonNode hydration(String url) throws Exception {
        Http.Resp r = http.get(url);
        if (!r.ok()) throw new java.io.IOException("HTTP " + r.status() + " for " + url);
        Matcher m = HYDRATION.matcher(r.body());
        if (!m.find()) throw new java.io.IOException("Apple page format changed: no hydration data at " + url);
        // The payload is a JS string literal; JSON string escaping is compatible.
        String json = http.mapper().readValue("\"" + m.group(1) + "\"", String.class);
        return http.mapper().readTree(json).path("loaderData");
    }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        List<JobPosting> out = new ArrayList<>();
        int total = Integer.MAX_VALUE;
        for (int page = 1; out.size() < total && page <= 30; page++) {
            JsonNode search = hydration("https://jobs.apple.com/en-ca/search?location=" + slug + "&page=" + page).path("search");
            total = search.path("totalRecords").asInt(0);
            JsonNode results = search.path("searchResults");
            if (results.isEmpty()) break;
            for (JsonNode j : results) {
                List<String> locs = new ArrayList<>();
                for (JsonNode l : j.path("locations")) {
                    String city = l.path("city").asText(""), name = l.path("name").asText("");
                    String country = l.path("countryName").asText("");
                    locs.add(String.join(", ", city.isBlank() ? name : city, l.path("stateProvince").asText(""), country).replaceAll("(, )+", ", "));
                }
                String pid = j.path("positionId").asText();
                out.add(new JobPosting(pid, j.path("postingTitle").asText(), String.join("; ", locs),
                        "https://jobs.apple.com/en-ca/details/" + pid + "/" + j.path("transformedPostingTitle").asText(""),
                        null, j.path("postDateInGMT").asText(null), j.path("homeOffice").asBoolean(false)));
            }
        }
        return out;
    }

    @Override
    public JobPosting withDescription(String slug, JobPosting p) throws Exception {
        JsonNode d = hydration(p.url()).path("jobDetails").path("jobsData");
        StringBuilder sb = new StringBuilder();
        sb.append(d.path("jobSummary").asText("")).append("\n\n");
        sb.append("Description\n").append(d.path("description").asText("")).append("\n\n");
        sb.append("Responsibilities\n").append(d.path("responsibilities").asText("")).append("\n\n");
        sb.append("Minimum Qualifications\n").append(d.path("minimumQualifications").asText("")).append("\n\n");
        sb.append("Preferred Qualifications\n").append(d.path("preferredQualifications").asText(""));
        return p.withDescription(sb.toString().strip());
    }
}
