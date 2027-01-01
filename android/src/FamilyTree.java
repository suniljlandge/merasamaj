package dev.merasamaj.list;

import android.app.AlertDialog;
import android.graphics.Canvas;
import android.graphics.CornerPathEffect;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** The web tree's household layout with native controls and touch navigation. */
final class FamilyTree {
    private final MainActivity a;

    FamilyTree(MainActivity activity) { a = activity; }

    private String t(String en,String mr,String hi) { return a.t(en,mr,hi); }

    void show(String key,String fullName) {
        boolean own = "me".equals(key);
        LinearLayout page = a.canvasPage(own ? t("My family","माझे कुटुंब","मेरा परिवार")
                : t("Family tree","कुटुंब वृक्ष","परिवार वृक्ष"));
        TextView status = a.muted(page,t("Loading…","लोड होत आहे…","लोड हो रहा है…"));
        a.get("/api/family-tree/" + Uri.encode(key) + (own ? "?includeMobile=1" : ""), data -> {
            if (!page.isAttachedToWindow()) return;
            JSONObject profile = data.optJSONObject("profile");
            JSONObject household = data.optJSONObject("member");
            if (own && profile != null && household != null) {
                page.removeView(status);
                String label = t("My details","माझी माहिती","मेरी जानकारी");
                a.secondary(page,profile.optString("name")+"  ·  "+label+"  ›",
                        () -> profileDetails(profile, household));
                page.addView(status);
            }
            JSONObject graph = data.optJSONObject("graph");
            JSONArray nodes = graph == null ? null : graph.optJSONArray("nodes");
            if (nodes == null || nodes.length() == 0) {
                status.setText(t("No family details","कुटुंबाची माहिती नाही","परिवार का विवरण नहीं है"));
                return;
            }
            status.setText(t("Tap a name for details. Drag to move.","माहितीसाठी नावावर टॅप करा. हलवण्यासाठी ओढा.",
                    "विवरण के लिए नाम दबाएँ। खिसकाने के लिए खींचें।"));
            Diagram diagram = new Diagram(nodes,graph.optJSONArray("edges"),fullName);
            page.addView(diagram,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
            a.line(page);
            LinearLayout tools = a.row(page);
            a.secondary(tools,"−",() -> diagram.zoom(.78f)).setContentDescription(t("Zoom out","लहान करा","छोटा करें"));
            a.secondary(tools,t("Fit","पूर्ण पहा","पूरा देखें"),() -> diagram.reset(true));
            a.secondary(tools,"+",() -> diagram.zoom(1.28f)).setContentDescription(t("Zoom in","मोठे करा","बड़ा करें"));
        }, reason -> {
            if (!page.isAttachedToWindow()) return;
            status.setText(reason);
            a.secondary(page,t("Try again","पुन्हा प्रयत्न करा","फिर प्रयास करें"),() -> show(key,fullName));
        });
    }

    private void profileDetails(JSONObject profile, JSONObject household) {
        List<String> lines = new ArrayList<>();
        if ("family".equals(profile.optString("memberType"))) {
            lines.add(profile.optString("relationship"));
        }
        lines.add(t("Head of family","कुटुंब प्रमुख","परिवार के मुखिया")+" · "+household.optString("fullName"));
        lines.add(t("Family members","कुटुंबातील सदस्य","परिवार के सदस्य")+" · "+household.optInt("familyCount"));
        lines.add(Members.mobile(profile));
        lines.add(Members.address(profile,a.lang));
        Set<String> places=new LinkedHashSet<>();
        for (String field:new String[]{"cityName","taluka","district"}) {
            String place=profile.optString(field,"").trim();
            if (!place.isEmpty()) places.add(place);
        }
        lines.add(String.join(", ",places));
        lines.removeIf(String::isEmpty);
        showDetails(profile.optString("name"),lines);
    }

    private void showDetails(String name,List<String> lines) {
        ScrollView scroll = new ScrollView(a);
        LinearLayout pane = a.box(false);
        pane.setPadding(a.dp(20),a.dp(20),a.dp(20),a.dp(20));
        pane.setBackgroundColor(a.surface);
        scroll.addView(pane);
        a.heading(pane,name);
        for (String line:lines) a.text(pane,line);
        AlertDialog dialog = new AlertDialog.Builder(a).setView(scroll).create();
        a.button(pane,t("Listen","ऐका","सुनें"),() -> a.speak(name+". "+String.join(". ",lines)));
        a.secondary(pane,t("Close","बंद करा","बंद करें"),dialog::dismiss);
        dialog.show();
    }

    private final class Person {
        final JSONObject info;
        final String name,relation;
        final int row;
        final float x;
        final boolean head;
        final Set<String> parents = new LinkedHashSet<>();
        Person partner;
        Household home;

        Person(JSONObject node,String fallback) {
            info = node.optJSONObject("data");
            head = info.optBoolean("isApplicant");
            name = info.optString("fullName",head ? fallback : t("Member","सदस्य","सदस्य"));
            relation = head ? t("Head of family","कुटुंब प्रमुख","परिवार के मुखिया") : info.optString("relationToApplicant","");
            JSONObject pos = node.optJSONObject("position");
            row = pos == null ? info.optInt("generationOffset") * 240 : pos.optInt("y");
            x = pos == null ? 0 : (float)pos.optDouble("x",0);
        }

        String relationKey() {
            int suffix=relation.indexOf('(');
            return (suffix<0 ? relation : relation.substring(0,suffix)).trim().toLowerCase(Locale.ROOT);
        }

        int priority() {
            if (head) return 0;
            return switch (relationKey()) {
                case "wife", "husband", "spouse", "daughter-in-law", "son-in-law" -> 2;
                default -> 1;
            };
        }

        void details() {
            List<String> lines = new ArrayList<>();
            if (!relation.isEmpty()) lines.add(relation);
            String city = info.optString("currentCity","");
            if (!city.isEmpty()) lines.add(city);
            String birth = info.optString("birthDate","");
            if (birth.isEmpty()) birth = info.optString("birthYear","");
            if (!birth.isEmpty()) lines.add(t("Born","जन्म","जन्म")+" · "+birth);
            if (info.optBoolean("isDeceased")) lines.add(t("Deceased","दिवंगत","दिवंगत")+" "+info.optString("deathDate",""));
            String spouse = partner == null ? info.optString("spouseName","") : partner.name;
            if (!spouse.isEmpty()) lines.add(t("Spouse","जोडीदार","जीवनसाथी")+" · "+spouse);
            if (!parents.isEmpty()) lines.add(t("Parents","पालक","माता-पिता")+" · "+String.join(", ",parents));
            showDetails(name,lines);
        }
    }

    // Match FamilyMemberNode in templates/family-tree.html, including rule order.
    private enum Palette {
        HEAD(0xff0f766e,0xffccfbf1,0xffecfeff),
        SON(0xff7499e7,0xffe7f0ff,0xfff8fbff),
        MARRIED_DAUGHTER(0xfff59e0b,0xfffff0db,0xfffff7ed),
        DAUGHTER(0xffffa5db,0xffffe6f4,0xfffff6fb),
        ANCESTOR(0xff7c3aed,0xffede9fe,0xfff5f3ff),
        DESCENDANT(0xff2563eb,0xffdbeafe,0xffeff6ff),
        OTHER(0xff14b8a6,0xffffffff,0xfff8fafc);

        final int border, start, end;
        Palette(int border,int start,int end) {
            this.border=border;
            this.start=start;
            this.end=end;
        }

        static Palette forPerson(Person p) {
            if (p.head) return HEAD;
            switch (p.relationKey()) {
                case "son": case "grandson": case "brother":
                    return SON;
                case "daughter": case "granddaughter": case "sister": case "niece":
                    return p.partner!=null || p.info.optBoolean("isMarried") ? MARRIED_DAUGHTER : DAUGHTER;
                default:
                    int generation=p.info.optInt("generationOffset",0);
                    return generation<0 ? ANCESTOR : generation>1 ? DESCENDANT : OTHER;
            }
        }
    }

    private final class Household {
        final LinearLayout card = a.box(false);
        final RectF bounds = new RectF();
        final Map<Household,Boolean> children = new LinkedHashMap<>();
        final float center;
        final int width;

        Household(Person primary,Person partner) {
            primary.home = this;
            if (partner != null) partner.home = this;
            center = (partner == null ? primary.x : (primary.x + partner.x)/2) * a.dp(1);
            width = a.dp(partner != null ? 274 : primary.head ? 248 : 214);
            Palette palette=Palette.forPerson(primary);
            GradientDrawable shape=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{palette.start,palette.end});
            shape.setCornerRadius(a.dp(22));
            shape.setStroke(a.dp(2),palette.border);
            if (android.os.Build.VERSION.SDK_INT>=28) {
                card.setOutlineSpotShadowColor(palette.border);
                card.setOutlineAmbientShadowColor(palette.border);
            }
            card.setBackground(shape);
            card.setElevation(a.dp(3));
            card.setPadding(a.dp(10),a.dp(8),a.dp(10),a.dp(8));
            card.setPivotX(0);
            card.setPivotY(0);
            addName(primary);
            if (partner != null) {
                TextView heart = a.label("♥",15,0xffe11d48,false);
                heart.setGravity(Gravity.CENTER);
                heart.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                card.addView(heart,MATCH_PARENT,WRAP_CONTENT);
                addName(partner);
            }
        }

        private void addName(Person person) {
            LinearLayout lines = a.box(false);
            lines.setGravity(Gravity.CENTER);
            lines.setMinimumHeight(a.dp(48));
            TextView title = a.label(person.name,18,0xff0f172a,true);
            title.setGravity(Gravity.CENTER);
            lines.addView(title);
            String subtitle = person.relation;
            if (person.info.optBoolean("isDeceased"))
                subtitle = (subtitle.isEmpty() ? "" : subtitle+" · ")+t("Deceased","दिवंगत","दिवंगत");
            if (!subtitle.isEmpty()) {
                TextView caption=a.label(subtitle,14,0xff475569,true);
                caption.setGravity(Gravity.CENTER);
                lines.addView(caption);
            }
            lines.setContentDescription(person.name+" "+subtitle);
            lines.setFocusable(true);
            lines.setOnClickListener(v -> person.details());
            card.addView(lines,MATCH_PARENT,WRAP_CONTENT);
        }
    }

