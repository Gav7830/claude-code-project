package com.noads.tv;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/**
 * Keeps the app running while its page plays, and shows the notification with the pause button. It
 * starts with the first video that has sound, and stops after ten minutes of silence or when the app
 * is closed. Everything runs on the main thread.
 */
public class PlaybackService extends Service {
    /** What the service controls: the page in {@link MobileActivity}. */
    interface Player {
        void setPlaying(boolean play);

        void onPlaybackServiceStopped();
    }

    private static final String CHANNEL = "playback";
    private static final String TOGGLE = "toggle";
    private static final int NOTIFICATION = 1;
    private static final long IDLE_STOP_MS = 10 * 60_000;
    /** Long enough to load the next video in a list with the screen off. */
    private static final long IDLE_SLEEP_MS = 60_000;

    private static boolean active;
    private static PlaybackService instance;
    private static Player player;
    private static boolean playing;
    private static String title = "";
    private static String author = "";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable stopIdle = () -> stop(this);
    private final Runnable sleep = this::releaseWakeLock;
    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            setPlaying(false); // Do not go on through the loudspeaker.
        }
    };
    private MediaSession session;
    private PowerManager.WakeLock wakeLock;

    /** True from the first sound until the service stops, including while paused. */
    static boolean isActive() {
        return active;
    }

    static void update(Context context, Player from, boolean nowPlaying, String newTitle, String newAuthor) {
        player = from;
        playing = nowPlaying;
        title = newTitle;
        author = newAuthor;
        if (instance != null) {
            instance.show();
        } else if (playing && !active) {
            Intent start = new Intent(context, PlaybackService.class);
            try {
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(start);
                else context.startService(start);
                active = true;
            } catch (IllegalStateException e) {
                // Android refuses when the app is not in front. The video then stops with the app.
            }
        }
    }

    static void stop(Context context) {
        if (!active) return;
        playing = false;
        if (instance == null) return; // Still starting: onStartCommand sees that nothing plays.
        active = false;
        context.stopService(new Intent(context, PlaybackService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL, getString(R.string.playback_channel), NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
        wakeLock = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GClaudeTube:playback");
        wakeLock.setReferenceCounted(false);
        session = new MediaSession(this, "GClaudeTube");
        if (Build.VERSION.SDK_INT < 26) { // Always on since Android 8.
            session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                    | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        }
        session.setCallback(new MediaSession.Callback() { // Lock screen, headphones, car.
            @Override
            public void onPlay() {
                setPlaying(true);
            }

            @Override
            public void onPause() {
                setPlaying(false);
            }

            @Override
            public void onStop() {
                setPlaying(false);
            }
        });
        session.setActive(true);
        registerReceiver(unplugged, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && TOGGLE.equals(intent.getAction())) setPlaying(!playing);
        // Android requires the notification even when the video has already stopped.
        show();
        return START_NOT_STICKY;
    }

    private void setPlaying(boolean play) {
        if (player != null) player.setPlaying(play); // The page then reports what happened.
    }

    @SuppressLint("WakelockTimeout") // Released a minute after the sound stops.
    private void show() {
        handler.removeCallbacks(stopIdle);
        handler.removeCallbacks(sleep);
        if (playing) {
            wakeLock.acquire();
        } else {
            handler.postDelayed(sleep, IDLE_SLEEP_MS);
            handler.postDelayed(stopIdle, IDLE_STOP_MS);
        }

        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, author)
                .build());
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                        | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1)
                .build());

        Notification notification = notification();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIFICATION, notification);
        }
    }

    @SuppressWarnings("deprecation") // The replacement needs Android 8.
    private Notification notification() {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MobileActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent toggle = PendingIntent.getService(this, 0,
                new Intent(this, PlaybackService.class).setAction(TOGGLE), PendingIntent.FLAG_IMMUTABLE);
        Notification.Action button = new Notification.Action.Builder(
                Icon.createWithResource(this,
                        playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play),
                getString(playing ? R.string.pause : R.string.play), toggle).build();
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        return builder.setSmallIcon(R.drawable.ic_playing)
                .setContentTitle(title)
                .setContentText(author)
                .setContentIntent(open)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setShowWhen(false)
                .addAction(button)
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(0))
                .build();
    }

    private void releaseWakeLock() {
        if (wakeLock.isHeld()) wakeLock.release();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        setPlaying(false);
        stop(this);
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        unregisterReceiver(unplugged);
        releaseWakeLock();
        session.release();
        instance = null;
        active = false;
        if (player != null) player.onPlaybackServiceStopped();
        player = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
