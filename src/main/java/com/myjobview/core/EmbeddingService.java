package com.myjobview.core;

import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.embedding.onnx.allminilml6v2.AllMiniLmL6V2EmbeddingModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns text into a 384-number vector with all-MiniLM-L6-v2, a small sentence-embedding model that ships inside the jar
 * and runs on the CPU through ONNX Runtime. Two texts about similar things get similar vectors, so
 * "built REST services in Node" lines up with "backend API development" even without shared keywords.
 * This is not a chat model: it can't write anything, it only measures similarity.
 */
@Service
public class EmbeddingService {
    private static final Logger log = LoggerFactory.getLogger(EmbeddingService.class);
    private static final int CHUNK_WORDS = 160; // model reads ~256 word-pieces; keep chunks under that

    private final boolean enabled;
    private volatile EmbeddingModel model;
    private volatile boolean failed;

    public EmbeddingService(AppProperties props) {
        this.enabled = props.embeddingsEnabled();
    }

    public boolean available() {
        if (!enabled || failed) return false;
        if (model == null) {
            synchronized (this) {
                if (model == null && !failed) {
                    try {
                        long t = System.currentTimeMillis();
                        model = new AllMiniLmL6V2EmbeddingModel();
                        log.info("Embedding model loaded in {} ms", System.currentTimeMillis() - t);
                    } catch (Throwable e) {
                        failed = true;
                        log.warn("Embedding model unavailable, falling back to TF-IDF: {}", e.toString());
                    }
                }
            }
        }
        return model != null;
    }

    /** Average of chunk embeddings, L2-normalized. Null if the model isn't available. */
    public float[] embed(String text) {
        if (text == null || text.isBlank() || !available()) return null;
        String[] words = text.split("\\s+");
        List<String> chunks = new ArrayList<>();
        for (int i = 0; i < words.length && chunks.size() < 12; i += CHUNK_WORDS) {
            chunks.add(String.join(" ", java.util.Arrays.copyOfRange(words, i, Math.min(words.length, i + CHUNK_WORDS))));
        }
        float[] sum = null;
        for (String c : chunks) {
            float[] v = model.embed(c).content().vector();
            if (sum == null) sum = new float[v.length];
            for (int i = 0; i < v.length; i++) sum[i] += v[i];
        }
        return normalize(sum);
    }

    public static double cosine(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) return Double.NaN;
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return dot / (Math.sqrt(na) * Math.sqrt(nb) + 1e-9);
    }

    private static float[] normalize(float[] v) {
        if (v == null) return null;
        double n = 0;
        for (float x : v) n += x * x;
        n = Math.sqrt(n) + 1e-9;
        for (int i = 0; i < v.length; i++) v[i] /= (float) n;
        return v;
    }

    public static byte[] toBytes(float[] v) {
        if (v == null) return null;
        ByteBuffer b = ByteBuffer.allocate(v.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (float x : v) b.putFloat(x);
        return b.array();
    }

    public static float[] fromBytes(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return null;
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        float[] v = new float[bytes.length / 4];
        for (int i = 0; i < v.length; i++) v[i] = b.getFloat();
        return v;
    }
}
