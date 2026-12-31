package dev.merasamaj.list;

import android.app.AlertDialog;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Groups store member IDs on this phone, independently of the current campaign. */
final class Groups {
    private final MainActivity a;

    Groups(MainActivity activity) { a = activity; }

    private String t(String en, String mr, String hi) { return a.t(en, mr, hi); }
    private String create() { return t("Create group", "गट तयार करा", "समूह बनाएँ"); }
    private String rename() { return t("Rename group", "गटाचे नाव बदला", "समूह का नाम बदलें"); }
    private String count(int n) {
        return n + " " + t(n == 1 ? "member" : "members", "सदस्य", "सदस्य");
    }

    void show() {
        LinearLayout page = a.page(t("My groups", "माझे गट", "मेरे समूह"));
        page.setBackgroundColor(a.surface);
        a.button(page, "+  " + create(), () ->
            nameDialog(null, null, t("Choose members", "सदस्य निवडा", "सदस्य चुनें"), name ->
                a.pickGroup(name, new LinkedHashSet<>(), ids -> {
                    save(name, ids);
                    open(name);
                })));
        if (a.groups.isEmpty()) {
            a.muted(page, t("Name your group, then choose its members. You can reuse it for future campaigns.",
                    "गटाला नाव द्या, मग सदस्य निवडा. हा गट पुढील मोहिमांसाठी वापरता येईल.",
                    "समूह का नाम रखें, फिर सदस्य चुनें। इसे अगले अभियानों में भी इस्तेमाल कर सकते हैं।"));
            return;
        }
        a.muted(page, t("Saved on this phone", "या फोनवर जतन केलेले", "इस फ़ोन पर सहेजे गए"));
        a.groups.forEach((name, ids) -> groupRow(page, name, count(ids.size()), () -> open(name)));
    }

    private void open(String name) {
        Detail detail = new Detail(name);
        a.push(detail::show);
    }

    private void save(String name, Set<String> ids) {
        a.groups.put(name, new LinkedHashSet<>(ids));
        a.saveLists();
        a.toast(t("Group saved", "गट जतन केला", "समूह सहेजा गया") + " · " + name);
    }

    private void groupRow(LinearLayout parent, String name, String subtitle, Runnable choose) {
        a.line(parent);
        LinearLayout strip=a.row(parent);
        ((LinearLayout.LayoutParams)strip.getLayoutParams()).topMargin=0;
        Button row = a.link(strip, "", choose);
        TextView arrow=a.label("›",26,a.accent,true);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        strip.addView(arrow,a.dp(26),LinearLayout.LayoutParams.WRAP_CONTENT);
        strip.setOnClickListener(v -> row.performClick());
        SpannableString label = new SpannableString(name + "\n" + subtitle);
        label.setSpan(new StyleSpan(Typeface.BOLD), 0, name.length(), 0);
        label.setSpan(new RelativeSizeSpan(1.2f), 0, name.length(), 0);
        label.setSpan(new ForegroundColorSpan(a.mutedColor), name.length()+1, label.length(), 0);
        row.setTypeface(Typeface.DEFAULT);
        row.setText(label);
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.setTextColor(a.ink);
        row.setMinHeight(a.dp(68));
        row.setPadding(0, a.dp(12), 0, a.dp(12));
    }

    /** Add one person or a batch without navigating away from the source screen. */
    void add(LinkedHashMap<String, JSONObject> people) {
        if (people.isEmpty()) {
            a.toast(t("Choose members first", "आधी सदस्य निवडा", "पहले सदस्य चुनें"));
            return;
        }
        Set<String> batch = new LinkedHashSet<>(people.keySet());
        String who = batch.size() == 1 ? people.values().iterator().next().optString("name") : count(batch.size());
        Runnable newGroup = () -> nameDialog(null, who, create(), name -> save(name, batch));
        if (a.groups.isEmpty()) {
            newGroup.run();
            return;
        }
        LinearLayout panel = panel(t("Add to group", "गटात जोडा", "समूह में जोड़ें"));
        a.text(panel, who);
        AlertDialog dialog = dialog(panel);
        a.button(panel, "+  " + create(), () -> { dialog.dismiss(); newGroup.run(); });
        a.groups.forEach((name, ids) -> {
            boolean included = ids.containsAll(batch);
            String status = included ? t("✓ Already in group", "✓ आधीच गटात", "✓ पहले से समूह में") : count(ids.size());
            groupRow(panel, name, status, () -> {
                dialog.dismiss();
                int old = ids.size();
                ids.addAll(batch);
                if (ids.size() == old) {
                    a.toast(status);
                    return;
                }
                a.saveLists();
                a.toast(name + " · " + t("Added", "जोडले", "जोड़े गए") + " " + (ids.size() - old));
            });
        });
        showDialog(dialog, panel);
    }

    private LinearLayout panel(String title) {
        LinearLayout panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = a.dp(18);
        panel.setPadding(pad, pad, pad, pad);
        panel.setBackgroundColor(a.surface);
        a.heading(panel, title);
        return panel;
    }

    private AlertDialog dialog(LinearLayout panel) {
        ScrollView scroll = new ScrollView(a);
        scroll.addView(panel);
        return new AlertDialog.Builder(a).setView(scroll).create();
    }

    private void showDialog(AlertDialog dialog, LinearLayout panel) {
        a.link(panel, t("Cancel", "रद्द करा", "रद्द करें"), dialog::dismiss);
        dialog.show();
    }

