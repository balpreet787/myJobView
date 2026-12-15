package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * ADP Workforce Now career centers (workforcenow.adp.com/mascsr/.../recruitment.html?cid=...). Slug is "cid" or
 * "cid|ccId" (ccId picks one of a company's career centers). Used by WELL Health, Norsat, Netskrt, Fresh Prep, ...
 */
@Component
public class AdpClient implements AtsClient {
    private static final String API = "https://workforcenow.adp.com/mascsr/default/careercenter/public/events/staffing/v1/job-requisitions";
    private final Http http;

    public AdpClient(Http http) { this.http = http; }

    @Override public String id() { return "adp"; }

    @Override
    public String boardUrl(String slug) {
        String[] p = slug.split("\\|");
        return "https://workforcenow.adp.com/mascsr/default/mdf/recruitment/recruitment.html?cid=" + p[0]
                + (p.length > 1 ? "&ccId=" + p[1] : "") + "&lang=en_CA";
    }

    private static String query(String slug) {
        String[] p = slug.split("\\|");
        return "cid=" + p[0] + (p.length > 1 ? "&ccId=" + URLEncoder.encode(p[1], StandardCharsets.UTF_8) : "") + "&lang=en_CA&locale=en_CA";
    }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        List<JobPosting> out = new ArrayList<>();
        for (int skip = 0; skip < 2000; skip += 100) {
            JsonNode d = http.getJson(API + "?" + query(slug) + "&$top=100&$skip=" + skip);
            JsonNode reqs = d.path("jobRequisitions");
            for (JsonNode j : reqs) {
                String id = j.path("itemID").asText();
                List<String> locs = new ArrayList<>();
                for (JsonNode l : j.path("requisitionLocations")) {
                    String n = l.path("nameCode").path("shortName").asText("").strip();
                    if (n.isEmpty()) n = String.join(", ", l.path("address").path("cityName").asText(""),
                            l.path("address").path("countrySubdivisionLevel1").path("codeValue").asText(""));
                    locs.add(n);
                }
                String loc = String.join("; ", locs);
                String extId = null;
                for (JsonNode f : j.path("customFieldGroup").path("stringFields"))
                    if ("ExternalJobID".equals(f.path("nameCode").path("codeValue").asText())) extId = f.path("stringValue").asText(null);
                String url = boardUrl(slug) + (extId != null ? "&jobId=" + extId : "") + "&source=CC2";
                out.add(new JobPosting(id, j.path("requisitionTitle").asText("").strip(), loc, url, null,
                        Text.normalizeDate(j.path("postDate").asText(null)), loc.toLowerCase().contains("remote")
                        || j.path("requisitionTitle").asText("").toLowerCase().contains("remote")));
            }
            int total = d.path("meta").path("totalNumber").asInt(0);
            if (reqs.size() < 100 || skip + 100 >= total) break;
        }
        return out;
    }

    @Override
    public JobPosting withDescription(String slug, JobPosting p) throws Exception {
        JsonNode d = http.getJson(API + "/" + URLEncoder.encode(p.externalId(), StandardCharsets.UTF_8) + "?" + query(slug));
        return p.withDescription(Text.htmlToText(d.path("requisitionDescription").asText("")));
    }
}
