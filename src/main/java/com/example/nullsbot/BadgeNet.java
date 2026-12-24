package com.example.nullsbot;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

/** 14x14 yamanın gerçek bir seviye rozeti olup olmadığına bakan iki katmanlı küçük ağ. */
class BadgeNet {
    private int hidden = 0;
    private float[] w1, b1, w2;
    private float b2;

    /** Ağırlık yoksa her adayı kabul eder. */
    BadgeNet() {
    }

    BadgeNet(InputStream in) throws IOException {
        DataInputStream d = new DataInputStream(in);
        hidden = d.readInt();
        w1 = floats(d, hidden * 588);
        b1 = floats(d, hidden);
        w2 = floats(d, hidden);
        b2 = d.readFloat();
        d.close();
    }

    private static float[] floats(DataInputStream d, int n) throws IOException {
        byte[] raw = new byte[n * 4];
        d.readFully(raw);
        float[] f = new float[n];
        java.nio.ByteBuffer.wrap(raw).asFloatBuffer().get(f);
        return f;
    }

    /** Sıfırdan büyükse rozettir. */
    float score(float[] x) {
        if (hidden == 0) return 1;
        float out = b2;
        for (int h = 0; h < hidden; h++) {
            float s = b1[h];
            int o = h * 588;
            for (int i = 0; i < 588; i++) s += w1[o + i] * x[i];
            if (s > 0) out += s * w2[h];
        }
        return out;
    }
}
