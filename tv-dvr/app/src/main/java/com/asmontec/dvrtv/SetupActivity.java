package com.asmontec.dvrtv;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Saisie de l'adresse et des identifiants du DVR, puis test de connexion. */
public final class SetupActivity extends Activity {
    private static final int[] COUNTS = {0, 1, 2, 4, 8, 16, 32};
    private static final int[] PER_PAGE = {1, 4, 8, 9};

    private EditText host;
    private EditText port;
    private EditText user;
    private EditText pass;
    private Spinner model;
    private Spinner count;
    private Spinner perPage;
    private Spinner decoding;
    private Button save;
    private TextView status;
    private Thread worker;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Config c = Config.load(this);

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int side = dp(120);
        form.setPadding(side, dp(24), side, dp(24));

        TextView title = new TextView(this);
        title.setText("Réglages du DVR");
        title.setTextSize(26);
        form.addView(title);

        int text = InputType.TYPE_CLASS_TEXT;
        host = field(form, "Adresse IP", c.host, text | InputType.TYPE_TEXT_VARIATION_URI);
        user = field(form, "Utilisateur", c.user, text | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        pass = field(form, "Mot de passe", c.pass, text | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        // Valider le clavier après le mot de passe lance directement le test.
        pass.setImeOptions(EditorInfo.IME_ACTION_DONE);
        pass.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_DONE && save.isEnabled()) {
                testAndSave();
            }
            return false; // laisse le système fermer le clavier
        });
        port = field(form, "Port RTSP", String.valueOf(c.port), InputType.TYPE_CLASS_NUMBER);

        List<String> models = new ArrayList<>();
        models.add("Détection automatique");
        for (DvrModel m : DvrModel.values()) {
            models.add(m.label);
        }
        model = spinner(form, "Modèle", models, c.forcedModel == null ? 0 : c.forcedModel.ordinal() + 1);

        List<String> counts = new ArrayList<>();
        for (int n : COUNTS) {
            counts.add(n == 0 ? "Détection automatique" : String.valueOf(n));
        }
        count = spinner(form, "Nombre de caméras", counts, indexOf(COUNTS, c.forcedCount));

        List<String> sizes = new ArrayList<>();
        for (int n : PER_PAGE) {
            sizes.add(String.valueOf(n));
        }
        perPage = spinner(form, "Caméras par écran", sizes, indexOf(PER_PAGE, c.perPage));
        decoding = spinner(form, "Décodage vidéo", Arrays.asList(
                "Logiciel (recommandé)", "Matériel", "Matériel avec copie"), c.decoding);

        save = new Button(this);
        save.setText("Tester et enregistrer");
        save.setOnClickListener(v -> testAndSave());
        form.addView(save);

        status = new TextView(this);
        status.setTextSize(16);
        status.setPadding(0, dp(8), 0, 0);
        form.addView(status);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        setContentView(scroll);
        (c.host.isEmpty() ? host : pass).requestFocus();
    }

    @Override
    protected void onDestroy() {
        if (worker != null) {
            worker.interrupt();
        }
        super.onDestroy();
    }

    private void testAndSave() {
        final Config c = new Config();
        c.host = host.getText().toString().trim();
        c.user = user.getText().toString().trim();
        c.pass = pass.getText().toString();
        try {
            c.port = Integer.parseInt(port.getText().toString().trim());
        } catch (NumberFormatException e) {
            c.port = 0;
        }
        if (!c.host.matches("[A-Za-z0-9.-]+") || c.port < 1 || c.port > 65535
                || c.user.isEmpty() || c.pass.isEmpty()) {
            status.setText("Remplissez l'adresse IP, l'utilisateur, le mot de passe et le port.");
            return;
        }
        int m = model.getSelectedItemPosition();
        c.forcedModel = m == 0 ? null : DvrModel.values()[m - 1];
        c.forcedCount = COUNTS[count.getSelectedItemPosition()];
        c.perPage = PER_PAGE[perPage.getSelectedItemPosition()];
        c.decoding = decoding.getSelectedItemPosition();

        save.setEnabled(false);
        status.setText("Recherche des caméras… (jusqu'à une minute)");
        worker = new Thread(() -> {
            String error = null;
            try {
                DvrScanner.Found found =
                        new DvrScanner(c.host, c.port, c.user, c.pass).scan(c.forcedModel, c.forcedCount);
                c.model = found.model;
                c.cameras = found.cameras;
                c.save(this);
            } catch (InterruptedException e) {
                return;
            } catch (DvrScanner.ScanException e) {
                error = e.getMessage();
            } catch (Exception e) {
                error = "Erreur : " + e;
            }
            final String message = error;
            runOnUiThread(() -> {
                if (isDestroyed()) {
                    return;
                }
                if (message == null) {
                    finish();
                } else {
                    status.setText(message);
                    save.setEnabled(true);
                    save.requestFocus();
                }
            });
        });
        worker.start();
    }

    private EditText field(LinearLayout form, String label, String value, int type) {
        EditText e = new EditText(this);
        e.setSingleLine(true); // avant setInputType, sinon le mot de passe n'est plus masqué
        e.setInputType(type);
        e.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        e.setText(value);
        addRow(form, label, e);
        return e;
    }

    private Spinner spinner(LinearLayout form, String label, List<String> items, int position) {
        Spinner s = new Spinner(this);
        ArrayAdapter<String> a = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(a);
        s.setSelection(position);
        s.setMinimumHeight(dp(44));
        addRow(form, label, s);
        return s;
    }

    private void addRow(LinearLayout form, String label, android.view.View input) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(16);
        row.addView(t, new LinearLayout.LayoutParams(dp(200), LinearLayout.LayoutParams.WRAP_CONTENT));
        row.addView(input, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        form.addView(row);
    }

    private static int indexOf(int[] values, int wanted) {
        for (int i = 0; i < values.length; i++) {
            if (values[i] == wanted) {
                return i;
            }
        }
        return 0;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
