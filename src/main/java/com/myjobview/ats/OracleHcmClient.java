package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Oracle Recruiting Cloud ("Candidate Experience") sites, e.g. Fortinet.
 * Slug: "host|siteNumber", e.g. "edel.fa.us2.oraclecloud.com|CX_2001".
 */
@Component
public class OracleHcmClient implements AtsClient {
    private final Http http;

    public OracleHcmClient(Http http) { this.http = http; }

    @Override public String id() { return "oracle"; }

    @Override
    public String boardUrl(String slug) {
        String[] p = slug.split("\\|");
        return "https://" + p[0] + "/hcmUI/CandidateExperience/en/sites/" + p[1];
    }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        String[] p = slug.split("\\|");
        String host = p[0], site = p[1];
        List<JobPosting> out = new ArrayList<>();
        int offset = 0, total;
        do {
            String url = "https://" + host + "/hcmRestApi/resources/latest/recruitingCEJobRequisitions?onlyData=true"
                    + "&expand=requisitionList.secondaryLocations&finder=findReqs;siteNumber=" + site
                    + ",location=Canada,limit=50,offset=" + offset;
            JsonNode item = http.getJson(url).path("items").path(0);
            total = item.path("TotalJobsCount").asInt(0);
            JsonNode reqs = item.path("requisitionList");
            if (reqs.isEmpty()) break;
            for (JsonNode j : reqs) {
                StringBuilder loc = new StringBuilder(j.path("PrimaryLocation").asText(""));
                for (JsonNode s : j.path("secondaryLocations")) loc.append("; ").append(s.path("Name").asText(""));
                String id = j.path("Id").asText();
                out.add(new JobPosting(id, j.path("Title").asText(), loc.toString(),
                        boardUrl(slug) + "/job/" + id, null, Text.txt(j, "PostedDate"),
                        "Remote".equalsIgnoreCase(j.path("WorkplaceType").asText(""))));
            }
            offset += reqs.size();
        } while (offset < total && offset < 2000);
        return out;
    }

    @Override
    public JobPosting withDescription(String slug, JobPosting p) throws Exception {
        String[] s = slug.split("\\|");
        String url = "https://" + s[0] + "/hcmRestApi/resources/latest/recruitingCEJobRequisitionDetails?expand=all&onlyData=true"
                + "&finder=ById;Id=%22" + p.externalId() + "%22,siteNumber=" + s[1];
        JsonNode d = http.getJson(url).path("items").path(0);
        String text = Text.htmlToText(d.path("ExternalDescriptionStr").asText(""))
                + "\n\nResponsibilities\n" + Text.htmlToText(d.path("ExternalResponsibilitiesStr").asText(""))
                + "\n\nQualifications\n" + Text.htmlToText(d.path("ExternalQualificationsStr").asText(""));
        return p.withDescription(text.strip());
    }
}
