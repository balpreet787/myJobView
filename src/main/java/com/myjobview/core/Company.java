package com.myjobview.core;

public record Company(
        long id,
        String name,
        String domain,
        String category,
        String source,
        String ats,
        String atsSlug,
        String discovery,
        String careersUrl,
        boolean enabled,
        String discoveredAt,
        String scrapedAt,
        String lastError,
        int jobsTotal,
        int jobsMatched,
        boolean canadaWide) {

    public boolean hasBoard() {
        return ats != null && !ats.isBlank() && !"none".equals(ats) && atsSlug != null && !atsSlug.isBlank();
    }
}
