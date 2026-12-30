package com.asmontec.dvrtv;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Petit client RTSP : envoie un DESCRIBE pour savoir si un flux existe. */
final class RtspProbe {
    enum Result { OK, NOT_FOUND, AUTH_FAILED, UNREACHABLE }

    private static final int CONNECT_TIMEOUT_MS = 4000;
    private static final int READ_TIMEOUT_MS = 5000;
    private static final int MAX_BODY = 256 * 1024;

    private final String host;
    private final int port;
    private final String user;
    private final String pass;

    RtspProbe(String host, int port, String user, String pass) {
        this.host = host;
        this.port = port;
        this.user = user;
        this.pass = pass;
    }

    Result describe(String url) {
        Socket socket = null;
        try {
            socket = open();
        } catch (IOException e) {
            return Result.UNREACHABLE;
        }
        try {
            Response r = exchange(socket, url, 1, null);
            if (r.status == 401) {
                String auth = authorization(r.challenges, "DESCRIBE", url);
                if (auth == null) {
                    return Result.AUTH_FAILED;
                }
                try {
                    r = exchange(socket, url, 2, auth);
                } catch (SocketTimeoutException e) {
                    return Result.NOT_FOUND;
                } catch (IOException closed) {
                    // Certains DVR ferment la connexion après le premier 401.
                    socket.close();
                    socket = open();
                    r = exchange(socket, url, 2, auth);
                }
            }
            if (r.status == 401 || r.status == 403) {
                return Result.AUTH_FAILED;
            }
            return r.status == 200 && r.body.contains("m=video") ? Result.OK : Result.NOT_FOUND;
        } catch (IOException e) {
            return Result.NOT_FOUND;
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
                // rien à faire
            }
        }
    }

    private Socket open() throws IOException {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            s.setSoTimeout(READ_TIMEOUT_MS);
            return s;
        } catch (IOException e) {
            s.close();
            throw e;
        }
    }

    private static final class Response {
        int status;
        String body = "";
        final List<String> challenges = new ArrayList<>();
    }

    private static Response exchange(Socket s, String url, int cseq, String auth) throws IOException {
        String req = "DESCRIBE " + url + " RTSP/1.0\r\n"
                + "CSeq: " + cseq + "\r\n"
                + (auth == null ? "" : "Authorization: " + auth + "\r\n")
                + "User-Agent: DvrTv\r\n"
                + "Accept: application/sdp\r\n\r\n";
        s.getOutputStream().write(req.getBytes(StandardCharsets.UTF_8));
        s.getOutputStream().flush();

        InputStream in = s.getInputStream();
        Response r = new Response();
        String[] statusLine = readLine(in).split(" ", 3);
        try {
            r.status = Integer.parseInt(statusLine[1]);
        } catch (RuntimeException e) {
            throw new IOException("Réponse RTSP invalide");
        }
        int length = 0;
        String line;
        while (!(line = readLine(in)).isEmpty()) {
            int colon = line.indexOf(':');
            if (colon < 0) {
                continue;
            }
            String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            if (name.equals("content-length")) {
                try {
                    length = Integer.parseInt(value);
                } catch (NumberFormatException e) {
                    throw new IOException("Content-Length invalide");
                }
            } else if (name.equals("www-authenticate")) {
                r.challenges.add(value);
            }
        }
        if (length < 0 || length > MAX_BODY) {
            throw new IOException("Réponse RTSP trop longue");
        }
        byte[] body = new byte[length];
        int off = 0;
        while (off < length) {
            int n = in.read(body, off, length - off);
            if (n < 0) {
                break;
            }
            off += n;
        }
        r.body = new String(body, 0, off, StandardCharsets.UTF_8);
        return r;
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != '\n') {
            if (c < 0) {
                throw new EOFException();
            }
            if (c != '\r') {
                out.write(c);
            }
            if (out.size() > 8192) {
                throw new IOException("Ligne RTSP trop longue");
            }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private String authorization(List<String> challenges, String method, String uri) {
        for (String c : challenges) {
            if (c.regionMatches(true, 0, "Digest", 0, 6)) {
                String value = digest(c, method, uri);
                if (value != null) {
                    return value;
                }
            }
        }
        for (String c : challenges) {
            if (c.regionMatches(true, 0, "Basic", 0, 5)) {
                return "Basic " + base64((user + ":" + pass).getBytes(StandardCharsets.UTF_8));
            }
        }
        return null;
    }

    private String digest(String challenge, String method, String uri) {
        String realm = param(challenge, "realm");
        String nonce = param(challenge, "nonce");
        String opaque = param(challenge, "opaque");
        String algorithm = param(challenge, "algorithm");
        String qop = param(challenge, "qop");
        if (realm == null || nonce == null) {
            return null;
        }
        String hash;
        if (algorithm == null || algorithm.equalsIgnoreCase("MD5")) {
            hash = "MD5";
        } else if (algorithm.equalsIgnoreCase("SHA-256")) {
            hash = "SHA-256";
        } else {
            return null;
        }
        String ha1 = hex(hash, user + ":" + realm + ":" + pass);
        String ha2 = hex(hash, method + ":" + uri);
        StringBuilder sb = new StringBuilder("Digest username=\"").append(user)
                .append("\", realm=\"").append(realm)
                .append("\", nonce=\"").append(nonce)
                .append("\", uri=\"").append(uri).append('"');
        if (qop != null && !qop.isEmpty()) {
            String nc = "00000001";
            String cnonce = Long.toHexString(System.nanoTime());
            sb.append(", qop=auth, nc=").append(nc).append(", cnonce=\"").append(cnonce)
                    .append("\", response=\"")
                    .append(hex(hash, ha1 + ":" + nonce + ":" + nc + ":" + cnonce + ":auth:" + ha2))
                    .append('"');
        } else {
            sb.append(", response=\"").append(hex(hash, ha1 + ":" + nonce + ":" + ha2)).append('"');
        }
        if (algorithm != null) {
            sb.append(", algorithm=").append(algorithm);
        }
        if (opaque != null) {
            sb.append(", opaque=\"").append(opaque).append('"');
        }
        return sb.toString();
    }

    private static String param(String challenge, String name) {
        Matcher m = Pattern.compile("(?:^|[\\s,])" + name + "\\s*=\\s*(?:\"([^\"]*)\"|([^\\s,]+))",
                Pattern.CASE_INSENSITIVE).matcher(challenge);
        if (!m.find()) {
            return null;
        }
        return m.group(1) != null ? m.group(1) : m.group(2);
    }

    private static String hex(String algorithm, String text) {
        try {
            byte[] d = MessageDigest.getInstance(algorithm).digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format(Locale.US, "%02x", b & 0xff));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** java.util.Base64 n'existe qu'à partir d'Android 8. */
    private static String base64(byte[] in) {
        String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < in.length; i += 3) {
            int left = in.length - i;
            int v = (in[i] & 0xff) << 16
                    | (left > 1 ? (in[i + 1] & 0xff) << 8 : 0)
                    | (left > 2 ? in[i + 2] & 0xff : 0);
            sb.append(abc.charAt(v >> 18)).append(abc.charAt(v >> 12 & 63))
                    .append(left > 1 ? abc.charAt(v >> 6 & 63) : '=')
                    .append(left > 2 ? abc.charAt(v & 63) : '=');
        }
        return sb.toString();
    }
}
