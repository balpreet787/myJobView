package com.myjobview.core;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * The resume and cover letter you sent for a job, kept on disk in data/applications/"Company - Title"/ next to a
 * text copy of the posting, so you still have the details after the posting comes down.
 */
@Service
public class JobDocs {
    public static final Path ROOT = Path.of("data", "applications");
    private static final Map<String, String> KINDS = Map.of("resume", "Resume", "cover", "Cover Letter");
    private static final Set<String> EXTS = Set.of("pdf", "doc", "docx", "txt", "md", "rtf", "odt", "pages");
    private static final String INFO = "Posting.txt";

    private final Db db;

    public JobDocs(Db db) {
        this.db = db;
    }

    /** "Company - Title" with characters that aren't allowed in file names removed. */
    static String clean(String s) {
        String c = s.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        c = c.replaceAll("^\\.+", "");
        return c.length() > 90 ? c.substring(0, 90).trim() : c;
    }

    private Map<String, Object> job(long id) {
        return db.jdbc().queryForMap("""
                SELECT j.*, c.name AS company, c.domain AS company_domain FROM job j JOIN company c ON c.id=j.company_id
                WHERE j.id=?""", id);
    }

    /** The job's folder; picked (and remembered) on first upload. Same company and title in two cities get the city added. */
    private Path folder(Map<String, Object> j, boolean create) throws IOException {
        String saved = (String) j.get("docs_dir");
        if (saved != null) return ROOT.resolve(saved);
        if (!create) return null;
        String base = clean(j.get("company") + " - " + j.get("title"));
        String name = base;
        if (Files.exists(ROOT.resolve(name))) {
            String loc = j.get("location") == null ? "" : clean(String.valueOf(j.get("location")).split("[,;]")[0]);
            name = loc.isEmpty() ? base + " (" + j.get("id") + ")" : base + " (" + loc + ")";
            if (Files.exists(ROOT.resolve(name))) name = base + " (" + j.get("id") + ")";
        }
        Files.createDirectories(ROOT.resolve(name));
        db.jdbc().update("UPDATE job SET docs_dir=? WHERE id=?", name, j.get("id"));
        return ROOT.resolve(name);
    }

    private static String prefix(Path dir) {
        return dir.getFileName().toString() + " - ";
    }

    private static String ext(String filename) {
        int dot = filename == null ? -1 : filename.lastIndexOf('.');
        return dot < 0 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public Map<String, Object> save(long id, String kind, MultipartFile file) throws IOException {
        String label = KINDS.get(kind);
        if (label == null) throw new IllegalArgumentException("Unknown document type " + kind);
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("The file is empty");
        String ext = ext(file.getOriginalFilename());
        if (!EXTS.contains(ext)) throw new IllegalArgumentException("Use a PDF, Word, Pages, ODT, RTF, Markdown or text file");
        Map<String, Object> j = job(id);
        Path dir = folder(j, true);
        String stem = prefix(dir) + label;
        // A new upload replaces the previous one of the same kind, even if it had a different extension.
        try (var old = Files.list(dir)) {
            for (Path p : old.filter(p -> p.getFileName().toString().startsWith(stem + ".")).toList()) Files.delete(p);
        }
        try (InputStream in = file.getInputStream()) {
            Files.copy(in, dir.resolve(stem + "." + ext), StandardCopyOption.REPLACE_EXISTING);
        }
        writeInfo(j, dir);
        return list(id);
    }

    /** A plain-text copy of the posting and its details. Rewritten on each upload. */
    private void writeInfo(Map<String, Object> j, Path dir) throws IOException {
        StringBuilder b = new StringBuilder();
        b.append(j.get("company")).append(" - ").append(j.get("title")).append("\n\n");
        line(b, "Company", j.get("company"));
        line(b, "Website", j.get("company_domain"));
        line(b, "Title", j.get("title"));
        line(b, "Location", j.get("location"));
        line(b, "Level", j.get("level"));
        line(b, "Years asked", j.get("min_years"));
        line(b, "Salary", j.get("salary"));
        line(b, "Posted", j.get("posted_at"));
        line(b, "First seen", j.get("first_seen"));
        line(b, "Status", j.get("status"));
        line(b, "Match score", j.get("score") == null ? null : j.get("score") + " (" + j.get("verdict") + ")");
        line(b, "Posting URL", j.get("url"));
        line(b, "Saved", Text.now());
        if (j.get("notes") != null && !String.valueOf(j.get("notes")).isBlank()) b.append("\nYour notes\n").append(j.get("notes")).append("\n");
        b.append("\nJob posting\n-----------\n").append(j.get("description") == null ? "(no description was captured)" : j.get("description")).append("\n");
        Files.writeString(dir.resolve(prefix(dir) + INFO), b.toString(), StandardCharsets.UTF_8);
    }

    private static void line(StringBuilder b, String k, Object v) {
        if (v != null && !String.valueOf(v).isBlank()) b.append(k).append(": ").append(v).append('\n');
    }

    public Map<String, Object> list(long id) throws IOException {
        Path dir = folder(job(id), false);
        Map<String, Object> out = new LinkedHashMap<>();
        List<Map<String, Object>> files = new ArrayList<>();
        if (dir != null && Files.isDirectory(dir)) {
            out.put("folder", dir.toAbsolutePath().toString());
            String pre = prefix(dir);
            try (var s = Files.list(dir)) {
                for (Path p : s.sorted().toList()) {
                    String n = p.getFileName().toString();
                    if (n.startsWith(".")) continue;
                    String kind = n.startsWith(pre + "Resume.") ? "resume" : n.startsWith(pre + "Cover Letter.") ? "cover"
                            : n.equals(pre + INFO) ? "info" : "other";
                    files.add(Map.of("name", n, "kind", kind, "size", Files.size(p),
                            "modified", Files.getLastModifiedTime(p).toInstant().toString()));
                }
            }
        }
        out.put("files", files);
        return out;
    }

    /** A file in the job's folder, by name; never anything outside it. */
    public Path file(long id, String name) throws IOException {
        Path dir = folder(job(id), false);
        if (dir == null) throw new NoSuchFileException(name);
        Path p = dir.resolve(name).normalize();
        if (!p.getParent().equals(dir.normalize()) || !Files.isRegularFile(p)) throw new NoSuchFileException(name);
        return p;
    }

    /** Opens the job's folder in Finder (the server runs on your own machine). */
    public void reveal(long id) throws IOException {
        Path dir = folder(job(id), false);
        if (dir == null || !Files.isDirectory(dir)) throw new NoSuchFileException("No documents saved for this job yet");
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String[] cmd = os.contains("mac") ? new String[]{"open", dir.toAbsolutePath().toString()}
                : os.contains("win") ? new String[]{"explorer", dir.toAbsolutePath().toString()}
                : new String[]{"xdg-open", dir.toAbsolutePath().toString()};
        new ProcessBuilder(cmd).start();
    }
}
