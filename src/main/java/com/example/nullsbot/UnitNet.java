package com.example.nullsbot;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

/** Rozetin altındaki birliğin hangi kart olduğunu tanıyan küçük yapay zeka modeli. */
class UnitNet {
    private static final int SIZE = 3 * 80 * 80, MAX = 12;
    private static final List<String> OURS = Arrays.asList("ronin", "ice-wizard", "hero-barrel", "barbarian",
            "minion", "minion-giant", "goblin-hut", "electro-spirit", "spear-goblin", "none");
    private final OrtEnvironment env = OrtEnvironment.getEnvironment();
    private final OrtSession session;
    private final List<String> names = new ArrayList<>();
    private final float[] one = new float[SIZE];

    UnitNet(InputStream model, InputStream classes) throws IOException, OrtException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[65536];
        for (int n; (n = model.read(buffer)) > 0; ) out.write(buffer, 0, n);
        model.close();
        OrtSession.SessionOptions options = new OrtSession.SessionOptions();
        options.setIntraOpNumThreads(2);
        session = env.createSession(out.toByteArray(), options);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(classes, StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) if (!line.isEmpty()) names.add(line);
        }
    }

    /** Birliklerin label ve score alanlarını doldurur. */
    void label(Vision v) throws OrtException {
        List<Vision.Unit> units = new ArrayList<>(v.enemies);
        // Çok kalabalıksa bize yakın rakipler öncelikli; yer kalırsa kendi birliklerimiz de tanınır
        units.sort((a, b) -> Float.compare(b.y, a.y));
        units.addAll(v.own);
        if (units.isEmpty()) return;
        int n = Math.min(MAX, units.size());
        FloatBuffer data = FloatBuffer.allocate(n * SIZE);
        for (int i = 0; i < n; i++) {
            v.crop(units.get(i), one);
            data.put(one);
        }
        data.rewind();
        try (OnnxTensor in = OnnxTensor.createTensor(env, data, new long[]{n, 3, 80, 80});
             OrtSession.Result result = session.run(
                     Collections.singletonMap(session.getInputNames().iterator().next(), in))) {
            float[][] p = (float[][]) result.get(0).getValue();
            for (int i = 0; i < n; i++) {
                Vision.Unit u = units.get(i);
                // Kendi birliğimiz yalnız kendi destemizden bir şey olabilir
                boolean ours = v.own.contains(u);
                int best = -1;
                for (int k = 0; k < p[i].length; k++) {
                    if (ours && !OURS.contains(names.get(k))) continue;
                    if (best < 0 || p[i][k] > p[i][best]) best = k;
                }
                u.score = p[i][best];
                u.label = u.score > 0.3f ? names.get(best) : null;
            }
        }
    }
}
