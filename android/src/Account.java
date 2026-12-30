package dev.merasamaj.list;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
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
    private static final String APPROVAL_PHONE = "+91 72493 33373";
    private final MainActivity a;

    private final DeviceLogin device;

    Account(MainActivity activity) {
        a = activity;
        device = new DeviceLogin(activity);
    }

    void forget() { device.forget(); }
    boolean hasDevice() { return device.saved(); }

    private String t(String en, String mr, String hi) { return a.t(en, mr, hi); }

    private String loginTitle() { return t("Campaigner sign in", "प्रचारक लॉगिन", "प्रचारक लॉगिन"); }

    private EditText numberField(LinearLayout card) {
        EditText phone = a.input(card, t("10-digit mobile number", "१० अंकी मोबाईल क्रमांक", "10 अंकों का मोबाइल नंबर"));
        phone.setInputType(InputType.TYPE_CLASS_PHONE);
        phone.setAutofillHints(View.AUTOFILL_HINT_PHONE);
        return phone;
    }

    private String mobile(EditText phone) {
        StringBuilder number = new StringBuilder();
        for (int i = 0; i < phone.length(); i++) {
            char value = phone.getText().charAt(i);
            int digit = Character.digit(value, 10);
            if (digit >= 0) number.append(digit);
            else if (" ()-+".indexOf(value) < 0) number.append(value);
        }
        String digits = number.toString();
        if (digits.length() == 12 && digits.startsWith("91")) digits = digits.substring(2);
        if (digits.matches("[6-9][0-9]{9}")) return digits;
        phone.setError(t("Check the 10-digit number", "१० अंकी क्रमांक तपासा", "10 अंकों का नंबर जाँचें"));
        phone.requestFocus();
        return null;
    }

    private void submit(LinearLayout card, String path, JSONObject body, Consumer<JSONObject> done) {
        submit(card, (ok, fail) -> a.post(path, body, ok, fail), done);
    }

    private interface Request {
        void start(Consumer<JSONObject> ok, Consumer<String> fail);
    }

    private void submit(LinearLayout card, Request request, Consumer<JSONObject> done) {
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
        request.start(result -> {
            if (!card.isAttachedToWindow()) return;
            ready.run();
            done.accept(result);
        }, error -> {
            if (!card.isAttachedToWindow()) return;
            ready.run();
            a.toast(error);
        });
    }

    void autoLogin() {
        if (device.saved()) savedPhone(true);
        else login();
    }

    void login() {
        if (device.saved()) { savedPhone(false); return; }
        LinearLayout page = a.page(loginTitle());
        LinearLayout card = a.card(page);
        a.heading(card, t("Register this phone", "हा फोन नोंदवा", "यह फ़ोन रजिस्टर करें"));
        a.muted(card, t("Use the mobile number and city in your family record. An admin approves this phone once.",
                "कुटुंबाच्या नोंदीतील मोबाईल क्रमांक आणि शहर निवडा. प्रशासक या फोनला एकदा मंजुरी देईल.",
                "परिवार के रिकॉर्ड वाला मोबाइल नंबर और शहर चुनें। इस फ़ोन पर एक बार एडमिन की मंज़ूरी लगेगी।"));
        String choose = t("Choose your city", "तुमचे शहर निवडा", "अपना शहर चुनें");
        Button city = a.secondary(card, choose, () -> {});
        EditText phone = numberField(card);
        Button send = a.button(card, t("Request approval", "मंजुरी मागा", "मंज़ूरी माँगें"), () -> {
            String number = mobile(phone);
            if (number == null) return;
            if (city.getTag() == null) { if (city.isEnabled()) city.performClick(); return; }
            String cityId = city.getTag().toString();
            submit(card, (ok, fail) -> device.register(number, cityId, ok, fail), result -> savedPhone(false));
        });
        doneKey(phone, send);
        staffLogin(card);
        approvalFooter(page);
        loadCities(city, choose);
    }

    private void approvalFooter(LinearLayout page) {
        // Use spare space above the footer. On short screens it scrolls with the form.
        page.addView(new android.widget.Space(a), new LinearLayout.LayoutParams(0, 0, 1));
        LinearLayout footer = a.card(page);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout details = new LinearLayout(a);
        details.setOrientation(LinearLayout.VERTICAL);
        footer.addView(details, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        String label = t("Call for approval", "मंजुरीसाठी कॉल करा", "मंज़ूरी के लिए कॉल करें");
        a.muted(details, label);
        a.text(details, APPROVAL_PHONE).setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        Button call = a.button(footer, t("Call", "कॉल", "कॉल"), () -> {
            Uri number = Uri.fromParts("tel", APPROVAL_PHONE.replace(" ", ""), null);
            try {
                a.startActivity(new Intent(Intent.ACTION_DIAL, number));
            } catch (ActivityNotFoundException | SecurityException ex) {
                a.toast(label + " · " + APPROVAL_PHONE);
            }
        });
        call.setContentDescription(label + " " + APPROVAL_PHONE);
        call.setMinWidth(a.dp(84));
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) call.getLayoutParams();
        params.width = LinearLayout.LayoutParams.WRAP_CONTENT;
        params.weight = 0;
        call.setLayoutParams(params);
    }

    private void staffLogin(LinearLayout card) {
        a.secondary(card, t("Staff sign in", "कर्मचारी लॉगिन", "कर्मचारी लॉगिन"), this::password);
    }

    private void savedPhone(boolean automatic) {
        LinearLayout page = a.page(loginTitle());
        LinearLayout card = a.card(page);
        String code = device.code();
        String pending = t("Waiting for admin approval", "प्रशासकाच्या मंजुरीची प्रतीक्षा", "एडमिन की मंज़ूरी का इंतज़ार है");
        TextView title = a.heading(card, code.isEmpty() ? t("Welcome back", "पुन्हा स्वागत", "फिर से स्वागत है") : pending);
        if (!code.isEmpty()) {
            a.muted(card, t("Show this code to your admin to verify this phone.",
                    "हा फोन पडताळण्यासाठी हा कोड प्रशासकाला दाखवा.",
                    "इस फ़ोन की पुष्टि के लिए यह कोड एडमिन को दिखाएँ।"));
            a.heading(card, code).setTextIsSelectable(true);
        }
        Button check = a.button(card, code.isEmpty() ? t("Sign in", "लॉगिन करा", "लॉगिन करें") :
                t("Check approval", "मंजुरी तपासा", "मंज़ूरी जाँचें"), () -> {});
        check.setOnClickListener(v -> submit(card, device::check, result -> {
            if (result.optJSONObject("account") != null) { publicAccount(result); return; }
            switch (result.optString("status")) {
                case "pending":
                    title.setText(pending);
                    a.toast(pending);
                    break;
                case "rejected":
                case "revoked":
                    forget();
                    login();
                    a.toast(t("Access denied or revoked. Ask your admin before requesting again.",
                            "मंजुरी मिळाली नाही किंवा रद्द झाली. पुन्हा विनंती करण्याआधी प्रशासकाशी संपर्क करा.",
                            "मंज़ूरी नहीं मिली या रद्द हुई। दोबारा अनुरोध से पहले एडमिन से संपर्क करें।"));
                    break;
                default:
                    a.toast(t("Check again later.", "नंतर पुन्हा तपासा.", "बाद में फिर जाँचें।"));
            }
        }));
        String change = code.isEmpty() ? t("Forget this device", "हा फोन विसरा", "यह फ़ोन हटाएँ") :
                t("Change number or city", "क्रमांक किंवा शहर बदला", "नंबर या शहर बदलें");
        a.secondary(card, change, () -> a.confirm(change + "?",
                t("This removes the sign-in key from this phone. You will need a new approval.",
                  "या फोनवरील लॉगिन की हटवली जाईल. पुन्हा मंजुरी लागेल.",
                  "इस फ़ोन की लॉगिन कुंजी हट जाएगी। दोबारा मंज़ूरी लेनी होगी।"),
                () -> { forget(); login(); }));
        staffLogin(card);
        if (!code.isEmpty()) approvalFooter(page);
        if (automatic) check.performClick();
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
        a.secondary(card, t("Member sign in", "सदस्य लॉगिन", "सदस्य लॉगिन"), this::login);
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
                    if (number != null) link(card, number);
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

    private void link(LinearLayout card, String number) {
        a.confirm(t("Link WhatsApp?", "WhatsApp जोडायचे?", "WhatsApp जोड़ें?"),
                t("Use only your own number. The server can send messages, access chats and back up contacts, groups and profile photos. Signing out does not unlink WhatsApp.",
                  "फक्त स्वतःचा क्रमांक वापरा. सर्व्हर संदेश पाठवू शकतो, चॅट पाहू शकतो आणि संपर्क, गट व प्रोफाइल फोटोचा बॅकअप घेऊ शकतो. लॉगआउट केल्यावरही जोडणी कायम राहते.",
                  "सिर्फ अपना नंबर इस्तेमाल करें। सर्वर संदेश भेज सकता है, चैट देख सकता है और संपर्क, समूह व प्रोफ़ाइल फ़ोटो का बैकअप ले सकता है। लॉगआउट करने पर भी WhatsApp जुड़ा रहेगा।"),
                () -> submit(card, "/api/wa-web/connect", json("phoneNumber", number), this::pairing));
    }

    private void pairing(JSONObject response) {
        LinearLayout card = a.card(a.page("WhatsApp"));
        String code = response.optString("pairingCode", "");
        if (!code.isEmpty() && !"null".equals(code)) {
            a.heading(card, code).setTextIsSelectable(true);
            a.text(card, t("In WhatsApp, choose Linked devices → Link a device → Link with phone number. Enter this code, then return here. Never share it.",
                    "WhatsApp मध्ये जोडलेली साधने → साधन जोडा → फोन क्रमांकाने जोडा निवडा. हा कोड भरा आणि येथे परत या. कोड कोणालाही देऊ नका.",
                    "WhatsApp में लिंक किए गए डिवाइस → डिवाइस लिंक करें → फ़ोन नंबर से लिंक करें चुनें। यह कोड डालकर वापस आएँ। कोड साझा न करें।"));
        }
        TextView status = a.muted(card, t("Waiting for WhatsApp…", "WhatsApp ची प्रतीक्षा…", "WhatsApp की प्रतीक्षा…"));
        a.secondary(card, t("Go back", "मागे जा", "वापस जाएँ"), this::whatsApp);
        poll(status, 60);
    }

    private void poll(TextView status, int attempts) {
        if (attempts == 0) {
            status.setText(t("Check the link and try again", "जोडणी तपासून पुन्हा प्रयत्न करा", "कनेक्शन जाँचकर फिर प्रयास करें"));
            return;
        }
        status.postDelayed(() -> {
            if (!status.isAttachedToWindow()) return;
            a.get("/api/wa-web/status", result -> {
                if (!status.isAttachedToWindow()) return;
                String state = result.optString("status");
                if ("connected".equals(state)) whatsApp();
                else poll(status, attempts - 1);
            }, status::setText);
        }, 3500);
    }
}
