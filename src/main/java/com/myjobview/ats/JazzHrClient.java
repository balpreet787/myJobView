package com.myjobview.ats;

import com.fasterxml.jackson.databind.JsonNode;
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

/** JazzHR boards: {slug}.applytojob.com/apply (HTML list; each job page has JobPosting JSON-LD). Used by Saltworks. */
@Component
public class JazzHrClient implements AtsClient {
    private final Http http;

    public JazzHrClient(Http http) { this.http = http; }

    @Override public String id() { return "jazzhr"; }
    @Override public String boardUrl(String slug) { return "https://" + slug + ".applytojob.com/apply"; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        String url = boardUrl(slug);
        Http.Resp r = http.get(url);
        if (!r.ok()) throw new java.io.IOException("HTTP " + r.status() + " for " + url);
        Document doc = Jsoup.parse(r.body(), url);
        List<JobPosting> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Element li : doc.select("li.list-group-item")) {
            Element a = li.selectFirst(".list-group-item-heading a[href]");
            if (a == null) continue;
            String href = a.absUrl("href");
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("/apply/([A-Za-z0-9]+)").matcher(href);
            if (!m.find() || !seen.add(m.group(1))) continue;
            Element loc = li.selectFirst(".list-group-item-text li");
            String l = loc == null ? null : loc.text().strip();
            out.add(new JobPosting(m.group(1), a.text().strip(), l, href, null, null,
                    l != null && l.toLowerCase().contains("remote")));
        }
        return out;
    }

    @Override
    public JobPosting withDescription(String slug, JobPosting p) throws Exception {
        Document doc = Jsoup.parse(http.get(p.url()).body(), p.url());
        String desc = null, posted = p.postedAt();
        for (Element s : doc.select("script[type=application/ld+json]")) {
            try {
                JsonNode j = http.mapper().readTree(s.data());
                if (!"JobPosting".equals(j.path("@type").asText())) continue;
                desc = Text.htmlToText(j.path("description").asText(""));
                posted = Text.normalizeDate(j.path("datePosted").asText(null));
            } catch (Exception ignored) { }
        }
        if (desc == null) {
            Element d = doc.selectFirst("#job-description");
            desc = d == null ? "" : Text.htmlToText(d.html());
        }
        return new JobPosting(p.externalId(), p.title(), p.location(), p.url(), desc, posted, p.remote());
    }
}
