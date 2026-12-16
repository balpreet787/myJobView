package com.myjobview.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads src/main/resources/seed/companies.csv into the DB. Safe to re-run: existing companies
 * (matched by normalized name) are left alone, so edits made in the dashboard are kept.
 */
@Component
public class SeedLoader {
    private static final Logger log = LoggerFactory.getLogger(SeedLoader.class);
    private final Db db;

    public SeedLoader(Db db) { this.db = db; }

    public int load() throws Exception {
        migrate();
        int added = 0;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new ClassPathResource("seed/companies.csv").getInputStream(), StandardCharsets.UTF_8))) {
            r.readLine(); // header: name,domain,category,source
            String line;
            while ((line = r.readLine()) != null) {
                List<String> f = parseCsv(line);
                if (f.size() < 4 || f.get(0).isBlank()) continue;
                if (db.insertCompany(f.get(0), f.get(1), f.get(2), f.get(3), null, null, null)) added++;
            }
        }
        int boards = applyKnownBoards();
        int big = applyBigCompanies();
        applyNoLayoffs();
        log.info("Seed: {} new companies (total {}), {} known boards applied, {} big employers set to Canada-wide", added, db.companyCount(), boards, big);
        return added;
    }

    /**
     * seed/boards.csv pins the board for big employers with custom career sites. It only overrides companies
     * with no board, a failed lookup, or a guessed slug, so boards set by hand in the dashboard are kept.
     */
    private int applyKnownBoards() throws Exception {
        int n = 0;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new ClassPathResource("seed/boards.csv").getInputStream(), StandardCharsets.UTF_8))) {
            r.readLine(); // header: name,ats,slug
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) continue;
                List<String> f = parseCsv(line);
                if (f.size() < 3) continue;
                String norm = Text.normName(f.get(0));
                String override = "(ats IS NULL OR ats='none' OR discovery IN ('not-found','slug-guess','known-board','browser'))";
                if (f.get(1).equals("none")) { // checked by hand: no usable board (slug = the reason shown in the company list)
                    n += db.jdbc().update("UPDATE company SET ats='none', ats_slug=NULL, discovery='known-none', board_status=?, last_error=NULL"
                            + " WHERE norm_name=? AND " + override + " AND discovery IS NOT 'known-none'", f.get(2).isBlank() ? "no-openings" : f.get(2), norm);
                } else if (f.get(1).equals("disabled")) {
                    n += db.jdbc().update("UPDATE company SET enabled=0 WHERE norm_name=? AND enabled=1 AND " + override, norm);
                } else {
                    n += db.jdbc().update("UPDATE company SET ats=?, ats_slug=?, discovery='known-board', last_error=NULL WHERE norm_name=? AND "
                            + override + " AND NOT (ats IS ? AND ats_slug IS ?)", f.get(1), f.get(2), norm, f.get(1), f.get(2));
                }
            }
        }
        return n;
    }

    /** Columns added after the first release (CREATE TABLE IF NOT EXISTS won't add them to an existing DB). */
    private void migrate() {
        List<String> cols = db.jdbc().queryForList("SELECT name FROM pragma_table_info('company')", String.class);
        if (!cols.contains("canada_wide")) db.jdbc().execute("ALTER TABLE company ADD COLUMN canada_wide INTEGER");
        if (!cols.contains("website_checked_at")) db.jdbc().execute("ALTER TABLE company ADD COLUMN website_checked_at TEXT");
        if (!cols.contains("board_status")) db.jdbc().execute("ALTER TABLE company ADD COLUMN board_status TEXT");
        if (!cols.contains("no_layoffs")) db.jdbc().execute("ALTER TABLE company ADD COLUMN no_layoffs INTEGER NOT NULL DEFAULT 0");
        List<String> jobCols = db.jdbc().queryForList("SELECT name FROM pragma_table_info('job')", String.class);
        if (!jobCols.contains("salary")) {
            db.jdbc().execute("ALTER TABLE job ADD COLUMN salary TEXT");
            for (var row : db.jdbc().queryForList("SELECT id, description FROM job WHERE description LIKE '%$%'")) {
                String s = JobFilters.salary((String) row.get("description"));
                if (s != null) db.jdbc().update("UPDATE job SET salary=? WHERE id=?", s, row.get("id"));
            }
        }
        if (!jobCols.contains("docs_dir")) db.jdbc().execute("ALTER TABLE job ADD COLUMN docs_dir TEXT");
        // Older rows stored posting dates as each job system reported them; normalize to ISO.
        for (var row : db.jdbc().queryForList("SELECT id, posted_at FROM job WHERE posted_at IS NOT NULL AND posted_at NOT GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'"
                + " AND posted_at NOT GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]T*Z'")) {
            db.jdbc().update("UPDATE job SET posted_at=? WHERE id=?", Text.normalizeDate((String) row.get("posted_at")), row.get("id"));
        }
    }

    /** Marks big employers Canada-wide unless the user already chose (canada_wide is only NULL until set). */
    private int applyBigCompanies() throws Exception {
        List<String> names = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new ClassPathResource("seed/big.txt").getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (!line.isBlank() && !line.startsWith("#")) names.add(Text.normName(line.trim()));
            }
        }
        int n = db.jdbc().update("UPDATE company SET canada_wide=1 WHERE canada_wide IS NULL AND category IN ('office','remote-ca')");
        for (String norm : names) n += db.jdbc().update("UPDATE company SET canada_wide=1 WHERE canada_wide IS NULL AND norm_name=?", norm);
        return n;
    }

    /** seed/no_layoffs.txt is the whole list: companies on it get the checkmark, all others lose it. */
    private void applyNoLayoffs() throws Exception {
        db.jdbc().update("UPDATE company SET no_layoffs=0 WHERE no_layoffs=1");
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new ClassPathResource("seed/no_layoffs.txt").getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (!line.isBlank() && !line.startsWith("#"))
                    db.jdbc().update("UPDATE company SET no_layoffs=1 WHERE norm_name=?", Text.normName(line.trim()));
            }
        }
    }

    static List<String> parseCsv(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (q) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') { cur.append('"'); i++; }
                else if (c == '"') q = false;
                else cur.append(c);
            } else if (c == '"') q = true;
            else if (c == ',') { out.add(cur.toString()); cur.setLength(0); }
            else cur.append(c);
        }
        out.add(cur.toString());
        return out;
    }
}
