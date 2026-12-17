package com.myjobview.ats;

import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** jobs.jobvite.com/{slug}/jobs (HTML). Used by Absolute Software, DNEG, ... */
@Component
public class JobviteClient implements AtsClient {
    private final Http http;

    public JobviteClient(Http http) { this.http = http; }

    @Override public String id() { return "jobvite"; }
    @Override public boolean probeable() { return true; }
    @Override public String boardUrl(String slug) { return "https://jobs.jobvite.com/" + slug + "/jobs"; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        // The search view pages through every posting (50 a page); the /jobs landing page can show only part of a
        // big board (Nutanix: 119 of 243).
        List<JobPosting> out = list(slug, "https://jobs.jobvite.com/" + slug + "/search/?q=");
        return out.isEmpty() ? list(slug, boardUrl(slug)) : out;
    }

    private List<JobPosting> list(String slug, String start) throws Exception {
        List<JobPosting> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String url = start;
        for (int page = 0; url != null && page < 30; page++) {
            Http.Resp r = http.get(url);
            if (!r.ok()) throw new java.io.IOException("HTTP " + r.status() + " for " + url);
            Document doc = Jsoup.parse(r.body(), url);
            // Three templates: a table (td.jv-job-list-name > a), a list of a.jv-job-item cards, or a list of rows
            // whose link wraps the name and place (ul.jv-job-list > li > a > .jv-job-list-name; Xperi).
            for (Element row : doc.select("table.jv-job-list tr, a.jv-job-item, ul.jv-job-list > li")) {
                Element a = row.is("a") ? row : row.selectFirst(".jv-job-list-name a");
                if (a == null) a = row.selectFirst("a[href*=/job/]");
                Element name = row.selectFirst(".jv-job-list-name");
                if (a == null || name == null) continue;
                String href = a.absUrl("href");
                if (!href.contains("/job/") || !seen.add(href)) continue;
                Element loc = row.selectFirst(".jv-job-list-location");
                String l = loc == null ? "" : loc.text().strip();
                if (l.isEmpty()) l = null; // filled in from the detail page
                out.add(new JobPosting(href.replaceAll(".*/job/", ""), name.text(), l, href, null, null,
                        l != null && l.toLowerCase().contains("remote")));
            }
            Element next = doc.selectFirst("a.jv-pagination-next");
            url = next == null ? null : next.absUrl("href");
        }
        return out;
    }

    @Override
    public JobPosting withDescription(String slug, JobPosting p) throws Exception {
        Document doc = Jsoup.parse(http.get(p.url()).body(), p.url());
        Element d = doc.selectFirst(".jv-job-detail-description");
        String desc = d == null ? "" : Text.htmlToText(d.html());
        // Detail meta is "Department | Location 1 | Location 2"; list pages often only say "2 Locations".
        Element meta = doc.selectFirst(".jv-job-detail-meta");
        String loc = p.location();
        if (meta != null) {
            meta.select(".jv-inline-separator").forEach(e -> e.replaceWith(new org.jsoup.nodes.TextNode(" ;; ")));
            List<String> parts = new ArrayList<>(List.of(meta.text().split("\\s*;;\\s*")));
            parts.removeIf(String::isBlank);
            if (parts.size() > 1) parts.remove(0);
            if (!parts.isEmpty()) loc = String.join("; ", parts);
        }
        return new JobPosting(p.externalId(), p.title(), loc, p.url(), desc, p.postedAt(),
                p.remote() || (loc != null && loc.toLowerCase().contains("remote")));
    }

    @Override
    public Optional<String> probe(String slug) throws Exception {
        Http.Resp r = http.get(boardUrl(slug));
        if (!r.ok() || !r.body().contains("jv-job-list")) return Optional.empty();
        return Optional.of("");
    }
}
