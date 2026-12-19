package app.smartprinter;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Map;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Petit client HTTP/HTTPS maison, sans dépendance.
 *
 * Sécurité : le certificat auto-signé de l'imprimante n'est accepté que si
 * l'hôte de l'URL est exactement l'adresse configurée par l'utilisateur.
 * Toute autre connexion HTTPS garderait la vérification normale d'Android.
 * L'application ne contacte aucun serveur HP ni aucun cloud.
 */
public final class Net {

    public static final class Resp {
        public int code;
        public byte[] body = new byte[0];
        public Map<String, List<String>> headers;
        public long millis;

        public String text() {
            return new String(body, StandardCharsets.UTF_8);
        }

        public String header(String name) {
            if (headers == null) return null;
            for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase(name)
                        && e.getValue() != null && !e.getValue().isEmpty()) {
                    return e.getValue().get(0);
                }
            }
            return null;
        }

        public boolean ok() {
            return code >= 200 && code < 300;
        }
    }

    /** Point d'injection pour les tests locaux (fausse imprimante en mémoire). */
    interface Transport {
        Resp request(String method, String url, byte[] body, String contentType) throws Exception;
    }

    static Transport testTransport = null;

    private Net() {}

    public static Resp get(String url, String configuredHost) throws Exception {
        return request("GET", url, null, null, configuredHost, 8000);
    }

    public static Resp request(String method, String urlString, byte[] body,
                               String contentType, String configuredHost,
                               int timeoutMs) throws Exception {
        if (testTransport != null) return testTransport.request(method, urlString, body, contentType);
        long start = System.currentTimeMillis();
        URL url = new URL(urlString);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        try {
            if (conn instanceof HttpsURLConnection
                    && configuredHost != null
                    && url.getHost().equalsIgnoreCase(configuredHost.trim())) {
                // Imprimante locale configurée par l'utilisateur : son
                // certificat est auto-signé, il n'existe pas d'autorité
                // publique pour une IP de réseau local.
                TrustManager[] tm = new TrustManager[]{new X509TrustManager() {
                    public void checkClientTrusted(X509Certificate[] c, String a) {}
                    public void checkServerTrusted(X509Certificate[] c, String a) {}
                    public X509Certificate[] getAcceptedIssuers() {
                        return new X509Certificate[0];
                    }
                }};
                SSLContext ctx = SSLContext.getInstance("TLS");
                ctx.init(null, tm, new SecureRandom());
                ((HttpsURLConnection) conn).setSSLSocketFactory(ctx.getSocketFactory());
                final String allowed = configuredHost.trim();
                ((HttpsURLConnection) conn).setHostnameVerifier(new HostnameVerifier() {
                    public boolean verify(String host, SSLSession s) {
                        return host.equalsIgnoreCase(allowed);
                    }
                });
            }
            conn.setRequestMethod(method);
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "SmartPrinter/1.0 (Android)");
            conn.setRequestProperty("Accept", "*/*");
            if (body != null) {
                conn.setDoOutput(true);
                if (contentType != null) conn.setRequestProperty("Content-Type", contentType);
                conn.setFixedLengthStreamingMode(body.length);
                OutputStream os = conn.getOutputStream();
                os.write(body);
                os.close();
            }
            Resp r = new Resp();
            r.code = conn.getResponseCode();
            r.headers = conn.getHeaderFields();
            InputStream in = r.code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (in != null) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                in.close();
                r.body = out.toByteArray();
            }
            r.millis = System.currentTimeMillis() - start;
            return r;
        } finally {
            conn.disconnect();
        }
    }
}