    private final class Diagram extends ViewGroup {
        private final RectF world = new RectF();
        private final TreeMap<Integer,List<Household>> rows = new TreeMap<>();
        private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final CornerPathEffect elbow = new CornerPathEffect(a.dp(10));
        private final DashPathEffect dotted = new DashPathEffect(new float[]{a.dp(6),a.dp(5)},0);
        private final ScaleGestureDetector scale;
        private final GestureDetector drag;
        private float zoom = 1, tx, ty;
        private boolean moved;
        private Household root;

        Diagram(JSONArray nodes,JSONArray edges,String fallback) {
            super(a);
            setWillNotDraw(false);
            Map<String,Person> people = new LinkedHashMap<>();
            for (int i=0;i<nodes.length();i++) {
                JSONObject n=nodes.optJSONObject(i);
                if (n!=null && n.optJSONObject("data")!=null) people.put(n.optString("id"),new Person(n,fallback));
            }
            for (int i=0;edges!=null && i<edges.length();i++) {
                JSONObject edge=edges.optJSONObject(i);
                if (edge==null || edge.optJSONObject("data")==null) continue;
                Person one=people.get(edge.optString("source")), two=people.get(edge.optString("target"));
                if (one==null || two==null || one==two) continue;
                String kind=edge.optJSONObject("data").optString("relationType");
                if ("spouse_of".equals(kind)) {
                    if (one.partner == null && two.partner == null) { one.partner=two; two.partner=one; }
                } else if ("child_of".equals(kind) || "parent_of".equals(kind)) two.parents.add(one.name);
            }
            for (Person p:people.values()) {
                if (p.home!=null) continue;
                Person lead = p.partner!=null && p.partner.priority()<p.priority() ? p.partner : p;
                Household h = new Household(lead,lead.partner);
                if (lead.head) root=h;
                rows.computeIfAbsent(lead.row,k -> new ArrayList<>()).add(h);
                addView(h.card);
            }
            for (int i=0;edges!=null && i<edges.length();i++) {
                JSONObject e=edges.optJSONObject(i);
                if (e==null || e.optJSONObject("data")==null) continue;
                Person from=people.get(e.optString("source")), to=people.get(e.optString("target"));
                if (from==null || to==null || from.home==to.home) continue;
                boolean inferred="inferred".equals(e.optJSONObject("data").optString("relationType"));
                from.home.children.merge(to.home,inferred,(x,y) -> x && y);
            }

            scale = new ScaleGestureDetector(a,new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector detector) {
                    rescale(detector.getScaleFactor(),detector.getFocusX(),detector.getFocusY());
                    return true;
                }
            });
            drag = new GestureDetector(a,new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent e) { return true; }
                @Override public boolean onScroll(MotionEvent first,MotionEvent e,float dx,float dy) {
                    moved = true;
                    if (!scale.isInProgress()) { tx-=dx; ty-=dy; transform(); }
                    return true;
                }
            });
        }

        @Override protected void onMeasure(int widthSpec,int heightSpec) {
            setMeasuredDimension(MeasureSpec.getSize(widthSpec),MeasureSpec.getSize(heightSpec));
            world.setEmpty();
            float y=0;
            for (List<Household> row:rows.values()) {
                row.sort(Comparator.comparingDouble(n -> n.center));
                float left=Float.NEGATIVE_INFINITY, bottom=y;
                for (Household h:row) {
                    h.card.measure(MeasureSpec.makeMeasureSpec(h.width,MeasureSpec.EXACTLY),MeasureSpec.UNSPECIFIED);
                    float x=Math.max(h.center-h.width/2f,left);
                    h.bounds.set(x,y,x+h.width,y+h.card.getMeasuredHeight());
                    world.union(h.bounds);
                    bottom=Math.max(bottom,h.bounds.bottom);
                    left=h.bounds.right+a.dp(32);
                }
                y=bottom+a.dp(72);
            }
        }

        @Override protected void onLayout(boolean changed,int l,int t,int r,int b) {
            for (int i=0;i<getChildCount();i++) {
                View child=getChildAt(i);
                child.layout(0,0,child.getMeasuredWidth(),child.getMeasuredHeight());
            }
            if (changed) reset(false);
            else transform();
        }

        private float fit() {
            if (world.isEmpty()) return 1;
            return Math.max(.01f,Math.min((getWidth()-a.dp(24))/world.width(),(getHeight()-a.dp(34))/world.height()));
        }

        void reset(boolean entire) {
            float available=fit();
            zoom=Math.min(1.15f,entire ? available : Math.max(.78f,available));
            RectF focus=!entire && available < .78f && root!=null ? root.bounds : world;
            tx=getWidth()/2f-focus.centerX()*zoom;
            ty=getHeight()/2f-focus.centerY()*zoom;
            transform();
        }

        void zoom(float factor) { rescale(factor,getWidth()/2f,getHeight()/2f); }

        private void rescale(float factor,float x,float y) {
            float previous=zoom;
            zoom=Math.max(Math.min(fit(),.65f),Math.min(2.8f,previous*factor));
            tx=x-(x-tx)*zoom/previous;
            ty=y-(y-ty)*zoom/previous;
            transform();
        }

        private float bounded(float offset,float low,float high,int length) {
            float margin=Math.min(length/2f,a.dp(68));
            return Math.max(margin-high*zoom,Math.min(length-margin-low*zoom,offset));
        }

        private void transform() {
            tx=bounded(tx,world.left,world.right,getWidth());
            ty=bounded(ty,world.top,world.bottom,getHeight());
            for (List<Household> row:rows.values()) for (Household h:row) {
                h.card.setScaleX(zoom);
                h.card.setScaleY(zoom);
                h.card.setTranslationX(tx+h.bounds.left*zoom);
                h.card.setTranslationY(ty+h.bounds.top*zoom);
            }
            invalidate();
        }

        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            if (e.getActionMasked()==MotionEvent.ACTION_DOWN) moved=false;
            if (e.getPointerCount()>1) moved=true;
            scale.onTouchEvent(e);
            drag.onTouchEvent(e);
            return super.dispatchTouchEvent(e);
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) { return moved; }
        @Override public boolean onTouchEvent(MotionEvent e) { return true; }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            pen.setPathEffect(null);
            pen.setStyle(Paint.Style.FILL);
            pen.setColor(0x304a8aa0);
            int step=a.dp(22);
            for (float x=tx%step; x<getWidth(); x+=step)
                for (float y=ty%step; y<getHeight(); y+=step) canvas.drawCircle(x,y,a.dp(1),pen);
            canvas.save();
            canvas.translate(tx,ty);
            canvas.scale(zoom,zoom);
            pen.setStyle(Paint.Style.STROKE);
            pen.setColor(0xff829aab);
            pen.setStrokeWidth(a.dp(2)/zoom);
            for (List<Household> row:rows.values()) for (Household h:row) {
                for (Map.Entry<Household,Boolean> link:h.children.entrySet()) {
                    RectF p=h.bounds, c=link.getKey().bounds;
                    path.rewind();
                    if (p.top==c.top) {
                        path.moveTo(p.centerX(),p.centerY());
                        path.lineTo(c.centerX(),c.centerY());
                    } else {
                        float start=p.top<c.top ? p.bottom : p.top;
                        float end=p.top<c.top ? c.top : c.bottom;
                        float mid=(start+end)/2;
                        path.moveTo(p.centerX(),start);
                        path.lineTo(p.centerX(),mid);
                        path.lineTo(c.centerX(),mid);
                        path.lineTo(c.centerX(),end);
                    }
                    pen.setPathEffect(link.getValue() ? dotted : elbow);
                    canvas.drawPath(path,pen);
                }
            }
            canvas.restore();
        }
    }
}
