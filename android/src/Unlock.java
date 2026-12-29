package dev.merasamaj.list;

import android.content.SharedPreferences;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.function.Consumer;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Opt-in, device-bound session unlock. The server still validates the session. */
final class Unlock {
    private static final String ALIAS = "merasamaj.session.v1";
    private static final String PROVIDER = "AndroidKeyStore";
    private final MainActivity a;
    private final SharedPreferences prefs;
    private CancellationSignal pending;

    Unlock(MainActivity activity) {
        a = activity;
        prefs = a.getSharedPreferences(ALIAS, MainActivity.MODE_PRIVATE);
    }

    boolean enabled() {
        return Build.VERSION.SDK_INT >= 28 && prefs.contains("iv") && prefs.contains("session");
    }

    private KeyStore keyStore() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(PROVIDER);
        store.load(null);
        return store;
    }

    void clear() {
        if (pending != null) {
            pending.cancel();
            pending = null;
        }
        prefs.edit().clear().apply();
        try {
            keyStore().deleteEntry(ALIAS);
        } catch (GeneralSecurityException | IOException | RuntimeException ignored) {
            // Ciphertext is already removed. Enabling again generates a fresh key.
        }
    }

    void enable(String payload, Runnable success) {
        if (Build.VERSION.SDK_INT < 28 || payload == null || payload.isEmpty()) {
            unavailable();
            return;
        }
        if (pending != null) return;
        clear();
        try {
            KeyGenParameterSpec.Builder spec = new KeyGenParameterSpec.Builder(ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setUserAuthenticationRequired(true)
                    .setInvalidatedByBiometricEnrollment(true);
            // On Android 9 and 10, omitting a validity duration requires biometric
            // authentication for each use. State the same policy explicitly on 11+.
            if (Build.VERSION.SDK_INT >= 30) {
                spec.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG);
            }
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
            generator.init(spec.build());
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, generator.generateKey());
            prompt(cipher, payload.getBytes(StandardCharsets.UTF_8), encrypted -> {
                prefs.edit().putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                        .putString("session", Base64.encodeToString(encrypted, Base64.NO_WRAP)).apply();
                success.run();
            }, this::clear, true);
        } catch (GeneralSecurityException | RuntimeException e) {
            clear();
            unavailable();
        }
    }

    void unlock(Consumer<String> success, Runnable cancel) {
        if (!enabled()) {
            cancel.run();
            return;
        }
        if (pending != null) return;
        try {
            byte[] iv = Base64.decode(prefs.getString("iv", ""), Base64.NO_WRAP);
            byte[] encrypted = Base64.decode(prefs.getString("session", ""), Base64.NO_WRAP);
            SecretKey key = (SecretKey) keyStore().getKey(ALIAS, null);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            prompt(cipher, encrypted, plain -> success.accept(new String(plain, StandardCharsets.UTF_8)),
                    cancel, false);
        } catch (GeneralSecurityException | IOException | RuntimeException e) {
            clear();
            unavailable();
            cancel.run();
        }
    }

    private void unavailable() {
        a.toast(a.t("Biometric unlock unavailable. Use your usual sign-in.",
                "बायोमेट्रिक उपलब्ध नाही. नेहमीप्रमाणे लॉग इन करा.",
                "बायोमेट्रिक उपलब्ध नहीं है। सामान्य तरीके से लॉग इन करें।"));
    }

    private void prompt(Cipher cipher, byte[] input, Consumer<byte[]> success,
                        Runnable cancel, boolean enrolling) {
        CancellationSignal request = new CancellationSignal();
        pending = request;
        Runnable fallback = () -> {
            if (pending != request || a.isDestroyed() || a.isFinishing()) return;
            pending = null;
            cancel.run();
        };
        BiometricPrompt prompt = new BiometricPrompt.Builder(a)
                .setTitle(enrolling ? a.t("Enable biometric unlock", "बायोमेट्रिक सुरू करा", "बायोमेट्रिक चालू करें")
                        : a.t("Unlock MeraSamaj list", "MeraSamaj list उघडा", "MeraSamaj list खोलें"))
                .setNegativeButton(enrolling ? a.t("Cancel", "रद्द करा", "रद्द करें")
                                : a.t("Sign in instead", "इतर मार्गाने लॉग इन करा", "दूसरे तरीके से लॉग इन करें"),
                        a.getMainExecutor(), (dialog, which) -> fallback.run())
                .build();
        prompt.authenticate(new BiometricPrompt.CryptoObject(cipher), request, a.getMainExecutor(),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override public void onAuthenticationError(int code, CharSequence reason) {
                        if (pending != request || a.isDestroyed() || a.isFinishing()) return;
                        if (reason != null) a.toast(reason.toString());
                        fallback.run();
                    }

                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                        if (pending != request || a.isDestroyed() || a.isFinishing()) return;
                        pending = null;
                        byte[] output;
                        try {
                            output = result.getCryptoObject().getCipher().doFinal(input);
                        } catch (GeneralSecurityException | RuntimeException e) {
                            clear();
                            unavailable();
                            cancel.run();
                            return;
                        }
                        success.accept(output);
                    }
                });
    }
}
