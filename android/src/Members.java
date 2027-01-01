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
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import android.os.SystemClock;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import android.graphics.Typeface;
import android.widget.CheckBox;
import static android.view.ViewGroup.LayoutParams.*;
import java.util.TreeSet;

final class Members {
    static final String AUDIENCE = "/api/campaigns/audience-preview?includeAddress=1";
    private static final String[] FIELDS = {"district", "taluka", "surnameGroup", "area"};
    private static final int PAGE_SIZE = 10;
    private enum Mode { ALL, FAVORITES, GROUP }
    private final MainActivity a;

    Members(MainActivity a) { this.a = a; }

    // A short-lived preview of fields this signed-in member has already received.
    // Only server results include relatives and full-number matches.
    private List<JSONObject> directory = Collections.emptyList();
    private String[] searchNames;
    private long loadedAt;
    private int loadVersion;

    private void index(List<JSONObject> rows) {
        directory = rows;
        loadedAt = SystemClock.elapsedRealtime();
        searchNames = null;
        CompletableFuture.supplyAsync(() -> {
            String[] names = new String[rows.size()];
            for (int i=0; i<names.length; i++) {
                JSONObject row = rows.get(i);
                names[i] = (row.optString("name")+" "+row.optString("taluka")+" "+
                        row.optString("district")).toLowerCase(Locale.ROOT);
            }
            return names;
        }).thenAccept(names -> a.runOnUiThread(() -> {
            if (rows == directory) searchNames = names;
        }));
    }

    private boolean fresh() {
        return loadedAt != 0 && SystemClock.elapsedRealtime() - loadedAt < 60000;
    }

    Runnable directory(String query, boolean focus) {
        Directory list = new Directory(Mode.ALL);
        list.initialQuery = query;
        list.focusSearch = focus;
        return list::open;
    }
    void family(JSONObject person) {
        a.push(() -> new FamilyTree(a).show(id(person), name(person)));
    }
    Runnable favorites() { return new Directory(Mode.FAVORITES)::open; }
    void pickGroup(String name, Set<String> initial, Consumer<Set<String>> save) {
        Directory picker = new Directory(Mode.GROUP);
        picker.groupName = name;
        picker.existing.addAll(initial);
        picker.adding = a.groups.containsKey(name);
        picker.save = save;
        a.push(picker::open);
    }

    private Button icon(LinearLayout row, String symbol, String description, Runnable action) {
        Button b = a.link(row, symbol, action);
        b.setTextSize(23);
        b.setContentDescription(description);
        b.setLayoutParams(new LinearLayout.LayoutParams(a.dp(48), WRAP_CONTENT));
        return b;
    }

    static String mobile(JSONObject person) {
        String value=person.optString("mobileNumber", "").trim();
        return value.isEmpty() ? person.optString("mobileMasked","") : value;
    }

    private String t(String en, String mr, String hi) { return a.t(en, mr, hi); }
    private String name(JSONObject person) {
        return person.optString("name", t("Member", "सदस्य", "सदस्य"));
    }
    private String id(JSONObject person) {
        return person.optString("registrationId", person.optString("_id"));
    }

