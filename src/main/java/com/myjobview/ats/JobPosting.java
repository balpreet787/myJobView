package com.myjobview.ats;

/**
 * One posting as returned by a job board, normalized across ATS vendors.
 * description may be null after list() for boards that need a second call per job (see AtsClient#withDescription).
 */
public record JobPosting(
        String externalId,
        String title,
        String location,
        String url,
        String description,
        String postedAt,
        boolean remote) {

    public JobPosting withDescription(String d) {
        return new JobPosting(externalId, title, location, url, d, postedAt, remote);
    }

    public JobPosting withLocation(String loc) {
        return new JobPosting(externalId, title, loc, url, description, postedAt, remote);
    }
}
