package dev.merasamaj.list;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Only the number selected for enrollment is sent to the server. */
final class SimPicker {
    static final int PERMISSION_REQUEST = 31;
    private static final String[] READ_PERMISSIONS = {
        Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_PHONE_NUMBERS
    };

    private final MainActivity a;
    private final Button picker;
    private final TextView status;
    private final String prompt;
    private final Map<Integer,String> choices = new LinkedHashMap<>();
    private int selectedId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
    private String selected;
    private boolean denied;

    SimPicker(MainActivity activity, LinearLayout card) {
        a = activity;
        prompt = a.t("Choose SIM number", "सिम क्रमांक निवडा", "सिम नंबर चुनें");
        picker = a.secondary(card, prompt, this::choose);
        status = a.muted(card, "");
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setVisibility(View.GONE);
        if (allowed()) scan(false);
    }

    private boolean allowed() {
        for (String permission : READ_PERMISSIONS) {
            if (a.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    private void choose() {
        if (allowed()) {
            scan(true);
        } else if (denied && !a.shouldShowRequestPermissionRationale(READ_PERMISSIONS[0])
                && !a.shouldShowRequestPermissionRationale(READ_PERMISSIONS[1])) {
            a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package",a.getPackageName(),null)));
        } else {
            a.requestPermissions(READ_PERMISSIONS, PERMISSION_REQUEST);
        }
    }

    void onPermission() {
        if (!picker.isAttachedToWindow()) return;
        denied = !allowed();
        if (!denied) scan(true);
        else unavailable(a.t("Allow Phone permission to select a SIM. Tap again to retry or open Settings.",
                "सिम निवडण्यासाठी फोनची परवानगी द्या. पुन्हा प्रयत्न करण्यासाठी किंवा सेटिंग्ज उघडण्यासाठी टॅप करा.",
                "सिम चुनने के लिए फ़ोन की अनुमति दें। दोबारा कोशिश करने या सेटिंग खोलने के लिए टैप करें।"));
    }

    static String normalize(String raw) {
        if (raw == null) return "";
        String n = raw.replaceAll("[\\s().-]", "");
        if (n.startsWith("+91")) n = n.substring(3);
        else if (n.length()==14 && n.startsWith("0091")) n = n.substring(4);
        else if (n.length()==12 && n.startsWith("91")) n = n.substring(2);
        else if (n.length()==11 && n.startsWith("0")) n = n.substring(1);
        return n.matches("[6-9][0-9]{9}") ? n : "";
    }

    @SuppressWarnings("deprecation")
    private void scan(boolean show) {
        choices.clear();
        try {
            SubscriptionManager manager = a.getSystemService(SubscriptionManager.class);
            List<SubscriptionInfo> sims = manager == null ? null : manager.getActiveSubscriptionInfoList();
            if (sims == null || sims.isEmpty()) {
                unavailable(a.t("No active SIM found. Activate a SIM or eSIM and try again.",
                        "सक्रिय सिम सापडले नाही. सिम किंवा eSIM सुरू करून पुन्हा प्रयत्न करा.",
                        "सक्रिय सिम नहीं मिला। सिम या eSIM चालू करके दोबारा कोशिश करें।"));
                return;
            }
            Map<Integer,String> labels = new LinkedHashMap<>();
            for (SubscriptionInfo sim : sims) {
                int id = sim.getSubscriptionId();
                String number = normalize(Build.VERSION.SDK_INT >= 33
                        ? manager.getPhoneNumber(id) : sim.getNumber());
                if (number.isEmpty() && Build.VERSION.SDK_INT < 33) {
                    TelephonyManager phone = a.getSystemService(TelephonyManager.class);
                    if (phone != null) number = normalize(phone.createForSubscriptionId(id).getLine1Number());
                }
                if (number.isEmpty()) continue;
                String type = Build.VERSION.SDK_INT >= 28 && sim.isEmbedded() ? "eSIM" : "SIM";
                String slot = sim.getSimSlotIndex() < 0 ? "" : " " + (sim.getSimSlotIndex()+1);
                choices.put(id,number);
                labels.put(id,type + slot + "  ·  " + number);
            }
            if (choices.isEmpty()) {
                unavailable(a.t("Android could not read an Indian mobile number. Check your SIM with your carrier, then retry.",
                        "भारतीय मोबाईल क्रमांक वाचता आला नाही. सेवा प्रदात्याकडे सिम तपासा व पुन्हा प्रयत्न करा.",
                        "भारतीय मोबाइल नंबर नहीं मिला। अपने सेवा प्रदाता से सिम की जाँच करवाकर दोबारा कोशिश करें।"));
                return;
            }
            boolean partial = choices.size() < sims.size();
            status.setVisibility(partial ? View.VISIBLE : View.GONE);
            if (partial) status.setText(a.t("Some SIM numbers are unavailable.",
                    "काही सिम क्रमांक उपलब्ध नाहीत.", "कुछ सिम नंबर उपलब्ध नहीं हैं।"));
            if (selected == null || !selected.equals(choices.get(selectedId))) reset();
            Integer[] ids = choices.keySet().toArray(new Integer[0]);
            if (ids.length == 1 && !partial) select(ids[0],labels.get(ids[0]));
            else if (show) {
                new AlertDialog.Builder(a).setTitle(prompt)
                        .setItems(labels.values().toArray(new String[0]), (dialog,i) -> select(ids[i],labels.get(ids[i])))
                        .setNegativeButton(android.R.string.cancel,null).show();
            }
        } catch (SecurityException | UnsupportedOperationException | IllegalStateException error) {
            unavailable(a.t("Cannot read SIMs. Check phone permissions and try again.",
                    "सिम वाचता आले नाही. फोनची परवानगी तपासा.", "सिम नहीं पढ़ सके। फ़ोन की अनुमति जाँचें।"));
        }
    }

    private void select(int id, String label) {
        selectedId = id;
        selected = choices.get(id);
        picker.setText(label);
    }

    private void reset() {
        selectedId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
        selected = null;
        picker.setText(prompt);
    }

    private void unavailable(String message) {
        reset();
        status.setText(message);
        status.setVisibility(View.VISIBLE);
        picker.setText(a.t("Retry SIM detection","सिम पुन्हा शोधा","सिम फिर से खोजें"));
    }

    String currentNumber() {
        if (selected == null || !allowed()) {
            choose();
            return null;
        }
        int previousId = selectedId;
        String previous = selected;
        scan(false);
        if (previousId == selectedId && previous.equals(selected)) return selected;
        a.toast(a.t("SIM changed. Check the number again.", "सिम बदलले. क्रमांक पुन्हा तपासा.", "सिम बदल गया। नंबर फिर से जाँचें।"));
        return null;
    }
}
