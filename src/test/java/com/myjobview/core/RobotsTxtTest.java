package com.myjobview.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** robots.txt files as real job sites write them (shortened), read the RFC 9309 way. */
class RobotsTxtTest {
    private static RobotsTxt parse(String s) { return RobotsTxt.parse(s, "myJobView"); }

    @Test
    void longestMatchWinsNotFirstLine() {
        // apply.careers.microsoft.com / Eightfold sites
        RobotsTxt r = parse("User-agent: *\nDisallow: /\nAllow: /$\nAllow: /careers\nAllow: /api/apply\nAllow: /api/pcsx\n");
        assertTrue(r.allows("/api/pcsx/search?domain=microsoft.com&location=Canada&start=0"));
        assertTrue(r.allows("/api/apply/v2/jobs?domain=netflix.com"));
        assertTrue(r.allows("/careers/job/123"));
        assertTrue(r.allows("/"));
        assertFalse(r.allows("/candidate/profile"));
        assertFalse(r.allows("/x"));
    }

    @Test
    void wildcardsAndMoreSpecificDisallow() {
        // recruiting.ultipro.com (UKG): the board page is allowed, its search endpoint is not
        RobotsTxt r = parse("User-agent: *\nDisallow: /\nAllow: */JobBoard/\nDisallow: */JobBoardView\nDisallow: */JobBoard/*/Styles\n");
        assertTrue(r.allows("/VAN5000VCSCU/JobBoard/a46cbdaa-ca2c-49b6-8d2b-e0ceaafa0e25/"));
        assertTrue(r.allows("/VAN5000VCSCU/JobBoard/a46cbdaa/OpportunityDetail?opportunityId=42"));
        assertFalse(r.allows("/VAN5000VCSCU/JobBoard/a46cbdaa/JobBoardView/LoadSearchResults"));
        assertFalse(r.allows("/VAN5000VCSCU/JobBoard/a46cbdaa/Styles/x.css"));
        assertFalse(r.allows("/VAN5000VCSCU/other"));
    }

    @Test
    void otherAgentsGroupDoesNotApplyToUs() {
        // api.smartrecruiters.com: only LinkedIn's crawler may read the postings API
        RobotsTxt r = parse("User-agent: LinkedInBot\nAllow: /v1/companies/\n\nUser-agent: *\nDisallow: /\n");
        assertFalse(r.allows("/v1/companies/BoschGroup/postings?limit=100"));
    }

    @Test
    void ourOwnGroupReplacesTheStarGroup() {
        RobotsTxt r = parse("User-agent: *\nDisallow: /\n\nUser-agent: myjobview/2.0\nDisallow: /private\n");
        assertTrue(r.allows("/jobs"));
        assertFalse(r.allows("/private/x"));
    }

    @Test
    void sharedGroupsCommentsAndEmptyRules() {
        RobotsTxt r = parse("# comment\r\nUser-agent: Googlebot\r\nUser-agent: *  # everyone\r\nDisallow: /search # no search\r\nDisallow:\r\n");
        assertFalse(r.allows("/search/?q=java"));
        assertTrue(r.allows("/jobs/123"));
        assertTrue(parse("User-agent: *\nDisallow:\n").allows("/anything"));
        assertTrue(parse("Disallow: /\n").allows("/x"), "rules before any user-agent line belong to no group");
        assertTrue(parse("").allows("/x"));
        assertTrue(parse("<html><body>Not a robots file</body></html>").allows("/x"));
    }

    @Test
    void queryPatternsAndEndAnchor() {
        // jobs.sap.com: no searches, everything else (sitemap, job pages) is fine
        RobotsTxt sap = parse("User-agent: *\nAllow: /\nDisallow: /*?q=\nDisallow: /*&q=\n");
        assertFalse(sap.allows("/search/?q=software&locationsearch=Vancouver"));
        assertFalse(sap.allows("/search/?x=1&q=software"));
        assertTrue(sap.allows("/sitemap.xml"));
        assertTrue(sap.allows("/job/Vancouver-Platform-Engineer-BC-V6B-1A9/1234/"));

        RobotsTxt pdf = parse("User-agent: *\nDisallow: /*.pdf$\n");
        assertFalse(pdf.allows("/files/posting.pdf"));
        assertTrue(pdf.allows("/files/posting.pdf?download=1"));
    }

    @Test
    void tieGoesToAllowAndRobotsTxtItselfIsAllowed() {
        RobotsTxt r = parse("User-agent: *\nDisallow: /careers\nAllow: /careers\n");
        assertTrue(r.allows("/careers/list"));
        assertTrue(RobotsTxt.DISALLOW_ALL.allows("/robots.txt"));
        assertFalse(RobotsTxt.DISALLOW_ALL.allows("/"));
        assertTrue(RobotsTxt.ALLOW_ALL.allows("/x"));
    }

    @Test
    void percentEncodingIsCompared() {
        RobotsTxt r = parse("User-agent: *\nDisallow: /caf%C3%A9\nDisallow: /a%2Db\n");
        assertFalse(r.allows("/café/menu"));
        assertFalse(r.allows("/caf%c3%a9"));
        assertFalse(r.allows("/a-b"), "%2D is an unreserved character, so it equals '-'");
        assertTrue(r.allows("/cafe"));
    }

    @Test
    void exceptionsCoverOnlyTheListedBoards() {
        var prefixes = Http.exceptionPrefixes(java.util.List.of(
                "# MDA Space", "https://recruiting.ultipro.ca/MAC5000MCDW/", "", "  https://Photonic.PinpointHQ.com  ",
                "https://example.com/ABC", "#https://recruiting.ultipro.ca/FIR5000/", "not a url"));
        assertEquals(3, prefixes.size());
        assertTrue(Http.underAny(java.net.URI.create(
                "https://recruiting.ultipro.ca/MAC5000MCDW/JobBoard/664818ff/JobBoardView/LoadSearchResults"), prefixes));
        assertTrue(Http.underAny(java.net.URI.create("https://photonic.pinpointhq.com/postings.json"), prefixes));
        assertTrue(Http.underAny(java.net.URI.create("https://example.com/ABC?x=1"), prefixes));
        assertTrue(Http.underAny(java.net.URI.create("https://example.com/ABC/d"), prefixes));
        // Same host, other tenants and look-alike hosts are still checked.
        assertFalse(Http.underAny(java.net.URI.create("https://recruiting.ultipro.ca/FIR5000/JobBoard/e90b/"), prefixes));
        assertFalse(Http.underAny(java.net.URI.create("https://recruiting.ultipro.ca/MAC5000MCDWX/JobBoard/1/"), prefixes));
        assertFalse(Http.underAny(java.net.URI.create("https://example.com/ABCD"), prefixes));
        assertFalse(Http.underAny(java.net.URI.create("https://photonic.pinpointhq.com.example.net/postings.json"), prefixes));
        assertFalse(Http.underAny(java.net.URI.create("http://photonic.pinpointhq.com/postings.json"), prefixes));
    }
}
