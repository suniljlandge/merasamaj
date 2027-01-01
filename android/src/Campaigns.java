package dev.merasamaj.list;

import android.net.Uri;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static dev.merasamaj.list.MainActivity.json;

/** The server resolves recipient IDs, checks limits and owns all delivery/payment state. */
final class Campaigns {
    private static final String API = "/api/campaigns";
    private static final String WA = "/api/wa-web";
    private static final Pattern VARIABLE = Pattern.compile("\\{[^{}]+\\}");
    private final MainActivity a;
    private boolean creating;
    private JSONObject pendingPayment;
    private Audience active;

    Campaigns(MainActivity activity) { a = activity; }

    private String t(String en, String mr, String hi) { return a.t(en, mr, hi); }
    private String count(int n) { return t("Recipients", "प्राप्तकर्ते", "प्राप्तकर्ता") + " · " + n; }
    private String historyTitle() { return t("My campaigns", "माझ्या मोहिमा", "मेरे अभियान"); }
    private String listen() { return t("Read aloud", "ऐका", "सुनें"); }

    private void error(TextView label, String error, Runnable retry) {
        if (!label.isAttachedToWindow()) return;
        label.setText(error);
        if (retry != null) a.secondary((LinearLayout) label.getParent(),
                t("Try again", "पुन्हा प्रयत्न करा", "फिर कोशिश करें"), retry);
    }

    private TextView loading(LinearLayout parent) {
        return a.muted(parent, t("Loading…", "लोड होत आहे…", "लोड हो रहा है…"));
    }

    void show() {
        LinearLayout page = a.page(t("WhatsApp campaigns", "WhatsApp मोहिमा", "WhatsApp अभियान"));
        page.setBackgroundColor(a.surface);
        if (creating) {
            a.text(page, t("Request in progress. Check history before sending again.",
                    "विनंती सुरू आहे. पुन्हा पाठवण्यापूर्वी इतिहास पाहा.",
                    "अनुरोध जारी है। दोबारा भेजने से पहले इतिहास देखें।"));
        }
        if (pendingPayment != null) {
            JSONObject payment = pendingPayment;
            a.secondary(page, t("Continue payment", "पैसे भरा", "भुगतान जारी रखें"),
                    () -> a.push(() -> payment(payment)));
        }
        a.link(page, historyTitle(), () -> a.push(this::history));
        a.heading(page, t("Choose a group", "गट निवडा", "समूह चुनें"));
        a.groupManager.show(page);
        a.line(page);
        a.link(page, t("Message templates", "संदेश नमुने", "संदेश टेम्पलेट"),
                () -> a.push(() -> templates(null)));
        a.link(page, t("Linked WhatsApp", "जोडलेले WhatsApp", "जुड़ा WhatsApp"), a::showWhatsApp);
    }

    // One campaign targets one complete group. Greeting edits belong to this
    // campaign only; never mutate the shared directory's recipient objects.
    private final class Audience {
        final String name;
        final Set<String> saved;
        final LinkedHashMap<String,JSONObject> people;
        final LinkedHashMap<String,String> greetings = new LinkedHashMap<>();

        Audience(String name, LinkedHashMap<String,JSONObject> available) {
            this.name = name;
            saved = a.groups.get(name);
            people = new LinkedHashMap<>(available);
            for (String id : people.keySet()) greetings.put(id, "shri-sau");
        }

        boolean valid() {
            return this == active && !people.isEmpty() && saved != null
                    && a.groups.get(name) == saved && saved.equals(people.keySet());
        }

        String summary() { return name + "\n" + count(people.size()); }
    }

    Runnable start(String name, LinkedHashMap<String,JSONObject> available) {
        Audience group = new Audience(name, available);
        active = group;
        return () -> recipients(group);
    }

    private void changed() {
        a.toast(t("Check the group and start again.", "गट तपासून पुन्हा सुरू करा.", "समूह जाँचकर फिर शुरू करें।"));
        show();
    }

    private String salutation(String key) {
        switch (key) {
            case "shri": return "श्री";
            case "sah-parivaar": return "सह परिवार";
            default: return "श्री व सौ.";
        }
    }

