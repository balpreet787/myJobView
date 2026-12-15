package com.myjobview.ats;

import com.myjobview.core.Http;
import com.myjobview.core.Text;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** Teamtailor: {slug}.teamtailor.com/jobs.rss carries every posting with description, date and locations. */
@Component
public class TeamtailorClient implements AtsClient {
    private final Http http;

    public TeamtailorClient(Http http) { this.http = http; }

    @Override public String id() { return "teamtailor"; }
    @Override public String boardUrl(String slug) { return "https://" + slug + ".teamtailor.com/jobs"; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        Http.Resp r = http.get(boardUrl(slug) + ".rss");
        if (!r.ok() || !r.body().contains("<rss")) throw new java.io.IOException("HTTP " + r.status() + " for " + boardUrl(slug));
        Document doc = Jsoup.parse(r.body(), "", Parser.xmlParser());
        List<JobPosting> out = new ArrayList<>();
        for (Element item : doc.select("item")) {
            String link = text(item, "link");
            List<String> locs = new ArrayList<>();
            for (Element l : item.getElementsByTag("tt:location")) {
                String n = text(l, "tt:name");
                if (n.isBlank()) n = String.join(", ", text(l, "tt:city"), text(l, "tt:country"));
                locs.add(n);
            }
            String rs = text(item, "remoteStatus");
            boolean remote = rs.equalsIgnoreCase("fully") || rs.equalsIgnoreCase("remote");
            String loc = String.join("; ", locs) + (remote ? " (Remote)" : "");
            String id = link.replaceAll(".*/jobs/(\\d+).*", "$1");
            out.add(new JobPosting(id.isBlank() ? text(item, "guid") : id, text(item, "title"), loc, link,
                    Text.htmlToText(text(item, "description")), Text.normalizeDate(text(item, "pubDate")), remote));
        }
        return out;
    }

    private static String text(Element e, String tag) {
        Element c = e.getElementsByTag(tag).first();
        return c == null ? "" : c.text().strip();
    }
}
