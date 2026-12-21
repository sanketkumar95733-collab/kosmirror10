package kos.mirror;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.*;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.net.*;

public class Main extends Activity {
    EditText addr, pin, note;
    TextView status;
    SharedPreferences sp;
    final Handler ui = new Handler(Looper.getMainLooper());
    final Runnable watch = new Runnable() {
        @Override public void run() { show(Cap.status); ui.postDelayed(this, 500); }
    };
    String shown = "";

    @Override public void onCreate(Bundle b) {
        setTheme(android.R.style.Theme_Material_NoActionBar);
        super.onCreate(b);
        sp = getSharedPreferences("kos", MODE_PRIVATE);
        Sound.on = sp.getBoolean("sound", true);

        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(16), dp(20), dp(16), dp(30));
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.rgb(14, 21, 32));
        sv.addView(l);

        TextView title = text("KOS Mirror", 28, Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        l.addView(title);
        l.addView(text("ಕರ್ನಾಟಕ ಓಎಸ್", 16, Color.rgb(160, 176, 192)));

        status = text("", 18, Color.WHITE);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(10), dp(16), dp(10), dp(16));
        add(l, status);

        addr = box("Address on KOS, like 10.0.0.5/8870");
        pin = box("PIN on KOS (4 numbers)");
        pin.setInputType(2);
        addr.setText(sp.getString("addr", ""));
        pin.setText(sp.getString("pin", ""));
        add(l, addr);
        add(l, pin);

        add(l, button("▶  START SHARING / ಶುರು", Color.rgb(45, 106, 79), v -> start()));
        add(l, button("■  STOP / ನಿಲ್ಲಿಸು", Color.rgb(139, 42, 42), v -> {
            stopService(new Intent(this, Cap.class));
            Cap.status = "Stopped";
        }));
        add(l, button("TEST CONNECTION / ಪರೀಕ್ಷಿಸು", Color.rgb(48, 79, 114), v -> test()));
        add(l, button("ALLOW KOS CONTROL / ನಿಯಂತ್ರಣ", Color.rgb(48, 79, 114),
            v -> startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))));
        add(l, button("OPEN KOS SCREEN / ಕೆಓಎಸ್ ಪರದೆ", Color.rgb(48, 79, 114), v -> open()));

        note = box("Text to send to KOS (100 letters)");
        note.setFilters(new InputFilter[]{new InputFilter.LengthFilter(100)});
        add(l, note);
        add(l, button("SEND TEXT / ಕಳುಹಿಸು", Color.rgb(107, 90, 26), v -> send()));

        Button snd = button("", Color.rgb(80, 64, 48), null);
        snd.setText(Sound.on ? "SOUND: ON" : "SOUND: OFF");
        snd.setOnClickListener(v -> {
            Sound.on = !Sound.on;
            sp.edit().putBoolean("sound", Sound.on).apply();
            snd.setText(Sound.on ? "SOUND: ON" : "SOUND: OFF");
            Sound.click();
        });
        add(l, snd);

        TextView warn = text("Sharing is not encrypted. Do not open bank apps or passwords while sharing.", 13, Color.rgb(255, 208, 112));
        add(l, warn);
        setContentView(sv);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 2);
    }

    @Override protected void onResume() { super.onResume(); ui.post(watch); }
    @Override protected void onPause() { ui.removeCallbacks(watch); super.onPause(); }

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        return t;
    }
    GradientDrawable round(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(12));
        return g;
    }
    void add(LinearLayout l, View v) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(10);
        l.addView(v, p);
    }
    EditText box(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint); e.setTextColor(Color.WHITE); e.setHintTextColor(Color.rgb(130, 145, 165));
        e.setPadding(dp(14), dp(14), dp(14), dp(14));
        e.setBackground(round(Color.rgb(26, 39, 64)));
        return e;
    }
    Button button(String s, int color, View.OnClickListener c) {
        Button b = new Button(this);
        b.setText(s); b.setTextColor(Color.WHITE); b.setTextSize(16); b.setAllCaps(false);
        b.setMinHeight(dp(56));
        b.setBackground(round(color));
        if (c != null) b.setOnClickListener(v -> { Sound.click(); c.onClick(v); });
        return b;
    }

    /* the big status bar: green = connected, red = problem */
    void show(String s) {
        if (s.equals(shown)) return;
        shown = s;
        status.setText(s);
        int color = s.startsWith("Connected") ? Color.rgb(45, 106, 79)
            : s.startsWith("KOS says no") || s.startsWith("Cannot") ? Color.rgb(139, 42, 42)
            : Color.rgb(64, 72, 90);
        status.setBackground(round(color));
    }

    String where() { return addr.getText().toString().trim().replace("http://", ""); }
    String code() { return pin.getText().toString().trim(); }
    boolean ready() {
        if (where().contains("/")) return true;
        toast("Type the address shown on KOS, with the / part"); Sound.bad();
        return false;
    }
    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
    void save() { sp.edit().putString("addr", where()).putString("pin", code()).apply(); }

    void start() {
        if (!ready()) return;
        if (code().length() != 4) { toast("Type the 4 number PIN shown on KOS"); Sound.bad(); return; }
        save();
        startActivityForResult(((MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE)).createScreenCaptureIntent(), 1);
    }

    static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(3000); c.setReadTimeout(5000);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream()))) {
            String s = r.readLine();
            return s == null ? "" : s;
        } finally { c.disconnect(); }
    }

    void test() {
        if (!ready()) return;
        save();
        final String a = where();
        toast("Testing...");
        new Thread(() -> {
            boolean ok;
            try { ok = get("http://" + a + "/q").contains("<title>KOS</title>"); }
            catch (Exception e) { ok = false; }
            final boolean good = ok;
            ui.post(() -> {
                if (good) { Sound.good(); toast("KOS found. The address is right."); }
                else { Sound.bad(); toast("KOS not found. Check WiFi and address."); }
            });
        }).start();
    }

    void send() {
        if (!ready()) return;
        final String t = note.getText().toString().trim(), a = where(), p = code();
        if (t.isEmpty()) { toast("Type some text first"); return; }
        new Thread(() -> {
            String r;
            try { r = get("http://" + a + "/t?" + URLEncoder.encode(t, "UTF-8") + "&p=" + p); }
            catch (Exception e) { r = "none"; }
            final String x = r;
            ui.post(() -> {
                if (x.equals("saved")) { note.setText(""); Sound.good(); toast("Saved on KOS"); }
                else {
                    Sound.bad();
                    toast(x.equals("off") ? "Turn Control ON on KOS" : x.equals("pin") ? "Wrong PIN"
                        : x.equals("none") ? "No answer from KOS" : "KOS could not save it");
                }
            });
        }).start();
    }

    void open() {
        if (!ready()) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("http://" + where()))); }
        catch (Exception e) { toast("No browser found"); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (req != 1 || res != RESULT_OK) return;
        Cap.status = "Connecting to KOS...";
        startForegroundService(new Intent(this, Cap.class).putExtra("res", res).putExtra("data", data)
            .putExtra("addr", where()).putExtra("pin", code()));
    }
}
