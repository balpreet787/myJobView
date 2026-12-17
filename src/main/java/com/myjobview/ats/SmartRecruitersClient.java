package com.myjobview.ats;

import com.myjobview.core.Http;
import com.myjobview.core.JobFilters;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SmartRecruiters boards, read from the public career pages (careers.smartrecruiters.com/{company}, then each
 * posting's page on jobs.smartrecruiters.com). The Posting API (api.smartrecruiters.com) is not used: its robots.txt
 * allows only LinkedIn's crawler.
 */
@Component
public class SmartRecruitersClient implements AtsClient {
    private static final String CAREERS = "https://careers.smartrecruiters.com/";
    /** 49 postings a page; past this a board is a global giant (Bosch: 5,000) and the rest is mostly abroad. */
    private static final int MAX_PAGES = 40;
    private static final Pattern ID = Pattern.compile("/(\\d{6,})(?:-|$)");
    private final Http http;

    public SmartRecruitersClient(Http http) { this.http = http; }

    @Override public String id() { return "smartrecruiters"; }
    @Override public boolean probeable() { return true; }
    @Override public String boardUrl(String slug) { return "https://jobs.smartrecruiters.com/" + slug; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        List<JobPosting> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int page = 0; page < MAX_PAGES; page++) {
            String url = CAREERS + slug + "?search=&page=" + page;
            Http.Resp r = http.get(url);
            if (!r.ok()) {
                if (page == 0) throw new java.io.IOException("HTTP " + r.status() + " for " + url);
                break;
            }
            Document doc = Jsoup.parse(r.body(), url);
            int added = 0;
            for (Element li : doc.select("li.opening-job")) {
                Element a = li.selectFirst("a[href]");
                Element title = li.selectFirst(".job-title");
                if (a == null || title == null) continue;
                String href = a.absUrl("href");
                Matcher m = ID.matcher(href);
                if (!m.find() || !seen.add(m.group(1))) continue;
                List<String> descs = li.select("li.job-desc").eachText();
                String loc = pickLocation(descs);
                // Grouped boards (CD PROJEKT RED) head each group of cards with its place: "Vancouver, Canada".
                if (loc == null) {
                    Element section = li.closest("section.openings-section");
                    Element head = section == null ? null : section.selectFirst(".opening-title");
                    if (head != null && !head.text().isBlank()) loc = head.text().strip();
                }
                boolean remote = li.selectFirst("spl-tooltip[content*=remote]") != null
                        || (loc != null && loc.toLowerCase().contains("remote"));
                out.add(new JobPosting(m.group(1), title.text().strip(), loc, href, null, null, remote));
                added++;
            }
            boolean next = doc.select("a").stream().anyMatch(x -> x.text().strip().equalsIgnoreCase("Next page"));
            if (added == 0 || !next) break;
        }
        return out;
    }

    /**
     * The card lists department, place and sometimes a remote badge; the place is the item we can read as one, else one
     * that looks like "City, Country", else "Remote". Null when none does ("Full-time" is not a place).
     */
    static String pickLocation(List<String> descs) {
        for (int i = descs.size() - 1; i >= 0; i--) {
            if (JobFilters.locationType(descs.get(i), false) != null) return descs.get(i).strip();
        }
        for (int i = descs.size() - 1; i >= 0; i--) {
            if (descs.get(i).contains(",")) return descs.get(i).strip();
        }
        for (int i = descs.size() - 1; i >= 0; i--) {
            if (descs.get(i).toLowerCase().contains("remote")) return descs.get(i).strip();
        }
        return null;
    }

    @Override
    public JobPosting withDescription(String slug, JobPosting p) throws Exception {
        Http.Resp r = http.get(p.url());
        if (!r.ok()) throw new java.io.IOException("HTTP " + r.status() + " for " + p.url());
        // Asked for JSON first (as all our requests are), the posting page answers with the job ad as JSON.
        if (r.body() != null && r.body().stripLeading().startsWith("{")) return fromJson(p, http.mapper().readTree(r.body()));
        Document doc = Jsoup.parse(r.body(), p.url());
        Element body = doc.selectFirst("[itemprop=description]");
        String desc = body == null ? "" : Text.htmlToText(body.html());
        Element where = doc.selectFirst("spl-job-location");
        String loc = p.location();
        boolean remote = p.remote();
        if (where != null) {
            String addr = where.attr("formattedAddress").strip();
            String type = where.attr("workplaceType").toLowerCase();
            if (!addr.isEmpty()) loc = addr;
            if (type.contains("remote")) {
                remote = true;
                if (loc == null) loc = "Remote";
                else if (!loc.toLowerCase().contains("remote")) loc += " (Remote)";
            }
        }
        Element posted = doc.selectFirst("meta[itemprop=datePosted]");
        String date = posted == null ? p.postedAt() : Text.normalizeDate(posted.attr("content"));
        return new JobPosting(p.externalId(), p.title(), loc, p.url(), desc, date, remote);
    }

    /** {"jobAdLocation": "Vancouver, Canada", "content": {"sections": {"jobDescription": {"title", "text"}, ...}}, "postedDate"}. */
    private static JobPosting fromJson(JobPosting p, com.fasterxml.jackson.databind.JsonNode j) {
        StringBuilder desc = new StringBuilder();
        com.fasterxml.jackson.databind.JsonNode sections = j.path("content").path("sections");
        for (String k : List.of("jobDescription", "qualifications", "additionalInformation")) {
            com.fasterxml.jackson.databind.JsonNode sec = sections.path(k);
            String text = Text.htmlToText(sec.path("text").asText(""));
            if (text.isBlank()) continue;
            String title = sec.path("title").asText("").strip();
            if (!title.isEmpty()) desc.append(title).append('\n'); // headings let the scorer find the requirements
            desc.append(text.strip()).append("\n\n");
        }
        String loc = j.path("jobAdLocation").asText("").strip();
        if (loc.isEmpty()) loc = p.location();
        String posted = j.hasNonNull("postedDate") ? Text.normalizeDate(j.path("postedDate").asText()) : p.postedAt();
        return new JobPosting(p.externalId(), p.title(), loc, p.url(), desc.toString().strip(), posted,
                p.remote() || (loc != null && loc.toLowerCase().contains("remote")));
    }

    @Override
    public Optional<String> probe(String slug) throws Exception {
        // The career page answers for any slug, so only a page that lists postings counts as found.
        Http.Resp r = http.get(CAREERS + slug);
        if (!r.ok()) return Optional.empty();
        Document doc = Jsoup.parse(r.body());
        if (doc.select("li.opening-job").isEmpty()) return Optional.empty();
        String t = doc.title().replaceFirst("(?i)^careers at\\s+", "").strip();
        return Optional.of(t);
    }
}