    private void recipients(Audience group) {
        if (creating) { show(); return; }
        if (!group.valid()) { changed(); return; }
        LinearLayout page = a.page(group.name);
        page.setBackgroundColor(a.surface);
        a.heading(page, count(group.people.size()));
        a.button(page, t("Next · Choose a message", "पुढे · संदेश निवडा", "आगे · संदेश चुनें"),
                () -> a.push(() -> templates(group)));
        a.muted(page, t("Tap a greeting to change it.", "संबोधन बदलण्यासाठी त्यावर दाबा.", "संबोधन बदलने के लिए दबाएँ।"));
        ArrayList<String> ids = new ArrayList<>(group.people.keySet());
        pageOf(page, ids.size(), 0, index -> {
            String id = ids.get(index);
            JSONObject member = group.people.get(id);
            a.line(page);
            LinearLayout card = a.box(false);
            card.setPadding(0,a.dp(14),0,a.dp(14));
            page.addView(card);
            a.heading(card, member.optString("name"));
            a.muted(card, (Members.mobile(member) + "  " + member.optString("taluka")
                    + "\n" + Members.address(member,a.lang)).trim());
            LinearLayout actions = a.row(card);
            String greeting = group.greetings.get(id);
            Button button = a.secondary(actions, salutation(greeting), () -> {});
            button.setOnClickListener(v -> {
                String current = group.greetings.get(id);
                String next = "shri".equals(current) ? "shri-sau" :
                        "sah-parivaar".equals(current) ? "shri" : "sah-parivaar";
                group.greetings.put(id, next);
                button.setText(salutation(next));
            });
        });
    }

    private void pageOf(LinearLayout parent, int size, int first, Consumer<Integer> add) {
        int end = Math.min(size, first + 25);
        for (int i = first; i < end; i++) add.accept(i);
        if (end < size) {
            Button more = a.secondary(parent, t("Show more", "आणखी पहा", "और देखें"), () -> {});
            more.setOnClickListener(v -> {
                parent.removeView(more);
                pageOf(parent, size, end, add);
            });
        }
    }

    private void templates(Audience group) {
        if (group != null && !group.valid()) { changed(); return; }
        LinearLayout page = a.page(group == null ? t("Message templates", "संदेश नमुने", "संदेश टेम्पलेट")
                : t("Choose a message", "संदेश निवडा", "संदेश चुनें"));
        if (group != null) a.text(page, group.summary());
        a.secondary(page, t("Create a template", "नमुना तयार करा", "टेम्पलेट बनाएँ"),
                () -> a.push(this::newTemplate));
        for (boolean custom : new boolean[]{true, false}) {
            LinearLayout section = a.card(page);
            a.heading(section, custom ? t("My templates", "माझे नमुने", "मेरे टेम्पलेट") :
                    t("Ready to use", "तयार नमुने", "तैयार टेम्पलेट"));
            TextView status = loading(section);
            a.get((custom ? WA : API) + "/templates", data -> {
                if (!section.isAttachedToWindow()) return;
                JSONArray list = data.optJSONArray("templates");
                if (list == null || list.length() == 0) {
                    status.setText(t("No templates yet", "अद्याप नमुने नाहीत", "अभी कोई टेम्पलेट नहीं"));
                    return;
                }
                status.setVisibility(View.GONE);
                pageOf(section, list.length(), 0, i -> {
                    JSONObject tpl = list.optJSONObject(i);
                    if (tpl == null) return;
                    String body = tpl.optString("bodyText");
                    a.heading(section, tpl.optString("name").replace('_', ' '));
                    a.text(section, body);
                    a.secondary(section, listen(), () -> a.speak(body));
                    if (custom && !"approved".equals(tpl.optString("status"))) {
                        a.muted(section, status(tpl.optString("status")) +
                                (tpl.isNull("rejectionReason") ? "" : " · " + tpl.optString("rejectionReason")));
                        return;
                    }
                    if (group == null) return;
                    a.button(section, t("Use this message", "हा संदेश निवडा", "यह संदेश चुनें"), () -> {
                        Draft draft = new Draft(group, tpl, custom);
                        a.push(() -> review(draft));
                    });
                });
            }, failure -> error(status, failure, () -> templates(group)));
        }
    }

