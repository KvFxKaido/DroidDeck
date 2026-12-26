import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Reports what the phone is playing for as long as its input stays open. Run as the adb shell user, which holds
 * MEDIA_CONTENT_CONTROL:
 *   CLASSPATH=<this dex> app_process / NowPlaying [package to leave out]
 * Lines out: "S" with tab separated fields for the track, "C" with its cover as a JPEG, "U" with a web address for the cover
 * when the app shares no picture, "N" for nothing, "B" as a heartbeat.
 * Lines in: toggle, next, previous. Built into app/src/main/res/raw/now_playing.bin by tools/now-playing/build.sh.
 */
public final class NowPlaying {
    private static final int COVER = 360;
    private static final long BEAT_MS = 15_000;
    private static final long JUMP_MS = 1_500;

    private static final class Watched extends MediaController.Callback {
        final MediaController session;

        Watched(MediaController session) {
            this.session = session;
        }

        @Override public void onPlaybackStateChanged(PlaybackState state) {
            report(false);
        }

        @Override public void onMetadataChanged(MediaMetadata metadata) {
            report(true);
        }
    }

    private static final List<Watched> watched = new ArrayList<>();
    private static Handler main;
    private static String leftOut;
    private static MediaController current;
    private static String sentTrack;
    private static String sentCover;
    private static long sentPosition;
    private static long sentAt;
    private static float sentSpeed;

    public static void main(String[] args) throws Exception {
        leftOut = args.length > 0 ? args[0] : "";
        Looper.prepareMainLooper();
        main = new Handler(Looper.getMainLooper());
        Class<?> thread = Class.forName("android.app.ActivityThread");
        // An app gets this from its own start-up; without it the media session service is missing.
        Method modules = thread.getDeclaredMethod("initializeMainlineModules");
        modules.setAccessible(true);
        modules.invoke(null);
        Object system = thread.getMethod("systemMain").invoke(null);
        Context context = (Context) thread.getMethod("getSystemContext").invoke(system);
        MediaSessionManager manager = (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
        manager.addOnActiveSessionsChangedListener(NowPlaying::watch, null, main);
        watch(manager.getActiveSessions((ComponentName) null));
        Thread input = new Thread(NowPlaying::listen, "commands");
        input.setDaemon(true);
        input.start();
        main.postDelayed(new Runnable() {
            @Override public void run() {
                send("B");
                main.postDelayed(this, BEAT_MS);
            }
        }, BEAT_MS);
        Looper.loop();
    }

    private static void listen() {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(System.in))) {
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                String command = line.trim();
                main.post(() -> run(command));
            }
        } catch (Exception ignored) {
        }
        System.exit(0);
    }

    private static void run(String command) {
        if (current == null) return;
        MediaController.TransportControls controls = current.getTransportControls();
        if (command.equals("next")) controls.skipToNext();
        else if (command.equals("previous")) controls.skipToPrevious();
        else if (command.equals("toggle")) {
            if (playing(current)) controls.pause();
            else controls.play();
        }
    }

    private static void watch(List<MediaController> sessions) {
        for (Watched old : watched) old.session.unregisterCallback(old);
        watched.clear();
        if (sessions != null) for (MediaController session : sessions) {
            if (session.getPackageName().equals(leftOut)) continue;
            Watched item = new Watched(session);
            session.registerCallback(item, main);
            watched.add(item);
        }
        report(true);
    }

    private static boolean playing(MediaController session) {
        PlaybackState state = session.getPlaybackState();
        return state != null && (state.getState() == PlaybackState.STATE_PLAYING || state.getState() == PlaybackState.STATE_BUFFERING);
    }

    private static String text(MediaMetadata data, String key, String fallback) {
        CharSequence value = data.getText(key);
        if (value == null || value.length() == 0) value = data.getText(fallback);
        return value == null ? "" : value.toString();
    }

    private static String title(MediaController session) {
        MediaMetadata data = session.getMetadata();
        return data == null ? "" : text(data, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
    }

    /** What plays, else the track shown before, else the first that names one. */
    private static MediaController choose() {
        MediaController same = null;
        MediaController first = null;
        for (Watched item : watched) {
            MediaController session = item.session;
            if (title(session).isEmpty()) continue;
            if (playing(session)) return session;
            if (current != null && current.getSessionToken().equals(session.getSessionToken())) same = session;
            if (first == null) first = session;
        }
        return same != null ? same : first;
    }

    private static void report(boolean metadataChanged) {
        MediaController before = current;
        current = choose();
        if (current == null) {
            if (!"N".equals(sentTrack)) send("N");
            sentTrack = "N";
            sentCover = null;
            return;
        }
        MediaMetadata data = current.getMetadata();
        if (data == null) return;
        PlaybackState state = current.getPlaybackState();
        long now = SystemClock.elapsedRealtime();
        boolean playing = playing(current);
        long at = state == null || state.getLastPositionUpdateTime() <= 0 ? now : state.getLastPositionUpdateTime();
        long position = state == null ? 0 : Math.max(0, state.getPosition());
        float speed = !playing || state.getState() == PlaybackState.STATE_BUFFERING ? 0f : state.getPlaybackSpeed();
        String track = current.getPackageName() + "\t" + (playing ? 1 : 0) + "\t"
            + Math.max(0, data.getLong(MediaMetadata.METADATA_KEY_DURATION)) + "\t" + encode(title(current)) + "\t"
            + encode(text(data, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE));
        long expected = sentPosition + (long) ((at - sentAt) * sentSpeed);
        if (!track.equals(sentTrack) || speed != sentSpeed || Math.abs(position - expected) > JUMP_MS) {
            send("S\t" + track + "\t" + position + "\t" + at + "\t" + speed);
            sentTrack = track;
            sentPosition = position;
            sentAt = at;
            sentSpeed = speed;
        }
        boolean moved = before == null || !before.getSessionToken().equals(current.getSessionToken());
        if (!metadataChanged && !moved && sentCover != null) return;
        String cover = cover(data);
        if (!cover.equals(sentCover)) send(cover);
        sentCover = cover;
    }

    private static String cover(MediaMetadata data) {
        Bitmap art = data.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (art == null) art = data.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (art == null) art = data.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        if (art == null) return address(data);
        float scale = Math.min(1f, (float) COVER / Math.max(art.getWidth(), art.getHeight()));
        Bitmap small = scale == 1f ? art : Bitmap.createScaledBitmap(art,
            Math.max(1, Math.round(art.getWidth() * scale)), Math.max(1, Math.round(art.getHeight() * scale)), true);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        small.compress(Bitmap.CompressFormat.JPEG, 88, out);
        return "C\t" + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }

    private static String address(MediaMetadata data) {
        for (String key : new String[] {
            MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
        }) {
            String uri = data.getString(key);
            if (uri != null && uri.startsWith("https://")) return "U\t" + encode(uri);
        }
        return "C\t";
    }

    private static String encode(String value) {
        return Base64.encodeToString(value.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
    }

    private static void send(String line) {
        System.out.println(line);
        if (System.out.checkError()) System.exit(0);
    }
}
