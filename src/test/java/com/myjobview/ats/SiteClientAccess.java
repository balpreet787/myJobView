package com.myjobview.ats;

/** Test access to package-private helpers. */
public final class SiteClientAccess {
    public static String mentioned(String d) { return SiteClient.mentioned(d); }
    public static String locationLine(String text, String title) { return SiteClient.locationLine(text, title); }
}
