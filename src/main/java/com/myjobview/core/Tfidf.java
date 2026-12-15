package com.myjobview.core;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Bag-of-words cosine similarity: the no-model fallback for the similarity score. */
public final class Tfidf {
    private Tfidf() {}

    private static final Set<String> STOP = Set.of(
            "the", "and", "for", "with", "you", "your", "our", "are", "will", "to", "of", "in", "a", "an", "on", "or",
            "we", "be", "as", "is", "that", "this", "at", "by", "from", "it", "its", "have", "has", "can", "who",
            "what", "all", "work", "team", "teams", "experience", "role", "about", "us", "more", "new", "they",
            "their", "not", "but", "into", "across", "within", "also", "help", "including", "etc", "such", "using");

    public static Map<String, Double> termFreq(String text) {
        Map<String, Double> tf = new HashMap<>();
        if (text == null) return tf;
        for (String w : text.toLowerCase(Locale.ROOT).split("[^a-z0-9+#.]+")) {
            w = w.replaceAll("^\\.+|\\.+$", "");
            if (w.length() < 2 || STOP.contains(w)) continue;
            tf.merge(w, 1.0, Double::sum);
        }
        // sublinear tf
        tf.replaceAll((k, v) -> 1 + Math.log(v));
        return tf;
    }

    public static double cosine(Map<String, Double> a, Map<String, Double> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return 0;
        double dot = 0, na = 0, nb = 0;
        for (var e : a.entrySet()) {
            Double o = b.get(e.getKey());
            if (o != null) dot += e.getValue() * o;
            na += e.getValue() * e.getValue();
        }
        for (double v : b.values()) nb += v * v;
        return dot / (Math.sqrt(na) * Math.sqrt(nb) + 1e-9);
    }
}
