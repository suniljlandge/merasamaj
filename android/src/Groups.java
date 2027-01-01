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
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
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
        show(page);
    }

    void show(LinearLayout page) {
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

    /** Add a directory member without leaving their search results. */
    void add(JSONObject person) {
        String id = person.optString("registrationId", person.optString("_id"));
        if (id.isEmpty()) return;
        String who = person.optString("name");
        Runnable newGroup = () -> nameDialog(null, who, create(), name -> save(name, Collections.singleton(id)));
        if (a.groups.isEmpty()) {
            newGroup.run();
            return;
        }
        LinearLayout panel = panel(t("Add to group", "गटात जोडा", "समूह में जोड़ें"));
        a.text(panel, who);
        AlertDialog dialog = dialog(panel);
        a.button(panel, "+  " + create(), () -> { dialog.dismiss(); newGroup.run(); });
        a.groups.forEach((name, ids) -> {
            String status = ids.contains(id) ? t("✓ Already in group", "✓ आधीच गटात", "✓ पहले से समूह में") : count(ids.size());
            groupRow(panel, name, status, () -> {
                dialog.dismiss();
                if (!ids.add(id)) {
                    a.toast(status);
                    return;
                }
                a.saveLists();
                a.toast(name + " · " + t("Member added", "सदस्य जोडला", "सदस्य जोड़ा गया"));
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
        final Set<String> marked = new LinkedHashSet<>();
        final LinkedHashMap<String, JSONObject> available = new LinkedHashMap<>();
        final LinkedHashMap<String, CheckBox> checks = new LinkedHashMap<>();
        Button start, add, remove, all;

        Detail(String name) { this.name = name; }

        void show() {
            Set<String> ids = a.groups.get(name);
            if (ids == null) { a.back(); return; }
            marked.retainAll(ids);
            checks.clear();
            available.clear();
            LinearLayout page = a.page(name);
            page.setBackgroundColor(a.surface);
            LinearLayout header = a.row(page);
            a.text(header, count(ids.size()));
            a.link(header, t("Manage", "व्यवस्थापन", "प्रबंधन"), this::manage);

            start = a.button(page, t("Start campaign", "मोहीम सुरू करा", "अभियान शुरू करें"),
                    () -> a.startCampaign(name, new LinkedHashMap<>(available)));
            LinearLayout actions = a.row(page);
            add = a.secondary(actions, t("+ Add member", "+ सदस्य जोडा", "+ सदस्य जोड़ें"),
                    () -> a.pickGroup(name, new LinkedHashSet<>(ids), additions -> {
                        if (ids.addAll(additions)) {
                            a.saveLists();
                            show();
                        }
                    }));
            remove = a.link(actions, "", () -> removeMarked(ids));
            remove.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            if (ids.isEmpty()) {
                start.setVisibility(View.GONE);
                remove.setVisibility(View.GONE);
                a.muted(page, t("Add members to start a group campaign.",
                        "मोहीम सुरू करण्यासाठी गटात सदस्य जोडा।", "अभियान शुरू करने के लिए समूह में सदस्य जोड़ें।"));
                return;
            }

            TextView status = a.muted(page, t("Loading members…", "सदस्य लोड होत आहेत…", "सदस्य लोड हो रहे हैं…"));
            all = a.link(page, "", () -> {
                if (marked.size() == ids.size()) marked.clear();
                else marked.addAll(ids);
                checks.forEach((id, check) -> check.setChecked(marked.contains(id)));
                refresh(ids);
            });
            all.setVisibility(View.GONE);
            refresh(ids);
            // The picker returns via Back before saving. Do not fetch for a page already replaced.
            page.post(() -> {
                if (!page.isAttachedToWindow()) return;
                a.get(a.audiencePath(), data -> {
                    if (!page.isAttachedToWindow()) return;
                    JSONArray rows = data.optJSONArray("recipients");
                    if (rows == null) {
                        status.setText(t("Could not load members.", "सदस्य मिळाले नाहीत.", "सदस्य लोड नहीं हुए।"));
                        retry(page);
                        return;
                    }
                    for (int i=0; i<rows.length(); i++) {
                        JSONObject person = rows.optJSONObject(i);
                        if (person == null) continue;
                        String id = person.optString("registrationId", person.optString("_id"));
                        if (ids.contains(id)) available.put(id, person);
                    }
                    int missing = ids.size() - available.size();
                    status.setText(missing == 0
                            ? t("Campaigns go to the whole group. Tick members only to remove them.",
                                "मोहीम संपूर्ण गटासाठी आहे. फक्त काढायचे सदस्य निवडा.",
                                "अभियान पूरे समूह के लिए है। केवल हटाने वाले सदस्य चुनें।")
                            : missing + " · " + t("Unavailable. Remove unavailable entries before starting.",
                                "उपलब्ध नाहीत. सुरू करण्यापूर्वी या नोंदी काढा.",
                                "अनुपलब्ध हैं। शुरू करने से पहले ये प्रविष्टियाँ हटाएँ।"));
                    all.setVisibility(View.VISIBLE);
                    refresh(ids);
                    // List unavailable registrations first so they can still be removed.
                    List<String> order = new ArrayList<>(ids);
                    order.removeAll(available.keySet());
                    order.addAll(available.keySet());
                    append(page, ids, order, 0);
                }, error -> {
                    if (!page.isAttachedToWindow()) return;
                    status.setText(error);
                    retry(page);
                });
            });
        }

        void retry(LinearLayout page) {
            a.secondary(page, t("Try again", "पुन्हा प्रयत्न करा", "फिर कोशिश करें"), this::show);
        }

        void enabled(Button button, boolean enabled) {
            button.setEnabled(enabled);
            button.setAlpha(enabled ? 1f : .5f);
        }

        void refresh(Set<String> ids) {
            boolean selecting = !marked.isEmpty();
            enabled(start, !selecting && !ids.isEmpty() && available.size() == ids.size());
            enabled(add, !selecting);
            enabled(remove, selecting && all.getVisibility() == View.VISIBLE);
            remove.setText(t("Remove", "काढा", "हटाएँ") + " (" + marked.size() + ")");
            all.setText(marked.size() == ids.size()
                    ? t("Deselect all", "सर्वांची निवड काढा", "सभी का चयन हटाएँ")
                    : t("Select all", "सर्व निवडा", "सभी चुनें"));
        }

        void removeMarked(Set<String> ids) {
            Set<String> toRemove = new LinkedHashSet<>(marked);
            if (toRemove.isEmpty()) return;
            String message = name + " · " + count(toRemove.size()) + "\n" +
                    t("Members stay in the directory and other groups.",
                      "हे सदस्य यादीत व इतर गटांत राहतील.",
                      "ये सदस्य निर्देशिका और अन्य समूहों में रहेंगे।");
            a.confirm(t("Remove from this group?", "या गटातून काढायचे?", "इस समूह से हटाएँ?"), message, () -> {
                ids.removeAll(toRemove);
                marked.clear();
                a.saveLists();
                show();
            });
        }

        void append(LinearLayout page, Set<String> ids, List<String> order, int first) {
            int end = Math.min(order.size(), first + 25);
            for (int i=first; i<end; i++) {
                String id = order.get(i);
                JSONObject person = available.get(id);
                String title = person == null ? t("Unavailable member", "अनुपलब्ध सदस्य", "अनुपलब्ध सदस्य") +
                        " · " + (i+1) : person.optString("name");
                a.line(page);
                LinearLayout row = a.row(page);
                row.setPadding(0, 0, 0, a.dp(10));
                LinearLayout info = a.box(false);
                row.addView(info, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
                a.text(info, title).setTypeface(Typeface.DEFAULT_BOLD);
                if (person != null) {
                    String detail = (Members.mobile(person) + "  " + person.optString("taluka")
                            + "\n" + Members.address(person,a.lang)).trim();
                    if (!detail.isEmpty()) a.muted(info, detail);
                }
                CheckBox check = new CheckBox(a);
                check.setButtonTintList(android.content.res.ColorStateList.valueOf(a.accent));
                check.setContentDescription(t("Select for removal", "काढण्यासाठी निवडा", "हटाने के लिए चुनें") + " · " + title);
                check.setChecked(marked.contains(id));
                check.setOnClickListener(v -> {
                    if (check.isChecked()) marked.add(id);
                    else marked.remove(id);
                    refresh(ids);
                });
                checks.put(id, check);
                row.addView(check, a.dp(48), a.dp(48));
                row.setOnClickListener(v -> check.performClick());
            }
            if (end < order.size()) {
                Button more = a.secondary(page, t("Show more", "आणखी पहा", "और देखें"), () -> {});
                more.setOnClickListener(v -> {
                    page.removeView(more);
                    append(page, ids, order, end);
                });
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
