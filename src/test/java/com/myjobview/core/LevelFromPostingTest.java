package com.myjobview.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LevelFromPostingTest {
    @Test
    void postingThatCallsTheRoleSeniorIsSenior() {
        String fortinet = "Join Fortinet, a cybersecurity pioneer. We are currently seeking a dynamic Senior Software QA Specialist to contribute to the success of our business.";
        assertEquals("senior", JobFilters.selfDescribedLevel(fortinet));
        assertEquals("senior", JobFilters.level("Software QA Specialist – FortiGate Cloud", fortinet, 1.0));
        assertEquals("staff", JobFilters.selfDescribedLevel("Join us as a Staff Backend Engineer on Payments."));
        assertEquals("senior", JobFilters.selfDescribedLevel("We're hiring an experienced Lead Developer."));
    }

    @Test
    void otherPeoplesSeniorityDoesNotCount() {
        assertNull(JobFilters.selfDescribedLevel("You will work with a senior engineer who mentors you."));
        assertNull(JobFilters.selfDescribedLevel("This role reports to a Senior Manager, Platform Engineering."));
        assertNull(JobFilters.selfDescribedLevel("You'll pair with senior developers and a staff engineer from day one."));
        assertNull(JobFilters.selfDescribedLevel("We're looking for a Software Developer to join our team of senior engineers."));
        // Title levels still win over the posting.
        assertEquals("junior", JobFilters.level("Junior Developer", "We need a senior developer mindset.", null));
    }
}
