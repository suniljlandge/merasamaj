package dev.merasamaj.list;

import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.function.Consumer;
import static dev.merasamaj.list.MainActivity.json;

/** Native sign-in and optional WhatsApp device linking. No credentials are stored here. */
final class Account {
    private final MainActivity a;

    Account(MainActivity activity) { a = activity; }

    private String t(String en, String mr, String hi) { return a.t(en, mr, hi); }

    private String loginTitle() { return t("Campaigner sign in", "प्रचारक लॉगिन", "प्रचारक लॉगिन"); }

    private EditText numberField(LinearLayout card) {
        EditText phone = a.input(card, t("10-digit mobile number", "१० अंकी मोबाईल क्रमांक", "10 अंकों का मोबाइल नंबर"));
        phone.setInputType(InputType.TYPE_CLASS_PHONE);
        phone.setAutofillHints(View.AUTOFILL_HINT_PHONE);
        return phone;
    }

    private String mobile(EditText phone) {
        String digits = phone.getText().toString().replaceAll("[\\s()+-]", "");
        if (digits.length() == 12 && digits.startsWith("91")) digits = digits.substring(2);
        if (digits.matches("[6-9][0-9]{9}")) return digits;
        phone.setError(t("Check the 10-digit number", "१० अंकी क्रमांक तपासा", "10 अंकों का नंबर जाँचें"));
        phone.requestFocus();
        return null;
    }

    private void submit(LinearLayout card, String path, JSONObject body, Consumer<JSONObject> done) {
        TextView status = a.muted(card, t("Please wait…", "कृपया थांबा…", "कृपया प्रतीक्षा करें…"));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ArrayList<View> controls = new ArrayList<>();
        for (int i = 0; i < card.getChildCount(); i++) {
            View child = card.getChildAt(i);
            if (child.isEnabled() && (child instanceof Button || child instanceof EditText)) {
                controls.add(child);
                child.setEnabled(false);
            }
        }
        Runnable ready = () -> {
            card.removeView(status);
            for (View child : controls) child.setEnabled(true);
        };
        a.post(path, body, result -> {
            if (!card.isAttachedToWindow()) return;
            ready.run();
            done.accept(result);
        }, error -> {
            if (!card.isAttachedToWindow()) return;
            ready.run();
            a.toast(error);
        });
    }

    void login() {
        LinearLayout card = a.card(a.page(loginTitle()));
        a.heading(card, t("Sign in by mobile", "मोबाईलवरून लॉगिन", "मोबाइल से लॉगिन"));
        String choose = t("Choose your city", "तुमचे शहर निवडा", "अपना शहर चुनें");
        Button city = a.secondary(card, choose, () -> {});
        EditText phone = numberField(card);
        a.button(card, t("Send OTP", "ओटीपी पाठवा", "ओटीपी भेजें"), () -> {
            String number = mobile(phone);
            if (number == null) return;
            if (city.getTag() == null) { if (city.isEnabled()) city.performClick(); return; }
            JSONObject payload = json("mobileNumber", number, "cityId", city.getTag());
            submit(card, "/api/public/request-otp", payload, result -> verify(number, payload, result));
        });
        a.secondary(card, t("Use a password", "पासवर्ड वापरा", "पासवर्ड से लॉगिन"), this::password);
        a.secondary(card, t("Sign in with WhatsApp", "WhatsApp ने लॉगिन", "WhatsApp से लॉगिन"), () -> {
            String number = mobile(phone);
            if (number == null) return;
            if (city.getTag() == null) { if (city.isEnabled()) city.performClick(); return; }
            link(card, number, city.getTag().toString());
        });
        loadCities(city, choose);
    }

    private void loadCities(Button city, String choose) {
        city.setEnabled(false);
        city.setText(t("Loading cities…", "शहरे लोड होत आहेत…", "शहर लोड हो रहे हैं…"));
        Consumer<String> retry = error -> {
            if (!city.isAttachedToWindow()) return;
            city.setEnabled(true);
            city.setText(t("Reload cities", "शहरे पुन्हा लोड करा", "शहर फिर लोड करें"));
            city.setOnClickListener(v -> loadCities(city, choose));
            a.toast(error);
        };
        a.get("/api/cities/active", data -> {
            if (!city.isAttachedToWindow()) return;
            JSONArray items = data.optJSONArray("items");
            if (items == null || items.length() == 0) {
                retry.accept(t("No cities available", "शहरे उपलब्ध नाहीत", "कोई शहर उपलब्ध नहीं है"));
                return;
            }
            String[] cities = new String[items.length()];
            for (int i = 0; i < cities.length; i++) cities[i] = items.optJSONObject(i).optString("name");
            Consumer<Integer> select = index -> {
                city.setText(t("City · ", "शहर · ", "शहर · ") + cities[index]);
                city.setTag(items.optJSONObject(index).optString("id"));
            };
            city.setEnabled(true);
            city.setText(choose);
            if (cities.length == 1) select.accept(0);
            city.setOnClickListener(v -> new AlertDialog.Builder(a).setTitle(choose)
                    .setItems(cities, (dialog, index) -> select.accept(index)).show());
        }, retry);
    }