    private void newTemplate() {
        LinearLayout page = a.page(t("New template", "नवीन नमुना", "नया टेम्पलेट"));
        EditText name = a.input(page, t("Template name", "नमुन्याचे नाव", "टेम्पलेट का नाम"));
        EditText body = a.input(page, t("Your message", "तुमचा संदेश", "आपका संदेश"));
        body.setSingleLine(false);
        body.setMinLines(4);
        a.muted(page, t("Use {name} for the member and {salutation} for the greeting.",
                "सदस्यासाठी {name} व संबोधनासाठी {salutation} वापरा.",
                "सदस्य के लिए {name} और संबोधन के लिए {salutation} लिखें।"));
        a.secondary(page, listen(), () -> a.speak(body.getText().toString()));
        String[] languages = {"en", "mr", "hi"};
        String[] labels = {"English", "मराठी", "हिन्दी"};
        int[] lang = {a.lang};
        Button language = a.secondary(page, labels[lang[0]], () -> {});
        language.setOnClickListener(v -> {
            lang[0] = (lang[0] + 1) % labels.length;
            language.setText(labels[lang[0]]);
        });
        Button submit = a.button(page, t("Submit for approval", "मंजुरीसाठी पाठवा", "मंजूरी के लिए भेजें"), () -> {});
        submit.setOnClickListener(v -> {
            String title = name.getText().toString().trim();
            String content = body.getText().toString().trim();
            if (title.isEmpty() || content.isEmpty()) {
                a.toast(t("Enter a name and message", "नाव आणि संदेश लिहा", "नाम और संदेश लिखें"));
                return;
            }
            submit.setEnabled(false);
            a.post(WA + "/templates", json("name", title, "bodyText", content, "language", languages[lang[0]]),
                    data -> {
                        if (!page.isAttachedToWindow()) return;
                        a.toast(t("Submitted for approval", "मंजुरीसाठी पाठवले", "मंजूरी के लिए भेजा गया"));
                        a.back();
                    }, message -> { submit.setEnabled(true); a.toast(message); });
        });
    }

    private final class Draft {
        final Audience group;
        final JSONObject template;
        final boolean custom;
        String mediaUrl, mediaType, fileName;
        boolean finished;

        Draft(Audience group, JSONObject template, boolean custom) {
            this.group = group;
            this.template = template;
            this.custom = custom;
            mediaUrl = template.optString("mediaUrl");
            mediaType = template.optString("mediaType");
            fileName = mediaType;
        }

        String preview() {
            String id = group.people.keySet().iterator().next();
            JSONObject first = group.people.get(id);
            return template.optString("bodyText").replace("{name}", first.optString("name"))
                    .replace("{salutation}", salutation(group.greetings.get(id)))
                    .replace("{mobile}", Members.mobile(first));
        }

        JSONObject payload(boolean linked) {
            String body = template.optString("bodyText");
            JSONArray variables = new JSONArray();
            Matcher matcher = VARIABLE.matcher(body);
            while (matcher.find()) variables.put(matcher.group());
            return json("groupName", group.name, "registrationIds", new JSONArray(group.people.keySet()),
                    "salutations", new JSONObject(group.greetings),
                    "templateName", (custom ? "custom:" : "") + template.optString("name"),
                    "templateLanguage", template.optString("language"), "templateBody", body,
                    "bodyVarsTemplate", variables, "sendViaWeb", linked,
                    "mediaType", mediaType, "mediaUrl", mediaUrl);
        }
    }

