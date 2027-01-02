package dev.merasamaj.list;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Each login has a separate cookie jar. Only the application origin receives it. */
final class Api {
    static final String ORIGIN = "https://samaj.fly.dev";
    private final MainActivity a;
    private final ExecutorService io = Executors.newFixedThreadPool(3);
    private volatile String cookie = "";
    private volatile boolean closed;

    Api(MainActivity a) { this.a = a; }
    String session() { return cookie; }
    void restore(String value) { cookie = value; }
    void close() { closed = true; io.shutdown(); }

    private void writeFile(HttpURLConnection connection, String field, Uri uri) throws IOException {
        String boundary = UUID.randomUUID().toString();
        ContentResolver resolver = a.getContentResolver();
        String name = "attachment";
        try (Cursor c = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) name = c.getString(0);
        }
        name = name.replaceAll("[^\\p{L}\\p{N}._ -]", "_");
        String type = resolver.getType(uri);
        if (type == null || !type.matches("[\\w.+-]+/[\\w.+-]+")) type = "application/octet-stream";
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        connection.setChunkedStreamingMode(16384);
        try (InputStream in = resolver.openInputStream(uri); OutputStream out = connection.getOutputStream()) {
            if (in == null) throw new IOException();
            out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + field +
                    "\"; filename=\"" + name + "\"\r\nContent-Type: " + type + "\r\n\r\n").getBytes(UTF_8));
            int total = 0;
            byte[] buffer = new byte[16384];
            for (int n; (n = in.read(buffer)) != -1;) {
                total += n;
                if (total > 32 * 1024 * 1024) throw new EOFException();
                out.write(buffer, 0, n);
            }
            out.write(("\r\n--" + boundary + "--\r\n").getBytes(UTF_8));
        }
    }

    void request(String path, String type, String data, Uri file,
                 Consumer<JSONObject> ok, Consumer<String> fail) {
        request(path, type, data, file, ok, fail,
                path.startsWith(Members.AUDIENCE) || path.startsWith("/api/family-tree/me"));
    }

    private void request(String path, String type, String data, Uri file,
                         Consumer<JSONObject> ok, Consumer<String> fail, boolean retryRead) {
        if (closed || !path.startsWith("/")) return;
        io.execute(() -> {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(ORIGIN + path).openConnection();
                c.setUseCaches(false);
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15000);
                c.setReadTimeout(path.contains("create-with-payment") ? 900000 : 45000);
                c.setRequestProperty("Accept", "application/json");
                if (!cookie.isEmpty()) c.setRequestProperty("Cookie", cookie);
                if (data != null) {
                    c.setDoOutput(true);
                    c.setRequestMethod("POST");
                    if (file != null) writeFile(c, data, file);
                    else {
                        byte[] bytes = data.getBytes(UTF_8);
                        c.setRequestProperty("Content-Type", type);
                        c.setFixedLengthStreamingMode(bytes.length);
                        try (OutputStream out = c.getOutputStream()) { out.write(bytes); }
                    }
                }
                int status = c.getResponseCode();
                String header = c.getHeaderField("Set-Cookie");
                if (header != null && header.startsWith("session=")) cookie = header.split(";", 2)[0];
                boolean success = status >= 200 && status < 300;
                StringBuilder body = new StringBuilder();
                InputStream response = success ? c.getInputStream() : c.getErrorStream();
                if (response != null) try (Reader reader = new InputStreamReader(response, UTF_8)) {
                    char[] chunk = new char[8192];
                    for (int n; (n = reader.read(chunk)) != -1;) body.append(chunk, 0, n);
                }
                JSONObject obj = new JSONObject();
                if (body.length() > 0 && body.toString().trim().startsWith("{")) obj = new JSONObject(body.toString());
                else if (success && status != 204) throw new IOException();
                JSONObject result = obj;
                a.runOnUiThread(() -> {
                    if (closed || a.isDestroyed()) return;
                    if (status==401 && "revoked".equals(result.optString("status"))) {
                        a.revoked(result.optString("message"));
                    } else if (success || path.equals("/logout")) ok.accept(result);
                    else if (status == 401 || (status == 403 && result.optString("error").contains("Campaigner access"))) {
                        if (a.loggedIn()) a.expired();
                        else fail.accept(result.optString("error", "Sign in again"));
                    } else fail.accept(result.optString("error", result.optString("message",
                            a.t("Request failed", "विनंती अयशस्वी", "अनुरोध विफल") + " (" + status + ")")));
                });
            } catch (Exception error) {
                a.runOnUiThread(() -> {
                    if (closed || a.isDestroyed()) return;
                    // Retry truncated directory reads once. Never repeat a send or payment.
                    if (retryRead && (error instanceof ProtocolException || error instanceof EOFException)) {
                        request(path, type, data, file, ok, fail, false);
                        return;
                    }
                    if (file != null && error instanceof EOFException)
                        fail.accept(a.t("Choose a file under 32 MB", "३२ MB पेक्षा लहान फाइल निवडा", "32 MB से छोटी फ़ाइल चुनें"));
                    else fail.accept(a.t("Could not connect. Check your internet connection.",
                            "जोडणी झाली नाही. इंटरनेट तपासा.", "कनेक्शन नहीं हुआ। इंटरनेट जाँचें।"));
                });
            } finally {
                if (c != null) c.disconnect();
            }
        });
    }
}
