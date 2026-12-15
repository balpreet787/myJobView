package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Eightfold-powered career sites (Netflix, Microsoft, ...). Slug: "host|domain", e.g.
 * "explore.jobs.netflix.net|netflix.com" or "apply.careers.microsoft.com|microsoft.com".
 * Older sites expose /api/apply/v2; newer "PCSX" sites (Microsoft) expose /api/pcsx. We try v2 and fall back.
 * Searches location "Canada"; our own location filter narrows it to Vancouver / BC / remote.
 */
@Component
public class EightfoldClient implements AtsClient {
    private final Http http;

    public EightfoldClient(Http http) { this.http = http; }

    @Override public String id() { return "eightfold"; }

    @Override
    public String boardUrl(String slug) {
        return "https://" + slug.split("\\|")[0] + "/careers";
    }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        String[] p = slug.split("\\|");
        String host = p[0], domain = p[1];
        Http.Resp probe = http.get("https://" + host + "/api/apply/v2/jobs?domain=" + domain + "&location=Canada&start=0&num=1");
        boolean pcsx = !probe.ok() || probe.body().contains("Not authorized for PCSX");
        return pcsx ? listPcsx(host, domain) : listV2(host, domain);
    }

    private List<JobPosting> listV2(String host, String domain) throws Exception {
        List<JobPosting> out = new ArrayList<>();
        int start = 0, count;
        do {
            JsonNode root = http.getJson("https://" + host + "/api/apply/v2/jobs?domain=" + domain + "&location=Canada&start=" + start + "&num=50");
            count = root.path("count").asInt(0);
            JsonNode pos = root.path("positions");
            if (pos.isEmpty()) break;
            for (JsonNode j : pos) {
                out.add(new JobPosting("v2:" + j.path("id").asText(), j.path("name").asText(), joinLocations(j.path("locations"), j.path("location").asText("")),
                        j.path("canonicalPositionUrl").asText("https://" + host + "/careers/job/" + j.path("id").asText()),
                        null, Text.epochMs(j.path("t_create").asLong() * 1000), "remote".equalsIgnoreCase(j.path("work_location_option").asText())));
            }
            start += pos.size();
        } while (start < count && start < 1500);
        return out;
    }

    private List<JobPosting> listPcsx(String host, String domain) throws Exception {
        List<JobPosting> out = new ArrayList<>();
        int start = 0, count;
        do {
            JsonNode data = http.getJson("https://" + host + "/api/pcsx/search?domain=" + domain + "&query=&location=Canada&start=" + start).path("data");
            count = data.path("count").asInt(0);
            JsonNode pos = data.path("positions");
            if (pos.isEmpty()) break;
            for (JsonNode j : pos) {
                out.add(new JobPosting("pcsx:" + j.path("id").asText(), j.path("name").asText(), joinLocations(j.path("locations"), ""),
                        "https://" + host + j.path("positionUrl").asText("/careers/job/" + j.path("id").asText()),
                        null, Text.epochMs(j.path("postedTs").asLong() * 1000), "remote".equalsIgnoreCase(j.path("workLocationOption").asText())));
            }
            start += pos.size();
        } while (start < count && start < 1500);
        return out;
    }

    @Override
    public JobPosting withDescription(String slug, JobPosting p) throws Exception {
        String[] s = slug.split("\\|");
        String host = s[0], domain = s[1];
        String id = p.externalId().substring(p.externalId().indexOf(':') + 1);
        String html;
        if (p.externalId().startsWith("pcsx:")) {
            html = http.getJson("https://" + host + "/api/pcsx/position_details?domain=" + domain + "&position_id=" + id + "&hl=en")
                    .path("data").path("jobDescription").asText("");
        } else {
            html = http.getJson("https://" + host + "/api/apply/v2/jobs/" + id + "?domain=" + domain).path("job_description").asText("");
        }
        return p.withDescription(Text.htmlToText(html));
    }

    private static String joinLocations(JsonNode arr, String fallback) {
        List<String> l = new ArrayList<>();
        for (JsonNode n : arr) l.add(n.asText());
        return l.isEmpty() ? fallback : String.join("; ", l);
    }
}
