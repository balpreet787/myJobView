package com.myjobview.core;

/** URL helpers from CareersCrawler for other packages. */
public final class CareersCrawlerAccess {
    private CareersCrawlerAccess() {}
    public static String host(String url) { return CareersCrawler.host(url); }
    public static String rootDomain(String host) { return CareersCrawler.rootDomain(host); }
}
