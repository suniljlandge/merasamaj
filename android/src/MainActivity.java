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
    final Set<String> favorites = new LinkedHashSet<>();
    private final Deque<Runnable> screens = new ArrayDeque<>();
    final Map<String,Set<String>> groups = new TreeMap<>();
    private SharedPreferences prefs, lists;
    private Account account;
    private Campaigns campaigns;
    private Members members;
    Groups groupManager;
    private Unlock unlock;
    private Api api;
    private String key = "", displayName = "";
    private LinearLayout root;
    private TextToSpeech speech;
    private boolean ready;
    private String pendingSpeech;
    private Consumer<String> speechResult;
    private Consumer<Uri> fileResult;
    int lang, ink, accent, mutedColor, surface, bg;
    private int tint, size;
    private boolean dark;
    private boolean foreground;
    private final Runnable checkSession = this::checkDeviceSession;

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
    int textSizeOffset() { return size; }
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

    LinearLayout box(boolean horizontal) {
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

    TextView label(String s, int sp, int color, boolean bold) {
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

    LinearLayout page(String title) { return page(title,false); }
    LinearLayout canvasPage(String title) { return page(title,true); }
    private LinearLayout page(String title, boolean canvas) {
        colors();
        pendingSpeech=null;
        if (speech != null) speech.stop();
        root.removeAllViews();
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
        LinearLayout body = box(false);
        int margin = Math.max(dp(15),(getResources().getDisplayMetrics().widthPixels-dp(680))/2);
        if (canvas) {
            body.setBackgroundColor(bg);
            body.setPadding(dp(10),dp(8),dp(10),dp(8));
            root.addView(body,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        } else {
            ScrollView scroll = new ScrollView(this);
            scroll.setBackgroundColor(bg);
            scroll.setFillViewport(true);
            root.addView(scroll,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
            body.setPadding(margin,dp(16),margin,dp(32));
            scroll.addView(body,MATCH_PARENT,WRAP_CONTENT);
        }
        TextView h = label(title,26,ink,true);
        add(body,h,0);
        if (loggedIn()) {
            LinearLayout nav=box(true);
            nav.setPadding(dp(8),dp(6),dp(8),dp(6));
            nav.setBackgroundColor(surface);
            root.addView(nav,MATCH_PARENT,WRAP_CONTENT);
            String people = t("Members","सदस्य","सदस्य");
            navButton(nav,t("Home","घर","होम"),screens.size()==1,this::home);
            navButton(nav,people,title.equals(people),() -> tab(members.directory("",false)));
            navButton(nav,t("Groups","गट","समूह"),title.equals(t("My groups","माझे गट","मेरे समूह")),
                    () -> tab(groupManager::show));
            navButton(nav,t("More","अधिक","और"),title.equals(t("Settings","सेटिंग्ज","सेटिंग्स")),() -> tab(this::settings));
        }
        return body;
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
    void showMembers() { push(members.directory("",false)); }
    void showCampaigns() { push(campaigns::show); }
    void showGroups() { push(groupManager::show); }
    void startCampaign(String name,LinkedHashMap<String,JSONObject> recipients) {
        push(campaigns.start(name,recipients));
    }
    String audiencePath() {
        return Members.AUDIENCE + (key.startsWith("public:") ? "&includeMobile=1" : "");
    }
    void addToGroup(JSONObject person) { groupManager.add(person); }
    void pickGroup(String name,Set<String> initial,Consumer<Set<String>> save) {
        members.pickGroup(name,initial,save);
    }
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

    private void dashboard() {
        LinearLayout p=page(t("Namaste","नमस्कार","नमस्ते")+"  🙏");
        LinearLayout search=row(p);
        String hint=t("Search members…","सदस्य शोधा…","सदस्य खोजें…");
        Button find=secondary(search,"🔍  "+hint,() -> push(members.directory("",true)));
        find.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        find.setTextColor(mutedColor);
        find.setBackground(rounded(surface,15));
        find.setContentDescription(hint);
        Button voice=button(search,"🎙️",() -> listen(query -> push(members.directory(query,false))));
        voice.setContentDescription(t("Voice search","बोलून शोधा","बोलकर खोजें"));
        voice.setTextSize(24);
        LinearLayout.LayoutParams voiceSize=new LinearLayout.LayoutParams(dp(60),dp(56));
        voiceSize.setMarginStart(dp(8));
        voice.setLayoutParams(voiceSize);
        LinearLayout top=row(p);
        tile(top,"👥",t("Members","सदस्य","सदस्य"),0xffdcecff,0xff233f5c,this::showMembers);
        tile(top,"❤️",t("Favourites","आवडते","पसंदीदा"),0xffffe4e6,0xff512f40,() -> push(members.favorites()));
        LinearLayout lower=row(p);
        tile(lower,"📋",t("My Groups","माझे गट","मेरे समूह"),0xffffedcb,0xff503f28,this::showGroups);
        tile(lower,"📢",t("Campaign","मोहीम","अभियान"),0xffc8f2e1,0xff164c41,this::showCampaigns);
        if (key.startsWith("public:")) {
            button(p,t("My family tree & details","माझे कुटुंब व वंशवृक्ष","मेरा परिवार और वंशवृक्ष"),
                    () -> push(() -> new FamilyTree(this).show("me","")));
        }
    }

    boolean loggedIn() { return !key.isEmpty(); }
    void signedIn(String id,String name) {
        prefs.edit().putBoolean("signedOut",id.startsWith("staff:")).apply();
        key=id;
        displayName=name;
        members=new Members(this);
        groupManager=new Groups(this);
        campaigns=new Campaigns(this);
        lists=getSharedPreferences("lists-"+Uri.encode(id),MODE_PRIVATE);
        favorites.clear();
        favorites.addAll(lists.getStringSet("favorites",Collections.emptySet()));
        groups.clear();
        for (String entry:lists.getAll().keySet()) if (entry.startsWith("group:"))
            groups.put(entry.substring(6),new LinkedHashSet<>(lists.getStringSet(entry,Collections.emptySet())));
        home();
        scheduleSessionCheck();
    }

    @Override protected void onStart() {
        super.onStart();
        foreground=true;
        checkDeviceSession();
    }

    @Override protected void onStop() {
        foreground=false;
        root.removeCallbacks(checkSession);
        super.onStop();
    }

    private void scheduleSessionCheck() {
        root.removeCallbacks(checkSession);
        if (foreground && key.startsWith("public:")) root.postDelayed(checkSession,60000);
    }

    private void checkDeviceSession() {
        if (!foreground || !key.startsWith("public:")) return;
        get("/api/campaigns/device-session", ok -> scheduleSessionCheck(), error -> scheduleSessionCheck());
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

    void line(LinearLayout parent) {
        View rule=new View(this);
        rule.setBackgroundColor(dark ? 0xff355054 : 0xffdce6e4);
        parent.addView(rule,MATCH_PARENT,dp(1));
    }

    Button outlinedAction(LinearLayout p,String title,Runnable action) {
        Button button=link(p,title,action);
        GradientDrawable outline=rounded(surface,12);
        outline.setStroke(dp(1),accent);
        button.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(tint),outline,null));
        return button;
    }

    Button link(LinearLayout p,String title,Runnable action) {
        Button b=makeButton(title,action,false);
        b.setTextSize(16+size);
        b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(tint),null,rounded(Color.WHITE,10)));
        b.setPadding(dp(2),dp(4),dp(2),dp(4));
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        add(p,b,0);
        return b;
    }

    // A group edit has its own destination. Keep Save visible instead of the tab bar.
    LinearLayout pickerFooter() {
        root.removeViewAt(root.getChildCount()-1);
        LinearLayout footer=box(false);
        footer.setBackgroundColor(surface);
        footer.setPadding(dp(16),0,dp(16),dp(10));
        root.addView(footer,MATCH_PARENT,WRAP_CONTENT);
        line(footer);
        return footer;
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
        button(user,exit,() -> confirm(exit+"?",t("Saved groups will stay on this phone.",
                "जतन केलेले गट या फोनवर राहतील.","सहेजे गए समूह इस फ़ोन पर रहेंगे।"),this::logout));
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
        if (code==SimPicker.PERMISSION_REQUEST && account!=null) account.onSimPermission();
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
    void revoked(String message) {
        account.forget();
        resetSession();
        screens.clear();
        push(() -> {
            LinearLayout page=page(t("Access revoked","प्रवेश रद्द केला","प्रवेश रद्द किया गया"));
            LinearLayout notice=card(page);
            if (!message.trim().isEmpty()) {
                heading(notice,t("Message from admin","प्रशासकाचा संदेश","एडमिन का संदेश"));
                text(notice,message);
                secondary(notice,t("Listen","ऐका","सुनें"),() -> speak(message));
            }
            muted(notice,t("Contact your admin for new approval.","नवीन मंजुरीसाठी प्रशासकाशी संपर्क करा.","नई मंज़ूरी के लिए एडमिन से संपर्क करें।"));
            button(notice,t("Back to sign in","लॉगिनवर परत जा","लॉगिन पर लौटें"),this::start);
        });
    }
    private void resetSession() {
        root.removeCallbacks(checkSession);
        prefs.edit().putBoolean("signedOut",true).apply();
        unlock.clear();
        api.close();
        api=new Api(this);
        key=""; displayName="";
        favorites.clear(); groups.clear();
        members=null; campaigns=null; groupManager=null;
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