    private void nameDialog(String current, String included, String action, Consumer<String> done) {
        LinearLayout panel = panel(current == null ? create() : rename());
        if (included != null) {
            a.muted(panel, t("Adding", "जोडत आहात", "जोड़ रहे हैं") + " · " + included);
        }
        EditText field = a.input(panel, t("Group name", "गटाचे नाव", "समूह का नाम"));
        if (current != null) { field.setText(current); field.selectAll(); }
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        AlertDialog dialog = dialog(panel);
        Button submit = a.button(panel, action, () -> {
            String name = field.getText().toString().trim();
            if (name.isEmpty()) {
                field.setError(t("Enter a group name", "गटाचे नाव लिहा", "समूह का नाम लिखें"));
                return;
            }
            for (String existing : a.groups.keySet()) {
                if (!existing.equals(current) && existing.equalsIgnoreCase(name)) {
                    field.setError(t("That name is taken. Choose another.", "हे नाव आधीच आहे. दुसरे नाव द्या.",
                            "यह नाम पहले से है। दूसरा नाम चुनें।"));
                    return;
                }
            }
            dialog.dismiss();
            done.accept(name);
        });
        field.setOnEditorActionListener((v, code, event) -> {
            if (code != EditorInfo.IME_ACTION_DONE) return false;
            submit.performClick();
            return true;
        });
        showDialog(dialog, panel);
        field.requestFocus();
    }

    private final class Detail {
        String name;
        Detail(String name) { this.name = name; }

        void show() {
            Set<String> ids = a.groups.get(name);
            if (ids == null) { a.back(); return; }
            LinearLayout page = a.page(name);
            page.setBackgroundColor(a.surface);
            a.muted(page, count(ids.size()));
            Button use = a.button(page, t("Add to campaign list", "मोहिमेच्या यादीत जोडा", "अभियान की सूची में जोड़ें"), () -> {});
            use.setEnabled(false);
            LinearLayout actions = a.row(page);
            a.secondary(actions, t("Edit members", "सदस्य बदला", "सदस्य बदलें"),
                    () -> a.pickGroup(name, new LinkedHashSet<>(ids), updated -> {
                        save(name, updated);
                        show();
                    }));
            a.link(actions, t("Manage", "व्यवस्थापन", "प्रबंधन"), this::manage);
            if (ids.isEmpty()) {
                use.setVisibility(View.GONE);
                return;
            }
            TextView loading = a.muted(page, t("Loading members…", "सदस्य लोड होत आहेत…", "सदस्य लोड हो रहे हैं…"));
            a.get(Members.AUDIENCE, data -> {
                if (!page.isAttachedToWindow()) return;
                LinkedHashMap<String,JSONObject> available = new LinkedHashMap<>();
                JSONArray rows = data.optJSONArray("recipients");
                for (int i=0; rows != null && i<rows.length(); i++) {
                    JSONObject person = rows.optJSONObject(i);
                    if (person == null) continue;
                    String id = person.optString("registrationId", person.optString("_id"));
                    if (ids.contains(id)) available.put(id, person);
                }
                if (available.size() == ids.size()) loading.setVisibility(View.GONE);
                else loading.setText(t("Available members", "उपलब्ध सदस्य", "उपलब्ध सदस्य") + " · "
                        + available.size() + "/" + ids.size());
                use.setEnabled(!available.isEmpty());
                use.setOnClickListener(v -> {
                    available.forEach(a.selected::putIfAbsent);
                    a.updateCount();
                    a.showList();
                });
                append(page, new ArrayList<>(available.values()), 0);
            }, error -> {
                if (!page.isAttachedToWindow()) return;
                loading.setText(error);
                a.secondary(page, t("Try again", "पुन्हा प्रयत्न करा", "फिर कोशिश करें"), this::show);
            });
        }

        void append(LinearLayout page, List<JSONObject> people, int first) {
            int end = Math.min(people.size(), first + 25);
            for (int i=first; i<end; i++) {
                JSONObject person = people.get(i);
                a.line(page);
                a.text(page, person.optString("name")).setTypeface(Typeface.DEFAULT_BOLD);
                a.muted(page, (person.optString("taluka") + "  " + person.optString("mobileMasked")
                        + "\n" + Members.address(person,a.lang)).trim())
                        .setPadding(0, 0, 0, a.dp(10));
            }
            if (end < people.size()) {
                Button more = a.secondary(page, t("Show more", "आणखी पहा", "और देखें"), () -> {});
                more.setOnClickListener(v -> { page.removeView(v); append(page, people, end); });
            }
        }

        void manage() {
            LinearLayout panel = panel(name);
            AlertDialog dialog = dialog(panel);
            a.secondary(panel, rename(), () -> {
                dialog.dismiss();
                nameDialog(name, null, t("Save name", "नाव जतन करा", "नाम सहेजें"), updated -> {
                    Set<String> ids = a.groups.remove(name);
                    name = updated;
                    save(name, ids);
                    show();
                });
            });
            String delete = t("Delete group", "गट हटवा", "समूह हटाएँ");
            a.link(panel, delete, () -> {
                dialog.dismiss();
                a.confirm(delete + "?", name + "\n" + t("Members stay in the directory.",
                        "सदस्य नोंदणीत राहतील.", "सदस्य निर्देशिका में रहेंगे।"), () -> {
                    a.groups.remove(name);
                    a.saveLists();
                    a.back();
                });
            });
            showDialog(dialog, panel);
        }
    }
}
