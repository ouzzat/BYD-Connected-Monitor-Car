package com.asmontec.dvrtv;

import java.util.Locale;

/** Formats d'adresses RTSP des principales familles de DVR. */
enum DvrModel {
    HIKVISION("Hikvision / HiLook") {
        @Override String path(int ch, boolean sub, String user, String pass) {
            return "/Streaming/Channels/" + ch + (sub ? "02" : "01");
        }
    },
    DAHUA("Dahua / Imou") {
        @Override String path(int ch, boolean sub, String user, String pass) {
            return "/cam/realmonitor?channel=" + ch + "&subtype=" + (sub ? 1 : 0);
        }
    },
    UNIVIEW("Uniview") {
        @Override String path(int ch, boolean sub, String user, String pass) {
            return "/unicast/c" + ch + "/s" + (sub ? 1 : 0) + "/live";
        }
    },
    TVT("TVT") {
        @Override String path(int ch, boolean sub, String user, String pass) {
            return "/chID=" + ch + "&streamType=" + (sub ? "sub" : "main") + "&linkType=tcp";
        }
    },
    RAYSHARP("Générique (ch01/0)") {
        @Override String path(int ch, boolean sub, String user, String pass) {
            return String.format(Locale.US, "/ch%02d/%d", ch, sub ? 1 : 0);
        }
    },
    /** Les identifiants sont dans l'adresse elle-même, pas dans l'en-tête RTSP. */
    XMEYE("XMEye / générique chinois") {
        @Override String path(int ch, boolean sub, String user, String pass) {
            return "/user=" + user + "&password=" + pass + "&channel=" + ch
                    + "&stream=" + (sub ? 1 : 0) + ".sdp?real_stream";
        }
    };

    final String label;

    DvrModel(String label) {
        this.label = label;
    }

    abstract String path(int ch, boolean sub, String user, String pass);

    String url(String host, int port, int ch, boolean sub, String user, String pass) {
        return "rtsp://" + host + ":" + port + path(ch, sub, user, pass);
    }
}