    private void verify(String number, JSONObject payload, JSONObject result) {
        LinearLayout card = a.card(a.page(loginTitle()));
        a.heading(card, t("Enter the OTP sent to ", "या क्रमांकावरील ओटीपी भरा · ", "इस नंबर पर आया ओटीपी डालें · ") + number);
        EditText code = a.input(card, t("OTP", "ओटीपी", "ओटीपी"));
        code.setInputType(InputType.TYPE_CLASS_NUMBER);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        code.setAutofillHints("smsOTPCode");
        Button verify = a.button(card, t("Verify and sign in", "तपासून लॉगिन करा", "पुष्टि करके लॉगिन करें"), () -> {
            String otp = code.getText().toString().trim();
            if (otp.isEmpty()) { code.requestFocus(); return; }
            submit(card, "/api/public/verify-otp", json("mobileNumber", number, "otp", otp), this::publicAccount);
        });
        doneKey(code, verify);
        Button resend = a.secondary(card, "", () -> {});
        resend.setOnClickListener(v -> submit(card, "/api/public/resend-otp", payload, response -> {
            code.setText("");
            a.toast(t("OTP sent again", "ओटीपी पुन्हा पाठवला", "ओटीपी फिर भेजा गया"));
            cooldown(resend, response.optInt("resendAvailableInSeconds", 30));
        }));
        cooldown(resend, result.optInt("resendAvailableInSeconds", 30));
        a.secondary(card, t("Change number", "क्रमांक बदला", "नंबर बदलें"), this::login);
    }

    private void cooldown(Button resend, int seconds) {
        String label = t("Resend OTP", "ओटीपी पुन्हा पाठवा", "ओटीपी फिर भेजें");
        resend.setText(seconds > 0 ? label + " (" + seconds + ")" : label);
        resend.setEnabled(seconds <= 0);
        if (seconds > 0) resend.postDelayed(() -> {
            if (resend.isAttachedToWindow()) cooldown(resend, seconds - 1);
        }, 1000);
    }

