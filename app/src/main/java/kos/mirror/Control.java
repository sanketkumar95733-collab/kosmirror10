package kos.mirror;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.os.*;
import android.view.accessibility.AccessibilityEvent;

/* Does on the phone what KOS asks: C x_y = tap, G x1_y1_x2_y2_ms = drag, U D L R = swipe, B = back, H = home, A = recent apps. */
public class Control extends AccessibilityService {
    static volatile Control me;
    final Handler h = new Handler(Looper.getMainLooper());
    long free; /* when the last gesture is finished */
    @Override protected void onServiceConnected() { me = this; }
    @Override public void onDestroy() { me = null; super.onDestroy(); }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }
    void run(String t) {
        long at = Math.max(SystemClock.uptimeMillis(), free);
        long busy = "TXE".indexOf(t.charAt(0)) >= 0 ? 80 : t.charAt(0) == 'P' ? 900 : 350;
        if (t.charAt(0) == 'G') try { busy = Integer.parseInt(t.substring(t.lastIndexOf('_') + 1)) + 100; } catch (NumberFormatException ignored) { }
        free = at + busy;
        h.postAtTime(() -> act(t), at);
    }
    /* writes into the box that has the cursor; never into password boxes */
    void type(char c, String t) {
        android.view.accessibility.AccessibilityNodeInfo n = findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT);
        if (n == null || !n.isEditable() || n.isPassword()) return;
        n.refresh();
        String s = n.isShowingHintText() || n.getText() == null ? "" : n.getText().toString();
        if (c == 'E') { if (Build.VERSION.SDK_INT >= 30) n.performAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId()); return; }
        if (c == 'T') s += new String(Character.toChars(Integer.parseInt(t.substring(1))));
        else if (!s.isEmpty()) s = s.substring(0, s.offsetByCodePoints(s.length(), -1));
        Bundle b = new Bundle();
        b.putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, s);
        n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, b);
    }
    /* two fingers apart = zoom in, together = zoom out */
    void pinch(boolean in, float w, float ht) {
        GestureDescription.Builder g = new GestureDescription.Builder();
        for (int side = -1; side <= 1; side += 2) {
            Path p = new Path();
            p.moveTo(w / 2 + side * w * (in ? .1f : .35f), ht / 2);
            p.lineTo(w / 2 + side * w * (in ? .35f : .1f), ht / 2);
            g.addStroke(new GestureDescription.StrokeDescription(p, 0, 250));
        }
        dispatchGesture(g.build(), null, null);
    }
    void act(String t) {
        try {
            char c = t.charAt(0);
            if (c == 'B') performGlobalAction(GLOBAL_ACTION_BACK);
            else if (c == 'H') performGlobalAction(GLOBAL_ACTION_HOME);
            else if (c == 'A') performGlobalAction(GLOBAL_ACTION_RECENTS);
            else if (c == 'N') performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
            else if (c == 'Q') performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS);
            else if (c == 'W') performGlobalAction(GLOBAL_ACTION_POWER_DIALOG);
            else if (c == 'K') { if (Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN); }
            else if (c == 'S') { if (Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT); }
            else if (c == 'V' || c == 'v') getSystemService(android.media.AudioManager.class).adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                c == 'V' ? android.media.AudioManager.ADJUST_RAISE : android.media.AudioManager.ADJUST_LOWER, android.media.AudioManager.FLAG_SHOW_UI);
            else if (c == 'T' || c == 'X' || c == 'E') type(c, t);
            else {
                android.util.DisplayMetrics m = new android.util.DisplayMetrics();
                getSystemService(android.hardware.display.DisplayManager.class).getDisplay(0).getRealMetrics(m);
                float w = m.widthPixels, ht = m.heightPixels;
                Path p = new Path(); int ms = 250;
                if (c == 'I' || c == 'O') { pinch(c == 'I', w, ht); return; }
                if (c == 'C' || c == 'P' || c == 'F') {
                    String[] a = t.substring(1).split("_");
                    p.moveTo(Math.min(w - 1, Integer.parseInt(a[0]) * w / 1000), Math.min(ht - 1, Integer.parseInt(a[1]) * ht / 1000));
                    ms = c == 'P' ? 800 : 60;
                } else if (c == 'G') {
                    String[] a = t.substring(1).split("_");
                    p.moveTo(Math.min(w - 1, Integer.parseInt(a[0]) * w / 1000), Math.min(ht - 1, Integer.parseInt(a[1]) * ht / 1000));
                    p.lineTo(Math.min(w - 1, Integer.parseInt(a[2]) * w / 1000), Math.min(ht - 1, Integer.parseInt(a[3]) * ht / 1000));
                    ms = Math.max(100, Math.min(1500, Integer.parseInt(a[4])));
                } else if (c == 'U') { p.moveTo(w / 2, ht * .3f); p.lineTo(w / 2, ht * .7f); }
                else if (c == 'D') { p.moveTo(w / 2, ht * .7f); p.lineTo(w / 2, ht * .3f); }
                else if (c == 'L') { p.moveTo(w * .2f, ht / 2); p.lineTo(w * .8f, ht / 2); }
                else if (c == 'R') { p.moveTo(w * .8f, ht / 2); p.lineTo(w * .2f, ht / 2); }
                else return;
                GestureDescription.Builder g = new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, ms));
                if (c == 'F') g.addStroke(new GestureDescription.StrokeDescription(p, 150, ms)); /* double tap */
                dispatchGesture(g.build(), null, null);
            }
        } catch (Exception e) { android.util.Log.w("KOS", e.toString()); }
    }
}
