package cz.carbol.spolecnynakup;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.text.InputFilter;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.*;
import org.json.*;
import java.util.*;
import java.io.*;

public class MainActivity extends Activity {
    private static final int GREEN=Color.rgb(48,112,83), DARK=Color.rgb(28,48,39), GRAY=Color.rgb(97,112,103), BG=Color.rgb(245,247,244), LINE=Color.rgb(221,229,224);
    private static final String[] DEFAULT_STORES={"Lidl","Kaufland","Albert","Penny","Tesco","Billa","Globus","Drogerie","Ostatní"};
    private android.content.SharedPreferences prefs;
    private FirebaseFirestore db;
    private FirebaseAuth auth;
    private String uid="", name="", basketId=null, store=null;
    private boolean history=false, basketsLoaded=false, itemsLoaded=false, cache=false, pending=false, itemCache=false, itemPending=false;
    private ListenerRegistration basketsListener, itemsListener;
    private final List<DocumentSnapshot> baskets=new ArrayList<>(), items=new ArrayList<>();
    private LinearLayout root, body;
    private TextView status;
    private AutoCompleteTextView speechTarget;
    private static final int PICK_CONFIG=601, SPEECH=602;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs=getSharedPreferences("nakup", MODE_PRIVATE);
        name=prefs.getString("name","");
        String config=prefs.getString("firebase_config",null);
        if(config==null) {
            try(InputStream in=getAssets().open("google-services.json")){config=readLimited(in);}
            catch(IOException ignored){}
        }
        if(config==null){showConfig(null);return;}
        connect(config);
        checkUpdates(false);
    }
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private GradientDrawable shape(int color,int radius,int border){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(border!=0)d.setStroke(dp(1),border);return d;}
    private TextView txt(String text,int sp,int color,boolean bold){TextView t=new TextView(this);t.setText(text);t.setTextSize(sp);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private void gap(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(n)));}
    private void pad(LinearLayout l,int n){l.setPadding(dp(n),dp(n),dp(n),dp(n));}
    private Button btn(String text,boolean primary,Runnable action){
        Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextSize(15);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));
        b.setPadding(dp(13),dp(8),dp(13),dp(8));b.setTextColor(primary?Color.WHITE:DARK);
        b.setBackground(shape(primary?GREEN:Color.WHITE,10,primary?0:LINE));b.setOnClickListener(v->action.run());return b;
    }
    private void weighted(LinearLayout r,View v){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.setMargins(0,0,dp(6),0);r.addView(v,p);}
    private LinearLayout card(LinearLayout into){LinearLayout c=column();pad(c,14);c.setBackground(shape(Color.WHITE,12,LINE));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(0,0,0,dp(9));into.addView(c,p);return c;}
    private void line(LinearLayout l){View v=new View(this);v.setBackgroundColor(LINE);l.addView(v,new LinearLayout.LayoutParams(-1,dp(1)));}
    private void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    private void fail(Exception e){toast("Změnu se nepodařilo uložit. Zkontrolujte připojení nebo oprávnění. "+(e==null?"":e.getLocalizedMessage()));}
    private void shell(String title,boolean back){
        root=column();root.setBackgroundColor(BG);root.setPadding(dp(16),dp(12),dp(16),dp(8));
        LinearLayout bar=row();
        if(back){Button b=btn("‹",false,this::goHome);b.setContentDescription("Zpět na košíky");bar.addView(b,new LinearLayout.LayoutParams(dp(46),dp(46)));}
        TextView t=txt(title,25,DARK,true);LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(0,-2,1);pp.setMargins(back?dp(12):0,0,0,0);bar.addView(t,pp);
        if(!name.isEmpty()&&db!=null)bar.addView(btn("⚙",false,this::settings));
        root.addView(bar);
        status=txt("",12,GRAY,false);root.addView(status);gap(root,10);updateStatus();
        ScrollView s=new ScrollView(this);s.setFillViewport(false);body=column();s.addView(body);root.addView(s,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
    }
    private void updateStatus(){if(status!=null)status.setText(db==null?"":(name.isEmpty()?"":name+"  •  ")+((pending||(basketId!=null&&itemPending))?"Čeká na synchronizaci":(cache||(basketId!=null&&itemCache))?"Offline / místní data":basketsLoaded&&(basketId==null||itemsLoaded)?"Synchronizováno":"Připojování…"));}
    private static String readLimited(InputStream in)throws IOException{if(in==null)throw new IOException("Prázdný soubor");ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>262144)throw new IOException("Soubor je příliš velký");out.write(b,0,n);}return out.toString("UTF-8");}
    private FirebaseOptions parseConfig(String raw)throws JSONException{
        JSONObject j=new JSONObject(raw);JSONObject project=j.getJSONObject("project_info");JSONArray clients=j.getJSONArray("client");
        for(int i=0;i<clients.length();i++){
            JSONObject c=clients.getJSONObject(i), ci=c.getJSONObject("client_info");
            if(!getPackageName().equals(ci.getJSONObject("android_client_info").getString("package_name")))continue;
            return new FirebaseOptions.Builder().setApplicationId(ci.getString("mobilesdk_app_id")).setProjectId(project.getString("project_id"))
                    .setApiKey(c.getJSONArray("api_key").getJSONObject(0).getString("current_key"))
                    .setGcmSenderId(project.getString("project_number")).build();
        }
        throw new JSONException("Konfigurace není pro balíček "+getPackageName());
    }
    private void showConfig(String err){
        shell("Společný nákup",false);status.setText("První nastavení Firebase");
        LinearLayout c=card(body);c.addView(txt("Připojte aplikaci k Firebase",23,DARK,true));gap(c,8);
        c.addView(txt("Načtěte soubor google-services.json pro balíček cz.carbol.spolecnynakup. Stejnou konfiguraci použijte na všech telefonech.",15,GRAY,false));gap(c,12);
        if(err!=null){c.addView(txt(err,14,Color.rgb(155,41,41),false));gap(c,10);}
        c.addView(btn("Vybrat konfigurační soubor",true,()->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,PICK_CONFIG);}));
    }
    private void connect(String config){
        try {
            FirebaseOptions options=parseConfig(config);
            if(FirebaseApp.getApps(this).isEmpty()) FirebaseApp.initializeApp(this,options);
            prefs.edit().putString("firebase_config",config).apply();
            auth=FirebaseAuth.getInstance();db=FirebaseFirestore.getInstance();
            shell("Společný nákup",false);
            body.addView(txt("Připojování k Firebase…",16,GRAY,false));
            if(auth.getCurrentUser()!=null){uid=auth.getCurrentUser().getUid();afterLogin();}
            else auth.signInAnonymously().addOnSuccessListener(this,r->{uid=r.getUser().getUid();afterLogin();}).addOnFailureListener(this,e->{
                shell("Společný nákup",false);body.addView(txt("Přihlášení se nezdařilo. Ověřte internet a zapnutou anonymní autentizaci ve Firebase.",16,DARK,false));gap(body,12);body.addView(btn("Zkusit znovu",true,()->connect(config)));
            });
        } catch(Exception e){db=null;showConfig("Neplatná nebo neúplná konfigurace. "+e.getMessage());}
    }
    private void afterLogin(){if(name.isEmpty()){shell("Společný nákup",false);LinearLayout c=card(body);c.addView(txt("Jak se jmenujete?",23,DARK,true));EditText field=field("Jméno nebo přezdívka", "",60);c.addView(field);gap(c,10);c.addView(btn("Pokračovat",true,()->{String n=value(field);if(n.isEmpty()){field.setError("Zadejte jméno");return;}name=n;prefs.edit().putString("name",name).apply();hideKeyboard(field);startBaskets();}));}else startBaskets();}
    private void hideKeyboard(View v){((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(v.getWindowToken(),0);}
    private void startBaskets(){
        if(basketsListener!=null)basketsListener.remove();
        renderHome();
        basketsListener=db.collection("baskets").whereArrayContains("memberIds",uid).addSnapshotListener(MetadataChanges.INCLUDE,(snap,error)->{
            if(isFinishing())return;
            if(error!=null){fail(error);return;}if(snap==null)return;
            baskets.clear();baskets.addAll(snap.getDocuments());baskets.sort(Comparator.comparing(d->str(d,"name"),String.CASE_INSENSITIVE_ORDER));
            basketsLoaded=true;cache=snap.getMetadata().isFromCache();pending=snap.getMetadata().hasPendingWrites();
            if(basketId==null)renderHome();else if(currentBasket()==null&&!cache)goHome();else if(currentBasket()!=null)renderBasket();else updateStatus();
        });
    }
    private String str(DocumentSnapshot d,String k){Object o=d.get(k);return o instanceof String?(String)o:"";}
    private boolean yes(DocumentSnapshot d,String k){return Boolean.TRUE.equals(d.getBoolean(k));}
    private DocumentSnapshot currentBasket(){for(DocumentSnapshot d:baskets)if(d.getId().equals(basketId))return d;return null;}
    private DocumentReference basketRef(String id){return db.collection("baskets").document(id);}
    private CollectionReference itemRef(String id){return basketRef(id).collection("items");}
    @SuppressWarnings("unchecked") private List<String> stores(DocumentSnapshot d){List<String> r=new ArrayList<>();Object v=d.get("stores");if(v instanceof List)for(Object x:(List<?>)v)if(x instanceof String&&!r.contains(x))r.add((String)x);for(DocumentSnapshot it:items){String s=str(it,"store");if(!s.isEmpty()&&!r.contains(s))r.add(s);}return r;}
    private void goHome(){if(itemsListener!=null){itemsListener.remove();itemsListener=null;}basketId=null;store=null;history=false;items.clear();renderHome();}
    private void renderHome(){
        shell("Společný nákup",false);updateStatus();TextView h=txt("Moje košíky",20,DARK,true);body.addView(h);gap(body,10);
        LinearLayout controls=row();weighted(controls,btn("+ Nový košík",true,this::newBasket));weighted(controls,btn("Připojit se",false,this::joinBasket));body.addView(controls);gap(body,14);
        if(baskets.isEmpty()) {LinearLayout c=card(body);c.addView(txt(basketsLoaded?"Zatím nemáte žádný košík":"Načítám košíky…",18,DARK,true));c.addView(txt("Vytvořte soukromý nebo sdílený košík, případně zadejte pozvánkový kód.",14,GRAY,false));}
        for(DocumentSnapshot d:baskets){
            LinearLayout c=card(body);LinearLayout r=row();LinearLayout l=column();l.addView(txt(str(d,"name"),20,DARK,true));
            List<?> members=(List<?>)d.get("memberIds");l.addView(txt(yes(d,"shared")?"Sdílený • "+(members==null?0:members.size())+" členů":"Soukromý • pouze já",13,GRAY,false));
            r.addView(l,new LinearLayout.LayoutParams(0,-2,1));r.addView(txt("›",32,GREEN,true));c.addView(r);c.setOnClickListener(v->openBasket(d.getId()));c.setFocusable(true);
        }
    }
    private EditText field(String hint,String initial,int max){EditText e=new EditText(this);e.setSingleLine(true);e.setTextSize(16);e.setHint(hint);e.setText(initial);e.setSelectAllOnFocus(false);e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});return e;}
    private String value(TextView v){return v.getText().toString().trim();}
    private void newBasket(){
        LinearLayout l=column();pad(l,20);EditText n=field("Název, např. Rodina","",80);l.addView(n);
        RadioGroup g=new RadioGroup(this);RadioButton p=new RadioButton(this);p.setId(View.generateViewId());p.setText("Soukromý");g.addView(p);RadioButton s=new RadioButton(this);s.setId(View.generateViewId());s.setText("Sdílený (pozvánka)");g.addView(s);g.check(p.getId());l.addView(g);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Nový košík").setView(l).setNegativeButton("Zrušit",null).setPositiveButton("Vytvořit",null).create();
        d.setOnShowListener(v->d.getButton(-1).setOnClickListener(x->{String title=value(n);if(title.isEmpty()){n.setError("Zadejte název");return;}String id=UUID.randomUUID().toString().replace("-","");
            Map<String,Object> data=new HashMap<>();data.put("name",title);data.put("owner",uid);data.put("shared",g.getCheckedRadioButtonId()==s.getId());data.put("memberIds",Collections.singletonList(uid));data.put("stores",Arrays.asList(DEFAULT_STORES));data.put("createdAt",FieldValue.serverTimestamp());
            basketRef(id).set(data).addOnFailureListener(this,this::fail);d.dismiss();toast("Košík vytvořen, čeká na synchronizaci.");}));d.show();
    }
    private void joinBasket(){
        LinearLayout layout=column();pad(layout,20);EditText input=field("Pozvánkový kód","",40);layout.addView(input);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Připojit se ke košíku").setView(layout).setNegativeButton("Zrušit",null).setPositiveButton("Připojit",null).create();d.setOnShowListener(v->d.getButton(-1).setOnClickListener(c->{
            String id=value(input).replace("-","").replace(" ","").toLowerCase(Locale.ROOT);
            if(!id.matches("[0-9a-f]{32}")){input.setError("Zadejte celý 32znakový kód");return;}
            for(DocumentSnapshot existing:baskets)if(existing.getId().equals(id)){d.dismiss();openBasket(id);return;}
            basketRef(id).update("memberIds",FieldValue.arrayUnion(uid)).addOnSuccessListener(this,x->toast("Připojeno")).addOnFailureListener(this,e->toast("Připojení selhalo. Zkontrolujte pozvánku a připojení."));d.dismiss();toast("Ověřuji pozvánku…");
        }));d.show();
    }
    private void openBasket(String id){
        if(itemsListener!=null)itemsListener.remove();basketId=id;store=null;history=false;itemsLoaded=false;itemCache=false;itemPending=false;items.clear();renderBasket();
        itemsListener=itemRef(id).addSnapshotListener(MetadataChanges.INCLUDE,(snap,error)->{
            if(!id.equals(basketId)||isFinishing())return;if(error!=null){fail(error);return;}if(snap==null)return;
            items.clear();items.addAll(snap.getDocuments());itemCache=snap.getMetadata().isFromCache();itemPending=snap.getMetadata().hasPendingWrites();itemsLoaded=true;renderBasket();
        });
    }
    private void renderBasket(){
        DocumentSnapshot d=currentBasket();if(d==null)return;
        shell(str(d,"name"),true);updateStatus();LinearLayout top=row();
        weighted(top,btn(history?"Nákup":"Historie",false,()->{history=!history;renderBasket();}));
        weighted(top,btn("+ Obchod",false,()->addStore(d.getId())));
        if(yes(d,"shared"))weighted(top,btn("Pozvat",false,()->invite(d.getId())));
        body.addView(top);gap(body,12);
        List<String> shops=stores(d);if(store!=null&&!shops.contains(store))store=null;
        body.addView(txt(history?"Historie nákupů":"Vyberte obchod",18,DARK,true));gap(body,7);
        List<String> labels=new ArrayList<>();labels.add("Všechny");
        for(String sh:shops){long count=items.stream().filter(it->!yes(it,"archived")&&!yes(it,"done")&&sh.equals(str(it,"store"))).count();labels.add(sh+"  ("+count+")");}
        HorizontalScrollView hs=new HorizontalScrollView(this);hs.setHorizontalScrollBarEnabled(false);LinearLayout chips=row();
        for(int i=0;i<labels.size();i++){String selected=i==0?null:shops.get(i-1);Button b=btn(labels.get(i),Objects.equals(store,selected),()->{store=selected;renderBasket();}); LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.setMargins(0,0,dp(6),0);chips.addView(b,p);}hs.addView(chips);body.addView(hs);gap(body,13);
        List<DocumentSnapshot> visible=new ArrayList<>();
        for(DocumentSnapshot it:items)if(yes(it,"archived")==history&&(store==null||store.equals(str(it,"store"))))visible.add(it);
        visible.sort(Comparator.comparing((DocumentSnapshot it)->yes(it,"done")).thenComparing(it->str(it,"store"),String.CASE_INSENSITIVE_ORDER).thenComparing(it->str(it,"name"),String.CASE_INSENSITIVE_ORDER));
        if(!history){
            long done=visible.stream().filter(it->yes(it,"done")).count();body.addView(txt(done+" z "+visible.size()+" zakoupeno",14,GRAY,false));
            ProgressBar p=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);p.setMax(Math.max(1,visible.size()));p.setProgress((int)done);p.setProgressTintList(ColorStateList.valueOf(GREEN));body.addView(p,new LinearLayout.LayoutParams(-1,dp(12)));gap(body,12);
        }
        if(visible.isEmpty()){LinearLayout c=card(body);c.addView(txt(!itemsLoaded?"Načítám položky…":history?"Historie je zatím prázdná":"Seznam je prázdný",17,DARK,true));}
        for(DocumentSnapshot it:visible)showItem(d.getId(),it);
        if(!history){LinearLayout bottom=row();weighted(bottom,btn("+ Přidat položku",true,()->editItem(d.getId(),null)));weighted(bottom,btn("Dokončit nákup",false,()->finishPurchase(d.getId(),visible)));root.addView(bottom);}
    }
    private void showItem(String id,DocumentSnapshot it){
        LinearLayout c=card(body);LinearLayout r=row();boolean done=yes(it,"done");
        if(!history){CheckBox check=new CheckBox(this);check.setButtonTintList(ColorStateList.valueOf(GREEN));check.setContentDescription("Zakoupeno: "+str(it,"name"));check.setChecked(done);r.addView(check,new LinearLayout.LayoutParams(dp(43),dp(48)));check.setOnCheckedChangeListener((b,v)->{
            Map<String,Object> changes=new HashMap<>();changes.put("done",v);changes.put("doneBy",v?name:"");changes.put("doneAt",v?FieldValue.serverTimestamp():null);itemRef(id).document(it.getId()).update(changes).addOnFailureListener(this,this::fail);});}
        LinearLayout info=column();TextView n=txt(str(it,"name")+(str(it,"quantity").isEmpty()?"":"  ·  "+str(it,"quantity")),19,done?GRAY:DARK,true);if(done&&!history)n.setPaintFlags(n.getPaintFlags()|Paint.STRIKE_THRU_TEXT_FLAG);info.addView(n);
        String sub=str(it,"store")+" · "+str(it,"author");if(done&&!str(it,"doneBy").isEmpty())sub+=" · koupil(a) "+str(it,"doneBy");info.addView(txt(sub,12,GRAY,false));if(!str(it,"note").isEmpty())info.addView(txt(str(it,"note"),14,GRAY,false));
        if(history){com.google.firebase.Timestamp tm=it.getTimestamp("archivedAt");if(tm!=null)info.addView(txt(java.text.DateFormat.getDateInstance().format(tm.toDate()),12,GRAY,false));}
        r.addView(info,new LinearLayout.LayoutParams(0,-2,1));Button more=btn(history?"＋":"⋮",false,()->{if(history)repeatItem(id,it);else itemMenu(id,it);});more.setContentDescription(history?"Znovu přidat položku":"Možnosti položky");r.addView(more,new LinearLayout.LayoutParams(dp(46),dp(47)));c.addView(r);
        info.setOnClickListener(v->{if(history)repeatItem(id,it);else editItem(id,it);});
    }
    private void itemMenu(String id,DocumentSnapshot it){new AlertDialog.Builder(this).setTitle(str(it,"name")).setItems(new String[]{"Upravit / přesunout","Smazat"},(a,n)->{if(n==0)editItem(id,it);else new AlertDialog.Builder(this).setMessage("Smazat položku "+str(it,"name")+"?").setNegativeButton("Zrušit",null).setPositiveButton("Smazat",(z,w)->itemRef(id).document(it.getId()).delete().addOnFailureListener(this,this::fail)).show();}).show();}
    private void editItem(String id,DocumentSnapshot it){
        DocumentSnapshot b=currentBasket();if(b==null)return;List<String> shops=stores(b);if(shops.isEmpty())shops.add("Ostatní");
        LinearLayout form=column();pad(form,20);AutoCompleteTextView n=new AutoCompleteTextView(this);n.setHint("Co koupit?");n.setTextSize(17);n.setSingleLine(true);n.setFilters(new InputFilter[]{new InputFilter.LengthFilter(150)});n.setText(it==null?"":str(it,"name"));LinkedHashSet<String> suggestions=new LinkedHashSet<>();for(DocumentSnapshot v:items)suggestions.add(str(v,"name"));n.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_dropdown_item_1line,new ArrayList<>(suggestions)));n.setThreshold(1);
        LinearLayout nr=row();nr.addView(n,new LinearLayout.LayoutParams(0,-2,1));nr.addView(btn("Diktovat",false,()->voice(n)));form.addView(nr);
        EditText quantity=field("Množství (např. 2 ks)",it==null?"":str(it,"quantity"),50), note=field("Poznámka",it==null?"":str(it,"note"),300);form.addView(quantity);form.addView(note);gap(form,8);form.addView(txt("Obchod",13,GRAY,true));
        Spinner spinner=new Spinner(this);ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,shops);adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);spinner.setAdapter(adapter);String initial=it==null?store:str(it,"store");if(initial!=null&&shops.contains(initial))spinner.setSelection(shops.indexOf(initial));form.addView(spinner);
        AlertDialog d=new AlertDialog.Builder(this).setTitle(it==null?"Přidat položku":"Upravit položku").setView(form).setNegativeButton("Zrušit",null).setPositiveButton("Uložit",null).create();
        d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->{String title=value(n);if(title.isEmpty()){n.setError("Zadejte položku");return;}String sh=(String)spinner.getSelectedItem();if(it==null)createItem(id,title,value(quantity),value(note),sh);else {Map<String,Object> changes=new HashMap<>();changes.put("name",title);changes.put("quantity",value(quantity));changes.put("note",value(note));changes.put("store",sh);itemRef(id).document(it.getId()).update(changes).addOnFailureListener(this,this::fail);}d.dismiss();}));d.show();
    }
    private void createItem(String id,String n,String q,String note,String sh){
        Map<String,Object> data=new HashMap<>();data.put("name",n);data.put("quantity",q);data.put("note",note);data.put("store",sh);data.put("author",name);data.put("authorUid",uid);data.put("done",false);data.put("archived",false);data.put("createdAt",FieldValue.serverTimestamp());data.put("doneBy","");data.put("doneAt",null);data.put("archivedAt",null);itemRef(id).add(data).addOnFailureListener(this,this::fail);
    }
    private void repeatItem(String id,DocumentSnapshot it){createItem(id,str(it,"name"),str(it,"quantity"),str(it,"note"),str(it,"store"));toast("Položka znovu přidána do nákupu");}
    private void addStore(String id){EditText e=field("Název obchodu","",80);LinearLayout l=column();pad(l,20);l.addView(e);AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Přidat obchod").setView(l).setNegativeButton("Zrušit",null).setPositiveButton("Přidat",null).create();dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(w->{String n=value(e);if(n.isEmpty()){e.setError("Zadejte obchod");return;}DocumentSnapshot d=currentBasket();if(d!=null&&stores(d).stream().anyMatch(x->x.equalsIgnoreCase(n))){e.setError("Obchod už existuje");return;}basketRef(id).update("stores",FieldValue.arrayUnion(n)).addOnFailureListener(this,this::fail);dialog.dismiss();}));dialog.show();}
    private void finishPurchase(String id,List<DocumentSnapshot> visible){
        List<DocumentSnapshot> checked=new ArrayList<>();for(DocumentSnapshot i:visible)if(yes(i,"done"))checked.add(i);
        if(checked.isEmpty()){toast("Nejdříve odškrtněte zakoupené položky.");return;}
        new AlertDialog.Builder(this).setTitle("Dokončit nákup").setMessage("Přesunout "+checked.size()+" zakoupených položek do historie? Nezakoupené zůstanou v seznamu.").setNegativeButton("Zrušit",null).setPositiveButton("Dokončit",(d,w)->{
            // Each batch is independently atomic; Firestore permits at most 500 writes.
            for(int start=0;start<checked.size();start+=400){WriteBatch batch=db.batch();for(int k=start;k<Math.min(start+400,checked.size());k++){DocumentReference ref=itemRef(id).document(checked.get(k).getId());Map<String,Object> m=new HashMap<>();m.put("archived",true);m.put("archivedAt",FieldValue.serverTimestamp());batch.update(ref,m);}batch.commit().addOnFailureListener(this,this::fail);}
        }).show();
    }
    private void invite(String id){
        new AlertDialog.Builder(this).setTitle("Pozvánkový kód").setMessage("Sdílejte pouze s lidmi, kteří mají mít přístup ke košíku.\n\n"+id)
        .setNegativeButton("Zavřít",null).setNeutralButton("Kopírovat",(d,w)->{((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Pozvánka",id));toast("Kód zkopírován");})
        .setPositiveButton("Sdílet",(d,w)->{Intent i=new Intent(Intent.ACTION_SEND);i.setType("text/plain");i.putExtra(Intent.EXTRA_TEXT,"Připoj se v aplikaci Společný nákup pomocí kódu: "+id);startActivity(Intent.createChooser(i,"Sdílet pozvánku"));}).show();
    }
    private void settings(){
        List<String> labels=new ArrayList<>(Arrays.asList("Změnit jméno","O aplikaci","Zkontrolovat aktualizace"));DocumentSnapshot b=currentBasket();
        if(b!=null&&uid.equals(str(b,"owner")))labels.add("Přejmenovat košík");else if(b!=null&&yes(b,"shared"))labels.add("Opustit košík");
        new AlertDialog.Builder(this).setTitle("Nastavení").setItems(labels.toArray(new String[0]),(d,n)->{
            if(n==0){EditText e=field("Jméno",name,60);new AlertDialog.Builder(this).setTitle("Změnit jméno").setView(e).setNegativeButton("Zrušit",null).setPositiveButton("Uložit",(a,w)->{if(!value(e).isEmpty()){name=value(e);prefs.edit().putString("name",name).apply();if(basketId==null)renderHome();else renderBasket();}}).show();}
            else if(n==1){new AlertDialog.Builder(this).setTitle("Společný nákup "+BuildConfig.VERSION_NAME).setMessage("Jan Carbol / OpenAI\n\nAnonymní Firebase účet je vázán na tuto instalaci. Při smazání dat aplikace může být přístup k soukromým košíkům ztracen.\n\nZdrojový kód a verze: GitHub.").setNegativeButton("Zavřít",null).setPositiveButton("GitHub",(a,w)->startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://github.com/carbik007/Spolecny-nakup/releases")))).show();}
            else if(n==2){checkUpdates(true);}
            else if(b!=null&&uid.equals(str(b,"owner"))){EditText e=field("Název",str(b,"name"),80);new AlertDialog.Builder(this).setTitle("Přejmenovat košík").setView(e).setNegativeButton("Zrušit",null).setPositiveButton("Uložit",(a,w)->{if(!value(e).isEmpty())basketRef(b.getId()).update("name",value(e)).addOnFailureListener(this,this::fail);}).show();}
            else if(b!=null)new AlertDialog.Builder(this).setMessage("Opravdu chcete opustit košík? Opět se můžete připojit s pozvánkou.").setNegativeButton("Zrušit",null).setPositiveButton("Opustit",(a,w)->{basketRef(b.getId()).update("memberIds",FieldValue.arrayRemove(uid)).addOnFailureListener(this,this::fail);goHome();}).show();
        }).show();
    }
    private boolean updateInProgress=false;
    private static int compareVersions(String a,String b) {
        String[] x=a.replaceFirst("^v","").split("\\."), y=b.replaceFirst("^v","").split("\\.");
        for(int i=0;i<Math.max(x.length,y.length);i++){
            int av=i<x.length?Integer.parseInt(x[i]):0,bv=i<y.length?Integer.parseInt(y[i]):0;
            if(av!=bv)return Integer.compare(av,bv);
        }
        return 0;
    }
    private void checkUpdates(boolean manual) {
        if(updateInProgress){if(manual)toast("Kontrola již probíhá.");return;}
        updateInProgress=true;
        new Thread(()->{
            String version=null, download=null, error=null;
            java.net.HttpURLConnection connection=null;
            try {
                connection=(java.net.HttpURLConnection)new java.net.URL("https://api.github.com/repos/carbik007/Spolecny-nakup/releases/latest").openConnection();
                connection.setConnectTimeout(8000);connection.setReadTimeout(8000);
                connection.setRequestProperty("Accept","application/vnd.github+json");
                connection.setRequestProperty("User-Agent","Spolecny-nakup-Android");
                if(connection.getResponseCode()!=200)throw new IOException("Vydání není dostupné.");
                JSONObject release;
                try(InputStream in=connection.getInputStream()){release=new JSONObject(readLimited(in));}
                String tag=release.getString("tag_name");
                if(tag.matches("v[0-9]+(\\.[0-9]+){1,2}")&&compareVersions(tag,BuildConfig.VERSION_NAME)>0){
                    JSONArray assets=release.getJSONArray("assets");
                    String expected="Spolecny-nakup-"+tag.substring(1)+".apk";
                    for(int i=0;i<assets.length();i++){
                        JSONObject asset=assets.getJSONObject(i);
                        if(expected.equals(asset.getString("name"))){
                            String url=asset.getString("browser_download_url");
                            if(url.equals("https://github.com/carbik007/Spolecny-nakup/releases/download/"+tag+"/"+expected)){version=tag.substring(1);download=url;break;}
                        }
                    }
                    if(download==null)throw new IOException("APK nové verze zatím není k dispozici.");
                }
            }catch(Exception e){error="Aktualizace se nepodařilo ověřit. Zkuste to později.";}
            finally {if(connection!=null)connection.disconnect();}
            final String v=version,u=download,err=error;
            runOnUiThread(()->{
                updateInProgress=false;
                if(isFinishing()||isDestroyed())return;
                if(v!=null&&u!=null)new AlertDialog.Builder(this).setTitle("Dostupná aktualizace "+v)
                    .setMessage("Stáhne se podepsaná APK z GitHubu. Po stažení potvrďte instalaci aktualizace Androidem. Stávající košíky zůstanou zachovány.")
                    .setNegativeButton("Později",null).setPositiveButton("Stáhnout",(d,w)->startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(u)))).show();
                else if(manual)toast(err==null?"Máte aktuální verzi.":err);
            });
        }).start();
    }
    private void voice(AutoCompleteTextView field){speechTarget=field;Intent i=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);i.putExtra(RecognizerIntent.EXTRA_LANGUAGE,"cs-CZ");i.putExtra(RecognizerIntent.EXTRA_PROMPT,"Co koupit?");try{startActivityForResult(i,SPEECH);}catch(ActivityNotFoundException e){toast("Rozpoznávání řeči není na zařízení dostupné.");}}
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){super.onActivityResult(requestCode,resultCode,data);if(resultCode!=RESULT_OK||data==null)return;
        if(requestCode==PICK_CONFIG){try(InputStream in=getContentResolver().openInputStream(data.getData())){connect(readLimited(in));}catch(Exception e){showConfig("Soubor se nepodařilo načíst.");}}
        else if(requestCode==SPEECH&&speechTarget!=null){ArrayList<String> matches=data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);if(matches!=null&&!matches.isEmpty())speechTarget.setText(matches.get(0));speechTarget=null;}
    }
    @Override public void onBackPressed(){if(basketId!=null)goHome();else super.onBackPressed();}
    @Override protected void onDestroy(){if(basketsListener!=null)basketsListener.remove();if(itemsListener!=null)itemsListener.remove();super.onDestroy();}
}
