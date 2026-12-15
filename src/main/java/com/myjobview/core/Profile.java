package com.myjobview.core;

import java.util.ArrayList;
import java.util.List;

/** Your preferences, stored in data/profile.json and editable from the dashboard's Settings tab. */
public class Profile {
    /** Professional experience in years. Co-ops count; set what you'd honestly claim on an application. */
    public double yearsExperience = 1.5;
    /** Levels you're targeting. Jobs at these levels get full level score. */
    public List<String> targetLevels = new ArrayList<>(List.of("new_grad", "junior"));
    /** Skills you have that the resume parser missed. */
    public List<String> extraSkills = new ArrayList<>();
    /** Skills the parser found that you don't want counted. */
    public List<String> ignoredSkills = new ArrayList<>();
    /** If true, postings that say "no sponsorship" get a heavy penalty. */
    public boolean needsSponsorship = false;
    /** Titles containing any of these words are hidden (e.g. "Salesforce", "SAP"). */
    public List<String> excludeTitleKeywords = new ArrayList<>();
    /** Score at or above which the verdict is "apply", and the "maybe" floor. */
    public int applyThreshold = 68;
    public int maybeThreshold = 50;
}
