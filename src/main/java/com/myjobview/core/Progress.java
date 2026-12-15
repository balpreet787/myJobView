package com.myjobview.core;

import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/** What the background worker is doing right now; polled by the dashboard. One task at a time. */
@Component
public class Progress {
    private final ReentrantLock lock = new ReentrantLock();
    private volatile String task = null;
    private volatile String message = "";
    private final AtomicInteger done = new AtomicInteger();
    private volatile int total = 0;
    private volatile String lastFinished = null;
    private volatile String lastSummary = null;

    public boolean tryStart(String task, int total) {
        if (!lock.tryLock()) return false;
        this.task = task;
        this.total = total;
        this.done.set(0);
        this.message = "";
        return true;
    }

    /** Starts a new phase (a refresh runs discovery, then scraping), so the counter restarts too. */
    public void setTotal(int total) { this.total = total; this.done.set(0); }
    public void step() { done.incrementAndGet(); }
    public void message(String m) { this.message = m; }

    public void finish(String summary) {
        lastFinished = task + " @ " + Text.now();
        lastSummary = summary;
        task = null;
        message = "";
        lock.unlock();
    }

    public boolean busy() { return task != null; }

    public java.util.Map<String, Object> snapshot() {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("task", task);
        m.put("done", done.get());
        m.put("total", total);
        m.put("message", message);
        m.put("lastFinished", lastFinished);
        m.put("lastSummary", lastSummary);
        return m;
    }
}