    private void review(Draft draft) {
        if (draft.finished || creating) { show(); return; }
        if (!draft.group.valid()) { changed(); return; }
        LinearLayout page = a.page(t("Review message", "संदेश तपासा", "संदेश जाँचें"));
        LinearLayout card = a.card(page);
        a.heading(card, draft.group.name);
        a.text(card, count(draft.group.people.size()));
        a.muted(card, t("Preview for the first member", "पहिल्या सदस्यासाठी नमुना", "पहले सदस्य का उदाहरण"));
        a.text(card, draft.preview());
        a.secondary(card, listen(), () -> a.speak(draft.preview()));
        if (draft.mediaUrl.isEmpty()) {
            a.secondary(card, t("Attach a file", "फाइल जोडा", "फ़ाइल जोड़ें"), () -> a.pickFile(uri -> {
                if (uri == null || !page.isAttachedToWindow()) return;
                a.confirm(t("Upload attachment?", "फाइल अपलोड करायची?", "फ़ाइल अपलोड करें?"),
                        t("Anyone with the uploaded link can open the file. Maximum 32 MB.",
                                "लिंक असलेले कोणीही फाइल उघडू शकते. कमाल ३२ MB.",
                                "लिंक वाला कोई भी फ़ाइल खोल सकता है। अधिकतम ३२ MB।"),
                        () -> upload(draft, uri));
            }));
        } else {
            a.text(card, draft.fileName);
            a.secondary(card, t("Remove attachment", "फाइल काढा", "फ़ाइल हटाएँ"), () -> {
                draft.mediaType = draft.mediaUrl = draft.fileName = "";
                review(draft);
            });
        }
        LinearLayout linked = a.card(page);
        a.heading(linked, t("Your WhatsApp · Free", "तुमचे WhatsApp · मोफत", "आपका WhatsApp · मुफ़्त"));
        TextView connection = loading(linked);
        a.get(WA + "/status", data -> {
            if (!linked.isAttachedToWindow()) return;
            if ("connected".equals(data.optString("status"))) {
                connection.setText(t("Daily limits apply.", "दैनिक मर्यादा लागू.", "दैनिक सीमा लागू है।"));
                a.button(linked, t("Send via WhatsApp", "WhatsApp वर पाठवा", "WhatsApp से भेजें"),
                        () -> confirm(draft, true, "", page));
            } else {
                connection.setText(t("Link your WhatsApp before sending.", "प्रथम WhatsApp जोडा.", "पहले WhatsApp जोड़ें।"));
                a.secondary(linked, t("Link WhatsApp", "WhatsApp जोडा", "WhatsApp जोड़ें"), a::showWhatsApp);
            }
        }, error -> error(connection, error, () -> review(draft)));

        if (draft.custom || !draft.mediaUrl.isEmpty()) {
            a.muted(page, t("Custom messages and files require linked WhatsApp.",
                    "स्वतःचे संदेश व फाइलसाठी WhatsApp जोडणे आवश्यक आहे.",
                    "अपने टेम्पलेट और फ़ाइल के लिए WhatsApp जोड़ना ज़रूरी है।"));
            return;
        }
        LinearLayout paid = a.card(page);
        a.heading(paid, t("Cloud delivery · Paid", "क्लाउड सेवा · सशुल्क", "क्लाउड सेवा · सशुल्क"));
        TextView cost = loading(paid);
        a.get(API + "/pricing-preview", data -> {
            if (!paid.isAttachedToWindow()) return;
            double each = data.optDouble("pricePerRecipient", -1);
            if (each < 0 || !Double.isFinite(each)) {
                error(cost, t("Price unavailable", "किंमत उपलब्ध नाही", "कीमत उपलब्ध नहीं"), () -> review(draft));
                return;
            }
            String total = money(each * draft.group.people.size());
            cost.setText(draft.group.people.size() + " × " + money(each) + " = " + total);
            a.button(paid, t("Continue to UPI", "UPI कडे जा", "UPI पर जाएँ"),
                    () -> confirm(draft, false, total, page));
        }, failure -> error(cost, failure, () -> review(draft)));
    }

    private String money(double amount) { return String.format(Locale.US, "₹%.2f", amount); }

    private void upload(Draft draft, Uri uri) {
        LinearLayout page = a.page(t("Uploading file…", "फाइल अपलोड होत आहे…", "फ़ाइल अपलोड हो रही है…"));
        a.upload(WA + "/upload-media", "file", uri, data -> {
            if (!page.isAttachedToWindow()) return;
            draft.mediaUrl = data.optString("url");
            draft.mediaType = data.optString("mediaType");
            draft.fileName = data.optString("filename", draft.mediaType);
            review(draft);
        }, failure -> {
            if (!page.isAttachedToWindow()) return;
            a.text(page, failure);
            a.secondary(page, t("Return to review", "पुन्हा तपासा", "फिर जाँचें"), () -> review(draft));
        });
    }

