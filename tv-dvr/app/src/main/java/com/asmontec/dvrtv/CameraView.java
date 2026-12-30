package com.asmontec.dvrtv;

import android.content.Context;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.util.VLCVideoLayout;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Une image de caméra, avec reconnexion automatique. */
final class CameraView extends FrameLayout {
    private static final long RETRY_MS = 4000;
    private static final long STALL_MS = 20000;
    private static final long WATCH_MS = 5000;

    /** L'arrêt d'un flux RTSP peut bloquer : jamais sur le fil de l'interface. */
    private static final ExecutorService RELEASER = Executors.newCachedThreadPool();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final TextView status;
    private final LibVLC vlc;
    private final Config config;
    private final String url;
    /** Plein écran : format choisi par l'utilisateur et son activé. */
    private final boolean fullscreen;

    private VLCVideoLayout video;
    private MediaPlayer player;
    private boolean running;
    private long lastProgress;

    CameraView(Context context, LibVLC vlc, Config config, String url, String label, boolean fullscreen) {
        super(context);
        this.vlc = vlc;
        this.config = config;
        this.url = url;
        this.fullscreen = fullscreen;
        setBackgroundColor(Color.BLACK);

        status = new TextView(context);
        status.setTextColor(0xFFB0BEC5);
        status.setTextSize(16);
        addView(status, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        TextView name = new TextView(context);
        name.setText(label);
        name.setTextColor(Color.WHITE);
        name.setTextSize(14);
        name.setBackgroundColor(0x99000000);
        int pad = Math.round(6 * getResources().getDisplayMetrics().density);
        name.setPadding(pad, pad / 3, pad, pad / 3);
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        lp.setMargins(pad * 2, pad * 2, 0, 0);
        addView(name, lp);
    }

    void start() {
        running = true;
        handler.post(watchdog);
        connect();
    }

    void stop() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
    }

    private final Runnable reconnect = this::connect;

    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (player != null && SystemClock.elapsedRealtime() - lastProgress > STALL_MS) {
                retryLater();
            }
            handler.postDelayed(this, WATCH_MS);
        }
    };

    private void connect() {
        if (!running) {
            return;
        }
        releasePlayer();
        status.setText("Connexion…");
        status.setVisibility(VISIBLE);
        lastProgress = SystemClock.elapsedRealtime();

        video = new VLCVideoLayout(getContext());
        addView(video, 0, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        final MediaPlayer p = new MediaPlayer(vlc);
        player = p;
        p.attachViews(video, null, false, false);
        p.setVideoScale(scale());
        p.setEventListener(event -> {
            if (p != player) {
                return;
            }
            switch (event.type) {
                case MediaPlayer.Event.TimeChanged:
                    lastProgress = SystemClock.elapsedRealtime();
                    if (p.getVideoTracksCount() > 0) {
                        status.setVisibility(GONE);
                    }
                    break;
                case MediaPlayer.Event.EndReached:
                case MediaPlayer.Event.EncounteredError:
                    retryLater();
                    break;
                default:
                    break;
            }
        });

        Media media = new Media(vlc, Uri.parse(url));
        media.setHWDecoderEnabled(config.decoding != Config.DECODE_SOFTWARE, false);
        if (config.decoding == Config.DECODE_HARDWARE_COPY) {
            media.addOption(":no-mediacodec-dr");
            media.addOption(":no-omxil-dr");
        }
        // Options séparées plutôt que dans l'adresse : aucun souci avec « @ » dans le mot de passe.
        media.addOption(":rtsp-user=" + config.user);
        media.addOption(":rtsp-pwd=" + config.pass);
        media.addOption(":rtsp-tcp");
        media.addOption(":network-caching=600");
        if (!fullscreen) {
            media.addOption(":no-audio");
        }
        p.setMedia(media);
        media.release();
        p.play();
    }

    /** Applique le format choisi sans couper la vidéo. */
    void applyFormat() {
        if (player != null) {
            player.setVideoScale(scale());
        }
    }

    private MediaPlayer.ScaleType scale() {
        if (!fullscreen || config.format == Config.FORMAT_FILL) {
            return MediaPlayer.ScaleType.SURFACE_FILL;
        }
        return config.format == Config.FORMAT_ZOOM ? MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
                : MediaPlayer.ScaleType.SURFACE_BEST_FIT;
    }

    private void retryLater() {
        releasePlayer();
        status.setText("Pas d'image — nouvelle tentative…");
        status.setVisibility(VISIBLE);
        handler.removeCallbacks(reconnect);
        handler.postDelayed(reconnect, RETRY_MS);
    }

    private void releasePlayer() {
        final MediaPlayer p = player;
        player = null;
        if (p != null) {
            p.setEventListener(null);
            p.detachViews();
            RELEASER.execute(() -> {
                p.stop();
                p.release();
            });
        }
        if (video != null) {
            removeView(video);
            video = null;
        }
    }
}
