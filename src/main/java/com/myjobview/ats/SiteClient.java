package com.myjobview.ats;

import com.myjobview.core.CareersCrawler;
import com.myjobview.core.JobFilters;
import com.myjobview.core.Text;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A company's own careers page that lists jobs without a known job-board vendor. The slug is the page URL. Read with
 * the headless browser: JSON-LD JobPostings when the page has them, otherwise links that look like postings.
 */
@Component
public class SiteClient implements AtsClient {
    /** A title naming another country, e.g. "Flutter Developer (Brazil)". */
    private static final java.util.regex.Pattern FOREIGN_TITLE = java.util.regex.Pattern.compile(
            "(?i)\\b(brazil|brasil|india|usa|united states|u\\.s\\.|uk|united kingdom|mexico|argentina|colombia|chile|philippines|"
                    + "poland|portugal|spain|germany|france|netherlands|ireland|romania|ukraine|serbia|vietnam|singapore|australia|"
                    + "new zealand|japan|china|korea|emea|apac|latam|europe)\\b");

    private final CareersCrawler crawler;

    public SiteClient(CareersCrawler crawler) { this.crawler = crawler; }

    @Override public String id() { return "site"; }
    @Override public String boardUrl(String slug) { return slug; }

    @Override
    public List<JobPosting> list(String slug) throws Exception {
        List<JobPosting> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String root = rootOf(slug);
        for (CareersCrawler.PageJob j : crawler.listJobs(slug)) {
            if (j.title() == null || j.title().isBlank() || j.url() == null || !seen.add(j.url() + "|" + j.title())) continue;
            // Only the company's own postings: links to other sites are aggregator listings or partner pages.
            if (root != null && !root.equals(rootOf(j.url()))) continue;
            if (FOREIGN_TITLE.matcher(j.title()).find()) continue;
            boolean ld = j.description() != null && !j.section();
            String loc = ld ? blankToNull(j.location()) : locationLine(j.location(), j.title());
            if (j.section()) { // the role's block on the careers page is all there is: read the place from its text
                if (loc == null) loc = locationLine(j.description(), j.title());
                if (loc == null) loc = mentioned(j.description());
                if (loc == null) continue; // nothing says where it is
            }
            String id = j.url().equals(slug) ? Text.normName(j.title()) : j.url();
            out.add(new JobPosting(id, j.title().strip(), loc, j.url(), ld ? Text.htmlToText(j.description()) : j.section() ? j.description().strip() : null,
                    Text.normalizeDate(j.date()), loc != null && loc.toLowerCase().contains("remote")));
        }
        return out;
    }

    @Override
    public JobPosting withDescription(String slug, JobPosting p) throws Exception {
        CareersCrawler.PageJob d = p.url().toLowerCase().matches(".*\\.pdf([?#].*)?$")
                ? new CareersCrawler.PageJob(p.title(), p.url(), null, null, pdfText(p.url()), false)
                : crawler.detail(p.url());
        String desc = d.description() == null ? "" : Text.htmlToText(d.description());
        String loc = p.location();
        if (loc == null) loc = blankToNull(d.location());
        if (loc == null) loc = locationLine(desc.length() > 3000 ? desc.substring(0, 3000) : desc, p.title());
        if (loc == null) loc = mentioned(desc);
        // Still unknown: leave it null so the posting is skipped. Careers pages of global companies list jobs
        // everywhere, so "the company is in BC" is not enough.
        String posted = p.postedAt() != null ? p.postedAt() : Text.normalizeDate(d.date());
        return new JobPosting(p.externalId(), p.title(), loc, p.url(), desc, posted,
                p.remote() || (loc != null && loc.toLowerCase().contains("remote")));
    }

    private static final java.net.http.HttpClient PDF_HTTP = java.net.http.HttpClient.newBuilder()
            .followRedirects(java.net.http.HttpClient.Redirect.NORMAL).connectTimeout(java.time.Duration.ofSeconds(15)).build();

    /** Some small companies post each role as a PDF. */
    static String pdfText(String url) throws Exception {
        var req = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url)).timeout(java.time.Duration.ofSeconds(30))
                .header("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36").build();
        byte[] bytes = PDF_HTTP.send(req, java.net.http.HttpResponse.BodyHandlers.ofByteArray()).body();
        if (bytes.length > 10_000_000) return "";
        try (var doc = org.apache.pdfbox.Loader.loadPDF(bytes)) {
            return new org.apache.pdfbox.text.PDFTextStripper().getText(doc);
        }
    }

    /** The posting's text says where the job is ("our Vancouver office", "Burnaby, BC") somewhere in a sentence. */
    static String mentioned(String desc) {
        if (desc == null) return null;
        for (String line : desc.split("\\R")) {
            String t = JobFilters.locationType(line, false);
            if ("vancouver".equals(t)) return "Vancouver area (from posting text)";
            if ("bc".equals(t)) return "BC (from posting text)";
        }
        // No city, but written for Canada (CAD pay, Canadian citizens/PR): the company's BC office. Global companies'
        // postings that never mention Canada stay unknown and are skipped.
        if (CANADA_TEXT.matcher(desc).find()) return "BC office (posting says Canada, no city)";
        return null;
    }

    private static final java.util.regex.Pattern CANADA_TEXT = java.util.regex.Pattern.compile(
            "\\bCAD\\b|\\bC\\$\\s?\\d|(?i:\\bcanadian (citizen|permanent resident|residents?)|\\b(based|located|work) in canada\\b|\\bcanada\\b)");

    static String rootOf(String url) {
        String h = com.myjobview.core.CareersCrawlerAccess.host(url);
        return h == null ? null : com.myjobview.core.CareersCrawlerAccess.rootDomain(h);
    }

    /** First short line of a card/posting that reads as a place we recognize. */
    static String locationLine(String text, String title) {
        if (text == null) return null;
        for (String line : text.split("\\R|\\s[|·•]\\s")) {
            String l = line.strip();
            if (title != null && l.startsWith(title.strip()) && l.length() > title.strip().length()) l = l.substring(title.strip().length());
            l = l.replaceAll("\\t+", ", ").replaceAll("^[,\\s]+|[,\\s]+$", "");
            if (l.isEmpty() || l.length() > 80 || l.equalsIgnoreCase(title == null ? "" : title.strip())) continue;
            if (JobFilters.locationType(l, false) != null) return l;
        }
        return null;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