    private void confirm(Draft draft, boolean linked, String amount, LinearLayout page) {
        String prompt = linked ? t("Send now?", "आता पाठवायचे?", "अभी भेजें?") :
                t("Create a paid campaign?", "सशुल्क मोहीम तयार करायची?", "सशुल्क अभियान बनाएँ?");
        String summary = draft.group.summary() + "\n" +
                (linked ? t("Your linked WhatsApp", "तुमचे WhatsApp", "आपका WhatsApp") : "UPI · " + amount);
        if (!draft.fileName.isEmpty()) summary += "\n" + draft.fileName;
        a.confirm(prompt, summary + "\n\n" + draft.preview(), () -> {
            if (creating || draft.finished || !page.isAttachedToWindow()) return;
            if (!draft.group.valid()) { changed(); return; }
            creating = true;
            LinearLayout wait = a.page(linked ? t("Sending…", "पाठवत आहोत…", "भेज रहे हैं…") :
                    t("Creating campaign…", "मोहीम तयार होत आहे…", "अभियान बन रहा है…"));
            a.text(wait, t("Please wait. Do not send again.", "कृपया थांबा. पुन्हा पाठवू नका.", "कृपया रुकें। दोबारा न भेजें।"));
            a.post(API + "/create-with-payment", draft.payload(linked), data -> {
                creating = false;
                draft.finished = true;
                if (active == draft.group) active = null;
                if (!linked) pendingPayment = data;
                if (!wait.isAttachedToWindow()) return;
                if (linked) {
                    LinearLayout done = a.page(historyTitle());
                    a.heading(done, draft.group.name);
                    a.heading(done, totals(data));
                    a.button(done, t("View report", "अहवाल पहा", "रिपोर्ट देखें"),
                            () -> a.push(() -> report(data.optString("campaignId"))));
                    a.secondary(done, historyTitle(), () -> a.push(this::history));
                } else {
                    payment(data);
                }
            }, failure -> {
                creating = false;
                if (!wait.isAttachedToWindow()) return;
                a.text(wait, failure);
                a.text(wait, t("Check campaign history before trying again to avoid duplicates.",
                        "दुबार पाठवणे टाळण्यासाठी आधी इतिहास तपासा.",
                        "दोबारा भेजने से पहले इतिहास जाँचें।"));
                a.button(wait, historyTitle(), () -> a.push(this::history));
                a.secondary(wait, t("Return to review", "पुन्हा तपासा", "फिर जाँचें"), () -> review(draft));
            });
        });
    }

    private void payment(JSONObject data) {
        LinearLayout page = a.page(t("Payment", "पैसे भरा", "भुगतान"));
        String id = data.optString("campaignId");
        Uri link = Uri.parse(data.optString("upiLink"));
        a.heading(page, money(data.optDouble("amount")));
        a.text(page, data.optString("transactionNote"));
        if ("upi".equals(link.getScheme()) && "pay".equals(link.getHost())) {
            a.text(page, link.getQueryParameter("pa"));
            a.button(page, t("Open UPI app", "UPI अॅप उघडा", "UPI ऐप खोलें"), () -> a.open(link));
        }
        reference(page, id);
    }

    private void reference(LinearLayout page, String id) {
        LinearLayout card = a.card(page);
        a.text(card, t("Already paid? Enter your UPI reference. Never enter a PIN.",
                "पैसे भरले? UPI संदर्भ क्रमांक लिहा. पिन टाकू नका.",
                "भुगतान किया? UPI संदर्भ नंबर लिखें। पिन न डालें।"));
        EditText ref = a.input(card, "UPI / UTR");
        ref.setInputType(InputType.TYPE_CLASS_NUMBER);
        Button submit = a.button(card, t("Submit reference", "क्रमांक पाठवा", "नंबर भेजें"), () -> {});
        submit.setOnClickListener(v -> {
            String value = ref.getText().toString().trim();
            if (!value.matches("[0-9]{12}")) {
                ref.setError(t("Enter 12 digits", "१२ अंक लिहा", "१२ अंक लिखें"));
                return;
            }
            submit.setEnabled(false);
            a.post(API + "/" + Uri.encode(id) + "/submit-upi-ref", json("upiTransactionRef", value), data -> {
                if (pendingPayment != null && id.equals(pendingPayment.optString("campaignId"))) pendingPayment = null;
                if (!page.isAttachedToWindow()) return;
                card.removeAllViews();
                a.heading(card, t("Waiting for admin confirmation", "प्रशासकाच्या मंजुरीची प्रतीक्षा", "प्रशासक की मंजूरी का इंतज़ार"));
                a.button(card, historyTitle(), () -> a.push(this::history));
            }, failure -> { submit.setEnabled(true); a.toast(failure); });
        });
    }

