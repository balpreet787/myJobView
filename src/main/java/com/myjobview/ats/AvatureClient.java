package com.myjobview.ats;

import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Avature career sites (HTML). Slug: "host|locale", e.g. "careers.lululemon.com|en_US".
 * Big retail employers list thousands of store jobs, so we search for software keywords.
 */
@Component
public class AvatureClient implements AtsClient {
    private static final List<String> KEYWORDS = List.of("software", "developer", "engineer");
    private final Http http;

    public AvatureClient(Http http) { this.http = http; }

    @Override public String id() { return "avature"; }

    @Override
    public String boardUrl(String slug) {
        String[] p = slug.split("\\|");
        return "https://" + p[0] + "/" + p[1] + "/careers/SearchJobs";
    }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        Map<String, JobPosting> byUrl = new LinkedHashMap<>();
        for (String kw : KEYWORDS) {
            for (int offset = 0; offset < 400; offset += 10) {
                String url = boardUrl(slug) + "/" + kw + "?jobOffset=" + offset;
                Http.Resp r = http.get(url);
                if (!r.ok()) throw new java.io.IOException("HTTP " + r.status() + " for " + url);
                Document doc = Jsoup.parse(r.body(), url);
                List<Element> items = doc.select("article.article--result");
                if (items.isEmpty()) break;
                int added = 0;
                for (Element it : items) {
                    Element a = it.selectFirst("h3 a[href*=JobDetail]");
                    if (a == null) continue;
                    String href = a.absUrl("href");
                    if (byUrl.containsKey(href)) continue;
                    Element sub = it.selectFirst(".article__header__text__subtitle span");
                    String loc = sub == null ? "" : sub.text().replace(" · ", ", ").replace("·", ",");
                    byUrl.put(href, new JobPosting(href.replaceAll(".*/", ""), a.text(), loc, href, null, null,
                            loc.toLowerCase().contains("remote")));
                    added++;
                }
                if (added == 0) break;
            }
        }
        return new ArrayList<>(byUrl.values());
    }

    @Override
    public JobPosting withDescription(String slug, JobPosting p) throws Exception {
        Document doc = Jsoup.parse(http.get(p.url()).body(), p.url());
        StringBuilder sb = new StringBuilder();
        for (Element e : doc.select(".article__content--rich-text")) sb.append(Text.htmlToText(e.html())).append("\n\n");
        if (sb.isEmpty()) {
            // Some portals (EA) put the text in plain "details" articles; take the one headed "Description".
            for (Element art : doc.select("article.article--details")) {
                Element head = art.selectFirst("h1, h2, h3, h4");
                Element body = art.selectFirst(".article__content");
                if (body != null && head != null && head.text().toLowerCase(java.util.Locale.ROOT).contains("description"))
                    sb.append(Text.htmlToText(body.html())).append("\n\n");
            }
        }
        return p.withDescription(sb.toString().strip());
    }
}
