package com.myjobview.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JobDocsTest {
    @Test
    void folderNamesAreSafe() {
        assertEquals("Affirm - Software Engineer I, Backend (Edge Traffic)", JobDocs.clean("Affirm - Software Engineer I, Backend (Edge Traffic)"));
        assertEquals("Acme - Dev Ops Engineer", JobDocs.clean("Acme - Dev/Ops  Engineer"));
        assertEquals("a b c d", JobDocs.clean("a:b*c?d"));
        assertFalse(JobDocs.clean("../../x").contains("/"));
        assertTrue(JobDocs.clean("x".repeat(200)).length() <= 90);
    }
}
