package com.myjobview.core;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** "Familiarity with Python, TypeScript and/or SQL": one requirement, met by any of them. */
class ScoringAlternativesTest {
    private static final SkillTaxonomy.Alternatives LANGS =
            new SkillTaxonomy.Alternatives(List.of(Set.of("Python", "TypeScript", "SQL")), Set.of());

    @Test
    void optionsYouKnowStayMatchedAndTheRestAreNotMissing() {
        Set<String> pool = new HashSet<>(Set.of("Python", "TypeScript", "SQL", "React"));
        List<String> met = new ArrayList<>();
        int collapsed = ScoringService.alternatives(pool, LANGS, Set.of("Python", "TypeScript", "React"), new HashMap<>(), met);
        assertEquals(Set.of("Python", "TypeScript", "React"), pool);
        assertEquals(List.of("SQL"), met);
        assertEquals(0, collapsed);
    }

    @Test
    void whenYouKnowNoneTheyCountAsOneRequirement() {
        Set<String> pool = new HashSet<>(Set.of("Python", "TypeScript", "SQL", "React"));
        Map<String, Double> share = new HashMap<>();
        List<String> met = new ArrayList<>();
        int collapsed = ScoringService.alternatives(pool, LANGS, Set.of("React"), share, met);
        assertEquals(4, pool.size(), "all still listed as missing");
        assertTrue(met.isEmpty());
        assertEquals(2, collapsed, "two of the three carry no weight");
        assertEquals(1.0, share.values().stream().mapToDouble(Double::doubleValue).sum());
    }
}
