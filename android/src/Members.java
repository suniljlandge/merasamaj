package dev.merasamaj.list;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

final class Members {
    private static final String AUDIENCE = "/api/campaigns/audience-preview";
    private static final String[] FIELDS = {"district", "taluka", "surnameGroup", "area"};
    private static final int PAGE_SIZE = 10;
    private enum Mode { ALL, FAVORITES, SELECTED }
    private final MainActivity a;

    Members(MainActivity a) { this.a = a; }

    void show() { new Directory(Mode.ALL).open(); }
    void search(String query, boolean focus) {
        Directory list = new Directory(Mode.ALL);
        list.initialQuery = query;
        list.open();
        if (focus) {
            list.search.requestFocus();
            list.search.post(() -> a.getSystemService(InputMethodManager.class)
                    .showSoftInput(list.search, InputMethodManager.SHOW_IMPLICIT));
        }
    }
    void family(JSONObject person) {
        a.remember(person);
        a.push(() -> tree(id(person), name(person)));
    }
    void favorites() { new Directory(Mode.FAVORITES).open(); }
    void review() { new Directory(Mode.SELECTED).open(); }

    private String t(String en, String mr, String hi) { return a.t(en, mr, hi); }
    private String name(JSONObject person) {
        return person.optString("name", t("Member", "सदस्य", "सदस्य"));
    }
    private String id(JSONObject person) {
        return person.optString("registrationId", person.optString("_id"));
    }

    private static String details(String... parts) {
        Set<String> values = new LinkedHashSet<>();
        for (String part : parts) {
            if (!part.trim().isEmpty() && !"null".equals(part)) values.add(part.trim());
        }
        return String.join("  ·  ", values);
    }

