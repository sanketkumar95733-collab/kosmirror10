package kos.mirror;
import android.app.*;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.*;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;

/* Sends the screen to KOS: POST /<code>/P<w>_<h>?p=<pin>, body = (count, RGB332) pairs. */
public class Cap extends Service {
    MediaProjection mp; VirtualDisplay vd; ImageReader rd; volatile boolean run;
    PowerManager.WakeLock awake; /* screen stays on while sharing */
    @Override public IBinder onBind(Intent i) { return null; }
    @Override public int onStartCommand(Intent i, int f, int id) {
        if (i != null && "stop".equals(i.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (i == null || run) return START_NOT_STICKY;
        Sound.on = getSharedPreferences("kos", MODE_PRIVATE).getBoolean("sound", true);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("m", "KOS Mirror", NotificationManager.IMPORTANCE_LOW));
        said = null;
        Notification n = note("Connecting to KOS...");
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, 32); else startForeground(1, n);
        mp = ((MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE))
            .getMediaProjection(i.getIntExtra("res", 0), i.getParcelableExtra("data"));
        mp.registerCallback(new MediaProjection.Callback() { @Override public void onStop() { stopSelf(); } }, new Handler(Looper.getMainLooper()));
        final int[] s = size();
        rd = ImageReader.newInstance(s[0], s[1], PixelFormat.RGBA_8888, 2);
        vd = mp.createVirtualDisplay("kos", s[0], s[1], s[2], 16, rd.getSurface(), null, null);
        final String addr = i.getStringExtra("addr"), pin = i.getStringExtra("pin");
        awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "kos:mirror");
        awake.acquire();
        run = true;
        new Thread(() -> loop(addr, pin, s[0], s[1])).start();
        return START_NOT_STICKY;
    }
    static volatile String status = "Not connected"; /* also shown in the app */
    String said; /* the line shown in the notification */
    Notification note(String text) {
        return new Notification.Builder(this, "m").setContentTitle("Sharing screen to KOS").setContentText(text).setOnlyAlertOnce(true)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, Main.class), PendingIntent.FLAG_IMMUTABLE))
            .addAction(0, "STOP", PendingIntent.getService(this, 1, new Intent(this, Cap.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE))
            .build();
    }
    /* show whether KOS takes the picture; only when it changes */
    boolean say(boolean ok) { tell(ok ? "Connected to KOS" : "KOS says no: turn Control ON and check the PIN"); return ok; }
    void tell(String text) {
        if (!run || text.equals(said)) return;
        said = text;
        status = text;
        if (text.startsWith("Connected")) Sound.good(); else Sound.bad();
        getSystemService(NotificationManager.class).notify(1, note(text));
    }
    /* picture width, height and density for the way the phone is held now */
    int[] size() {
        android.util.DisplayMetrics m = new android.util.DisplayMetrics();
        getSystemService(android.hardware.display.DisplayManager.class).getDisplay(0).getRealMetrics(m);
        boolean wide = m.widthPixels > m.heightPixels;
        int w = Math.min(wide ? 1600 : 720, m.widthPixels), h = Math.min(wide ? 720 : 1600, w * m.heightPixels / m.widthPixels);
        return new int[]{w, h, m.densityDpi};
    }
    void loop(String addr, String pin, int w, int h) {
        int band = 28800 / w; /* w x band pixels always fits in one 60000 byte send */
        int n = (h + band - 1) / band, fails = 0; long sent = 0, full = 0;
        byte[][] now = new byte[n][], old = new byte[n][];
        while (run) {
            try {
                int[] s = size();
                if (s[0] != w || s[1] != h) { /* the phone was turned: resize (Android 14 does not allow a second virtual display) */
                    w = s[0]; h = s[1]; band = 28800 / w; n = (h + band - 1) / band;
                    now = new byte[n][]; old = new byte[n][];
                    ImageReader was = rd;
                    rd = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
                    vd.resize(w, h, s[2]); vd.setSurface(rd.getSurface()); was.close();
                }
                Image im = rd.acquireLatestImage();
                boolean fresh = im != null;
                if (im != null) { for (int k = 0; k < n; k++) now[k] = pack(im, w, k * band, Math.min(h, k * band + band)); im.close(); }
                if (System.currentTimeMillis() - full > 4000) { old[0] = null; full = System.currentTimeMillis(); }
                for (int k = 0; k < n && run; ) {
                    if (now[k] == null || java.util.Arrays.equals(now[k], old[k])) { k++; continue; }
                    ByteArrayOutputStream body = new ByteArrayOutputStream();
                    int e = k;
                    while (e < n && !java.util.Arrays.equals(now[e], old[e]) && body.size() + now[e].length <= 60000) body.write(now[e++]);
                    String r = post("http://" + addr + "/P" + w + "_" + h + "_" + (k * band) + "?p=" + pin, body.toByteArray());
                    if (!say(obey(r))) { java.util.Arrays.fill(old, null); SystemClock.sleep(1000); break; }
                    while (k < e) { old[k] = now[k]; k++; }
                    sent = System.currentTimeMillis(); fails = 0;
                }
                if (System.currentTimeMillis() - sent > 80) { /* ask KOS for clicks */
                    if (!say(obey(post("http://" + addr + "/P" + w + "_" + h + "_0?p=" + pin, new byte[0])))) { java.util.Arrays.fill(old, null); SystemClock.sleep(1000); }
                    sent = System.currentTimeMillis();
                }
                SystemClock.sleep(fresh ? 5 : 20); /* moving: next picture at once */
            } catch (Exception e) {
                tell("Cannot reach KOS: check WiFi and address");
                java.util.Arrays.fill(old, null);
                if (++fails >= 3) { String f = find(addr); if (f != null) { addr = f; getSharedPreferences("kos", MODE_PRIVATE).edit().putString("addr", f).apply(); } fails = 0; }
                SystemClock.sleep(500);
            }
        }
    }
    static boolean obey(String r) {
        if (r == null || !r.startsWith("ok")) return false;
        Control c = Control.me;
        if (c != null) for (String t : r.substring(2).trim().split(" ")) if (!t.isEmpty()) c.run(t);
        return true;
    }
    static String post(String url, byte[] body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(2000); c.setReadTimeout(5000); c.setDoOutput(true);
        c.setFixedLengthStreamingMode(body.length);
        try (OutputStream o = c.getOutputStream()) { o.write(body); }
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream()))) { return r.readLine(); }
        finally { c.disconnect(); }
    }
    /* KOS got a new IP: look for the same code on this WiFi (the PIN is not sent while looking) */
    String find(String addr) {
        int slash = addr.indexOf('/'), dot = addr.lastIndexOf('.', slash);
        if (slash < 0 || dot < 0) return null;
        String net = addr.substring(0, dot + 1), code = addr.substring(slash);
        java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newFixedThreadPool(32);
        java.util.concurrent.atomic.AtomicReference<String> found = new java.util.concurrent.atomic.AtomicReference<>();
        for (int i = 1; i < 255; i++) {
            final String a = net + i + code;
            ex.execute(() -> {
                if (!run || found.get() != null) return;
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL("http://" + a + "/q").openConnection();
                    c.setConnectTimeout(700); c.setReadTimeout(1500);
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream()))) {
                        String s = r.readLine();
                        if (s != null && s.contains("<title>KOS</title>")) found.set(a);
                    }
                } catch (Exception ignored) { }
            });
        }
        ex.shutdown();
        try { ex.awaitTermination(15, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        return found.get();
    }
    static byte[] pack(Image im, int w, int y0, int y1) {
        ByteBuffer b = im.getPlanes()[0].getBuffer();
        int row = im.getPlanes()[0].getRowStride(), px = im.getPlanes()[0].getPixelStride();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] line = new byte[(w - 1) * px + 4]; /* one row read in one go: much faster than byte by byte */
        int run = 0, col = 0;
        for (int y = y0; y < y1; y++) {
            b.position(y * row); b.get(line);
            for (int x = 0, p = 0; x < w; x++, p += px) {
                int c = (line[p] & 0xE0) | ((line[p + 1] & 0xE0) >> 3) | ((line[p + 2] & 0xC0) >> 6);
                if (run > 0 && (c != col || run == 255)) { o.write(run); o.write(col); run = 0; }
                col = c; run++;
            }
        }
        o.write(run); o.write(col);
        return o.toByteArray();
    }
    @Override public void onDestroy() {
        run = false;
        status = "Stopped";
        if (awake != null && awake.isHeld()) awake.release();
        if (vd != null) vd.release();
        if (mp != null) mp.stop();
        super.onDestroy();
    }
}
