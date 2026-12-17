package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Workday career sites. Slug format: "tenant|wdN|site", e.g. "workday|wd5|Workday"
 * (from https://workday.wd5.myworkdayjobs.com/Workday). Only found through careers-page scanning, never guessed.
 * Big tenants have thousands of postings, so we apply Workday's own "Country = Canada" facet first.
 */
@Component
public class WorkdayClient implements AtsClient {
    /** Tenants without a country facet are read in full; GE Vernova lists about 2,200 postings worldwide. */
    private static final int MAX_POSTINGS = 3000;
    private final Http http;

    public WorkdayClient(Http http) { this.http = http; }

    @Override public String id() { return "workday"; }

    private record Site(String tenant, String wd, String site) {
        String host() { return "https://" + tenant + "." + wd + ".myworkdayjobs.com"; }
        String api() { return host() + "/wday/cxs/" + tenant + "/" + site; }
    }

    private static Site parse(String slug) {
        String[] p = slug.split("\\|");
        return new Site(p[0], p[1], p[2]);
    }

    @Override
    public String boardUrl(String slug) {
        Site s = parse(slug);
        return s.host() + "/" + s.site();
    }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        Site s = parse(slug);
        ObjectNode body = http.mapper().createObjectNode();
        body.put("limit", 20).put("offset", 0).put("searchText", "");
        body.putObject("appliedFacets");
        JsonNode first = http.postJsonForJson(s.api() + "/jobs", body.toString());

        ObjectNode facets = http.mapper().createObjectNode();
        findCanadaFacet(first.path("facets"), facets);
        // Some tenants have no "country" facet but a location tree whose top level is countries (NVIDIA: locationHierarchy1).
        if (facets.isEmpty()) findAnyCanadaValue(first.path("facets"), facets);
        body.set("appliedFacets", facets);

        List<JobPosting> out = new ArrayList<>();
        int offset = 0, total = -1;
        while (true) {
            body.put("offset", offset);
            JsonNode page = http.postJsonForJson(s.api() + "/jobs", body.toString());
            if (total < 0) total = page.path("total").asInt(0);
            JsonNode posts = page.path("jobPostings");
            if (!posts.isArray() || posts.isEmpty()) break;
            for (JsonNode j : posts) {
                String path = j.path("externalPath").asText();
                String loc = j.path("locationsText").asText("").strip();
                // Some tenants (Thomson Reuters, Accenture) leave locationsText out and put the city among the
                // unlabelled bulletFields; null makes the scrape read the place from the posting itself.
                out.add(new JobPosting(path, j.path("title").asText(), loc.isEmpty() ? null : loc,
                        s.host() + "/en-US/" + s.site() + path, null, Text.relativeToIso(j.path("postedOn").asText("")),
                        loc.toLowerCase(Locale.ROOT).contains("remote") || remoteType(j)));
            }
            offset += 20;
            if (offset >= total || offset >= MAX_POSTINGS) break;
        }
        return out;
    }

    /** Any facet offering exactly "Canada" as a value (searched breadth-first, nested groups included). */
    private static void findAnyCanadaValue(JsonNode facets, ObjectNode applied) {
        for (JsonNode f : facets) {
            String param = f.path("facetParameter").asText("");
            for (JsonNode v : f.path("values")) {
                if (!param.isEmpty() && v.has("id") && "Canada".equalsIgnoreCase(v.path("descriptor").asText().strip())) {
                    applied.putArray(param).add(v.path("id").asText());
                    return;
                }
            }
        }
        for (JsonNode f : facets) {
            JsonNode values = f.path("values");
            if (values.isArray() && values.size() > 0 && values.get(0).has("facetParameter")) {
                findAnyCanadaValue(values, applied);
                if (!applied.isEmpty()) return;
            }
        }
    }

    /** Workday names the country facet differently per tenant; look for any facet whose name mentions country. */
    private static void findCanadaFacet(JsonNode facets, ObjectNode applied) {
        for (JsonNode f : facets) {
            String param = f.path("facetParameter").asText("");
            JsonNode values = f.path("values");
            if (param.toLowerCase(Locale.ROOT).contains("country")) {
                for (JsonNode v : values) {
                    if ("Canada".equalsIgnoreCase(v.path("descriptor").asText())) {
                        applied.putArray(param).add(v.path("id").asText());
                        return;
                    }
                }
            }
            // nested groups (locationMainGroup -> locationCountry)
            if (values.isArray() && values.size() > 0 && values.get(0).has("facetParameter")) {
                findCanadaFacet(values, applied);
                if (!applied.isEmpty()) return;
            }
        }
    }

    @Override
    public JobPosting withDescription(String slug, JobPosting p) throws Exception {
        Site s = parse(slug);
        JsonNode info = http.getJson(s.api() + p.externalId()).path("jobPostingInfo");
        StringBuilder loc = new StringBuilder(info.path("location").asText(p.location() == null ? "" : p.location()));
        for (JsonNode l : info.path("additionalLocations")) loc.append("; ").append(l.asText());
        String posted = info.has("startDate") ? info.path("startDate").asText() : p.postedAt();
        return new JobPosting(p.externalId(), p.title(), loc.isEmpty() ? null : loc.toString(), p.url(),
                Text.htmlToText(info.path("jobDescription").asText("")), posted, p.remote() || remoteType(info));
    }

    /** Tenants that label work arrangements say "Remote", "Hybrid" or "On-site" in remoteType. */
    private static boolean remoteType(JsonNode j) {
        String t = j.path("remoteType").asText("").toLowerCase(Locale.ROOT);
        return t.contains("remote") && !t.contains("hybrid");
    }

    /** Postings listed as "3 Locations" need the detail call before we know where they are. */
    public static boolean locationUnknown(JobPosting p) {
        return p.location() == null || p.location().matches("(?i)\\d+\\s+locations?");
    }
}