    private static String searchText(CharSequence text) {
        // The phone index is stored with ASCII digits, including for Marathi input.
        StringBuilder converted = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            int digit = Character.digit(c, 10);
            converted.append(digit < 0 ? c : (char) ('0' + digit));
        }
        return converted.toString().trim();
    }

    // Keep query, filters and pending callbacks scoped to this particular visit.
    private final class Directory {
        final Mode mode;
        final Map<String, Set<String>> filters = new HashMap<>();
        final String[] labels = {
            t("District", "जिल्हा", "ज़िला"), t("Taluka", "तालुका", "तहसील"),
            t("Surname", "आडनाव", "उपनाम"), t("Area", "परिसर", "क्षेत्र")
        };
        final List<JSONObject> matches = new ArrayList<>();
        List<JSONObject> source = Collections.emptyList();
        LinearLayout result, filterPanel;
        TextView count;
        EditText search;
        String initialQuery = "";
        Button filterButton, bulkButton;
        int requestNumber;
        final Runnable runSearch = this::load;

        Directory(Mode mode) {
            this.mode = mode;
            for (String field : FIELDS) filters.put(field, new LinkedHashSet<>());
        }

        void open() {
            String title = mode == Mode.ALL ? t("Members", "सदस्य", "सदस्य")
                    : mode == Mode.FAVORITES ? t("Favourites", "आवडते", "पसंदीदा")
                    : t("Selected members", "निवडलेले सदस्य", "चुने हुए सदस्य");
            LinearLayout page = a.page(title);
            if (mode == Mode.SELECTED && a.selected.isEmpty()) {
                a.text(page, t("Select members to start a campaign.", "मोहीम सुरू करण्यासाठी सदस्य निवडा.", "अभियान शुरू करने के लिए सदस्य चुनें।"));
                a.button(page, t("Find members", "सदस्य शोधा", "सदस्य खोजें"), a::showMembers);
                return;
            }
            if (mode == Mode.FAVORITES && a.favorites.isEmpty()) {
                a.text(page, t("Tap the star beside a name to add a favourite.", "नावाजवळच्या तारेवर टॅप करून आवडता सदस्य जोडा.", "पसंदीदा बनाने के लिए नाम के पास तारे पर टैप करें।"));
                a.button(page, t("Find members", "सदस्य शोधा", "सदस्य खोजें"), a::showMembers);
                return;
            }
            search = a.input(page, t("Name, phone or city", "नाव, फोन किंवा शहर", "नाम, फ़ोन या शहर"));
            search.setText(initialQuery);
            search.setSelection(search.length());
            search.setSingleLine(true);
            search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            search.setSaveEnabled(false);
            search.setOnEditorActionListener((v, action, event) -> {
                if (action != EditorInfo.IME_ACTION_SEARCH) return false;
                a.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(search.getWindowToken(), 0);
                load();
                return true;
            });
            search.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            search.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                public void onTextChanged(CharSequence s, int start, int before, int count) {}
                public void afterTextChanged(Editable s) {
                    requestNumber++;
                    search.removeCallbacks(runSearch);
                    result.removeAllViews();
                    search.postDelayed(runSearch, 400);
                }
            });
            LinearLayout actions = a.row(page);
            a.secondary(actions, t("Voice search", "बोलून शोधा", "बोलकर खोजें"), () ->
                a.listen(value -> {
                    if (search.isAttachedToWindow()) {
                        search.setText(value);
                        search.setSelection(search.length());
                    }
                }));
            filterButton = a.secondary(actions, labels[0], () -> {
                boolean opening = filterPanel.getVisibility() != View.VISIBLE;
                filterPanel.setVisibility(opening ? View.VISIBLE : View.GONE);
                drawFilters();
            });
            filterPanel = new LinearLayout(a);
            filterPanel.setOrientation(LinearLayout.VERTICAL);
            filterPanel.setPadding(0,a.dp(10),0,0);
            filterPanel.setVisibility(View.GONE);
            page.addView(filterPanel);
            count = a.text(page, "");
            count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            updateCount();
            LinearLayout next = a.row(page);
            a.button(next, t("Campaign", "मोहीम", "अभियान"), a::showCampaigns);
            a.secondary(next, t("Groups", "गट", "समूह"), a::showGroups);
            result = new LinearLayout(a);
            result.setOrientation(LinearLayout.VERTICAL);
            result.setPadding(0,a.dp(12),0,0);
            page.addView(result);
            load();
        }

        void load() {
            search.removeCallbacks(runSearch);
            final int current = ++requestNumber;
            String query = searchText(search.getText());
            result.removeAllViews();
            a.muted(result, t("Searching…", "शोधत आहे…", "खोज रहे हैं…"));
            filterButton.setText(filterTitle());
            filterButton.setEnabled(false);
            filterPanel.setVisibility(View.GONE);
            if (query.isEmpty() && mode == Mode.SELECTED) {
                source = new ArrayList<>(a.selected.values());
                ready();
                return;
            }
            java.util.function.Consumer<JSONObject> success = response -> {
                if (!result.isAttachedToWindow() || requestNumber != current) return;
                List<JSONObject> loaded = new ArrayList<>();
                JSONArray rows = response.optJSONArray("recipients");
                for (int i = 0; rows != null && i < rows.length(); i++) {
                    JSONObject person = rows.optJSONObject(i);
                    if (person == null || id(person).isEmpty()) continue;
                    String key = id(person);
                    if (mode == Mode.FAVORITES && !a.favorites.contains(key)) continue;
                    if (mode == Mode.SELECTED && !a.selected.containsKey(key)) continue;
                    loaded.add(person);
                }
                source = loaded;
                ready();
            };
            java.util.function.Consumer<String> error = reason -> {
                if (!result.isAttachedToWindow() || requestNumber != current) return;
                result.removeAllViews();
                a.text(result, reason);
                a.secondary(result, t("Try again", "पुन्हा प्रयत्न करा", "फिर प्रयास करें"), this::load);
            };
            if (query.isEmpty()) a.get(AUDIENCE, success, error);
            else a.form(AUDIENCE, Collections.singletonMap("search", query), success, error);
        }

        void ready() {
            filterButton.setEnabled(true);
            drawFilters();
            renderResults();
        }

        void updateCount() {
            count.setText(t("Selected", "निवडले", "चुने गए") + "  " + a.selected.size());
            a.updateCount();
        }

        String filterTitle() {
            int n = 0;
            for (Set<String> options : filters.values()) n += options.size();
            return t("Filters", "फिल्टर", "फ़िल्टर") + (n == 0 ? "" : " (" + n + ")");
        }

        boolean accepts(JSONObject person, int fields) {
            for (int i = 0; i < fields; i++) {
                Set<String> checked = filters.get(FIELDS[i]);
                if (!checked.isEmpty() && !checked.contains(person.optString(FIELDS[i]))) return false;
            }
            return true;
        }

        void drawFilters() {
            filterButton.setText(filterTitle());
            filterPanel.removeAllViews();
            if (filterPanel.getVisibility() != View.VISIBLE) return;
            for (int i = 0; i < FIELDS.length; i++) {
                final int index = i;
                Set<String> selected = filters.get(FIELDS[i]);
                String label = selected.isEmpty() ? labels[i] : labels[i] + " · " + String.join(", ", selected);
                a.secondary(filterPanel, label, () -> chooseFilter(index));
            }
            a.secondary(filterPanel, t("Clear filters", "फिल्टर काढा", "फ़िल्टर हटाएँ"), () -> {
                for (Set<String> options : filters.values()) options.clear();
                drawFilters();
                renderResults();
            });
        }

        void chooseFilter(int index) {
            String field = FIELDS[index];
            Set<String> checked = filters.get(field);
            Set<String> options = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            options.addAll(checked);
            for (JSONObject person : source) {
                if (!accepts(person, Math.min(index, 2))) continue;
                String value = person.optString(field);
                if (!value.isEmpty()) options.add(value);
            }
            if (options.isEmpty()) {
                a.toast(t("No options available", "पर्याय उपलब्ध नाहीत", "कोई विकल्प नहीं है"));
                return;
            }
            String[] values = options.toArray(new String[0]);
            boolean[] enabled = new boolean[values.length];
            for (int i = 0; i < values.length; i++) enabled[i] = checked.contains(values[i]);
            new AlertDialog.Builder(a)
                .setTitle(labels[index])
                .setMultiChoiceItems(values, enabled, (d, i, state) -> enabled[i] = state)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    Set<String> changes = new LinkedHashSet<>();
                    for (int i = 0; i < enabled.length; i++) if (enabled[i]) changes.add(values[i]);
                    if (changes.equals(checked)) return;
                    filters.put(field, changes);
                    if (index < 2) {
                        for (int i = index + 1; i < FIELDS.length; i++) filters.get(FIELDS[i]).clear();
                    }
                    drawFilters();
                    renderResults();
                }).show();
        }

        void renderResults() {
            result.removeAllViews();
            matches.clear();
            for (JSONObject person : source) {
                if (!accepts(person, FIELDS.length)) continue;
                if (mode == Mode.FAVORITES && !a.favorites.contains(id(person))) continue;
                if (mode == Mode.SELECTED && !a.selected.containsKey(id(person))) continue;
                matches.add(person);
            }
            if (matches.isEmpty()) {
                a.text(result, t("No matching members", "सदस्य सापडले नाहीत", "कोई सदस्य नहीं मिला"));
                if (!search.getText().toString().isEmpty() || filters.values().stream().anyMatch(s -> !s.isEmpty())) {
                    a.secondary(result, t("Clear search and filters", "शोध आणि फिल्टर काढा", "खोज और फ़िल्टर हटाएँ"), () -> {
                        for (Set<String> options : filters.values()) options.clear();
                        search.setText("");
                    });
                }
                return;
            }
            bulkButton = a.secondary(result, "", () -> {});
            refreshBulkButton();
            append(0);
        }

        void refreshBulkButton() {
            boolean remove = matches.stream().allMatch(p -> a.selected.containsKey(id(p)));
            String label = remove ? t("Deselect matches", "निवड काढा", "चयन हटाएँ")
                    : t("Select all matches", "सर्व निवडा", "सभी चुनें");
            bulkButton.setText(label + " (" + matches.size() + ")");
            bulkButton.setOnClickListener(v -> {
                for (JSONObject person : matches) {
                    if (remove) a.selected.remove(id(person));
                    else a.selected.put(id(person), person);
                }
                updateCount();
                renderResults();
            });
        }

        void append(int start) {
            int end = Math.min(matches.size(), start + PAGE_SIZE);
            for (int i = start; i < end; i++) memberCard(matches.get(i));
            if (end < matches.size()) {
                Button more = a.secondary(result, t("Show more", "आणखी पहा", "और देखें"), () -> {});
                more.setOnClickListener(v -> {
                    result.removeView(v);
                    append(end);
                });
            }
        }

        void memberCard(JSONObject person) {
            String key = id(person);
            String fullName = name(person);
            String location = details(person.optString("taluka"), person.optString("district"));
            LinearLayout card = a.card(result);
            a.heading(card, fullName);
            a.muted(card, details(location, person.optString("mobileMasked")));
            LinearLayout contact = a.row(card);
            Button dial = a.button(contact, a.directCalls() ? t("Call now","आता कॉल करा","अभी कॉल करें")
                    : t("Call", "कॉल करा", "कॉल करें"), () -> contact(contact, person, false));
            Button chat = a.button(contact, "WhatsApp", () -> contact(contact, person, true));
            dial.setContentDescription(dial.getText() + " " + fullName);
            chat.setContentDescription("WhatsApp " + fullName);
            LinearLayout extra = a.row(card);
            a.secondary(extra, t("Family", "कुटुंब", "परिवार") + " (" + person.optInt("membersCount", 1) + ")",
                () -> family(person));
            a.secondary(extra, t("Listen", "ऐका", "सुनें"), () -> a.speak(details(fullName, location)));
            LinearLayout choices = a.row(card);
            Button fav = a.secondary(choices, "", () -> {});
            Runnable updateStar = () -> {
                boolean saved = a.favorites.contains(key);
                fav.setText(saved ? "★ " + t("Saved", "आवडते", "पसंदीदा") : "☆ " + t("Save", "जतन करा", "सहेजें"));
                fav.setContentDescription((saved ? t("Unfavourite", "आवडीतून काढा", "पसंदीदा से हटाएँ") :
                    t("Add favourite", "आवडीत जोडा", "पसंदीदा में जोड़ें")) + " " + fullName);
            };
            updateStar.run();
            fav.setOnClickListener(v -> {
                a.remember(person);
                if (!a.favorites.add(key)) a.favorites.remove(key);
                a.saveLists();
                if (mode == Mode.FAVORITES) renderResults();
                else updateStar.run();
            });
            Button select = a.secondary(choices, "", () -> {});
            Runnable updateChoice = () -> {
                boolean selected = a.selected.containsKey(key);
                select.setText(selected ? "✓ " + t("Selected", "निवडले", "चुना") : t("Select", "निवडा", "चुनें"));
                select.setContentDescription((selected ? t("Deselect", "निवड काढा", "चयन हटाएँ") :
                    t("Select", "निवडा", "चुनें")) + " " + fullName);
            };
            updateChoice.run();
            select.setOnClickListener(v -> {
                a.remember(person);
                if (a.selected.containsKey(key)) a.selected.remove(key);
                else a.selected.put(key, person);
                updateCount();
                if (mode == Mode.SELECTED) renderResults();
                else {
                    updateChoice.run();
                    refreshBulkButton();
                }
            });
        }
    }

    // Only ask the server for a number after an explicit call/chat gesture.
    // Never put the revealed value in selection, preferences or a cached card.
    private void contact(LinearLayout actions, JSONObject person, boolean chat) {
        String key = id(person);
        a.remember(person);
        for (int i = 0; i < actions.getChildCount(); i++) actions.getChildAt(i).setEnabled(false);
        Runnable done = () -> {
            for (int i = 0; i < actions.getChildCount(); i++) actions.getChildAt(i).setEnabled(true);
        };
        a.post("/api/campaigns/reveal-contact", MainActivity.json("registrationId", key), data -> {
            done.run();
            if (!actions.isAttachedToWindow() || !key.equals(data.optString("registrationId"))) return;
            String raw = data.optString("mobile", "").trim();
            String number = raw.replaceAll("[^0-9]", "");
            if (number.startsWith("00")) number = number.substring(2);
            if (!raw.startsWith("+") && number.length() == 11 && number.startsWith("0")) {
                number = number.substring(1);
            }
            if (!raw.startsWith("+") && number.length() == 10) number = "91" + number;
            if (!number.matches("[1-9][0-9]{7,14}")) {
                a.toast(t("No valid phone number", "वैध फोन नंबर नाही", "फ़ोन नंबर सही नहीं है"));
                return;
            }
            if (!chat) {
                a.call(number);
                return;
            }
            for (String pkg : new String[]{"com.whatsapp", "com.whatsapp.w4b"}) {
                try {
                    a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + number)).setPackage(pkg));
                    return;
                } catch (ActivityNotFoundException ignored) {
                    // Try WhatsApp Business when the standard app is unavailable.
                }
            }
            a.toast(t("Install WhatsApp to start a chat.", "चॅटसाठी WhatsApp इन्स्टॉल करा.", "चैट के लिए WhatsApp इंस्टॉल करें।"));
        }, reason -> {
            done.run();
            if (actions.isAttachedToWindow()) a.toast(reason);
        });
    }

    private void tree(String key, String fullName) {
        LinearLayout page = a.page(t("Family tree", "कुटुंब वृक्ष", "परिवार वृक्ष"));
        a.heading(page, fullName);
        TextView status = a.muted(page, t("Loading…", "लोड होत आहे…", "लोड हो रहा है…"));
        a.get("/api/family-tree/" + Uri.encode(key), data -> {
            if (!page.isAttachedToWindow()) return;
            JSONObject graph = data.optJSONObject("graph");
            JSONArray nodes = graph == null ? null : graph.optJSONArray("nodes");
            if (nodes == null || nodes.length() == 0) {
                status.setText(t("No family details", "कुटुंबाची माहिती नाही", "परिवार का विवरण नहीं है"));
                return;
            }
            page.removeView(status);
            TreeMap<Integer, List<JSONObject>> generations = new TreeMap<>();
            Map<String, String> names = new HashMap<>();
            for (int i = 0; i < nodes.length(); i++) {
                JSONObject node = nodes.optJSONObject(i);
                if (node == null || node.optJSONObject("data") == null) continue;
                JSONObject info = node.optJSONObject("data");
                names.put(node.optString("id"), info.optString("fullName"));
                generations.computeIfAbsent(info.optInt("generationOffset"), n -> new ArrayList<>()).add(node);
            }
            // Server edges are directed from parents to children for both
            // parent_of and child_of. Inferred edges do not prove parenthood.
            Map<String, List<String>> parents = new HashMap<>();
            Map<String, String> partners = new HashMap<>();
            JSONArray edges = graph.optJSONArray("edges");
            for (int i = 0; edges != null && i < edges.length(); i++) {
                JSONObject edge = edges.optJSONObject(i);
                if (edge == null || edge.optJSONObject("data") == null) continue;
                String from = edge.optString("source"), to = edge.optString("target");
                if (!names.containsKey(from) || !names.containsKey(to)) continue;
                String type = edge.optJSONObject("data").optString("relationType");
                if ("spouse_of".equals(type)) {
                    partners.put(from, names.get(to));
                    partners.put(to, names.get(from));
                } else if ("child_of".equals(type) || "parent_of".equals(type)) {
                    parents.computeIfAbsent(to, n -> new ArrayList<>()).add(names.get(from));
                }
            }
            for (Map.Entry<Integer, List<JSONObject>> entry : generations.entrySet()) {
                int n = entry.getKey();
                String group = n == 0 ? t("Same generation", "समान पिढी", "समान पीढ़ी")
                        : n < 0 ? t("Earlier generation", "मागील पिढी", "पिछली पीढ़ी") + " · " + (-n)
                        : t("Younger generation", "पुढील पिढी", "अगली पीढ़ी") + " · " + n;
                a.muted(page, group);
                for (JSONObject node : entry.getValue()) {
                    String personId = node.optString("id");
                    JSONObject info = node.optJSONObject("data");
                    String relation = info.optBoolean("isApplicant") ? t("Head of family", "कुटुंब प्रमुख", "परिवार के मुखिया")
                            : info.optString("relationToApplicant");
                    String summary = details(relation, info.optString("currentCity"),
                            info.optBoolean("isDeceased") ? t("Deceased", "दिवंगत", "दिवंगत") : "");
                    String parentNames = String.join(", ", parents.getOrDefault(personId, Collections.emptyList()));
                    String spouse = partners.getOrDefault(personId, info.optString("spouseName"));
                    if (!parentNames.isEmpty()) summary = details(summary, t("Parents", "पालक", "माता-पिता") + " · " + parentNames);
                    if (!spouse.isEmpty()) summary = details(summary, t("Spouse", "जोडीदार", "जीवनसाथी") + " · " + spouse);
                    LinearLayout person = a.card(page);
                    a.heading(person, names.get(personId));
                    if (!summary.isEmpty()) a.text(person, summary);
                    String speech = details(names.get(personId), summary);
                    a.secondary(person, t("Listen", "ऐका", "सुनें"), () -> a.speak(speech));
                }
            }
        }, reason -> {
            if (!page.isAttachedToWindow()) return;
            status.setText(reason);
            a.secondary(page, t("Try again", "पुन्हा प्रयत्न करा", "फिर प्रयास करें"), () -> tree(key, fullName));
        });
    }
}
