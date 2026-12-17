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
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Avature career sites (HTML). Slug: "host|locale", "host|locale|portal" or "host|locale|portal|keywords", e.g.
 * "careers.lululemon.com|en_US" or "jobs.siemens.com|en_US|externaljobs|canada" (the portal is "careers" unless given).
 * Big employers list thousands of jobs, so we search: for software keywords by default, or for the slug's own
 * comma-separated keywords (Siemens: "canada", which finds its 90-odd Canadian postings out of thousands worldwide).
 * Two result layouts exist: cards (article.article--result) and a table (National Bank).
 */
@Component
public class AvatureClient implements AtsClient {
    private static final List<String> KEYWORDS = List.of("software", "developer", "engineer");
    private static final int MAX_PAGES = 40;
    /** "Multiple Locations", "9 possible locations": the posting's own page says where. */
    private static final Pattern SEVERAL_PLACES = Pattern.compile("(?i)(multiple|\\d+\\s+possible|\\d+)\\s+locations?");
    private final Http http;

    public AvatureClient(Http http) { this.http = http; }

    @Override public String id() { return "avature"; }

    @Override
    public String boardUrl(String slug) {
        String[] p = slug.split("\\|");
        return "https://" + p[0] + "/" + p[1] + "/" + (p.length > 2 && !p[2].isBlank() ? p[2] : "careers") + "/SearchJobs";
    }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        String[] parts = slug.split("\\|");
        List<String> keywords = parts.length > 3 && !parts[3].isBlank() ? List.of(parts[3].split(",")) : KEYWORDS;
        Map<String, JobPosting> byUrl = new LinkedHashMap<>();
        for (String kw : keywords) {
            String base = boardUrl(slug) + "/" + kw.strip();
            String url = base + "?jobOffset=0";
            int offset = 0;
            for (int page = 0; url != null && page < MAX_PAGES; page++) {
                Http.Resp r;
                try {
                    r = http.get(url);
                } catch (Http.RobotsDisallowed e) {
                    if (page == 0) throw e;
                    break; // a later page the site's robots.txt keeps us out of: keep what we have
                }
                if (!r.ok()) throw new java.io.IOException("HTTP " + r.status() + " for " + url);
                Document doc = Jsoup.parse(r.body(), url);
                int before = byUrl.size();
                int rows = readCards(doc, byUrl) + readTable(doc, byUrl);
                if (rows == 0 || byUrl.size() == before) break;
                // Follow the page's own "next" link: page sizes differ (Siemens shows 6, National Bank 20).
                Element next = doc.selectFirst(".paginationNextLink a[href]");
                offset += rows;
                url = next != null ? next.absUrl("href") : base + "?jobOffset=" + offset;
            }
        }
        return new ArrayList<>(byUrl.values());
    }

    /** Result cards: title link in the header, place and posting id in the subtitle. Returns how many cards there were. */
    private static int readCards(Document doc, Map<String, JobPosting> byUrl) {
        List<Element> items = doc.select("article.article--result");
        for (Element it : items) {
            Element a = it.selectFirst("h3 a[href*=JobDetail]");
            if (a == null) continue;
            String href = a.absUrl("href");
            if (byUrl.containsKey(href)) continue;
            Element sub = it.selectFirst(".article__header__text__subtitle span");
            String loc = sub == null ? "" : sub.text().replace(" · ", ", ").replace("·", ",");
            byUrl.put(href, posting(href, a.text(), loc, false));
        }
        return items.size();
    }

    /** Result table: a row per posting with name, place(s) and sometimes attendance (On-Site, Hybrid, Remote). */
    private static int readTable(Document doc, Map<String, JobPosting> byUrl) {
        int rows = 0;
        for (Element tr : doc.select("tr:has(a[href*=JobDetail])")) {
            Element a = tr.selectFirst("a[href*=JobDetail]");
            if (a == null || a.text().isBlank() || tr.closest("article.article--result") != null) continue;
            rows++;
            String href = a.absUrl("href");
            if (byUrl.containsKey(href)) continue;
            List<Element> cells = tr.select("td");
            String loc = cells.isEmpty() ? "" : cells.get(0).text();
            boolean remote = cells.stream().anyMatch(td -> {
                String t = td.text().toLowerCase(Locale.ROOT);
                return t.contains("remote") && !t.contains("hybrid");
            });
            byUrl.put(href, posting(href, a.text(), loc, remote));
        }
        return rows;
    }

    private static JobPosting posting(String href, String title, String loc, boolean remote) {
        String l = loc.strip();
        if (l.isEmpty() || SEVERAL_PLACES.matcher(l).find()) l = null; // filled in from the posting's page
        return new JobPosting(href.replaceAll(".*/", ""), title.strip(), l, href, null, null,
                remote || (l != null && l.toLowerCase(Locale.ROOT).contains("remote")));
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
                if (body != null && head != null && head.text().toLowerCase(Locale.ROOT).contains("description"))
                    sb.append(Text.htmlToText(body.html())).append("\n\n");
            }
        }
        if (sb.isEmpty()) {
            // Siemens, National Bank: no headings; the description is the long text among the details. (National
            // Bank's "description--text" blocks are the same culture blurb on every posting, so they come last.)
            for (Element body : doc.select("article.article--details .article__content")) {
                String t = Text.htmlToText(body.html());
                if (t.length() > 300) sb.append(t).append("\n\n");
            }
        }
        if (sb.isEmpty()) for (Element e : doc.select(".article__content--description--text")) sb.append(Text.htmlToText(e.html())).append("\n\n");
        String loc = p.location();
        if (loc == null) loc = detailLocation(doc);
        return new JobPosting(p.externalId(), p.title(), loc, p.url(), sb.toString().strip(), p.postedAt(),
                p.remote() || (loc != null && loc.toLowerCase(Locale.ROOT).contains("remote")));
    }

    /** The "Location(s)" field: a list (Siemens: "Calgary - Alberta - Canada") or text after a label (National Bank). */
    static String detailLocation(Document doc) {
        for (Element f : doc.select(".article__content__view__field")) {
            Element label = f.selectFirst(".article__content__view__field__label, strong");
            if (label == null || !label.text().strip().toLowerCase(Locale.ROOT).matches("(locations?|location\\(s\\)|lieux?|lieu\\(x\\)|work location)\\s*:?")) continue;
            Element value = f.selectFirst(".article__content__view__field__value");
            if (value == null) continue;
            List<String> items = value.select("li").eachText();
            String text = items.isEmpty() ? value.text().replaceFirst("(?i)^\\s*" + java.util.regex.Pattern.quote(label.text().strip()), "").strip() : String.join("; ", items);
            if (!text.isBlank()) return text;
        }
        return null;
    }
}
