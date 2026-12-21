package kos.mirror;
import android.media.AudioManager;
import android.media.ToneGenerator;

/* short beeps: button, connected, problem */
final class Sound {
    static boolean on = true;
    private static ToneGenerator tg;
    private static synchronized void play(int tone, int ms) {
        if (!on) return;
        try {
            if (tg == null) tg = new ToneGenerator(AudioManager.STREAM_MUSIC, 70);
            tg.startTone(tone, ms);
        } catch (RuntimeException e) { tg = null; }
    }
    static void click() { play(ToneGenerator.TONE_PROP_BEEP, 40); }
    static void good() { play(ToneGenerator.TONE_PROP_ACK, 200); }
    static void bad() { play(ToneGenerator.TONE_PROP_NACK, 300); }
}
