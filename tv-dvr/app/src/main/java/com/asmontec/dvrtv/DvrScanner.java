package com.asmontec.dvrtv;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Reconnaît la famille du DVR puis liste ses caméras. */
final class DvrScanner {
    static final int MAX_AUTO_CHANNELS = 16;

    static final class Camera {
        final int channel;
        /** Vrai si le DVR fournit un flux léger, utilisé dans la mosaïque. */
        final boolean hasSub;

        Camera(int channel, boolean hasSub) {
            this.channel = channel;
            this.hasSub = hasSub;
        }
    }

    static final class ScanException extends Exception {
        ScanException(String message) {
            super(message);
        }
    }

    static final class Found {
        final DvrModel model;
        final List<Camera> cameras;

        Found(DvrModel model, List<Camera> cameras) {
            this.model = model;
            this.cameras = cameras;
        }
    }

    private final String host;
    private final int port;
    private final String user;
    private final String pass;
    private final RtspProbe probe;

    DvrScanner(String host, int port, String user, String pass) {
        this.host = host;
        this.port = port;
        this.user = user;
        this.pass = pass;
        this.probe = new RtspProbe(host, port, user, pass);
    }

    /**
     * @param forced famille imposée, ou null pour la détection automatique
     * @param count  nombre de caméras imposé, ou 0 pour la détection automatique
     */
    Found scan(DvrModel forced, int count) throws ScanException, InterruptedException {
        DvrModel model = detect(forced, count);
        List<Camera> cameras = listCameras(model, count);
        if (cameras.isEmpty()) {
            throw new ScanException("DVR reconnu (" + model.label + ") mais aucune caméra ne répond.");
        }
        return new Found(model, cameras);
    }

    private DvrModel detect(DvrModel forced, int count) throws ScanException {
        boolean authFailed = false;
        DvrModel[] candidates = forced != null ? new DvrModel[] {forced} : DvrModel.values();
        // La voie 1 peut être débranchée : on essaie aussi la 2.
        for (int channel = 1; channel <= 2; channel++) {
            for (DvrModel m : candidates) {
                // Après un refus, ne pas insister : les DVR bloquent le compte
                // au bout de quelques échecs. Seul XMEye s'authentifie autrement.
                if (authFailed && m != DvrModel.XMEYE) {
                    continue;
                }
                RtspProbe.Result r = probe.describe(m.url(host, port, channel, false, user, pass));
                if (r == RtspProbe.Result.OK) {
                    return m;
                }
                if (r == RtspProbe.Result.UNREACHABLE) {
                    throw new ScanException("DVR injoignable sur " + host + ":" + port
                            + ". Vérifiez l'adresse, le réseau et que RTSP est activé dans le DVR.");
                }
                if (r == RtspProbe.Result.AUTH_FAILED) {
                    authFailed = true;
                }
            }
            if (authFailed) {
                throw new ScanException("Identifiant ou mot de passe refusé par le DVR. "
                        + "Après plusieurs échecs, le DVR peut bloquer le compte quelques minutes.");
            }
        }
        if (forced != null && count > 0) {
            return forced;
        }
        throw new ScanException("Le DVR répond, mais aucun flux connu n'a été trouvé. "
                + "Choisissez le modèle et le nombre de caméras manuellement.");
    }

    private List<Camera> listCameras(final DvrModel model, final int count) throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            int max = count > 0 ? count : MAX_AUTO_CHANNELS;
            List<Future<Camera>> futures = new ArrayList<>();
            for (int i = 1; i <= max; i++) {
                final int ch = i;
                futures.add(pool.submit(() -> {
                    if (works(model, ch, true)) {
                        return new Camera(ch, true);
                    }
                    return count > 0 || works(model, ch, false) ? new Camera(ch, false) : null;
                }));
            }
            List<Camera> cameras = new ArrayList<>();
            for (Future<Camera> f : futures) {
                try {
                    Camera c = f.get();
                    if (c != null) {
                        cameras.add(c);
                    }
                } catch (java.util.concurrent.ExecutionException e) {
                    throw new IllegalStateException(e.getCause());
                }
            }
            return cameras;
        } finally {
            pool.shutdownNow();
        }
    }

    private boolean works(DvrModel model, int ch, boolean sub) {
        return probe.describe(model.url(host, port, ch, sub, user, pass)) == RtspProbe.Result.OK;
    }
}
