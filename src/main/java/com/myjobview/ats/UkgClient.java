package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * UKG Pro Recruiting (formerly UltiPro) job boards: https://{host}/{tenant}/JobBoard/{boardId}/.
 * Slug format: "host|tenant|boardId", e.g. "recruiting.ultipro.ca|MAC5000MCDW|664818ff-3594-4bec-9f30-3394e59e19f3".
 * The board's own page loads postings from its public LoadSearchResults endpoint; the detail page carries the
 * full posting as JSON. Used by MDA Space and Vancity.
 */
@Component
public class UkgClient implements AtsClient {
    private static final Pattern DETAIL = Pattern.compile("CandidateOpportunityDetail\\((\\{.*?\\})\\);", Pattern.DOTALL);
    private final Http http;

    public UkgClient(Http http) { this.http = http; }

    @Override public String id() { return "ukg"; }

    @Override
    public String boardUrl(String slug) {
        String[] p = slug.split("\\|");
        return "https://" + p[0] + "/" + p[1] + "/JobBoard/" + p[2];
    }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        String board = boardUrl(slug);
        List<JobPosting> out = new ArrayList<>();
        int skip = 0, total;
        do {
            String body = "{\"opportunitySearch\":{\"Top\":100,\"Skip\":" + skip
                    + ",\"QueryString\":\"\",\"OrderBy\":[{\"Value\":\"postedDateDesc\",\"PropertyName\":\"PostedDate\",\"Ascending\":false}],\"Filters\":[]}}";
            JsonNode d = http.postJsonForJson(board + "/JobBoardView/LoadSearchResults", body);
            total = d.path("totalCount").asInt(0);
            JsonNode ops = d.path("opportunities");
            if (ops.isEmpty()) break;
            for (JsonNode o : ops) {
                String id = o.path("Id").asText();
                String type = o.path("JobLocationType").asText("");
                boolean remote = type.equals("2") || type.equalsIgnoreCase("remote");
                out.add(new JobPosting(id, o.path("Title").asText("").strip(), locations(o.path("Locations")) + (remote ? " (Remote)" : ""),
                        board + "/OpportunityDetail?opportunityId=" + id, null,
                        Text.normalizeDate(o.path("PostedDate").asText(null)), remote));
            }
            skip += ops.size();
        } while (skip < total && skip < 2000);
        return out;
    }

    static String locations(JsonNode locs) {
        Set<String> s = new LinkedHashSet<>();
        for (JsonNode l : locs) {
            JsonNode a = l.path("Address");
            List<String> parts = new ArrayList<>();
            for (String v : new String[]{a.path("City").asText(""), a.path("State").path("Name").asText(""), a.path("Country").path("Name").asText("")})
                if (!v.isBlank() && !v.equals("null")) parts.add(v);
            if (parts.isEmpty()) parts.add(l.path("LocalizedDescription").asText(""));
            s.add(String.join(", ", parts));
        }
        s.remove("");
        return String.join("; ", s);
    }

    @Override
    public JobPosting withDescription(String slug, JobPosting p) throws Exception {
        Http.Resp r = http.get(p.url());
        if (!r.ok()) throw new java.io.IOException("HTTP " + r.status() + " for " + p.url());
        Matcher m = DETAIL.matcher(r.body());
        if (!m.find()) return p;
        JsonNode d = http.mapper().readTree(m.group(1));
        return p.withDescription(Text.htmlToText(d.path("Description").asText("")));
    }
}
