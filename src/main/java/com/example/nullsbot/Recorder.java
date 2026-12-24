package com.example.nullsbot;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.provider.MediaStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Bot açıkken maçı İndirilenler/NullsBot içine tek bir ZIP olarak kaydeder. */
class Recorder {
    private static final long MAX_BYTES = 20_000_000;
    private final Context context;
    private final Handler io;

    // Yalnızca io iş parçacığında kullanılır
    private ZipOutputStream zip;
    private Uri uri;
    private final StringBuilder log = new StringBuilder();
    private long bytes;

    private long lastFrame;
    private boolean open = false;

    Recorder(Context context) {
        this.context = context;
        HandlerThread thread = new HandlerThread("kayit");
        thread.start();
        io = new Handler(thread.getLooper());
    }

    void start() {
        if (open) return;
        open = true;
        lastFrame = 0;
        String name = "mac-" + System.currentTimeMillis() / 1000 + ".zip";
        io.post(() -> {
            prune();
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, "application/zip");
                v.put(MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/NullsBot");
                ContentResolver r = context.getContentResolver();
                uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                zip = uri == null ? null : new ZipOutputStream(r.openOutputStream(uri));
                log.setLength(0);
                bytes = 0;
            } catch (Exception e) {
                zip = null;
            }
        });
    }

    /** Yer kaplamasın: yeni kayıttan önce en fazla 4 eski kayıt bırakılır (toplam 5). */
    private void prune() {
        try (Cursor c = context.getContentResolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.MediaColumns._ID},
                MediaStore.MediaColumns.DISPLAY_NAME + " LIKE 'mac-%.zip'", null,
                MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
            for (int i = 0; c != null && c.moveToNext(); i++) {
                if (i < 4) continue;
                context.getContentResolver().delete(ContentUris.withAppendedId(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0)), null, null);
            }
        } catch (RuntimeException ignored) {
            // Silinemeyen eski kayıt botu durdurmasın
        }
    }

    void log(String line) {
        if (open) io.post(() -> log.append(line).append('\n'));
    }

    /** En fazla 1,5 saniyede bir kare alır. */
    void frame(Bitmap b, long now) {
        if (!open || now - lastFrame < 1500) return;
        lastFrame = now;
        Bitmap small = Bitmap.createScaledBitmap(b, 720, 720 * b.getHeight() / b.getWidth(), true);
        io.post(() -> {
            try {
                if (zip != null && bytes < MAX_BYTES) {
                    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                    small.compress(Bitmap.CompressFormat.JPEG, 72, out);
                    zip.putNextEntry(new ZipEntry(now + ".jpg"));
                    out.writeTo(zip);
                    zip.closeEntry();
                    bytes += out.size();
                }
            } catch (IOException e) {
                zip = null;
            }
            small.recycle();
        });
    }

    void stop() {
        if (!open) return;
        open = false;
        io.post(() -> {
            if (zip == null) return;
            try {
                zip.putNextEntry(new ZipEntry("kayit.txt"));
                zip.write(log.toString().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                zip.close();
            } catch (IOException ignored) {
                // Yarım kalan kayıt botu durdurmasın
            }
            zip = null;
        });
    }

    void close() {
        stop();
        io.post(() -> io.getLooper().quitSafely());
    }
}