    private void doneKey(EditText input, Button button) {
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            if (button.isEnabled()) button.performClick();
            return true;
        });
    }

    private void password() {
        LinearLayout card = a.card(a.page(loginTitle()));
        EditText username = a.input(card, t("Username", "वापरकर्त्याचे नाव", "उपयोगकर्ता नाम"));
        username.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        username.setAutofillHints(View.AUTOFILL_HINT_USERNAME);
        EditText secret = a.input(card, t("Password", "पासवर्ड", "पासवर्ड"));
        secret.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        secret.setAutofillHints(View.AUTOFILL_HINT_PASSWORD);
        Button signIn = a.button(card, t("Sign in", "लॉगिन करा", "लॉगिन करें"), () -> {
            String name = username.getText().toString().trim();
            if (name.isEmpty()) { username.requestFocus(); return; }
            if (secret.length() == 0) { secret.requestFocus(); return; }
            submit(card, "/login", json("username", name, "password", secret.getText().toString()), result -> {
                String role = result.optString("role");
                if ("campaigner".equals(role) || "campaign_admin".equals(role)) a.signedIn("staff:" + name, name);
                else wrongRole();
            });
        });
        doneKey(secret, signIn);
        a.secondary(card, t("Use a mobile number", "मोबाईल क्रमांक वापरा", "मोबाइल नंबर से लॉगिन"), this::login);
    }

    private void publicAccount(JSONObject result) {
        JSONObject account = result.optJSONObject("account");
        if (account == null || !"campaigner".equals(account.optString("accountType"))
                || account.optString("id").isEmpty()) { wrongRole(); return; }
        String number = account.optString("mobileNumber");
        String label = account.optString("cityName") + "  •••• " + number.substring(Math.max(0, number.length() - 4));
        a.signedIn("public:" + account.optString("id"), label.trim());
    }

    private void wrongRole() {
        a.logout();
        a.toast(t("A campaigner account is required", "प्रचारक खाते आवश्यक आहे", "प्रचारक खाते की आवश्यकता है"));
    }

    void whatsApp() {
        LinearLayout card = a.card(a.page("WhatsApp"));
        TextView status = a.heading(card, t("Checking connection…", "जोडणी तपासत आहे…", "कनेक्शन जाँच रहे हैं…"));
        a.get("/api/wa-web/status", data -> {
            if (!card.isAttachedToWindow()) return;
            String state = data.optString("status");
            if ("connected".equals(state)) {
                status.setText(t("WhatsApp connected", "WhatsApp जोडले आहे", "WhatsApp जुड़ा है"));
                a.secondary(card, t("Disconnect WhatsApp", "WhatsApp जोडणी तोडा", "WhatsApp हटाएँ"), () ->
                    a.confirm("WhatsApp", t("Disconnect this linked device?", "ही जोडणी तोडायची आहे का?", "इस डिवाइस को हटाएँ?"), () ->
                        a.get("/api/wa-web/backup/running", backup -> {
                            if (backup.optBoolean("backupRunning")) {
                                a.toast(t("Backup in progress. Try later.", "बॅकअप चालू आहे. नंतर प्रयत्न करा.", "बैकअप जारी है। बाद में प्रयास करें।"));
                            } else if (card.isAttachedToWindow()) {
                                submit(card, "/api/wa-web/disconnect", json(), ignored -> whatsApp());
                            }
                        }, a::toast)));
            } else if ("disconnected".equals(state)) {
                status.setText(t("Link WhatsApp", "WhatsApp जोडा", "WhatsApp जोड़ें"));
                a.muted(card, t("Optional for campaigns. You can open individual chats without linking.",
                        "प्रचारासाठी ऐच्छिक. वैयक्तिक चॅटसाठी जोडणी आवश्यक नाही.",
                        "अभियान के लिए वैकल्पिक। निजी चैट के लिए जोड़ना ज़रूरी नहीं है।"));
                EditText phone = numberField(card);
                a.button(card, t("Get pairing code", "जोडणी कोड मिळवा", "पेयरिंग कोड पाएँ"), () -> {
                    String number = mobile(phone);
                    if (number != null) link(card, number, null);
                });
            } else {
                status.setText("unavailable".equals(state) ? t("Service unavailable", "सेवा उपलब्ध नाही", "सेवा उपलब्ध नहीं है")
                        : t("Connecting…", "जोडत आहे…", "जुड़ रहा है…"));
            }
            refresh(card);
        }, error -> {
            if (!card.isAttachedToWindow()) return;
            status.setText(error);
            refresh(card);
        });
    }

    private void refresh(LinearLayout card) {
        a.secondary(card, t("Check again", "पुन्हा तपासा", "फिर जाँचें"), this::whatsApp);
    }

    private void link(LinearLayout card, String number, String cityId) {
        boolean login = cityId != null;
        a.confirm(t("Link WhatsApp?", "WhatsApp जोडायचे?", "WhatsApp जोड़ें?"),
                t("Use only your own number. The server can send messages, access chats and back up contacts, groups and profile photos. Signing out does not unlink WhatsApp.",
                  "फक्त स्वतःचा क्रमांक वापरा. सर्व्हर संदेश पाठवू शकतो, चॅट पाहू शकतो आणि संपर्क, गट व प्रोफाइल फोटोचा बॅकअप घेऊ शकतो. लॉगआउट केल्यावरही जोडणी कायम राहते.",
                  "सिर्फ अपना नंबर इस्तेमाल करें। सर्वर संदेश भेज सकता है, चैट देख सकता है और संपर्क, समूह व प्रोफ़ाइल फ़ोटो का बैकअप ले सकता है। लॉगआउट करने पर भी WhatsApp जुड़ा रहेगा।"),
                () -> submit(card, login ? "/api/public/whatsapp-login/start" : "/api/wa-web/connect",
                        login ? json("mobileNumber", number, "cityId", cityId) : json("phoneNumber", number),
                        result -> pairing(result, login)));
    }

    private void pairing(JSONObject response, boolean login) {
        LinearLayout card = a.card(a.page("WhatsApp"));
        String code = response.optString("pairingCode", "");
        if (!code.isEmpty() && !"null".equals(code)) {
            a.heading(card, code).setTextIsSelectable(true);
            a.text(card, t("In WhatsApp, choose Linked devices → Link a device → Link with phone number. Enter this code, then return here. Never share it.",
                    "WhatsApp मध्ये जोडलेली साधने → साधन जोडा → फोन क्रमांकाने जोडा निवडा. हा कोड भरा आणि येथे परत या. कोड कोणालाही देऊ नका.",
                    "WhatsApp में लिंक किए गए डिवाइस → डिवाइस लिंक करें → फ़ोन नंबर से लिंक करें चुनें। यह कोड डालकर वापस आएँ। कोड साझा न करें।"));
        }
        TextView status = a.muted(card, t("Waiting for WhatsApp…", "WhatsApp ची प्रतीक्षा…", "WhatsApp की प्रतीक्षा…"));
        Runnable cancel = login ? this::login : this::whatsApp;
        a.secondary(card, t("Go back", "मागे जा", "वापस जाएँ"), cancel);
        String path = login ? "/api/public/whatsapp-login/status/" + response.optString("sessionId") : "/api/wa-web/status";
        poll(status, path, login, 60);
    }

    private void poll(TextView status, String path, boolean login, int attempts) {
        if (attempts == 0) {
            status.setText(t("Check the link and try again", "जोडणी तपासून पुन्हा प्रयत्न करा", "कनेक्शन जाँचकर फिर प्रयास करें"));
            return;
        }
        status.postDelayed(() -> {
            if (!status.isAttachedToWindow()) return;
            a.get(path, result -> {
                if (!status.isAttachedToWindow()) return;
                String state = result.optString("status");
                if (login && "verified".equals(state)) publicAccount(result);
                else if (!login && "connected".equals(state)) whatsApp();
                else poll(status, path, login, attempts - 1);
            }, status::setText);
        }, 3500);
    }
}
