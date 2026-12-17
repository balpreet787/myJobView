package com.myjobview.core;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SkillTaxonomyTest {
    private final SkillTaxonomy t;

    SkillTaxonomyTest() throws Exception { t = new SkillTaxonomy(); }

    private List<Set<String>> groups(String text) { return t.alternatives(text).groups(); }

    private boolean grouped(String text, String... names) {
        return groups(text).stream().anyMatch(g -> g.containsAll(List.of(names)));
    }

    @Test
    void listsOfOptions() {
        // Amazon, Google, Microsoft, PTC
        assertTrue(grouped("Experience programming with at least one general-purpose programming language such as Java, Python, C++, C#, Go, Rust, or TypeScript",
                "Java", "Python", "C++", "C#", "Go", "Rust", "TypeScript"));
        assertTrue(grouped("Experience coding in one or more of the following: Java, Python, Golang, or C++.", "Java", "Python", "Go", "C++"));
        assertTrue(grouped("Experience with coding languages including, but not limited to, C, C++, C#, Java, JavaScript, or Python",
                "C++", "C#", "Java", "JavaScript", "Python")); // a bare "C" isn't read as a skill (too ambiguous)
        assertTrue(grouped("Proficiency in an object-oriented language such as Java, C++, C#", "Java", "C++", "C#"));
        assertTrue(grouped("Experience with AWS, GCP or Azure", "AWS", "GCP", "Azure"));
        assertTrue(grouped("Strong Java, Python, or similar", "Java", "Python"));
    }

    @Test
    void listsThatAreAllRequired() {
        assertTrue(groups("Strong experience with Java and Python").isEmpty());
        assertTrue(groups("Proficient in Java, Spring Boot, and PostgreSQL").isEmpty());
        // The "or" belongs to the degree, not to the languages.
        assertTrue(groups("Degree in Computer Science or a related field, with experience in Java and Python").isEmpty());
        assertTrue(groups("We would like you to know Java and Python").isEmpty());
        // Java stands on its own; only Python or Go are options.
        assertFalse(grouped("Experience with Java and Python, or Go", "Java", "Python"));
        assertTrue(grouped("Experience with Java and Python, or Go", "Python", "Go"));
        // Different kinds of skill in one list are not options for each other.
        assertFalse(grouped("Experience with React or Python", "React", "Python"));
    }

    @Test
    void standaloneMentions() {
        SkillTaxonomy.Alternatives a = t.alternatives("Experience with one of Java, Python or C++.\nStrong C++ skills are required.");
        assertTrue(a.standalone().contains("C++"));
        assertFalse(a.standalone().contains("Python"));
    }

    @Test
    void requirementHeadingsWithAQualifier() {
        // Quora: "MINIMUM REQUIREMENTS:" then "PREFERRED REQUIREMENTS:"
        var s = t.split("RESPONSIBILITIES:\n - Develop full stack applications with Python and React\n"
                + "MINIMUM REQUIREMENTS:\n - Experience with Python or similar programming language\n"
                + "PREFERRED REQUIREMENTS:\n - Familiarity with Python, React, TypeScript and/or SQL\n");
        assertTrue(s.required().contains("Experience with Python"));
        assertTrue(s.preferred().contains("TypeScript"));
        assertTrue(s.other().contains("Develop full stack"));
        for (String head : List.of("Job Requirements:", "Basic Requirements", "Key Qualifications", "Essential qualifications",
                "Skills & Experience", "Technical Skills and Qualifications", "Experience requirements")) {
            assertTrue(t.split("About the role\n" + head + "\n - Java\n").required().contains("Java"), head);
        }
        for (String head : List.of("Desired Qualifications", "Desired skills and experience", "Value-add qualifications")) {
            assertTrue(t.split("Requirements\n - Python\n" + head + "\n - Java\n").preferred().contains("Java"), head);
        }
        // Not about skills: these don't open a requirements section.
        for (String head : List.of("Travel Requirements", "Educational requirements", "Security requirements")) {
            assertFalse(t.split("About the role\n" + head + "\n - Java\n").required().contains("Java"), head);
        }
    }
}