    static String address(JSONObject person, int lang) {
        JSONObject lines = person.optJSONObject("address");
        if (lines == null) return "";
        return lines.optString(lang == 0 ? "en" : "mr", "").trim();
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

        EditText search;
        String initialQuery = "";
        boolean focusSearch;
        Button filterButton, bulkButton, saveButton;
        final Set<String> chosen = new LinkedHashSet<>();
        final Set<String> existing = new LinkedHashSet<>();
        boolean adding;
        String groupName;
        Consumer<Set<String>> save;
        int requestNumber;
        final Runnable runSearch = this::load;
        final Runnable showPreview = this::preview;
        boolean previewing;

        Directory(Mode mode) {
            this.mode = mode;
            for (String field : FIELDS) filters.put(field, new LinkedHashSet<>());
        }

        void open() {
            String title = mode == Mode.ALL ? t("Members", "सदस्य", "सदस्य")
                    : mode == Mode.FAVORITES ? t("Favourites", "आवडते", "पसंदीदा")
                    : groupName;
            LinearLayout page = a.page(title);
            page.setBackgroundColor(a.surface);
            if (mode == Mode.GROUP) {
                a.muted(page,adding ? t("Choose members to add","जोडण्यासाठी सदस्य निवडा","जोड़ने के लिए सदस्य चुनें")
                        : t("Choose group members", "गटाचे सदस्य निवडा", "समूह के सदस्य चुनें"));
                LinearLayout footer=a.pickerFooter();
                saveButton=a.button(footer,"",() -> {
                    if (chosen.isEmpty()) return;
                    a.back();
                    Set<String> updated=new LinkedHashSet<>(existing);
                    updated.addAll(chosen);
                    save.accept(updated);
                });
            } else if (mode == Mode.FAVORITES && a.favorites.isEmpty()) {
                a.muted(page,t("Tap ☆ beside a member to save them here.","आवडत्या सदस्याजवळ ☆ दाबा.","पसंदीदा सदस्य के पास ☆ दबाएँ।"));
                a.button(page,t("Find members","सदस्य शोधा","सदस्य खोजें"),a::showMembers);
                return;
            }
            if (search!=null) {
                search.removeCallbacks(runSearch);
                search.removeCallbacks(showPreview);
            }
            LinearLayout field = a.row(page);
            search = a.input(field, t("Name, phone or city", "नाव, फोन किंवा शहर", "नाम, फ़ोन या शहर"));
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
                    initialQuery=s.toString();
                    requestNumber++;
                    search.removeCallbacks(runSearch);
                    search.removeCallbacks(showPreview);
                    busy();
                    if (!initialQuery.isEmpty()) search.postDelayed(showPreview, 55);
                    search.postDelayed(runSearch, initialQuery.isEmpty() ? 0 : 180);
                }
            });
            icon(field,"🎙️", t("Voice search", "बोलून शोधा", "बोलकर खोजें"), () ->
                a.listen(value -> {
                    if (search.isAttachedToWindow()) {
                        search.setText(value);
                        search.setSelection(search.length());
                    }
                }));
            LinearLayout actions=a.row(page);
            filterButton = a.link(actions, labels[0], () -> {
                boolean opening = filterPanel.getVisibility() != View.VISIBLE;
                filterPanel.setVisibility(opening ? View.VISIBLE : View.GONE);
                drawFilters();
            });
            bulkButton=a.link(actions,"",() -> {});
            filterPanel=a.box(false);
            filterPanel.setVisibility(View.GONE);
            page.addView(filterPanel,MATCH_PARENT,WRAP_CONTENT);
            result=a.box(false);
            page.addView(result,MATCH_PARENT,WRAP_CONTENT);
            updateCount();
            load();
            if (focusSearch) {
                focusSearch=false;
                search.requestFocus();
                search.post(() -> a.getSystemService(InputMethodManager.class)
                        .showSoftInput(search,InputMethodManager.SHOW_IMPLICIT));
            }
        }

        void busy() {
            previewing=true;
            bulkButton.setEnabled(false);
            bulkButton.setText(t("Searching…","शोधत आहे…","खोज रहे हैं…"));
            filterButton.setText(filterTitle());
            filterButton.setEnabled(false);
            filterPanel.setVisibility(View.GONE);
        }

        void preview() {
            if (!previewing || !result.isAttachedToWindow()) return;
            String query=searchText(search.getText());
            List<JSONObject> found=new ArrayList<>();
            if (fresh() && searchNames!=null && !query.isEmpty()) {
                boolean numeric=query.matches("[+0-9() \t-]+");
                String digits=numeric ? query.replaceAll("[^0-9]","") : "";
                String[] terms=query.toLowerCase(Locale.ROOT).split("\\s+");
                // Stop after the first visible page. Do not guess hidden digits.
                rows: for (int i=0; i<directory.size() && found.size()<PAGE_SIZE; i++) {
                    if (numeric && digits.length()!=4) break;
                    JSONObject person=directory.get(i);
                    if (numeric) {
                        if (!person.optString("mobileMasked").endsWith(digits)) continue;
                    } else {
                        for (String term:terms) if (!searchNames[i].contains(term)) continue rows;
                    }
                    if (mode==Mode.FAVORITES && !a.favorites.contains(id(person))) continue;
                    if (accepts(person,FIELDS.length)) found.add(person);
                }
            }
            if (source.equals(found)) return;
            source=found;
            renderResults();
        }

        void load() {
            search.removeCallbacks(runSearch);
            search.removeCallbacks(showPreview);
            if (!result.isAttachedToWindow()) return;
            final int current = ++requestNumber;
            String query = searchText(search.getText());
            if (query.isEmpty() && fresh()) {
                source=directory;
                ready();
                return;
            }
            busy();
            final int version = query.isEmpty() ? ++loadVersion : 0;
            Consumer<JSONObject> success = response -> {
                if (version==0 && requestNumber!=current) return;
                List<JSONObject> loaded = new ArrayList<>();
                JSONArray rows = response.optJSONArray("recipients");
                for (int i = 0; rows != null && i < rows.length(); i++) {
                    JSONObject person = rows.optJSONObject(i);
                    if (person!=null && !id(person).isEmpty()) loaded.add(person);
                }
                if (version!=0 && version==loadVersion) index(loaded);
                if (!result.isAttachedToWindow() || requestNumber != current) return;
                source = loaded;
                ready();
            };
            Consumer<String> error = reason -> {
                if (!result.isAttachedToWindow() || requestNumber != current) return;
                previewing=false;
                bulkButton.setText("");
                result.removeAllViews();
                a.text(result, reason);
                a.secondary(result, t("Try again", "पुन्हा प्रयत्न करा", "फिर प्रयास करें"), this::load);
            };
            if (query.isEmpty()) a.get(a.audiencePath(), success, error);
            else a.form(a.audiencePath(), Collections.singletonMap("search", query), success, error);
        }

        void ready() {
            previewing=false;
            filterButton.setEnabled(true);
            drawFilters();
            renderResults();
        }

        void updateCount() {
            if (mode == Mode.GROUP) {
                String action=adding ? t("Add members","सदस्य जोडा","सदस्य जोड़ें") : t("Save group","गट जतन करा","समूह सहेजें");
                saveButton.setText(action+"  ·  "+chosen.size());
                saveButton.setEnabled(!chosen.isEmpty());
                saveButton.setAlpha(chosen.isEmpty()?0.55f:1f);
            }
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
                if (mode==Mode.FAVORITES && !a.favorites.contains(id(person))) continue;
                if (existing.contains(id(person)) || !accepts(person, Math.min(index, 2))) continue;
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
                if (existing.contains(id(person))) continue;
                matches.add(person);
            }
            if (previewing) {
                append(0);
                return;
            }
            if (matches.isEmpty()) {
                bulkButton.setText("");
                bulkButton.setEnabled(false);
                a.text(result, adding ? t("No more members to add","जोडण्यासाठी आणखी सदस्य नाहीत","जोड़ने के लिए और सदस्य नहीं हैं")
                        : t("No matching members", "सदस्य सापडले नाहीत", "कोई सदस्य नहीं मिला"));
                if (!search.getText().toString().isEmpty() || filters.values().stream().anyMatch(s -> !s.isEmpty())) {
                    a.secondary(result, t("Clear search and filters", "शोध आणि फिल्टर काढा", "खोज और फ़िल्टर हटाएँ"), () -> {
                        for (Set<String> options : filters.values()) options.clear();
                        search.setText("");
                    });
                }
                return;
            }
            bulkButton.setEnabled(true);
            refreshBulkButton();
            append(0);
        }

        void refreshBulkButton() {
            if (bulkButton==null || previewing) return;
            if (mode!=Mode.GROUP) {
                bulkButton.setText(t("My groups","माझे गट","मेरे समूह"));
                bulkButton.setOnClickListener(v -> a.showGroups());
                return;
            }
            boolean remove=matches.stream().allMatch(p -> chosen.contains(id(p)));
            String label=remove?t("Uncheck all","निवड काढा","चयन हटाएँ"):t("Select all","सर्व निवडा","सभी चुनें");
            bulkButton.setText(label+" ("+matches.size()+")");
            bulkButton.setOnClickListener(v -> {
                for (JSONObject person:matches) {
                    if (remove) chosen.remove(id(person)); else chosen.add(id(person));
                }
                updateCount();
                renderResults();
            });
        }

        void append(int start) {
            int end = Math.min(matches.size(), start + PAGE_SIZE);
            for (int i = start; i < end; i++) memberRow(result,matches.get(i));
            if (end < matches.size()) {
                Button more = a.secondary(result, t("Show more", "आणखी पहा", "और देखें"), () -> {});
                more.setOnClickListener(v -> {
                    result.removeView(v);
                    append(end);
                });
            }
        }

        void memberRow(LinearLayout parent,JSONObject person) {
            String key=id(person), fullName=name(person);
            String location=details(person.optString("taluka"),person.optString("district"));
            a.line(parent);
            LinearLayout entry=a.box(false);
            entry.setPadding(0,a.dp(8),0,a.dp(7));
            parent.addView(entry,MATCH_PARENT,WRAP_CONTENT);
            LinearLayout identity=a.row(entry);
            LinearLayout info=a.box(false);
            identity.addView(info,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
            TextView title=a.text(info,fullName);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            String phone=mobile(person);
            TextView detail=a.muted(info,details(phone,location));
            if (mode!=Mode.GROUP && phone.contains("*")) {
                detail.setText(details(t("Show number","क्रमांक पहा","नंबर देखें"),location));
                detail.setTextColor(a.accent);
                detail.setOnClickListener(v -> a.post("/api/campaigns/reveal-contact",
                        MainActivity.json("registrationId",key),response -> {
                    if (detail.isAttachedToWindow() && key.equals(response.optString("registrationId"))) {
                        detail.setText(details(response.optString("mobile"),location));
                        detail.setOnClickListener(null);
                    }
                },a::toast));
            }
            ((LinearLayout.LayoutParams)detail.getLayoutParams()).topMargin=a.dp(2);
            String address=address(person,a.lang);
            if (!address.isEmpty() && !address.equalsIgnoreCase(location)) {
                TextView street=a.muted(entry,address);
                ((LinearLayout.LayoutParams)street.getLayoutParams()).topMargin=a.dp(3);
            }
            if (mode==Mode.GROUP) {
                CheckBox check=new CheckBox(a);
                check.setButtonTintList(android.content.res.ColorStateList.valueOf(a.accent));
                check.setChecked(chosen.contains(key));
                check.setContentDescription(fullName);
                identity.addView(check,a.dp(48),a.dp(48));
                check.setOnCheckedChangeListener((v,on) -> {
                    if (on) chosen.add(key); else chosen.remove(key);
                    updateCount();
                    refreshBulkButton();
                });
                entry.setOnClickListener(v -> check.toggle());
                return;
            }
            icon(identity,"🔊",t("Listen","ऐका","सुनें")+" "+fullName,
                    () -> a.speak(details(fullName,address,location)));
            Button star=icon(identity,"","",() -> {});
            Runnable updateStar=() -> {
                boolean saved=a.favorites.contains(key);
                star.setText(saved?"★":"☆");
                star.setContentDescription((saved?t("Unfavourite","आवडीतून काढा","पसंदीदा से हटाएँ"):
                        t("Add favourite","आवडीत जोडा","पसंदीदा में जोड़ें"))+" "+fullName);
            };
            updateStar.run();
            star.setOnClickListener(v -> {
                if (!a.favorites.add(key)) a.favorites.remove(key);
                a.saveLists();
                if(mode==Mode.FAVORITES) renderResults(); else updateStar.run();
            });
            LinearLayout actions=a.row(entry);
            ((LinearLayout.LayoutParams)actions.getLayoutParams()).topMargin=a.dp(3);
            String dial=a.directCalls()?t("Call now","आता कॉल करा","अभी कॉल करें"):t("Call","कॉल","कॉल");
            inline(actions,dial,fullName,a.directCalls()?1f:.68f,false,() -> contact(actions,person,false));
            inline(actions,"WhatsApp",fullName,1.16f,false,() -> contact(actions,person,true));
            inline(actions,t("Family","कुटुंब","परिवार")+" ("+person.optInt("membersCount",1)+")",
                    fullName,1.08f,false,() -> family(person));
            inline(actions,t("Add to group","गटात जोडा","समूह में जोड़ें"),fullName,1.36f,true,
                    () -> a.addToGroup(person));
        }

        void inline(LinearLayout row,String label,String name,float weight,boolean filled,Runnable action) {
            Button b=filled ? a.button(row,label,action) : a.outlinedAction(row,label,action);
            b.setContentDescription(label+" · "+name);
            b.setTextSize(15+Math.min(a.textSizeOffset(),3));
            b.setPadding(a.dp(2),a.dp(4),a.dp(2),a.dp(4));
            b.setMinimumHeight(a.dp(48));
            b.setMinHeight(a.dp(48));
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,WRAP_CONTENT,weight);
            if (row.getChildCount()>1) params.setMarginStart(a.dp(5));
            b.setLayoutParams(params);
        }
    }

    // Recheck authorization for contact actions, including after device revocation.
    private void contact(LinearLayout actions, JSONObject person, boolean chat) {
        String key = id(person);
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

}
