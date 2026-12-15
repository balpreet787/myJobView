package com.myjobview.ats;

import java.util.List;
import java.util.Optional;

/** A job-board vendor (Greenhouse, Lever, ...) that exposes a public JSON feed. */
public interface AtsClient {

    /** Short id stored in company.ats, e.g. "greenhouse". */
    String id();

    /** All postings on the board. May omit descriptions if the vendor needs a per-job call. */
    List<JobPosting> list(String slug) throws Exception;

    /** Fill in the description for a posting that passed the title/location filters. */
    default JobPosting withDescription(String slug, JobPosting p) throws Exception {
        return p;
    }

    /** Public URL people can open to see the board. */
    String boardUrl(String slug);

    /**
     * Check whether a board exists for a guessed slug. Returns the board's display name when the vendor
     * exposes one (empty string when it doesn't), or empty Optional when there is no such board.
     */
    default Optional<String> probe(String slug) throws Exception {
        return Optional.empty();
    }

    /** Whether guessing slugs from company names is reliable enough for this vendor. */
    default boolean probeable() {
        return false;
    }
}
