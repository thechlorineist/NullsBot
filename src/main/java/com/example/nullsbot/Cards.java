package com.example.nullsbot;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Eldeki ve sıradaki kartları kenar desenlerinden tanır; kart griyken de çalışır. */
class Cards {
    static final String[] NAMES = {
        "Ronin", "BuzB", "Fıçı", "Ateş", "Sürü", "Dev", "Kulübe", "Ruh", "Sürü+"
    };
    private static final int N = 28;
    private final float[][] templates = new float[NAMES.length][];

    Cards(InputStream in) throws IOException {
        DataInputStream d = new DataInputStream(in);
        for (int k = 0; k < templates.length; k++) {
            byte[] raw = new byte[N * N];
            d.readFully(raw);
            float[] t = new float[N * N];
            for (int i = 0; i < t.length; i++) t[i] = raw[i] & 255;
            templates[k] = feature(t);
        }
        d.close();
    }

    int hand(Vision v, int slot) {
        return best(v.gray(370f + 223.3f * slot, 70, 2250, 2386), 0.45f);
    }

    int next(Vision v) {
        return best(v.gray(110.5f, 31.15f, 2450, 2510.5f), 0.4f);
    }

    private int best(float[] gray, float limit) {
        float[] f = feature(gray);
        int best = -1;
        for (int k = 0; k < templates.length; k++) {
            float s = 0;
            for (int i = 0; i < f.length; i++) s += f[i] * templates[k][i];
            if (s > limit) {
                limit = s;
                best = k;
            }
        }
        return best;
    }

    /** Yerel ortalama ve kontrasttan arındırır: gri tonlama ve saat gölgesi etkilemez. */
    private static float[] feature(float[] g) {
        float[] f = new float[g.length];
        float mean = 0;
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                float s = 0, q = 0;
                for (int j = -2; j <= 2; j++) {
                    for (int i = -2; i <= 2; i++) {
                        float v = g[Math.max(0, Math.min(N - 1, y + j)) * N + Math.max(0, Math.min(N - 1, x + i))];
                        s += v;
                        q += v * v;
                    }
                }
                s /= 25;
                f[y * N + x] = (g[y * N + x] - s) / (float) Math.sqrt(Math.max(0, q / 25 - s * s) + 30);
                mean += f[y * N + x];
            }
        }
        mean /= f.length;
        float norm = 0;
        for (int i = 0; i < f.length; i++) {
            f[i] -= mean;
            norm += f[i] * f[i];
        }
        norm = (float) Math.sqrt(norm) + 1e-6f;
        for (int i = 0; i < f.length; i++) f[i] /= norm;
        return f;
    }
}
