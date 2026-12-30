package com.asmontec.dvrtv;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Réglages enregistrés ; le mot de passe est chiffré par l'Android Keystore. */
final class Config {
    private static final String KEY_ALIAS = "dvr_password";

    static final int DECODE_SOFTWARE = 0;
    static final int DECODE_HARDWARE = 1;
    /** Matériel, mais avec copie des images au lieu du rendu direct. */
    static final int DECODE_HARDWARE_COPY = 2;

    /** Formats du plein écran, dans l'ordre où la touche OK les parcourt. */
    static final String[] FORMATS = {"Écran rempli", "Zoom", "Proportions d'origine"};
    static final int FORMAT_FILL = 0;
    static final int FORMAT_ZOOM = 1;

    String host = BuildConfig.DEFAULT_HOST;
    int port = 554;
    String user = BuildConfig.DEFAULT_USER;
    String pass = "";
    /** Famille détectée lors du dernier test réussi. */
    DvrModel model;
    /** Choix de l'utilisateur : null = détection automatique. */
    DvrModel forcedModel;
    int forcedCount;
    int perPage = 4;
    /** Certaines puces TV (Realtek) n'affichent rien en H.265 : logiciel par défaut. */
    int decoding = DECODE_SOFTWARE;
    int format = FORMAT_FILL;
    List<DvrScanner.Camera> cameras = new ArrayList<>();

    boolean isReady() {
        return model != null && !cameras.isEmpty() && !pass.isEmpty();
    }

    String url(DvrScanner.Camera cam, boolean sub) {
        return model.url(host, port, cam.channel, sub && cam.hasSub, user, pass);
    }

    static Config load(Context context) {
        SharedPreferences p = prefs(context);
        Config c = new Config();
        c.host = p.getString("host", c.host);
        c.port = p.getInt("port", c.port);
        c.user = p.getString("user", c.user);
        c.model = parseModel(p.getString("model", null));
        c.forcedModel = parseModel(p.getString("forcedModel", null));
        c.forcedCount = p.getInt("forcedCount", 0);
        c.perPage = p.getInt("perPage", c.perPage);
        c.decoding = p.getInt("decoding", c.decoding);
        c.format = p.getInt("format", c.format);
        for (String s : p.getString("cameras", "").split(",")) {
            if (!s.isEmpty()) {
                c.cameras.add(new DvrScanner.Camera(
                        Integer.parseInt(s.substring(1)), s.charAt(0) == 's'));
            }
        }
        String stored = p.getString("pass", null);
        if (stored != null) {
            try {
                c.pass = decrypt(stored);
            } catch (GeneralSecurityException | java.io.IOException | RuntimeException e) {
                c.pass = ""; // clé perdue : le mot de passe sera redemandé
            }
        }
        return c;
    }

    void save(Context context) throws GeneralSecurityException, java.io.IOException {
        StringBuilder cams = new StringBuilder();
        for (DvrScanner.Camera cam : cameras) {
            cams.append(cams.length() == 0 ? "" : ",").append(cam.hasSub ? 's' : 'm').append(cam.channel);
        }
        prefs(context).edit()
                .putString("host", host)
                .putInt("port", port)
                .putString("user", user)
                .putString("pass", encrypt(pass))
                .putString("model", model == null ? null : model.name())
                .putString("forcedModel", forcedModel == null ? null : forcedModel.name())
                .putInt("forcedCount", forcedCount)
                .putInt("perPage", perPage)
                .putInt("decoding", decoding)
                .putString("cameras", cams.toString())
                .apply();
    }

    void nextFormat(Context context) {
        format = (format + 1) % FORMATS.length;
        prefs(context).edit().putInt("format", format).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("dvr", Context.MODE_PRIVATE);
    }

    private static DvrModel parseModel(String name) {
        try {
            return name == null ? null : DvrModel.valueOf(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static SecretKey key() throws GeneralSecurityException, java.io.IOException {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        SecretKey existing = (SecretKey) ks.getKey(KEY_ALIAS, null);
        if (existing != null) {
            return existing;
        }
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return g.generateKey();
    }

    private static String encrypt(String text) throws GeneralSecurityException, java.io.IOException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key());
        return Base64.encodeToString(c.getIV(), Base64.NO_WRAP) + ":"
                + Base64.encodeToString(c.doFinal(text.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
    }

    private static String decrypt(String stored) throws GeneralSecurityException, java.io.IOException {
        String[] parts = stored.split(":");
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(),
                new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
        return new String(c.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
    }
}
