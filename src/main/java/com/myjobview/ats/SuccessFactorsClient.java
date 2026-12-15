package com.myjobview.ats;

import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SAP SuccessFactors career sites (the "RMK" template: /search/?q=...). Used by TELUS, Scotiabank and many big employers.
 * Slug = the career site's host, e.g. "careers.telus.com". These sites list thousands of retail/call-centre jobs,
 * so we search for software keywords instead of paging through everything.
 */
@Component
public class SuccessFactorsClient implements AtsClient {
    private static final List<String> KEYWORDS = List.of("software", "developer", "engineer", "programmer");
    private final Http http;

    public SuccessFactorsClient(Http http) { this.http = http; }

    @Override public String id() { return "successfactors"; }
    @Override public String boardUrl(String slug) { return "https://" + slug + "/search/"; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        Map<String, JobPosting> byUrl = new LinkedHashMap<>();
        for (String kw : KEYWORDS) {
            for (int start = 0; start < 500; start += 25) {
                String url = "https://" + slug + "/search/?q=" + URLEncoder.encode(kw, StandardCharsets.UTF_8) + "&startrow=" + start;
                Http.Resp r = http.get(url);
                if (!r.ok()) throw new java.io.IOException("HTTP " + r.status() + " for " + url);
                Document doc = Jsoup.parse(r.body(), url);
                List<Element> rows = doc.select("tr.data-row");
                if (rows.isEmpty()) break;
                int added = 0;
                for (Element row : rows) {
                    Element a = row.selectFirst("a.jobTitle-link");
                    if (a == null) continue;
                    String href = a.absUrl("href");
                    if (byUrl.containsKey(href)) continue;
                    Element loc = row.selectFirst("span.jobLocation");
                    Element date = row.selectFirst("span.jobDate");
                    String id = href.replaceAll(".*/(\\d+)/?$", "$1");
                    byUrl.put(href, new JobPosting(id, a.text(), loc == null ? "" : loc.text(), href, null,
                            date == null ? null : date.text(), false));
                    added++;
                }
                if (added == 0 || rows.size() < 25) break;
            }
        }
        return new ArrayList<>(byUrl.values());
    }

    @Override
    public JobPosting withDescription(String slug, JobPosting p) throws Exception {
        Http.Resp r = http.get(p.url());
        Document doc = Jsoup.parse(r.body(), p.url());
        Element d = doc.selectFirst("span.jobdescription, div.jobdescription, [itemprop=description]");
        return p.withDescription(d == null ? "" : Text.htmlToText(d.html()));
    }
}
