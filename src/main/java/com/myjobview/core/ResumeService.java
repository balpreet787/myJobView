package com.myjobview.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Reads your resume PDF and profile.json; works out your skill set. */
@Service
public class ResumeService {
    private static final Logger log = LoggerFactory.getLogger(ResumeService.class);

    private final AppProperties props;
    private final SkillTaxonomy taxonomy;
    private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private volatile String resumeText = "";
    private volatile Set<String> detectedSkills = Set.of();
    private volatile Profile profile = new Profile();

    public ResumeService(AppProperties props, SkillTaxonomy taxonomy) {
        this.props = props;
        this.taxonomy = taxonomy;
        reload();
    }

    public synchronized void reload() {
        File pdf = new File(props.resumePath());
        if (pdf.exists()) {
            try (PDDocument doc = Loader.loadPDF(pdf)) {
                resumeText = new PDFTextStripper().getText(doc);
            } catch (Exception e) {
                log.warn("Could not read resume {}: {}", pdf, e.toString());
                resumeText = "";
            }
        } else {
            log.warn("No resume at {} - upload one from the dashboard Settings tab.", pdf.getAbsolutePath());
            resumeText = "";
        }
        detectedSkills = taxonomy.find(resumeText);
        File pf = new File(props.profilePath());
        try {
            if (pf.exists()) profile = mapper.readValue(pf, Profile.class);
            else saveProfile(new Profile());
        } catch (Exception e) {
            log.warn("Bad profile.json, using defaults: {}", e.toString());
            profile = new Profile();
        }
    }

    public synchronized void saveProfile(Profile p) throws Exception {
        mapper.writeValue(new File(props.profilePath()), p);
        profile = p;
    }

    public synchronized void saveResume(byte[] pdfBytes) throws Exception {
        Path path = Path.of(props.resumePath());
        Files.createDirectories(path.getParent() == null ? Path.of(".") : path.getParent());
        Files.write(path, pdfBytes);
        reload();
    }

    public String text() { return resumeText; }
    public Profile profile() { return profile; }
    public Set<String> detectedSkills() { return detectedSkills; }

    /** Detected + extra - ignored. */
    public Set<String> skills() {
        LinkedHashSet<String> s = new LinkedHashSet<>(detectedSkills);
        s.addAll(profile.extraSkills);
        profile.ignoredSkills.forEach(s::remove);
        return s;
    }

    public List<String> allTaxonomySkills() {
        return taxonomy.all().stream().map(SkillTaxonomy.Skill::name).toList();
    }
}
