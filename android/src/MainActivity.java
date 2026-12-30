package dev.merasamaj.list;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.function.Consumer;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public final class MainActivity extends Activity {
    final LinkedHashMap<String, JSONObject> selected = new LinkedHashMap<>();
    final Set<String> favorites = new LinkedHashSet<>();
    private final LinkedList<JSONObject> recent = new LinkedList<>();
    private final Deque<Runnable> screens = new ArrayDeque<>();
    private final Map<String,Set<String>> groups = new TreeMap<>();
    private SharedPreferences prefs, lists;
    private Account account;
    private Campaigns campaigns;
    private Members members;
    private Unlock unlock;
    private Api api;
    private String key = "", displayName = "";
    private LinearLayout root;
    private Button selectedButton;
    private TextToSpeech speech;
    private boolean ready;
    private String pendingSpeech;
    private Consumer<String> speechResult;
    private Consumer<Uri> fileResult;
    int lang, ink, accent, mutedColor, surface, bg;
    private int tint, size;
    private boolean dark;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        lang = prefs.getInt("lang", 0);
        size = prefs.getInt("size", 0);
        dark = prefs.getBoolean("dark", false);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(0xff064e3b);
        setContentView(root);
        api = new Api(this);
        account = new Account(this);
        unlock = new Unlock(this);
        // Login can receive the city list before the first frame on a fast network.
        root.post(this::start);
    }

    private void start() {
        screens.clear();
        push(() -> {
            if (!unlock.enabled()) {
                if (prefs.getBoolean("signedOut",false)) account.login();
                else account.autoLogin();
                return;
            }
            LinearLayout p = page(t("Welcome back", "पुन्हा स्वागत", "फिर से स्वागत है"));
            button(p, t("Unlock with biometrics","बायोमेट्रिकने उघडा","बायोमेट्रिक से खोलें"), () ->
                unlock.unlock(raw -> {
                    try {
                        JSONObject session = new JSONObject(raw);
                        String id = session.getString("id");
                        if (id.startsWith("public:")) {
                            // A saved 2.0 OTP session is not an approved device.
                            if (!account.hasDevice()) { expired(); return; }
                            account.autoLogin();
                            return;
                        }
                        api.restore(session.getString("cookie"));
                        get("/api/campaigns/templates", result -> signedIn(id, session.optString("name")), err -> {
                            if (err.contains("Campaigner access") || err.equals("Sign in again")) expired();
                            else toast(err);
                        });
                    } catch (JSONException ex) { expired(); }
                }, () -> {}));
            String reset=t("Reset sign-in","लॉगिन रीसेट करा","लॉगिन रीसेट करें");
            secondary(p,reset,() -> confirm(reset,
                    t("Remove the saved sign-in key? Members will need a new device approval.",
                      "जतन केलेली की काढायची? सदस्यांना पुन्हा मंजुरी लागेल.",
                      "सहेजी गई कुंजी हटाएँ? सदस्यों को फिर से मंज़ूरी चाहिए।"),
                    () -> { account.forget(); logout(); }));
        });
    }

    String t(String en, String mr, String hi) { return lang == 1 ? mr : lang == 2 ? hi : en; }
    int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private void colors() {
        ink = dark ? 0xfff2f8f6 : 0xff122f34;
        mutedColor = dark ? 0xffc0d3ce : 0xff475e63;
        surface = dark ? 0xff1c3033 : Color.WHITE;
        bg = dark ? 0xff0e1d20 : 0xffeff5f4;
        accent = dark ? 0xff81efc3 : 0xff00684f;
        tint = dark ? 0xff214c43 : 0xffdef4eb;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private void add(LinearLayout parent, View child, int gap) {
        boolean horizontal = parent.getOrientation() == LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                horizontal ? 0 : MATCH_PARENT, WRAP_CONTENT, horizontal ? 1 : 0);
        if (parent.getChildCount() > 0) {
            if (horizontal) params.setMarginStart(dp(8));
            else params.topMargin = dp(gap);
        }
        parent.addView(child, params);
    }

    private LinearLayout box(boolean horizontal) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        return l;
    }
    LinearLayout card(LinearLayout parent) {
        LinearLayout l = box(false);
        l.setPadding(dp(16),dp(16),dp(16),dp(16));
        l.setBackground(rounded(surface,18));
        l.setElevation(dp(1));
        add(parent,l,16);
        return l;
    }
    LinearLayout row(LinearLayout parent) {
        LinearLayout l = box(true);
        l.setGravity(Gravity.CENTER_VERTICAL);
        add(parent,l,10);
        return l;
    }

    private TextView label(String s, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(sp + size);
        v.setTextColor(color);
        v.setTypeface(Typeface.create("sans-serif",bold ? Typeface.BOLD : Typeface.NORMAL));
        v.setLineSpacing(dp(2),1);
        if (bold && Build.VERSION.SDK_INT >= 28) v.setAccessibilityHeading(true);
        return v;
    }
    TextView text(LinearLayout p,String s) { TextView v=label(s,19,ink,false); add(p,v,8); return v; }
    TextView muted(LinearLayout p,String s) { TextView v=label(s,16,mutedColor,false); add(p,v,8); return v; }
    TextView heading(LinearLayout p,String s) { TextView v=label(s,22,ink,true); add(p,v,12); return v; }

    private Button makeButton(String s,Runnable action,boolean primary) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(s);
        b.setTextSize(18+size);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(primary ? Color.WHITE : accent);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(54));
        b.setMinimumHeight(dp(54));
        b.setStateListAnimator(null);
        b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x33077651),
                rounded(primary ? 0xff00684f : tint,14),null));
        b.setPadding(dp(10),dp(10),dp(10),dp(10));
        b.setOnClickListener(v -> action.run());
        return b;
    }
    Button button(LinearLayout p,String s,Runnable action) {
        Button b=makeButton(s,action,true); add(p,b,12); return b;
    }
    Button secondary(LinearLayout p,String s,Runnable action) {
        Button b=makeButton(s,action,false); add(p,b,10); return b;
    }
    EditText input(LinearLayout p,String hint) {
        EditText e = new EditText(this);
        e.setTextSize(18+size);
        e.setTextColor(ink);
        e.setHintTextColor(mutedColor);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setMinHeight(dp(58));
        GradientDrawable border = rounded(surface,12);
        border.setStroke(dp(1),mutedColor);
        e.setBackground(border);
        e.setPadding(dp(12),dp(12),dp(12),dp(12));
        e.setOnFocusChangeListener((v,focus) -> border.setStroke(dp(focus?2:1),focus?accent:mutedColor));
        add(p,e,12);
        return e;
    }

    LinearLayout page(String title) {
        colors();
        pendingSpeech=null;
        if (speech != null) speech.stop();
        root.removeAllViews();
        selectedButton = null;
        LinearLayout bar = box(true);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(10),dp(6),dp(10),dp(6));
        root.addView(bar,MATCH_PARENT,WRAP_CONTENT);
        if (screens.size()>1) {
            Button up=makeButton("←",this::back,true);
            up.setContentDescription(t("Back","मागे","पीछे"));
            up.setTextSize(25);
            bar.addView(up,dp(50),dp(50));
        }
        TextView brand = label("MeraSamaj list",19,Color.WHITE,true);
        brand.setPadding(dp(8),0,0,0);
        bar.addView(brand,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        Button settings=makeButton(loggedIn()?t("मराठी","English","मराठी"):"अ / A",
                () -> { if (loggedIn()) language(); else push(this::settings); },true);
        settings.setTextSize(16);
        settings.setContentDescription(t("Language and settings","भाषा आणि सेटिंग्ज","भाषा और सेटिंग्स"));
        bar.addView(settings,WRAP_CONTENT,WRAP_CONTENT);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        scroll.setFillViewport(true);
        root.addView(scroll,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        LinearLayout body = box(false);
        int margin = Math.max(dp(15),(getResources().getDisplayMetrics().widthPixels-dp(680))/2);
        body.setPadding(margin,dp(20),margin,dp(32));
        scroll.addView(body,MATCH_PARENT,WRAP_CONTENT);
        TextView h = label(title,26,ink,true);
        add(body,h,0);
        if (loggedIn()) {
            LinearLayout nav=box(true);
            nav.setPadding(dp(8),dp(6),dp(8),dp(6));
            nav.setBackgroundColor(surface);
            root.addView(nav,MATCH_PARENT,WRAP_CONTENT);
            String people = t("Members","सदस्य","सदस्य");
            navButton(nav,t("Home","घर","होम"),screens.size()==1,this::home);
            navButton(nav,people,title.equals(people),() -> tab(members::show));
            selectedButton = navButton(nav,"",title.equals(t("Selected members","निवडलेले सदस्य","चुने हुए सदस्य")),
                    () -> tab(members::review));
            navButton(nav,t("More","अधिक","और"),title.equals(t("Settings","सेटिंग्ज","सेटिंग्स")),() -> tab(this::settings));
            updateCount();
        }
        return body;
    }

    void updateCount() {
        if (selectedButton!=null) selectedButton.setText(t("List","यादी","सूची")+(selected.isEmpty()?"":" · "+selected.size()));
    }
    void push(Runnable screen) { screens.push(screen); screen.run(); }
    void back() {
        if (screens.size() <= 1) { finish(); return; }
        screens.pop();
        screens.peek().run();
    }
    @Override public void onBackPressed() { back(); }
    void home() {
        if (!loggedIn()) { start(); return; }
        screens.clear();
        push(this::dashboard);
    }
    void showMembers() { push(members::show); }
    void showCampaigns() { push(campaigns::show); }
    void showGroups() { push(this::groupsPage); }
    void showWhatsApp() { push(account::whatsApp); }

    private Button navButton(LinearLayout parent,String name,boolean active,Runnable action) {
        Button b=secondary(parent,name,action);
        b.setTextSize(16+Math.min(3,size));
        b.setPadding(dp(2),dp(8),dp(2),dp(8));
        b.setSelected(active);
        if (!active) {
            b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(tint),rounded(surface,10),null));
            b.setTextColor(mutedColor);
        }
        return b;
    }

    private void tab(Runnable screen) {
        screens.clear();
        screens.push(this::dashboard);
        push(screen);
    }

    private void language() {
        new AlertDialog.Builder(this).setTitle("Language · भाषा")
                .setItems(new String[]{"English","मराठी","हिन्दी"},(d,index) -> {
                    lang=index;
                    prefs.edit().putInt("lang",lang).apply();
                    screens.peek().run();
                }).show();
    }

    private void tile(LinearLayout parent,String symbol,String title,int light,int night,Runnable action) {
        Button b=secondary(parent,title,action);
        android.text.SpannableString line=new android.text.SpannableString(symbol+"\n"+title);
        line.setSpan(new android.text.style.RelativeSizeSpan(1.65f),0,symbol.length(),0);
        b.setText(line);
        b.setContentDescription(title);
        b.setTextColor(ink);
        b.setMinHeight(dp(105));
        b.setPadding(dp(5),dp(9),dp(5),dp(12));
        b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x33006655),
                rounded(dark?night:light,18),null));
    }

    void remember(JSONObject person) {
        String id=person.optString("registrationId");
        if (id.isEmpty()) return;
        recent.removeIf(item -> id.equals(item.optString("registrationId")));
        recent.addFirst(person);
        if (recent.size()>5) recent.removeLast();
    }

    private void dashboard() {
        LinearLayout p=page(t("Namaste","नमस्कार","नमस्ते")+"  🙏");
        LinearLayout search=row(p);
        String hint=t("Search members…","सदस्य शोधा…","सदस्य खोजें…");
        Button find=secondary(search,"🔍  "+hint,() -> push(() -> members.search("",true)));
        find.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        find.setTextColor(mutedColor);
        find.setBackground(rounded(surface,15));
        find.setContentDescription(hint);
        Button voice=button(search,"🎙️",() -> listen(query -> push(() -> members.search(query,false))));
        voice.setContentDescription(t("Voice search","बोलून शोधा","बोलकर खोजें"));
        voice.setTextSize(24);
        LinearLayout.LayoutParams voiceSize=new LinearLayout.LayoutParams(dp(60),dp(56));
        voiceSize.setMarginStart(dp(8));
        voice.setLayoutParams(voiceSize);
        LinearLayout top=row(p);
        tile(top,"👥",t("Members","सदस्य","सदस्य"),0xffdcecff,0xff233f5c,this::showMembers);
        tile(top,"❤️",t("Favourites","आवडते","पसंदीदा"),0xffffe4e6,0xff512f40,() -> push(members::favorites));
        LinearLayout lower=row(p);
        tile(lower,"📋",t("My Groups","माझे गट","मेरे समूह"),0xffffedcb,0xff503f28,this::showGroups);
        tile(lower,"📢",t("Campaign","मोहीम","अभियान"),0xffc8f2e1,0xff164c41,this::showCampaigns);
        heading(p,t("Recently viewed","अलीकडे पाहिलेले","हाल ही में देखे गए"));
        if (recent.isEmpty()) muted(p,t("Members you open will appear here.","तुम्ही पाहिलेले सदस्य येथे दिसतील.","आपके देखे गए सदस्य यहाँ दिखेंगे।"));
        for (JSONObject person:recent) {
            String id=person.optString("registrationId");
            LinearLayout c=card(p);
            TextView name=text(c,"👤  "+person.optString("name"));
            name.setTypeface(Typeface.DEFAULT_BOLD);
            muted(c,person.optString("taluka",person.optString("district")));
            LinearLayout actions=row(c);
            secondary(actions,t("Family","कुटुंब","परिवार"),() -> members.family(person));
            Button choose=button(actions,"",() -> {});
            Runnable refresh=() -> choose.setText(selected.containsKey(id)?t("✓ Selected","✓ निवडले","✓ चुना"):t("Select","निवडा","चुनें"));
            refresh.run();
            choose.setOnClickListener(v -> {
                if (selected.remove(id)==null) selected.put(id,person);
                refresh.run();
                updateCount();
            });
        }
    }

    boolean loggedIn() { return !key.isEmpty(); }
    void signedIn(String id,String name) {
        prefs.edit().putBoolean("signedOut",id.startsWith("staff:")).apply();
        key=id;
        displayName=name;
        members=new Members(this);
        campaigns=new Campaigns(this);
        lists=getSharedPreferences("lists-"+Uri.encode(id),MODE_PRIVATE);
        favorites.clear();
        favorites.addAll(lists.getStringSet("favorites",Collections.emptySet()));
        groups.clear();
        for (String entry:lists.getAll().keySet()) if (entry.startsWith("group:"))
            groups.put(entry.substring(6),new LinkedHashSet<>(lists.getStringSet(entry,Collections.emptySet())));
        home();
    }

    void saveLists() {
        SharedPreferences.Editor edit=lists.edit().putStringSet("favorites",new HashSet<>(favorites));
        for (String entry:lists.getAll().keySet()) {
            if (entry.startsWith("group:") && !groups.containsKey(entry.substring(6))) edit.remove(entry);
        }
        for (Map.Entry<String,Set<String>> entry:groups.entrySet())
            edit.putStringSet("group:"+entry.getKey(),new HashSet<>(entry.getValue()));
        edit.apply();
    }

    private void groupsPage() {
        LinearLayout p=page(t("Saved groups","जतन केलेले गट","सहेजे गए समूह"));
        muted(p,t("Groups are saved on this phone. Loading a group replaces your selection.",
                "गट या फोनवर जतन होतात. गट उघडल्यावर सध्याची निवड बदलेल.",
                "समूह इस फोन पर रहते हैं। समूह खोलने पर मौजूदा चयन बदलेगा।"));
        if (!selected.isEmpty()) {
            LinearLayout c=card(p);
            heading(c,t("Selected","निवडले","चुने गए")+" · "+selected.size());
            EditText name=input(c,t("Group name","गटाचे नाव","समूह का नाम"));
            String save=t("Save group","गट जतन करा","समूह सहेजें");
            button(c,save,() -> {
                String value=name.getText().toString().trim();
                if (value.isEmpty()) {name.setError(name.getHint()); return;}
                Runnable persist=() -> {
                    groups.put(value,new LinkedHashSet<>(selected.keySet()));
                    saveLists();
                    toast(t("Group saved","गट जतन केला","समूह सहेजा गया"));
                    groupsPage();
                };
                if (groups.containsKey(value)) confirm(t("Replace group?","गट बदलायचा?","समूह बदलें?"),value,persist);
                else persist.run();
            });
        } else button(p,t("Choose members","सदस्य निवडा","सदस्य चुनें"),this::showMembers);
        groups.forEach((name,ids) -> {
            LinearLayout c=card(p);
            heading(c,name+" · "+ids.size());
            Runnable load=() -> get("/api/campaigns/audience-preview",data -> {
                if (!c.isAttachedToWindow()) return;
                LinkedHashMap<String,JSONObject> found=new LinkedHashMap<>();
                JSONArray rows=data.optJSONArray("recipients");
                for (int i=0; rows!=null && i<rows.length(); i++) {
                    JSONObject item=rows.optJSONObject(i);
                    if (item==null) continue;
                    String id=item.optString("registrationId");
                    if (ids.contains(id)) found.put(id,item);
                }
                if (found.size()!=ids.size()) toast(t("Available members","उपलब्ध सदस्य","उपलब्ध सदस्य")+" "+found.size()+"/"+ids.size());
                if (found.isEmpty()) return;
                selected.clear();
                selected.putAll(found);
                push(members::review);
            },this::toast);
            button(c,t("Use group","गट वापरा","समूह चुनें"),() -> {
                if (selected.isEmpty()) load.run();
                else confirm(t("Replace selected members?","निवडलेले सदस्य बदलायचे?","चुने गए सदस्य बदलें?"),name,load);
            });
            String remove=t("Delete group","गट हटवा","समूह हटाएँ");
            secondary(c,remove,() -> confirm(remove+"?",name,() -> { groups.remove(name); saveLists(); groupsPage(); }));
        });
    }

    private void settings() {
        LinearLayout p=page(t("Settings","सेटिंग्ज","सेटिंग्स"));
        LinearLayout options=card(p);
        heading(options,t("Language","भाषा","भाषा"));
        String[] languages={"English","मराठी","हिन्दी"};
        for(int i=0;i<3;i++) {
            int choice=i;
            secondary(options,(i==lang?"✓  ":"")+languages[i],() -> {
                lang=choice;
                prefs.edit().putInt("lang",lang).apply();
                settings();
            });
        }
        heading(options,t("Text size","अक्षरांचा आकार","अक्षर आकार"));
        LinearLayout sizes=row(options);
        for (int n:new int[]{0,3,6}) {
            String title=n==0?"A":n==3?"A+":"A++";
            Button b=secondary(sizes,(n==size?"✓ ":"")+title,() -> {
                size=n;
                prefs.edit().putInt("size",size).apply();
                settings();
            });
            b.setTextSize(18+n);
        }
        secondary(options,dark?t("Light mode","प्रकाश मोड","लाइट मोड"):t("Dark mode","गडद मोड","डार्क मोड"),() -> {
            dark=!dark;
            prefs.edit().putBoolean("dark",dark).apply();
            settings();
        });
        if (!loggedIn()) return;
        LinearLayout user=card(p);
        heading(user,displayName.isEmpty()?t("Account","खाते","खाता"):displayName);
        secondary(user,t("Campaign history","मोहिमांचा इतिहास","अभियान का इतिहास"),() -> push(campaigns::history));
        secondary(user,"WhatsApp",this::showWhatsApp);
        if (directCalls()) {
            secondary(user,t("Turn off one-tap calls","एका टॅपवर कॉल बंद करा","एक टैप पर कॉल बंद करें"),() -> {
                lists.edit().putBoolean("direct",false).apply();
                settings();
            });
        } else {
            String title=t("Enable one-tap calls","एका टॅपवर कॉल सुरू करा","एक टैप पर कॉल चालू करें");
            secondary(user,title,() -> confirm(title,
                    t("Call now will immediately place a phone call. Your normal call charges apply.",
                      "आता कॉल करा दाबताच फोन लागेल. नेहमीचे कॉल शुल्क लागू होईल.",
                      "अभी कॉल करें दबाते ही फोन लगेगा। सामान्य कॉल शुल्क लागू होगा।"),() -> {
                        if (canCall()) enableCalls();
                        else requestPermissions(new String[]{android.Manifest.permission.CALL_PHONE},12);
                    }));
        }
        if (Build.VERSION.SDK_INT>=28) {
            if (unlock.enabled()) secondary(user,t("Disable biometric unlock","बायोमेट्रिक बंद करा","बायोमेट्रिक बंद करें"),() -> {
                unlock.clear(); settings();
            });
            else secondary(user,t("Set up biometric unlock","बायोमेट्रिक सुरू करा","बायोमेट्रिक चालू करें"),() -> {
                if (api.session().isEmpty()) {expired(); return;}
                unlock.enable(json("cookie",api.session(),"id",key,"name",displayName).toString(),this::settings);
            });
        }
        String exit=t("Sign out","लॉग आउट","लॉग आउट");
        button(user,exit,() -> confirm(exit+"?",t("Your current selection will be cleared.",
                "सध्याची निवड हटवली जाईल.","मौजूदा चयन हट जाएगा।"),this::logout));
    }

    private boolean canCall() {
        return checkSelfPermission(android.Manifest.permission.CALL_PHONE)==android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
    boolean directCalls() { return loggedIn() && lists.getBoolean("direct",false) && canCall(); }
    private void enableCalls() {
        lists.edit().putBoolean("direct",true).apply();
        settings();
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if (code==12 && loggedIn() && canCall()) enableCalls();
    }
    void call(String number) {
        if (!hasWindowFocus() || !number.matches("[1-9][0-9]{7,14}")) return;
        try {
            startActivity(new Intent(directCalls()?Intent.ACTION_CALL:Intent.ACTION_DIAL,
                    Uri.fromParts("tel","+"+number,null)));
        } catch (ActivityNotFoundException | SecurityException ex) {
            toast(t("Calling is unavailable","कॉल करता येत नाही","कॉल उपलब्ध नहीं है"));
        }
    }

    void logout() {
        api.request("/logout","application/json","{}",null,x -> {},e -> {});
        resetSession();
    }
    void expired() {
        resetSession();
        toast(t("Please sign in again","पुन्हा लॉगिन करा","फिर से लॉगिन करें"));
    }
    private void resetSession() {
        prefs.edit().putBoolean("signedOut",true).apply();
        unlock.clear();
        api.close();
        api=new Api(this);
        key=""; displayName="";
        selected.clear(); favorites.clear(); groups.clear(); recent.clear();
        members=null; campaigns=null;
        account=new Account(this);
        start();
    }

    void toast(String s) { Toast.makeText(this,s,Toast.LENGTH_LONG).show(); }
    void confirm(String title,String body,Runnable yes) {
        ScrollView scroll=new ScrollView(this);
        LinearLayout panel=box(false);
        panel.setPadding(dp(20),dp(20),dp(20),dp(20));
        panel.setBackgroundColor(surface);
        scroll.addView(panel);
        heading(panel,title);
        text(panel,body);
        AlertDialog dialog=new AlertDialog.Builder(this).setView(scroll).create();
        button(panel,t("Confirm","होय","हाँ"),() -> { dialog.dismiss(); yes.run(); });
        secondary(panel,t("Cancel","रद्द करा","रद्द करें"),dialog::dismiss);
        dialog.show();
    }
    void open(Uri uri) {
        try { startActivity(new Intent(Intent.ACTION_VIEW,uri)); }
        catch (ActivityNotFoundException ex) { toast(t("No compatible app installed","योग्य अॅप उपलब्ध नाही","उपयुक्त ऐप उपलब्ध नहीं है")); }
    }
    void listen(Consumer<String> callback) {
        speechResult=callback;
        Intent i=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,t("en-IN","mr-IN","hi-IN"))
                .putExtra(RecognizerIntent.EXTRA_PROMPT,t("Say a name or city","नाव किंवा शहर सांगा","नाम या शहर बोलें"));
        try { startActivityForResult(i,10); }
        catch(ActivityNotFoundException ex) {
            speechResult=null;
            toast(t("Voice search is unavailable on this phone","या फोनवर आवाजाने शोध उपलब्ध नाही","इस फोन पर वॉइस सर्च उपलब्ध नहीं है"));
        }
    }

    void speak(String s) {
        if (speech==null) {
            pendingSpeech=s;
            speech=new TextToSpeech(this,status -> runOnUiThread(() -> {
                if (isDestroyed()) return;
                ready=status==TextToSpeech.SUCCESS;
                if (pendingSpeech!=null) speak(pendingSpeech);
                pendingSpeech=null;
            }));
            return;
        }
        if (!ready || speech.setLanguage(Locale.forLanguageTag(t("en-IN","mr-IN","hi-IN")))<0
                || speech.speak(s,TextToSpeech.QUEUE_FLUSH,null,"read")==TextToSpeech.ERROR)
            toast(t("Install a voice for this language in Android settings.",
                    "Android सेटिंग्जमध्ये या भाषेचा आवाज जोडा.","Android सेटिंग में इस भाषा की आवाज़ जोड़ें।"));
    }
    void pickFile(Consumer<Uri> callback) {
        fileResult=callback;
        Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try { startActivityForResult(picker,11); }
        catch(ActivityNotFoundException ex) { fileResult=null; toast(t("No file picker","फाइल निवडता येत नाही","फ़ाइल नहीं चुन सकते")); }
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request==10 && speechResult!=null) {
            ArrayList<String> matches=result==RESULT_OK && data!=null?data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS):null;
            if (matches!=null && !matches.isEmpty()) speechResult.accept(matches.get(0));
            speechResult=null;
        } else if (request==11 && fileResult!=null) {
            Uri uri=result==RESULT_OK && data!=null?data.getData():null;
            if (uri!=null && "content".equals(uri.getScheme())) fileResult.accept(uri);
            fileResult=null;
        }
    }

    static JSONObject json(Object... pairs) {
        JSONObject o=new JSONObject();
        try {
            for (int i=0;i<pairs.length;i+=2) o.put((String)pairs[i],pairs[i+1]);
        } catch (JSONException ex) { throw new IllegalArgumentException(ex); }
        return o;
    }
    void get(String path,Consumer<JSONObject> ok,Consumer<String> fail) {
        api.request(path,null,null,null,ok,fail);
    }
    void post(String path,JSONObject data,Consumer<JSONObject> ok,Consumer<String> fail) {
        api.request(path,"application/json",data.toString(),null,ok,fail);
    }
    void form(String path,Map<String,String> data,Consumer<JSONObject> ok,Consumer<String> fail) {
        Uri.Builder form=new Uri.Builder();
        data.forEach(form::appendQueryParameter);
        api.request(path,"application/x-www-form-urlencoded",form.build().getEncodedQuery(),null,ok,fail);
    }
    void upload(String path,String field,Uri uri,Consumer<JSONObject> ok,Consumer<String> fail) {
        api.request(path,null,field,uri,ok,fail);
    }
    @Override protected void onDestroy() {
        api.close();
        if (speech!=null) speech.shutdown();
        super.onDestroy();
    }
}
