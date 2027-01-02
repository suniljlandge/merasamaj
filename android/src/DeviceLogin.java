package dev.merasamaj.list;

import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyProperties;
import android.security.keystore.KeyProtection;
import android.util.Base64;

import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import static dev.merasamaj.list.MainActivity.json;

/** The server binds an approval to one registration, city and installation key. */
final class DeviceLogin {
    private static final String API = "/api/public/device/";
    private static final String PREFIX = "merasamaj.device.v1.";
    private static final String HMAC = KeyProperties.KEY_ALGORITHM_HMAC_SHA256;
    private static final Executor KEYS = Executors.newSingleThreadExecutor();
    private final MainActivity a;
    private final SharedPreferences prefs;

    DeviceLogin(MainActivity activity) {
        a = activity;
        prefs = a.getSharedPreferences("device-login", MainActivity.MODE_PRIVATE);
    }

    private String requestId() { return prefs.getString("requestId", ""); }
    boolean saved() { return !requestId().isEmpty(); }
    String code() { return prefs.getString("code", ""); }

    private static KeyStore store() throws GeneralSecurityException, IOException {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        return keys;
    }

    private String keyError() {
        return a.t("This phone's sign-in key is unavailable. Request approval again.",
                "या फोनची लॉगिन की उपलब्ध नाही. पुन्हा मंजुरी मागा.",
                "इस फ़ोन की लॉगिन कुंजी उपलब्ध नहीं है। फिर से मंज़ूरी माँगें।");
    }

    private static void removeKey(String id) {
        try { store().deleteEntry(PREFIX + id); }
        catch (GeneralSecurityException | IOException | RuntimeException ignored) {
            // Without the local request ID an orphaned key is never selected.
        }
    }

    void forget() {
        String id = requestId();
        prefs.edit().clear().apply();
        if (!id.isEmpty()) KEYS.execute(() -> removeKey(id));
    }

    void register(String number, String city, Consumer<JSONObject> ok, Consumer<String> fail) {
        if (saved()) { fail.accept(keyError()); return; }
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        String model = (Build.MANUFACTURER + " " + Build.MODEL).trim();
        JSONObject payload = json("mobileNumber", number, "cityId", city, "deviceName", model,
                "supportsFirstEnrollment", true, "secret", Base64.encodeToString(secret, Base64.NO_WRAP));
        a.post(API + "request", payload, result -> {
            String id = result.optString("requestId");
            String code = result.optString("code");
            if (id.isEmpty() || code.isEmpty() || !"pending".equals(result.optString("status"))) {
                Arrays.fill(secret, (byte) 0);
                fail.accept(keyError());
                return;
            }
            KEYS.execute(() -> {
                try {
                    KeyProtection usage = new KeyProtection.Builder(KeyProperties.PURPOSE_SIGN)
                            .setDigests(KeyProperties.DIGEST_SHA256).build();
                    store().setEntry(PREFIX + id, new KeyStore.SecretKeyEntry(
                            new SecretKeySpec(secret, HMAC)), usage);
                    a.runOnUiThread(() -> {
                        if (a.isDestroyed() || a.isFinishing() || saved()) {
                            KEYS.execute(() -> removeKey(id));
                            return;
                        }
                        prefs.edit().putString("requestId", id).putString("code", code).apply();
                        ok.accept(result);
                    });
                } catch (GeneralSecurityException | IOException | RuntimeException ex) {
                    a.runOnUiThread(() -> fail.accept(keyError()));
                } finally {
                    Arrays.fill(secret, (byte) 0);
                }
            });
        }, error -> {
            Arrays.fill(secret, (byte) 0);
            fail.accept(error);
        });
    }

    void check(Consumer<JSONObject> ok, Consumer<String> fail) {
        String id = requestId();
        if (id.isEmpty()) { fail.accept(keyError()); return; }
        a.post(API + "challenge", json("requestId", id), response -> {
            if (!id.equals(requestId())) return;
            String status = response.optString("status");
            if (!"approved".equals(status) && !"firstEnrollment".equals(status)) {
                ok.accept(response);
                return;
            }
            String challenge = response.optString("challenge");
            if (challenge.isEmpty()) { fail.accept(keyError()); return; }
            KEYS.execute(() -> {
                try {
                    SecretKey key = (SecretKey) store().getKey(PREFIX + id, null);
                    Mac mac = Mac.getInstance(HMAC);
                    mac.init(key);
                    String proof = Base64.encodeToString(mac.doFinal(
                            challenge.getBytes(StandardCharsets.US_ASCII)), Base64.NO_WRAP);
                    a.runOnUiThread(() -> {
                        if (a.isDestroyed() || a.isFinishing() || !id.equals(requestId())) return;
                        a.post(API + "login", json("requestId", id, "signature", proof), result -> {
                            if (!id.equals(requestId())) return;
                            if (result.optJSONObject("account") != null) prefs.edit().remove("code").apply();
                            ok.accept(result);
                        }, fail);
                    });
                } catch (GeneralSecurityException | IOException | RuntimeException ex) {
                    a.runOnUiThread(() -> fail.accept(keyError()));
                }
            });
        }, fail);
    }
}
