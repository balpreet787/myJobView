package com.myjobview.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CrawlerPatternsTest {

    private static String found(String html) {
        return DiscoveryService.match(html, "https://example.com/careers").map(f -> f.ats() + ":" + f.slug()).orElse(null);
    }

    @Test
    void boardPatterns() {
        assertEquals("rippling:pgicareers", found("<iframe src=\"https://ats.rippling.com/embed/pgicareers/jobs?s=1\">"));
        assertEquals("rippling:d-wave", found("https://ats.rippling.com/en-GB/d-wave/jobs"));
        assertEquals("jazzhr:saltworkstech", found("<a href=\"https://saltworkstech.applytojob.com/apply/F66PSXtnrO/X\">"));
        assertEquals("breezy:pagefreezer-software-inc", found("//assets-cdn.breezy.hr/x.js https://pagefreezer-software-inc.breezy.hr/embed/js?bzsrc=jswidget"));
        assertEquals("teamtailor:corvusenergy", found("https://corvusenergy.teamtailor.com/jobs"));
        assertEquals("greenhouse:lumen5", found("https://boards.greenhouse.io/embed/job_board/js?for=lumen5"));
        assertNull(found("https://app.breezy.hr/signin https://www.teamtailor.com/"));
        assertEquals("workable-job:1089F66138", found("<a href=\"https://apply.workable.com/j/1089F66138/apply\">"));
        assertEquals("workable:semios", found("https://apply.workable.com/semios/"));
        assertEquals("adp:5b36c411-2caf-42bb-add4-63afc8e7706c|9200686826445_2", found("workforcenow.adp.com/mascsr/default/mdf/recruitment/recruitment.html?cid=5b36c411-2caf-42bb-add4-63afc8e7706c&ccId=9200686826445_2&lang=en_CA"));
        assertEquals("adp:812e2e6b-3e13-494b-9abe-72b6ef39cd69|19000101_000001", found("recruitment.html?cid=812e2e6b-3e13-494b-9abe-72b6ef39cd69&#038;ccId=19000101_000001"));
        assertEquals("dayforce:ltsa", found("https://www.dayforcehcm.com/CandidatePortal/en-US/ltsa/"));
        assertEquals("dayforce:redlen", found("https://jobs.dayforcehcm.com/en-US/redlen/CANDIDATEPORTAL"));
        assertEquals("dayforce:kardium", found("https://jobs.dayforcehcm.com/api/geo/kardium/jobposting/search"));
        assertEquals("ukg:recruiting.ultipro.ca|MAC5000MCDW|664818ff-3594-4bec-9f30-3394e59e19f3",
                found("<a href=\"https://recruiting.ultipro.ca/MAC5000MCDW/JobBoard/664818ff-3594-4bec-9f30-3394e59e19f3/?q=\">"));
    }

    @Test
    void jobTitles() {
        assertTrue(CareersCrawler.looksLikeJob("Full Stack Developer"));
        assertTrue(CareersCrawler.looksLikeJob("Software Engineer, Platform"));
        assertTrue(CareersCrawler.looksLikeJob("Controls and Automation Engineer"));
        assertFalse(CareersCrawler.looksLikeJob("Careers"));
        assertFalse(CareersCrawler.looksLikeJob("Apply now"));
        assertFalse(CareersCrawler.looksLikeJob("Our story"));
    }

    @Test
    void domains() {
        assertEquals("example.com", CareersCrawler.rootDomain("careers.example.com"));
        assertEquals("example.co.uk", CareersCrawler.rootDomain("www.example.co.uk"));
        assertEquals("example.ca", CareersCrawler.rootDomain("example.ca"));
    }

    @Test
    void siteLocations() {
        assertEquals("Richmond, BC, Canada", com.myjobview.ats.SiteClientAccess.locationLine("Full Stack Developer\nRichmond, BC, Canada\nFull-time", "Full Stack Developer"));
        assertNull(com.myjobview.ats.SiteClientAccess.locationLine("Full Stack Developer\nEngineering\nFull-time", "Full Stack Developer"));
        assertEquals("Engineering, Coquitlam, BC, Canada", com.myjobview.ats.SiteClientAccess.locationLine(
                "Senior Software Engineer\tEngineering\tCoquitlam\tBC\tCanada", "Senior Software Engineer"));
        assertEquals("Vancouver area (from posting text)", com.myjobview.ats.SiteClientAccess.mentioned(
                "About us\nYou'll join our team in our downtown Vancouver office three days a week."));
        assertNull(com.myjobview.ats.SiteClientAccess.mentioned("We are a fully distributed team across 90 countries."));
        assertEquals("BC office (posting says Canada, no city)", com.myjobview.ats.SiteClientAccess.mentioned(
                "Hybrid with in-person focus\nCAD $70k–$80k annualized\nBe a Canadian citizen or Canadian permanent resident"));
        assertEquals("bc", JobFilters.locationType("BC office (posting says Canada, no city)", false));
    }

    @Test
    void rssDate() {
        assertEquals("2026-12-02T14:21:18Z", Text.normalizeDate("Wed, 02 Dec 2026 15:21:18 +0100"));
    }
}
