package com.myjobview.core;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class Db {
    private final JdbcTemplate jdbc;

    public Db(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public JdbcTemplate jdbc() { return jdbc; }

    private static final RowMapper<Company> COMPANY = (rs, i) -> new Company(
            rs.getLong("id"), rs.getString("name"), rs.getString("domain"), rs.getString("category"),
            rs.getString("source"), rs.getString("ats"), rs.getString("ats_slug"), rs.getString("discovery"),
            rs.getString("careers_url"), rs.getInt("enabled") == 1, rs.getString("discovered_at"),
            rs.getString("scraped_at"), rs.getString("last_error"), rs.getInt("jobs_total"), rs.getInt("jobs_matched"),
            rs.getInt("canada_wide") == 1);

    // ---------- companies ----------

    public List<Company> companies() {
        return jdbc.query("SELECT * FROM company ORDER BY name COLLATE NOCASE", COMPANY);
    }

    public Optional<Company> company(long id) {
        return jdbc.query("SELECT * FROM company WHERE id=?", COMPANY, id).stream().findFirst();
    }

    public int companyCount() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM company", Integer.class);
        return n == null ? 0 : n;
    }

    /** Insert if no company with the same normalized name exists. Returns true when inserted. */
    public boolean insertCompany(String name, String domain, String category, String source, String ats, String slug, String discovery) {
        return jdbc.update("""
                INSERT OR IGNORE INTO company(name, norm_name, domain, category, source, ats, ats_slug, discovery, discovered_at)
                VALUES (?,?,?,?,?,?,?,?,?)""",
                name, Text.normName(name), blankToNull(domain), category, source, ats, slug, discovery,
                ats == null ? null : Text.now()) == 1;
    }

    public void setBoard(long id, String ats, String slug, String discovery, String careersUrl) {
        jdbc.update("UPDATE company SET ats=?, ats_slug=?, discovery=?, careers_url=COALESCE(?, careers_url), discovered_at=?, last_error=NULL,"
                        + " board_status=CASE WHEN ?='none' THEN board_status ELSE NULL END WHERE id=?",
                ats, slug, discovery, careersUrl, Text.now(), ats, id);
    }

    /** Why a company has no board (see CareersCrawler's status codes); null when unknown or it has one. */
    public void setBoardStatus(long id, String status) {
        jdbc.update("UPDATE company SET board_status=? WHERE id=?", status, id);
    }

    public void updateCompany(long id, String name, String domain, String category, String ats, String slug, boolean enabled) {
        jdbc.update("UPDATE company SET name=?, domain=?, category=?, ats=?, ats_slug=?, enabled=?, discovery=CASE WHEN ? IS NOT NULL AND ? <> COALESCE(ats,'') THEN 'manual' ELSE discovery END WHERE id=?",
                name, blankToNull(domain), category, blankToNull(ats), blankToNull(slug), enabled ? 1 : 0, ats, ats, id);
    }

    public void markScraped(long id, int total, int matched, String error) {
        jdbc.update("UPDATE company SET scraped_at=?, jobs_total=?, jobs_matched=?, last_error=? WHERE id=?",
                Text.now(), total, matched, error, id);
    }

    public void deleteCompany(long id) {
        jdbc.update("DELETE FROM company WHERE id=?", id);
    }

    // ---------- jobs ----------

    public record ExistingJob(long id, String descriptionHash) {}

    public Map<String, Long> jobIdsByExternal(long companyId) {
        Map<String, Long> m = new java.util.HashMap<>();
        jdbc.query("SELECT id, external_id FROM job WHERE company_id=?", rs -> {
            m.put(rs.getString("external_id"), rs.getLong("id"));
        }, companyId);
        return m;
    }

    public long insertJob(long companyId, String externalId, String title, String location, String locationType,
                          String url, String description, String postedAt, String level, Double minYears) {
        String now = Text.now();
        jdbc.update("""
                INSERT INTO job(company_id, external_id, title, location, location_type, url, description, posted_at,
                                first_seen, last_seen, active, level, min_years)
                VALUES (?,?,?,?,?,?,?,?,?,?,1,?,?)""",
                companyId, externalId, title, location, locationType, url, description, Text.normalizeDate(postedAt), now, now, level, minYears);
        Long id = jdbc.queryForObject("SELECT id FROM job WHERE company_id=? AND external_id=?", Long.class, companyId, externalId);
        return id == null ? -1 : id;
    }

    /** Marks a job as still listed. Returns true when its title changed (so its level and score need recomputing). */
    public boolean touchJob(long id, String title, String location, String locationType, String url, String postedAt) {
        String old = jdbc.queryForObject("SELECT title FROM job WHERE id=?", String.class, id);
        // posted_at is filled in if we didn't have it (older rows, or a parser fix), but never overwritten.
        jdbc.update("UPDATE job SET last_seen=?, active=1, title=?, location=?, location_type=?, url=?, posted_at=COALESCE(posted_at, ?) WHERE id=?",
                Text.now(), title, location, locationType, url, Text.normalizeDate(postedAt), id);
        return old != null && !old.equals(title);
    }

    /** Jobs not seen in this scrape are closed; their tracking status is kept. */
    public int deactivateMissing(long companyId, java.util.Collection<Long> seenIds) {
        if (seenIds.isEmpty()) {
            return jdbc.update("UPDATE job SET active=0 WHERE company_id=? AND active=1", companyId);
        }
        String in = String.join(",", seenIds.stream().map(String::valueOf).toList());
        return jdbc.update("UPDATE job SET active=0 WHERE company_id=? AND active=1 AND id NOT IN (" + in + ")", companyId);
    }

    public void saveScore(long id, int score, String verdict, String breakdownJson, byte[] embedding) {
        jdbc.update("UPDATE job SET score=?, verdict=?, breakdown=?, embedding=COALESCE(?, embedding) WHERE id=?",
                score, verdict, breakdownJson, embedding, id);
    }

    public static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
