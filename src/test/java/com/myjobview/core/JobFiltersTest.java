package com.myjobview.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JobFiltersTest {

    @Test
    void softwareRoles() {
        assertTrue(JobFilters.isSoftwareRole("Software Engineer"));
        assertTrue(JobFilters.isSoftwareRole("Junior Full Stack Developer"));
        assertTrue(JobFilters.isSoftwareRole("Software Development Engineer"));
        assertTrue(JobFilters.isSoftwareRole("QA Automation Engineer"));
        assertTrue(JobFilters.isSoftwareRole("Backend Engineer, Payments"));
        assertTrue(JobFilters.isSoftwareRole("Gameplay Programmer"));
        assertTrue(JobFilters.isSoftwareRole("Site Reliability Engineer"));
        assertFalse(JobFilters.isSoftwareRole("Mechanical Engineer"));
        assertFalse(JobFilters.isSoftwareRole("Software Engineering Manager"));
        assertFalse(JobFilters.isSoftwareRole("Solutions Engineer"));
        assertFalse(JobFilters.isSoftwareRole("Account Executive"));
        assertFalse(JobFilters.isSoftwareRole("Electrical Engineer II"));
    }

    @Test
    void locations() {
        assertNull(JobFilters.locationType("Vancouver, United States of America", false));
        assertNull(JobFilters.locationType("Vancouver, WA", false));
        assertEquals("vancouver", JobFilters.locationType("Vancouver, British Columbia, Canada", false));
        assertEquals("vancouver", JobFilters.locationType("Burnaby, BC", false));
        assertEquals("vancouver", JobFilters.locationType("San Francisco; Vancouver, BC", false));
        assertEquals("vancouver", JobFilters.locationType("CA, BC, Vancouver", false));
        assertNull(JobFilters.locationType("Vancouver, WA", false));
        assertEquals("canada", JobFilters.locationType("Toronto, ON", false));
        assertEquals("canada", JobFilters.locationType("Canada, Ontario, Greater Toronto", false));
        assertEquals("canada", JobFilters.locationType("Waterloo, Canada", false));
        assertNull(JobFilters.locationType("Austin, TX, USA", false));
        assertNull(JobFilters.locationType("London, United Kingdom", false));
        assertEquals("bc", JobFilters.locationType("Victoria, Canada", false));
        assertEquals("bc", JobFilters.locationType("Kelowna", false));
        assertEquals("bc", JobFilters.locationType("Prince George, British Columbia", false));
        assertNull(JobFilters.locationType("Remote - US", true));
        assertEquals("remote-canada", JobFilters.locationType("Remote - Canada", false));
        assertEquals("remote-canada", JobFilters.locationType("Canada", false));
        assertEquals("bc", JobFilters.locationType("Victoria, BC", false));
    }

    @Test
    void titlesTheFilterUsedToDrop() {
        assertTrue(JobFilters.isSoftwareRole("Android / Linux Networking - Software Eng"));
        assertTrue(JobFilters.isSoftwareRole("Pipeline TD"));
        assertTrue(JobFilters.isSoftwareRole("Experienced Pipeline TD"));
        assertTrue(JobFilters.isSoftwareRole("Pipeline Technical Director"));
        assertTrue(JobFilters.isSoftwareRole("Consultant, Java Back End Development"));
        assertTrue(JobFilters.isSoftwareRole("Performance Tester"));
        assertFalse(JobFilters.isSoftwareRole("Pipeline Supervisor"));
        assertFalse(JobFilters.isSoftwareRole("Pipeline TD Supervisor"));
        assertFalse(JobFilters.isSoftwareRole("Lighting TD"));
        assertFalse(JobFilters.isSoftwareRole("Business Development Representative"));
        assertFalse(JobFilters.isSoftwareRole("Learning & Development Partner"));
        assertFalse(JobFilters.isSoftwareRole("Engineer, Asset Management"));
        assertTrue(JobFilters.isSoftwareRole("Software Engineer, Asset Management Platform"));
        assertTrue(JobFilters.isSoftwareRole("Engineer - Payments"));
        assertTrue(JobFilters.isSoftwareRole("Java Developer - Asset Management"));
        assertTrue(JobFilters.isSoftwareRole(".NET Development Consultant"));
        assertFalse(JobFilters.isSoftwareRole("Engineer, Substation"));
        assertFalse(JobFilters.isSoftwareRole("Supervisor - Software Development"));
        assertFalse(JobFilters.isSoftwareRole("Team Lead, Software Development"));
    }

    @Test
    void placesThatOnlyLookCanadian() {
        assertNull(JobFilters.locationType("Lima, LIM, PE, 15047", false));
        assertNull(JobFilters.locationType("San Isidro, LIM, PE", false));
        assertNull(JobFilters.locationType("Amsterdam, NL, 1083 HP", false));
        assertNull(JobFilters.locationType("Barendrecht, NL, 2991 LT", false));
        assertEquals("canada", JobFilters.locationType("St. John's, NL, CA", false));
        assertEquals("canada", JobFilters.locationType("Charlottetown, PE", false));
        assertEquals("canada", JobFilters.locationType("Toronto, ON; Lima, LIM, PE", false));
    }

    @Test
    void remoteWordings() {
        assertEquals("remote-canada", JobFilters.locationType("Remote-NAMER", true));
        assertEquals("remote-canada", JobFilters.locationType("NAMER and LatAm", true));
        assertNull(JobFilters.locationType("Remote", true));
        assertTrue(JobFilters.isBareRemote("Remote"));
        assertTrue(JobFilters.isBareRemote(" (Remote) "));
        assertTrue(JobFilters.isBareRemote("Fully Remote"));
        assertFalse(JobFilters.isBareRemote("Remote - US"));
        assertFalse(JobFilters.isBareRemote(null));
        assertEquals("remote-canada", JobFilters.locationType("Software Developer - Remote Canada", "Toronto, ON", false));
        assertEquals("remote-canada", JobFilters.locationType("BC, Senior Pipeline Engineer, AI Tools", "Remote", true));
        // "(Remote) - Ontario" is remote within Ontario: not open to someone in BC, so it stays an Ontario job.
        assertEquals("canada", JobFilters.locationType("Product Developer (Remote) - Ontario", "Ontario", false));
        assertNull(JobFilters.locationType("Senior Software Engineer, Backend", "Remote", true));
        assertNull(JobFilters.locationType("Software Engineer (Can be remote)", "Remote", true));
        assertEquals("remote-canada", JobFilters.locationType("Software Development Engineer (CAN)", "Remote", true));
        assertEquals("vancouver", JobFilters.locationType("Software Engineer (Remote)", "Vancouver, BC", true));
    }

    @Test
    void levelsAndYears() {
        assertEquals("senior", JobFilters.level("Senior Software Engineer", "", null));
        assertEquals("junior", JobFilters.level("Software Engineer I", "", null));
        assertEquals("new_grad", JobFilters.level("Software Engineer, New Grad 2027", "", null));
        assertEquals("intermediate", JobFilters.level("Software Developer II", "", null));
        assertEquals("intern", JobFilters.level("Software Engineering Intern (Co-op)", "", null));
        assertEquals(3.0, JobFilters.minYears("You have 3+ years of professional experience building APIs. 5+ years preferred experience."));
        assertEquals(2.0, JobFilters.minYears("2-4 years of software development experience"));
        assertNull(JobFilters.minYears("Our team of 40 engineers has grown 3x in 2 years."));
        assertEquals("senior", JobFilters.level("Software Engineer", "Requires 6+ years of experience with Java", 6.0));
    }

    @Test
    void careersPageMatching() {
        assertEquals("greenhouse", DiscoveryService.match("<script src=\"https://boards.greenhouse.io/embed/job_board/js?for=hootsuite\">", "x").orElseThrow().ats());
        assertEquals("hootsuite", DiscoveryService.match("https://boards.greenhouse.io/embed/job_board/js?for=hootsuite", "x").orElseThrow().slug());
        assertEquals("arcteryx.com", DiscoveryService.match("<a href=\"https://jobs.lever.co/arcteryx.com\">", "x").orElseThrow().slug());
        assertEquals("workday|wd5|Workday", DiscoveryService.match("https://workday.wd5.myworkdayjobs.com/en-US/Workday/job/x", "x").orElseThrow().slug());
        assertEquals("jobber", DiscoveryService.match("https://jobs.ashbyhq.com/jobber", "x").orElseThrow().slug());
    }

    @Test
    void dates() {
        assertEquals("2026-11-20T01:25:55.438Z", Text.normalizeDate("2026-11-20T01:25:55.438Z"));
        assertEquals("2026-05-28T21:48:18Z", Text.normalizeDate("2026-05-28T17:48:18-04:00"));
        assertEquals("2026-07-28T17:24:17.254Z", Text.normalizeDate("2026-07-28T10:24:17.254000-07:00"));
        assertEquals("2026-11-25", Text.normalizeDate("2026-11-25"));
        assertEquals("2026-10-23T18:20:00Z", Text.normalizeDate("2026-10-23 06:20 PM"));
        assertEquals("2026-11-27T20:30:04Z", Text.normalizeDate("2026-11-27 20:30:04 UTC"));
        assertEquals("2026-11-11", Text.normalizeDate("Nov 11, 2026"));
        assertNull(Text.normalizeDate("yesterday-ish"));
    }

    @Test
    void auditedRules() {
        // titles wrongly dropped before
        assertTrue(JobFilters.isSoftwareRole("Software Dev QA Specialist"));
        assertTrue(JobFilters.isSoftwareRole("QA Analyst"));
        assertTrue(JobFilters.isSoftwareRole("Member of Technical Staff, Search"));
        assertTrue(JobFilters.isSoftwareRole("Engineer - Payments"));
        assertTrue(JobFilters.isSoftwareRole("Développeur(se) Logiciel Android"));
        assertTrue(JobFilters.isSoftwareRole("Intern Engineer - Inference Runtime"));
        assertTrue(JobFilters.isSoftwareRole("Product Engineer"));
        assertTrue(JobFilters.isSoftwareRole("Satellite Flight Software (FSW) Systems Engineer"));
        // non-software kept before
        assertFalse(JobFilters.isSoftwareRole("Junior Electronics Validation and Test Engineer/Designer"));
        assertFalse(JobFilters.isSoftwareRole("Release Train Engineer"));
        assertFalse(JobFilters.isSoftwareRole("Applications Engineer"));
        assertFalse(JobFilters.isSoftwareRole("Data Analyst Intern"));
        // levels
        assertEquals("unspecified", JobFilters.level("Member of Technical Staff", null, null));
        assertEquals("senior", JobFilters.level("Software Engineer 3", null, null));
        assertEquals("senior", JobFilters.level("Software Engineer", "5+ years building production software. 1+ year of GenAI.", JobFilters.minYears("5+ years building production software. 1+ year of GenAI.")));
        assertEquals(0.0, JobFilters.minYears("0-2 years of experience"));
        assertEquals(4.0, JobFilters.minYears("You have four or more years of experience in Java"));
        // locations
        assertNull(JobFilters.locationType("USA-MA-Burlington", false));
        assertEquals("canada", JobFilters.locationType("Richmond Hill, ON", false));
        assertNull(JobFilters.locationType("Vancouver, WA, United States", false));
        assertEquals("vancouver", JobFilters.locationType("Seattle, WA; Vancouver, BC", false));
        assertEquals("remote-canada", JobFilters.locationType("Remote, Global", false));
        assertNull(JobFilters.locationType("Remote - United States", false));
    }

    @Test
    void salary() {
        assertEquals("$120k–$150k", JobFilters.salary("The base salary range is $120,000 - $150,000 per year."));
        assertEquals("$210k–$250k", JobFilters.salary("expected base salary range for this role is: Vancouver: $210-250k"));
        assertEquals("$110k–$130k", JobFilters.salary("including commission and/or bonuses, is $110,000-$130,000 CAD."));
        assertEquals("$153k–$376k USD", JobFilters.salary("Compensation: $153K – $376K USD"));
        assertEquals("$22–$28/hr", JobFilters.salary("Pay: $22 to $28 per hour"));
        assertEquals("$6000–$7500/mo", JobFilters.salary("salary for this position is CA$6000 - CA$7500 monthly."));
        assertEquals("$95k", JobFilters.salary("Salary: $95,000 annually"));
        assertNull(JobFilters.salary("We raised $100M in Series C financing, bringing total funding to $250M."));
        assertNull(JobFilters.salary("We match up to $2,000 annually and offer a $500 home office stipend."));
        assertNull(JobFilters.salary("No pay info here."));
        assertEquals("$165k–$225k USD", JobFilters.salary("USA base pay range (CA, WA, NY) per year: $165,000 - $225,000"));
    }

    @Test
    void salaryWithACurrencyCodeInsteadOfADollarSign() {
        // Amazon: one figure or a range per location, no "$"
        assertEquals("$119k", JobFilters.salary("The starting pay for this position is listed below. In addition, Amazon offers "
                + "basic life insurance.\n\nVancouver, BC, CAN - 118,600.00 CAD Annually"));
        assertEquals("$115k–$192k", JobFilters.salary("hiring status.\n\nCAN, BC, Vancouver - 114,800.00 - 191,800.00 CAD annually"));
        assertEquals("$132k–$150k", JobFilters.salary("The expected base salary range for this role is 131,800 - 150,000 CAD."));
        assertEquals("$115k–$162k", JobFilters.salary(
                "Annual Salary Range for jobs which could be performed in Canada CAD 114,890.00-162,190.00 Salary range"));
        assertEquals("$132k–$198k", JobFilters.salary("is expected to be between CAD 132,000 and CAD 198,000 per year"));
        assertEquals("$65k–$85k USD", JobFilters.salary("Base salary of USD 65,000–85,000 (United States)"));
        assertEquals("$31.50/hr", JobFilters.salary("Toronto, ON, CAN - 31.50 CAD hourly"));
        // Minimum - midpoint - maximum (TELUS, Thales)
        assertEquals("$40k–$74k", JobFilters.salary("Salary Range: 39,900.00 - 57,000.00 - 74,100.00 CAD Annual"));
        // Already marked with a $, written with spaces (Siemens, Lightspeed)
        assertEquals("$90k–$140k", JobFilters.salary("Salary is commensurate with experience, and ranges between $ 90,000 CAD - $ 140,000 CAD, excluding bonus"));
        assertEquals("$130k–$155k", JobFilters.salary("base salary ranges between $130,000 - $ 155,000 CAD excluding bonus and benefits"));
        assertEquals("$140k–$150k", JobFilters.salary("total compensation for this position to be in the range of $140 000 TO $150 000 CAD."));
        // Not pay
        assertNull(JobFilters.salary("Personal learning and development budget of USD 2,000 per year"));
        assertNull(JobFilters.salary("We are a team of 250 people in 12 countries, founded in 2015."));
    }

    @Test
    void salaryPrefersTheCanadianRange() {
        // Quora, Thomson Reuters, Later: the US range first, then the Canadian one in CAD
        assertEquals("$125k–$143k", JobFilters.salary("- US candidates only: For US based applicants, the salary range is $97,600 - "
                + "$139,000 USD + equity + benefits. - Canada candidates only: For Toronto and Vancouver based applicants, "
                + "the salary range is $125,320 - $142,783 CAD + equity + benefits."));
        assertEquals("$87k–$137k", JobFilters.salary("For any eligible US locations, unless otherwise noted, the base compensation "
                + "range for this role is $82,000 USD - $152,200 USD.\nFor Ontario, Canada, the base compensation range for "
                + "this role is $87,400 CAD - $137,400 CAD."));
        assertEquals("$110k–$160k", JobFilters.salary("For candidates located in the US: $125,000-205,000 USD For candidates "
                + "located in the Canada: $110,000-160,000 CAD"));
        // Planet Labs: several US ranges before the Canadian one
        assertEquals("$117k–$146k", JobFilters.salary("San Francisco Salary Range $162,600—$203,200 USD US National Salary "
                + "Range $142,800—$178,500 USD Canada Salary Range $116,700—$145,900 CAD"));
        // One line per location, only the first near the word "salary" (Amazon has no "$" at all)
        assertEquals("$115k–$192k", JobFilters.salary("The base salary range for this position is listed below.\n"
                + "USA, WA, Seattle - 129,300.00 - 223,600.00 USD annually\nCAN, BC, Vancouver - 114,800.00 - 191,800.00 CAD annually"));
        assertEquals("$156k–$183k", JobFilters.salary("The annual base salary range for this position is as follows: - SF Bay "
                + "Area, Los Angeles, Seattle, Portland, Boston, New York, and Washington, DC Metro: $170,000 - $200,000 USD - "
                + "All other US Locations: $153,000 - $180,000 USD - Canada: $156,000 - $183,000 CAD"));
        // Samsara, Solen: labelled after the figures
        assertEquals("$107k–$138k", JobFilters.salary(
                "Annual Base Salary $113,645 - $191,000 for the US and $106,675 - $138,050 for Canada."));
        assertEquals("$95k–$110k", JobFilters.salary(
                "Base salary of USD 65,000–85,000 (United States) or CAD 95,000–110,000 (Canada), depending on experience"));
        // Cloudflare: "For Canada based hires" starts the next line; it is not a label for the Washington DC range
        assertEquals("$150k–$206k", JobFilters.salary("• For Washington based hires: Estimated annual salary of $185,000 - "
                + "$254,000 • For Washington DC based hires: Estimated annual salary of $185,000 - $254,000 • For Canada "
                + "based hires: Estimated annual salary of $150,000 - $206,000 (CAD) Applications will be accepted"));
        // Databricks: the Canadian range is stated in US dollars
        assertEquals("$40–$52/hr USD", JobFilters.salary(
                "Local Pay Range $54—$60 USD. Based on the factors above, we anticipate the full range. Canada Pay Range $40—$52 USD"));
        // "(US$" marks the next figures' currency, not this range's place
        assertEquals("$130k–$160k", JobFilters.salary("Canada salary: $130,000 - $160,000 (US$95,000 - US$117,000)"));
        // The next range can start inside the last one's place ("US $90,000")
        assertDoesNotThrow(() -> JobFilters.salary("Salary $100,000 - $120,000 for the US $90,000 - $110,000 for Canada"));
        // A range for the US alone stays as it is
        assertEquals("$150k–$190k USD", JobFilters.salary("The US salary range is $150,000 - $190,000. We also hire in Toronto, Canada."));
    }

    @Test
    void postingAge() {
        java.time.LocalDate d = java.time.LocalDate.now();
        assertEquals(0, ScoringService.ageBucket(null));
        assertEquals(0, ScoringService.ageBucket(d.minusDays(10).toString()));
        assertEquals(1, ScoringService.ageBucket(d.minusDays(100) + "T00:00:00Z"));
        assertEquals(2, ScoringService.ageBucket(d.minusDays(200).toString()));
        assertEquals(3, ScoringService.ageBucket("2021-06-28"));
        assertEquals(0, ScoringService.ageBucket("garbage-date"));
    }
}
