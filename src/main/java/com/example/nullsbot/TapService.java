package com.example.nullsbot;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.Toast;

public class TapService extends AccessibilityService {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Button button;

    @Override
    protected void onServiceConnected() {
        button = new Button(this);
        button.setText("DOKUN");
        button.setOnClickListener(v -> handler.postDelayed(this::tap, 2000));

        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.y = 200;
        getSystemService(WindowManager.class).addView(button, p);
    }

    private void tap() {
        DisplayMetrics m = getResources().getDisplayMetrics();
        Path path = new Path();
        path.moveTo(m.widthPixels / 2f, m.heightPixels / 2f);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 50))
                .build();
        dispatchGesture(g, null, null);
        Toast.makeText(this, "Dokundu", Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (button != null) getSystemService(WindowManager.class).removeView(button);
        super.onDestroy();
    }
}