    private String status(String key) {
        switch (key) {
            case "pending_payment": return t("Payment pending", "पैसे भरणे बाकी", "भुगतान लंबित");
            case "payment_verified": return t("Payment verified", "पैसे मिळाले", "भुगतान की पुष्टि हुई");
            case "pending": return t("Pending", "प्रलंबित", "लंबित");
            case "sending": return t("Sending", "पाठवत आहोत", "भेज रहे हैं");
            case "sent": return t("Sent", "पाठवले", "भेजे गए");
            case "failed": return t("Failed", "अयशस्वी", "असफल");
            case "rejected": return t("Rejected", "नाकारले", "अस्वीकृत");
            default: return key.replace('_', ' ');
        }
    }

    private String totals(JSONObject stats) {
        return status("sent") + " " + stats.optInt("sent") + "  ·  " +
                status("failed") + " " + stats.optInt("failed") + "  ·  " +
                status("pending") + " " + stats.optInt("pending");
    }

    void history() {
        LinearLayout page = a.page(historyTitle());
        a.secondary(page, t("Refresh", "पुन्हा पहा", "रीफ़्रेश करें"), this::history);
        TextView loading = loading(page);
        a.get(API, data -> {
            if (!page.isAttachedToWindow()) return;
            JSONArray list = data.optJSONArray("campaigns");
            if (list == null || list.length() == 0) {
                loading.setText(t("No campaigns yet", "अद्याप मोहिमा नाहीत", "अभी कोई अभियान नहीं"));
                return;
            }
            loading.setVisibility(View.GONE);
            pageOf(page, list.length(), 0, index -> {
                JSONObject item = list.optJSONObject(index);
                if (item == null) return;
                String id = item.optString("_id");
                LinearLayout card = a.card(page);
                String groupName = item.optString("groupName", "");
                a.heading(card, groupName.isEmpty() ? item.optString("name") : groupName);
                if (!groupName.isEmpty()) a.muted(card, item.optString("name"));
                a.muted(card, item.optString("templateName").replace('_', ' '));
                a.text(card, count(item.optInt("recipientCount")) + " · " + status(item.optString("status")));
                JSONObject stats = item.optJSONObject("stats");
                if (stats != null) a.text(card, totals(stats));
                a.secondary(card, t("View report", "अहवाल पहा", "रिपोर्ट देखें"), () -> a.push(() -> report(id)));
            });
        }, failure -> error(loading, failure, this::history));
    }

    private void report(String id) {
        LinearLayout page = a.page(t("Delivery report", "वितरण अहवाल", "डिलीवरी रिपोर्ट"));
        a.secondary(page, t("Refresh status", "स्थिती तपासा", "स्थिति देखें"), () -> report(id));
        TextView loading = loading(page);
        a.get(API + "/" + Uri.encode(id) + "/report?includeMobile=1", data -> {
            if (!page.isAttachedToWindow()) return;
            String state = data.optString("status");
            loading.setText(status(state));
            JSONObject stats = data.optJSONObject("stats");
            if (stats != null) {
                a.heading(page, count(stats.optInt("total")));
                a.text(page, totals(stats));
            }
            if ("pending_payment".equals(state)) {
                if (pendingPayment != null && id.equals(pendingPayment.optString("campaignId"))) {
                    JSONObject pending = pendingPayment;
                    a.button(page, t("Continue payment", "पैसे भरा", "भुगतान जारी रखें"),
                            () -> a.push(() -> payment(pending)));
                } else {
                    reference(page, id);
                }
            }
            JSONArray rows = data.optJSONArray("recipients");
            if (rows == null) return;
            pageOf(page, rows.length(), 0, index -> {
                JSONObject recipient = rows.optJSONObject(index);
                if (recipient == null) return;
                LinearLayout card = a.card(page);
                a.heading(card, recipient.optString("name"));
                a.text(card, recipient.optString("mobile") + "  ·  " + status(recipient.optString("status")));
            });
        }, failure -> error(loading, failure, () -> report(id)));
    }
}
