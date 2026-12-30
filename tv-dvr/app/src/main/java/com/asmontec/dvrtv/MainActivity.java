package com.asmontec.dvrtv;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.videolan.libvlc.LibVLC;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Mosaïque des caméras et affichage plein écran. */
public final class MainActivity extends Activity {
    private final List<CameraView> views = new ArrayList<>();
    private LibVLC vlc;
    private Config config;
    private FrameLayout root;
    /** Caméra sélectionnée (indice dans config.cameras). */
    private int selected;
    private boolean fullscreen;
    private boolean fullscreenSub;
    private boolean openedSetup;
    private Toast toast;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        vlc = new LibVLC(this, new ArrayList<>(Arrays.asList("--rtsp-tcp", "--no-sub-autodetect-file")));
        root = new FrameLayout(this);
        setContentView(root);
    }

    @Override
    protected void onStart() {
        super.onStart();
        config = Config.load(this);
        if (!config.isReady()) {
            if (openedSetup) {
                finish(); // retour arrière depuis les réglages sans avoir configuré
            } else {
                openSetup();
            }
            return;
        }
        selected = Math.min(selected, config.cameras.size() - 1);
        show();
    }

    @Override
    protected void onStop() {
        clear();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        // LibVLC est compté par référence : les lecteurs en cours d'arrêt gardent la leur.
        vlc.release();
        super.onDestroy();
    }

    private void openSetup() {
        openedSetup = true;
        startActivity(new Intent(this, SetupActivity.class));
    }

    private void clear() {
        for (CameraView v : views) {
            v.stop();
        }
        views.clear();
        root.removeAllViews();
    }

    private void show() {
        clear();
        if (fullscreen) {
            showFullscreen();
        } else {
            showGrid();
        }
    }

    private String label(int index) {
        return "Caméra " + config.cameras.get(index).channel;
    }

    private int columns() {
        int onPage = Math.min(config.perPage, config.cameras.size());
        if (onPage <= 1) {
            return 1;
        }
        // 7 ou 8 caméras : 4 × 2 plutôt que 3 × 3 avec des cases vides.
        return onPage <= 4 ? 2 : onPage == 7 || onPage == 8 ? 4 : 3;
    }

    private void showGrid() {
        int total = config.cameras.size();
        int page = selected / config.perPage;
        int first = page * config.perPage;
        int last = Math.min(first + config.perPage, total);
        int cols = columns();
        int rows = (Math.min(config.perPage, total) + cols - 1) / cols;

        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        View toFocus = null;
        for (int r = 0; r < rows; r++) {
            LinearLayout row = new LinearLayout(this);
            for (int c = 0; c < cols; c++) {
                int index = first + r * cols + c;
                LinearLayout.LayoutParams lp =
                        new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
                lp.setMargins(2, 2, 2, 2);
                if (index >= last) {
                    row.addView(new View(this), lp);
                    continue;
                }
                CameraView v = new CameraView(this, vlc, config,
                        config.url(config.cameras.get(index), true), label(index), false);
                v.setForeground(getDrawable(R.drawable.tile_border));
                v.setFocusable(true);
                v.setClickable(true);
                v.setOnFocusChangeListener((view, focused) -> {
                    if (focused) {
                        selected = index;
                    }
                });
                v.setOnClickListener(view -> {
                    selected = index;
                    fullscreen = true;
                    fullscreenSub = false;
                    show();
                });
                v.setOnLongClickListener(view -> {
                    openSetup();
                    return true;
                });
                row.addView(v, lp);
                views.add(v);
                if (index == selected) {
                    toFocus = v;
                }
            }
            screen.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        }

        int pages = (total + config.perPage - 1) / config.perPage;
        TextView hint = new TextView(this);
        hint.setText((pages > 1 ? "Page " + (page + 1) + "/" + pages + "   ◀ ▶ changer de page   •   " : "")
                + "OK : plein écran   •   OK maintenu : réglages");
        hint.setTextColor(0xFF90A4AE);
        hint.setTextSize(12);
        hint.setGravity(Gravity.CENTER);
        screen.addView(hint);
        root.addView(screen);
        if (toFocus != null) {
            toFocus.requestFocus();
        }
        for (CameraView v : views) {
            v.start();
        }
    }

    private void showFullscreen() {
        DvrScanner.Camera cam = config.cameras.get(selected);
        CameraView v = new CameraView(this, vlc, config, config.url(cam, fullscreenSub),
                label(selected) + (cam.hasSub ? (fullscreenSub ? " · SD" : " · HD") : ""), true);
        views.add(v);
        root.addView(v);
        v.start();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (config == null || !config.isReady() || views.isEmpty()) {
            return super.dispatchKeyEvent(e);
        }
        int key = e.getKeyCode();
        boolean press = e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0;
        if (key == KeyEvent.KEYCODE_MENU) {
            if (press) {
                openSetup();
            }
            return true;
        }
        if (key >= KeyEvent.KEYCODE_1 && key <= KeyEvent.KEYCODE_9) {
            int channel = key - KeyEvent.KEYCODE_0;
            for (int i = 0; press && i < config.cameras.size(); i++) {
                if (config.cameras.get(i).channel == channel) {
                    selected = i;
                    fullscreen = true;
                    fullscreenSub = false;
                    show();
                    break;
                }
            }
            return true;
        }
        return fullscreen ? fullscreenKey(e, key, press) : gridKey(e, key, press);
    }

    private boolean fullscreenKey(KeyEvent e, int key, boolean press) {
        int total = config.cameras.size();
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (press && total > 1) {
                    selected = (selected + (key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : total - 1)) % total;
                    show();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (press && config.cameras.get(selected).hasSub) {
                    fullscreenSub = !fullscreenSub;
                    show();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (press) {
                    config.nextFormat(this);
                    views.get(0).applyFormat();
                    if (toast != null) {
                        toast.cancel();
                    }
                    toast = Toast.makeText(this, Config.FORMATS[config.format], Toast.LENGTH_SHORT);
                    toast.show();
                }
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (e.getAction() == KeyEvent.ACTION_UP) {
                    fullscreen = false;
                    show();
                }
                return true;
            default:
                return super.dispatchKeyEvent(e);
        }
    }

    /** Au bord de la mosaïque, gauche/droite change de page. */
    private boolean gridKey(KeyEvent e, int key, boolean press) {
        int inPage = selected % config.perPage;
        int column = inPage % columns();
        int pageStart = selected - inPage;
        if (key == KeyEvent.KEYCODE_DPAD_LEFT && column == 0) {
            if (press && pageStart > 0) {
                selected = pageStart - 1;
                show();
            }
            return true;
        }
        if (key == KeyEvent.KEYCODE_DPAD_RIGHT
                && (column == columns() - 1 || selected == config.cameras.size() - 1)) {
            if (press && pageStart + config.perPage < config.cameras.size()) {
                selected = pageStart + config.perPage;
                show();
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
}
