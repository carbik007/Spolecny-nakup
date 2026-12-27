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
    private static final String[] DEFAULT_STORES={"Lidl","Kaufland","Albert","Penny","Tesco","Billa","Globus","IKEA","Drogerie","Ostatní"};
    private android.content.SharedPreferences prefs;
    private FirebaseFirestore db;
    private FirebaseAuth auth;
    private String uid="", name="", basketId=null, store=null;
    private boolean history=false, basketsLoaded=false, itemsLoaded=false, cache=false, pending=false, itemCache=false, itemPending=false;
    private ListenerRegistration basketsListener, itemsListener;
    private final Map<String,ListenerRegistration> walletListeners=new HashMap<>();
    private final Map<String,List<DocumentSnapshot>> walletDocs=new HashMap<>();
    private final Map<String,SnapshotMetadata> walletMeta=new HashMap<>();
    private final Set<String> walletErrors=new HashSet<>();
    private boolean walletShared=false;
    private final Set<String> migrationChecked=new HashSet<>();
    private final List<DocumentSnapshot> wallet=new ArrayList<>();
    private boolean walletOpen=false,walletLoaded=false,walletCache=false,walletPending=false;
    private Photos photos;
    private EditText scanTarget;
    private Spinner scanFormat;
    private final List<DocumentSnapshot> baskets=new ArrayList<>(), items=new ArrayList<>();
    private LinearLayout root, body;
    private TextView status;
    private AutoCompleteTextView speechTarget;
    private static final int PICK_CONFIG=601, SPEECH=602;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        photos=new Photos(this);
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
        Button b=new Button(this);b.setText(text);AppDialogs.button(b,primary?GREEN:Color.WHITE,primary?Color.WHITE:DARK,primary?0:LINE,primary);
        b.setOnClickListener(v->action.run());return b;
    }
    private void weighted(LinearLayout r,View v){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.setMargins(0,0,dp(6),0);r.addView(v,p);}
    private LinearLayout card(LinearLayout into){LinearLayout c=column();pad(c,14);c.setBackground(shape(Color.WHITE,12,LINE));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(0,0,0,dp(9));into.addView(c,p);return c;}
    private void line(LinearLayout l){View v=new View(this);v.setBackgroundColor(LINE);l.addView(v,new LinearLayout.LayoutParams(-1,dp(1)));}
    private void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    private void fail(Exception e){toast("Změnu se nepodařilo uložit. Zkontrolujte připojení nebo oprávnění. "+(e==null?"":e.getLocalizedMessage()));}
    private void shell(String title,boolean back){
        root=column();root.setBackgroundColor(BG);root.setPadding(dp(16),dp(12),dp(16),dp(8));
        LinearLayout bar=row();
        if(back){Button b=btn("‹",false,this::backScreen);b.setContentDescription("Zpět");bar.addView(b,new LinearLayout.LayoutParams(dp(46),dp(46)));}
        TextView t=txt(title,23,DARK,true);LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(0,-2,1);pp.setMargins(back?dp(12):0,0,0,0);bar.addView(t,pp);
        if(!name.isEmpty()&&db!=null){Button settings=btn("⚙",false,this::settings);settings.setContentDescription("Nastavení");settings.setTextSize(21);settings.setPadding(0,0,0,0);bar.addView(settings,new LinearLayout.LayoutParams(dp(46),dp(46)));}
        root.addView(bar);
        status=txt("",12,GRAY,false);root.addView(status);gap(root,10);updateStatus();
        ScrollView s=new ScrollView(this);mainScroll=s;s.setFillViewport(false);body=column();s.addView(body);root.addView(s,new LinearLayout.LayoutParams(-1,0,1));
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
    private void afterLogin(){if(prefs.getBoolean("expiry_notifications",false))ExpiryWorker.schedule(this);if(name.isEmpty()){shell("Společný nákup",false);LinearLayout c=card(body);c.addView(txt("Jak se jmenujete?",23,DARK,true));EditText field=field("Jméno nebo přezdívka", "",60);c.addView(field);gap(c,10);c.addView(btn("Pokračovat",true,()->{String n=value(field);if(n.isEmpty()){field.setError("Zadejte jméno");return;}name=n;prefs.edit().putString("name",name).apply();hideKeyboard(field);startBaskets();}));}else startBaskets();}
    private void hideKeyboard(View v){((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(v.getWindowToken(),0);}
    private void startBaskets(){
        if(basketsListener!=null)basketsListener.remove();
        renderHome();
        basketsListener=db.collection("baskets").whereArrayContains("memberIds",uid).addSnapshotListener(MetadataChanges.INCLUDE,(snap,error)->{
            if(isFinishing())return;
            if(error!=null){fail(error);return;}if(snap==null)return;
            baskets.clear();baskets.addAll(snap.getDocuments());baskets.sort(Comparator.comparing(d->str(d,"name"),String.CASE_INSENSITIVE_ORDER));
            basketsLoaded=true;cache=snap.getMetadata().isFromCache();pending=snap.getMetadata().hasPendingWrites();
            if(!cache)for(DocumentSnapshot b:new ArrayList<>(baskets))maybeConvertLegacy(b);
            if(walletOpen){syncWalletListeners();renderWallet();}
            else if(basketId==null)renderHome();else if(currentBasket()==null&&!cache)goHome();else if(currentBasket()!=null)renderCurrent();else updateStatus();
        });
    }
    private String str(DocumentSnapshot d,String k){Object o=d.get(k);return o instanceof String?(String)o:"";}
    private boolean yes(DocumentSnapshot d,String k){return Boolean.TRUE.equals(d.getBoolean(k));}
    private DocumentSnapshot currentBasket(){for(DocumentSnapshot d:baskets)if(d.getId().equals(basketId))return d;return null;}
    private DocumentSnapshot findBasket(String id){for(DocumentSnapshot d:baskets)if(d.getId().equals(id))return d;return null;}
    private boolean walletScope(DocumentSnapshot b){return b!=null&&"wallet".equals(str(b,"kind"));}
    private DocumentReference basketRef(String id){return db.collection("baskets").document(id);}
    private CollectionReference itemRef(String id){return basketRef(id).collection("items");}
    @SuppressWarnings("unchecked") private List<String> stores(DocumentSnapshot d){List<String> r=new ArrayList<>();Object v=d.get("stores");if(v instanceof List)for(Object x:(List<?>)v)if(x instanceof String&&!r.contains(x))r.add((String)x);for(DocumentSnapshot it:items){String s=str(it,"store");if(!s.isEmpty()&&!r.contains(s))r.add(s);}if(r.stream().noneMatch(x->x.equalsIgnoreCase("IKEA")))r.add("IKEA");return r;}
    private void goHome(){closeWalletListener();walletOpen=false;if(itemsListener!=null){itemsListener.remove();itemsListener=null;}basketId=null;store=null;history=false;items.clear();renderHome();}
    private final Map<String,ListenerRegistration> homeItemListeners=new HashMap<>(),homeWalletListeners=new HashMap<>();
    private final Map<String,List<DocumentSnapshot>> homeItems=new HashMap<>(),homeWallet=new HashMap<>();
    private final Map<String,SnapshotMetadata> homeItemMeta=new HashMap<>(),homeWalletMeta=new HashMap<>();
    private final Set<String> homeItemErrors=new HashSet<>(),homeWalletErrors=new HashSet<>();
    private boolean homeVisible=false;
    private ScrollView mainScroll;
    private boolean isHome(){return homeVisible&&!walletOpen&&basketId==null&&!isFinishing()&&!isDestroyed();}
    private void closeDashboard(){
        homeVisible=false;
        for(ListenerRegistration r:homeItemListeners.values())r.remove();
        for(ListenerRegistration r:homeWalletListeners.values())r.remove();
        homeItemListeners.clear();homeWalletListeners.clear();homeItems.clear();homeWallet.clear();
        homeItemMeta.clear();homeWalletMeta.clear();homeItemErrors.clear();homeWalletErrors.clear();
    }
    private void syncDashboard(){
        if(!isHome())return;
        Set<String> wantedItems=new HashSet<>(),wantedWallet=new HashSet<>();
        for(DocumentSnapshot b:baskets)if(!yes(b,"deleting")){
            wantedWallet.add(b.getId());if(!walletScope(b))wantedItems.add(b.getId());
        }
        syncHomeCollection(wantedItems,true);syncHomeCollection(wantedWallet,false);
    }
    private void syncHomeCollection(Set<String> desired,boolean shopping){
        Map<String,ListenerRegistration> listeners=shopping?homeItemListeners:homeWalletListeners;
        Map<String,List<DocumentSnapshot>> documents=shopping?homeItems:homeWallet;
        Map<String,SnapshotMetadata> metadata=shopping?homeItemMeta:homeWalletMeta;
        Set<String> errors=shopping?homeItemErrors:homeWalletErrors;
        for(String id:new ArrayList<>(listeners.keySet()))if(!desired.contains(id)){
            listeners.remove(id).remove();documents.remove(id);metadata.remove(id);errors.remove(id);
        }
        for(String id:desired)if(!listeners.containsKey(id)){
            Query query=shopping?itemRef(id).whereEqualTo("archived",false):walletRef(id).whereEqualTo("used",false);
            ListenerRegistration registration=query.addSnapshotListener(MetadataChanges.INCLUDE,(snap,error)->{
                DocumentSnapshot b=findBasket(id);
                if(!isHome()||b==null||yes(b,"deleting")||shopping&&walletScope(b)||!listeners.containsKey(id))return;
                if(error!=null){documents.remove(id);metadata.remove(id);errors.add(id);}
                else if(snap!=null){documents.put(id,snap.getDocuments());metadata.put(id,snap.getMetadata());errors.remove(id);}
                renderHome();
            });
            listeners.put(id,registration);
        }
    }
    private int expiryDays(){return ExpiryStatus.threshold(prefs.getInt("expiry_days",ExpiryStatus.DEFAULT_DAYS));}
    private int expiryColor(long days){
        switch(ExpiryStatus.severity(days)){case -1:return GRAY;case 3:return Color.rgb(174,38,38);case 2:return Color.rgb(164,78,20);case 1:return Color.rgb(125,93,13);default:return GREEN;}
    }
    private int expiryBackground(long days){
        switch(ExpiryStatus.severity(days)){case -1:return Color.rgb(235,238,235);case 3:return Color.rgb(253,231,231);case 2:return Color.rgb(255,235,215);case 1:return Color.rgb(255,243,216);default:return Color.rgb(231,239,232);}
    }
    private TextView chip(String label,int color,int bg){TextView t=txt(label,12,color,true);t.setPadding(dp(9),dp(5),dp(9),dp(5));t.setBackground(shape(bg,8,0));t.setGravity(Gravity.CENTER);return t;}
    private ImageView dashboardIcon(int resource){
        ImageView icon=new ImageView(this);icon.setImageResource(resource);icon.setPadding(dp(10),dp(10),dp(10),dp(10));icon.setBackground(shape(Color.rgb(231,239,232),10,0));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(44),dp(44));lp.setMargins(0,0,dp(11),0);icon.setLayoutParams(lp);return icon;
    }
    private int shopLogo(String shop){
        String key=java.text.Normalizer.normalize(shop==null?"":shop.trim().toLowerCase(Locale.ROOT),java.text.Normalizer.Form.NFD).replaceAll("\\p{M}","");
        switch(key){
            case "albert":return R.drawable.shop_albert;
            case "billa":return R.drawable.shop_billa;
            case "drogerie":return R.drawable.shop_drogerie;
            case "globus":return R.drawable.shop_globus;
            case "ikea":return R.drawable.shop_ikea;
            case "kaufland":return R.drawable.shop_kaufland;
            case "lidl":return R.drawable.shop_lidl;
            case "penny":case "penny market":return R.drawable.shop_penny;
            case "tesco":return R.drawable.shop_tesco;
            default:return R.drawable.ic_store_outline;
        }
    }
    private ImageView shopImage(String shop,int size){
        ImageView img=new ImageView(this);img.setImageResource(shopLogo(shop));img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        img.setPadding(dp(3),dp(3),dp(3),dp(3));img.setBackground(shape(Color.WHITE,6,LINE));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(size),dp(size));lp.setMargins(0,0,dp(7),0);img.setLayoutParams(lp);
        img.setContentDescription(shop);img.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);return img;
    }
    private void shopDrawable(TextView view,String shop,int size){
        android.graphics.drawable.Drawable logo=getDrawable(shopLogo(shop)).mutate();
        android.graphics.drawable.LayerDrawable tile=new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{shape(Color.WHITE,5,0),logo});
        tile.setLayerInset(1,dp(2),dp(2),dp(2),dp(2));tile.setBounds(0,0,dp(size),dp(size));
        view.setCompoundDrawablesRelative(tile,null,null,null);view.setCompoundDrawablePadding(dp(7));
    }
    private ArrayAdapter<String> shopAdapter(List<String> shops,int layout){
        return new ArrayAdapter<String>(this,layout,new ArrayList<>(shops)){
            private View decorate(View v,int position){if(v instanceof TextView){TextView t=(TextView)v;shopDrawable(t,getItem(position),32);t.setMinHeight(dp(46));t.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);}return v;}
            @Override public View getView(int position,View convertView,android.view.ViewGroup parent){return decorate(super.getView(position,convertView,parent),position);}
            @Override public View getDropDownView(int position,View convertView,android.view.ViewGroup parent){return decorate(super.getDropDownView(position,convertView,parent),position);}
        };
    }
    private long timestampMillis(DocumentSnapshot d,String field){com.google.firebase.Timestamp t=d.getTimestamp(field);return t==null?0:t.toDate().getTime();}
    private long activityTime(DocumentSnapshot b){
        long latest=timestampMillis(b,"createdAt");
        List<DocumentSnapshot> rows=homeItems.get(b.getId());if(rows!=null)for(DocumentSnapshot entry:rows)latest=Math.max(latest,Math.max(timestampMillis(entry,"createdAt"),timestampMillis(entry,"doneAt")));
        return Math.max(latest,prefs.getLong("basket_opened_"+b.getId(),0));
    }
    private List<DocumentSnapshot> dashboardEntries(DocumentSnapshot b){return homeItems.getOrDefault(b.getId(),Collections.emptyList());}
    private void showBasketCard(DocumentSnapshot d){
        List<DocumentSnapshot> entries=dashboardEntries(d);int total=entries.size(),done=0;Set<String> shops=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for(DocumentSnapshot entry:entries){if(yes(entry,"done"))done++;String sh=str(entry,"store");if(!sh.isEmpty())shops.add(sh);}
        LinearLayout c=card(body);LinearLayout r=row();r.addView(shops.size()==1?shopImage(shops.iterator().next(),44):dashboardIcon(R.drawable.ic_basket_outline));LinearLayout info=column();info.addView(txt(str(d,"name"),18,DARK,true));
        List<?> members=(List<?>)d.get("memberIds");String subtitle=yes(d,"deleting")?"Probíhá mazání":yes(d,"shared")?"Sdílený · "+(members==null?0:members.size())+" členů":"Soukromý";
        if(!shops.isEmpty())subtitle+=" · "+String.join(" · ",shops);TextView sub=txt(subtitle,12,GRAY,false);sub.setMaxLines(2);info.addView(sub);
        r.addView(info,new LinearLayout.LayoutParams(0,-2,1));Button more=btn(yes(d,"deleting")?"Dokončit":"⋮",false,()->basketMenu(d));more.setContentDescription("Možnosti košíku "+str(d,"name"));
        if(!yes(d,"deleting"))r.addView(more,new LinearLayout.LayoutParams(dp(40),dp(44)));else r.addView(more);c.addView(r);
        if(shops.size()>1){
            gap(c,6);LinearLayout marks=row();int count=0;for(String sh:shops){if(count++>=6)break;marks.addView(shopImage(sh,32));}
            if(shops.size()>6)marks.addView(txt("+"+(shops.size()-6),12,GRAY,true));c.addView(marks);
        }
        if(!yes(d,"deleting")){
            gap(c,9);LinearLayout progressRow=row();String label=homeItemErrors.contains(d.getId())?"Položky nelze načíst":!homeItems.containsKey(d.getId())?"Načítám položky…":total==0?"Prázdný košík":done+" z "+total+" položek nakoupeno";
            progressRow.addView(txt(label,13,GRAY,false),new LinearLayout.LayoutParams(0,-2,1));
            if(total>0){progressRow.addView(txt((total-done)+" zbývá",13,GREEN,true));}
            c.addView(progressRow);
            if(total>0){
                ProgressBar p=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);p.setMax(total);p.setProgress(done);p.setProgressTintList(ColorStateList.valueOf(Color.rgb(85,134,107)));p.setProgressBackgroundTintList(ColorStateList.valueOf(Color.rgb(232,236,232)));c.addView(p,new LinearLayout.LayoutParams(-1,dp(10)));
            }
        }
        c.setOnClickListener(v->{if(yes(d,"deleting"))basketMenu(d);else openBasket(d.getId());});c.setFocusable(true);
    }
    private void showWalletDashboard(){
        List<DocumentSnapshot> approaching=new ArrayList<>();int expired=0;
        for(List<DocumentSnapshot> rows:homeWallet.values())for(DocumentSnapshot d:rows){
            if(yes(d,"used")||"loyalty".equals(str(d,"type")))continue;
            long days=remainingDays(str(d,"expiry"));if(ExpiryStatus.approaching(days,expiryDays()))approaching.add(d);else if(days<0)expired++;
        }
        approaching.sort(Comparator.comparingLong((DocumentSnapshot d)->remainingDays(str(d,"expiry"))).thenComparing(d->str(d,"title"),String.CASE_INSENSITIVE_ORDER));
        LinearLayout c=card(body);LinearLayout r=row();r.addView(dashboardIcon(R.drawable.ic_wallet_outline));
        LinearLayout info=column();info.addView(txt("Věrnostní karty a kupony",18,DARK,true));info.addView(txt("Poukazy · soukromé i sdílené",13,GRAY,false));r.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        r.addView(txt("›",27,GREEN,true));c.addView(r);r.setOnClickListener(v->chooseWalletScope());
        gap(c,8);LinearLayout scopes=row();weighted(scopes,btn("Soukromé",false,()->openWallet(false)));weighted(scopes,btn("Sdílené",false,()->openWallet(true)));c.addView(scopes);
        if(!approaching.isEmpty()){
            gap(c,10);LinearLayout alert=column();pad(alert,10);alert.setBackground(shape(Color.rgb(255,243,216),9,0));
            LinearLayout heading=row();heading.addView(txt("!  Blíží se konec platnosti",15,Color.rgb(125,93,13),true),new LinearLayout.LayoutParams(0,-2,1));
            heading.addView(chip(String.valueOf(approaching.size()),Color.rgb(125,93,13),Color.rgb(255,230,177)));alert.addView(heading);gap(alert,6);
            for(int i=0;i<Math.min(3,approaching.size());i++){
                DocumentSnapshot d=approaching.get(i);long days=remainingDays(str(d,"expiry"));
                LinearLayout entry=row();entry.setPadding(0,dp(5),0,dp(5));LinearLayout label=column();
                label.addView(txt(str(d,"title"),14,DARK,true));
                DocumentSnapshot parent=findBasket(d.getReference().getParent().getParent().getId());
                String shop=str(d,"store");if(!shop.isEmpty())entry.addView(shopImage(shop,28));String scope=parent!=null&&yes(parent,"shared")?"Sdílený":"Soukromý";
                label.addView(txt((shop.isEmpty()?"":shop+" · ")+scope,11,GRAY,false));entry.addView(label,new LinearLayout.LayoutParams(0,-2,1));
                entry.addView(chip(ExpiryStatus.label(days),expiryColor(days),expiryBackground(days)));
                entry.setOnClickListener(v->showWalletCode(d));entry.setFocusable(true);entry.setContentDescription(str(d,"title")+", "+ExpiryStatus.label(days)+", zobrazit detail");alert.addView(entry);
            }
            if(approaching.size()>3){gap(alert,5);alert.addView(btn("Všechna upozornění ("+approaching.size()+")",false,()->showExpiryList()));}
            c.addView(alert);
        }else if(!homeWalletErrors.isEmpty()){
            c.addView(txt("Některé záznamy nelze ověřit.",13,GRAY,false));
        }else if(basketsLoaded&&homeWalletMeta.size()>=homeWalletListeners.size()){
            c.addView(txt("Žádné nevyužité poukazy ani kupony nekončí v následujících "+expiryDays()+" dnech.",13,GRAY,false));
        }else c.addView(txt("Načítám platnost poukazů a kuponů…",13,GRAY,false));
        if(expired>0){gap(c,5);TextView old=txt("Prošlé a nevyužité: "+expired,13,GRAY,true);old.setOnClickListener(v->showExpiryList());c.addView(old);}
    }
    private void chooseWalletScope(){
        new AppDialogs(this).setTitle("Poukazy a karty").setItems(new String[]{"Soukromé","Sdílené"},(d,i)->openWallet(i==1)).show();
    }
    private void showExpiryList(){
        List<DocumentSnapshot> list=new ArrayList<>();for(List<DocumentSnapshot> rows:homeWallet.values())for(DocumentSnapshot d:rows)if(!yes(d,"used")&&!"loyalty".equals(str(d,"type"))&&remainingDays(str(d,"expiry"))<=expiryDays())list.add(d);
        list.sort(Comparator.comparingLong(d->remainingDays(str(d,"expiry"))));String[] labels=new String[list.size()];for(int i=0;i<list.size();i++){DocumentSnapshot d=list.get(i);labels[i]=str(d,"title")+" · "+ExpiryStatus.label(remainingDays(str(d,"expiry")));}
        new AppDialogs(this).setTitle("Platnost poukazů a kuponů").setItems(labels,(d,i)->showWalletCode(list.get(i))).setNegativeButton("Zavřít",null).show();
    }
    private void renderHome(){
        final int y=homeVisible&&mainScroll!=null?mainScroll.getScrollY():0;homeVisible=true;syncDashboard();
        shell("Společný nákup",false);
        boolean fromCache=cache,hasWrites=pending;
        for(SnapshotMetadata m:homeItemMeta.values()){fromCache|=m.isFromCache();hasWrites|=m.hasPendingWrites();}
        for(SnapshotMetadata m:homeWalletMeta.values()){fromCache|=m.isFromCache();hasWrites|=m.hasPendingWrites();}
        boolean loaded=basketsLoaded&&homeItemMeta.size()+homeItemErrors.size()>=homeItemListeners.size()&&homeWalletMeta.size()+homeWalletErrors.size()>=homeWalletListeners.size();
        status.setText(name+"  ·  "+(hasWrites?"Čeká na synchronizaci":fromCache?"Offline / místní data":!homeItemErrors.isEmpty()||!homeWalletErrors.isEmpty()?"Část přehledu není dostupná":loaded?"Synchronizováno":"Načítám přehled…"));
        List<DocumentSnapshot> active=new ArrayList<>(),empty=new ArrayList<>();
        for(DocumentSnapshot b:baskets)if(!walletScope(b)){
            if(yes(b,"deleting")||homeItems.containsKey(b.getId())&&dashboardEntries(b).isEmpty())empty.add(b);else active.add(b);
        }
        Comparator<DocumentSnapshot> order=Comparator.comparingLong((DocumentSnapshot d)->activityTime(d)).reversed().thenComparing(d->str(d,"name"),String.CASE_INSENSITIVE_ORDER);
        active.sort(order);empty.sort(order);int loadedActive=0;for(DocumentSnapshot b:active)if(!dashboardEntries(b).isEmpty())loadedActive++;
        LinearLayout header=row();header.addView(txt("Otevřené košíky",20,DARK,true),new LinearLayout.LayoutParams(0,-2,1));if(loadedActive>0)header.addView(chip(loadedActive+" aktivní",GREEN,Color.rgb(231,239,232)));body.addView(header);gap(body,9);
        if(active.isEmpty()){
            LinearLayout c=card(body);c.addView(txt(basketsLoaded?"Žádný rozpracovaný nákup":"Načítám košíky…",17,DARK,true));if(basketsLoaded)c.addView(txt("Přidejte položky do košíku nebo založte nový.",13,GRAY,false));
        }
        for(DocumentSnapshot b:active)showBasketCard(b);
        LinearLayout controls=row();weighted(controls,btn("+ Nový košík",true,this::newBasket));weighted(controls,btn("Připojit",false,this::joinBasket));body.addView(controls);gap(body,15);
        showWalletDashboard();
        if(!empty.isEmpty()){gap(body,8);body.addView(txt("Ostatní košíky",18,DARK,true));gap(body,8);for(DocumentSnapshot b:empty)showBasketCard(b);}
        if(y>0){ScrollView scroll=mainScroll;scroll.post(()->scroll.scrollTo(0,y));}
    }
    private EditText field(String hint,String initial,int max){EditText e=new EditText(this);e.setSingleLine(true);e.setTextSize(16);e.setHint(hint);e.setText(initial);e.setSelectAllOnFocus(false);e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});AppDialogs.input(e);return e;}
    private LinearLayout fieldBox(EditText e){LinearLayout l=column();pad(l,20);l.addView(e);return l;}
    private String value(TextView v){return v.getText().toString().trim();}
    private void newBasket(){
        LinearLayout l=column();pad(l,20);EditText n=field("Název, např. Rodina","",80);l.addView(n);
        RadioGroup g=new RadioGroup(this);RadioButton p=new RadioButton(this);p.setId(View.generateViewId());p.setText("Soukromý");g.addView(p);RadioButton s=new RadioButton(this);s.setId(View.generateViewId());s.setText("Sdílený (pozvánka)");g.addView(s);g.check(p.getId());l.addView(g);
        AlertDialog d=new AppDialogs(this).setTitle("Nový košík").setView(l).setNegativeButton("Zrušit",null).setPositiveButton("Vytvořit",null).create();
        AppDialogs.onShow(d,()->d.getButton(-1).setOnClickListener(x->{String title=value(n);if(title.isEmpty()){n.setError("Zadejte název");return;}String id=UUID.randomUUID().toString().replace("-","");
            Map<String,Object> data=new HashMap<>();data.put("name",title);data.put("kind","shopping");data.put("owner",uid);data.put("shared",g.getCheckedRadioButtonId()==s.getId());data.put("memberIds",Collections.singletonList(uid));data.put("stores",Arrays.asList(DEFAULT_STORES));data.put("createdAt",FieldValue.serverTimestamp());
            basketRef(id).set(data).addOnFailureListener(this,this::fail);d.dismiss();toast("Košík vytvořen, čeká na synchronizaci.");}));d.show();
    }
    private void joinBasket(){joinByCode(false);}
    private void joinByCode(boolean fromWallet){
        LinearLayout layout=column();pad(layout,20);EditText input=field("Pozvánkový kód","",40);layout.addView(input);
        AlertDialog d=new AppDialogs(this).setTitle(fromWallet?"Připojit sdílenou peněženku":"Připojit se pozvánkou").setView(layout).setNegativeButton("Zrušit",null).setPositiveButton("Připojit",null).create();AppDialogs.onShow(d,()->d.getButton(-1).setOnClickListener(c->{
            String id=value(input).replace("-","").replace(" ","").toLowerCase(Locale.ROOT);
            if(!id.matches("[0-9a-f]{32}")){input.setError("Zadejte celý 32znakový kód");return;}
            for(DocumentSnapshot existing:baskets)if(existing.getId().equals(id)){d.dismiss();if(fromWallet&&!walletScope(existing))toast("Tato pozvánka patří nákupnímu košíku.");else openBasket(id);return;}
            basketRef(id).update("memberIds",FieldValue.arrayUnion(uid)).addOnSuccessListener(this,x->{toast("Připojeno");basketRef(id).get(Source.SERVER).addOnSuccessListener(this,joined->{if(walletScope(joined))openWallet(true);else if(!fromWallet)openBasket(id);else toast("Tato pozvánka patří nákupnímu košíku; najdete ho na úvodní obrazovce.");});}).addOnFailureListener(this,e->toast("Připojení selhalo. Zkontrolujte pozvánku a připojení."));d.dismiss();toast("Ověřuji pozvánku…");
        }));d.show();
    }
    private void openBasket(String id){
        DocumentSnapshot target=findBasket(id);if(walletScope(target)){openWallet(yes(target,"shared"));return;}if(target!=null&&yes(target,"deleting")){basketMenu(target);return;}
        closeDashboard();prefs.edit().putLong("basket_opened_"+id,System.currentTimeMillis()).apply();if(itemsListener!=null)itemsListener.remove();closeWalletListener();walletOpen=false;basketId=id;store=null;history=false;itemsLoaded=false;itemCache=false;itemPending=false;items.clear();renderBasket();
        itemsListener=itemRef(id).addSnapshotListener(MetadataChanges.INCLUDE,(snap,error)->{
            if(!id.equals(basketId)||isFinishing())return;if(error!=null){fail(error);return;}if(snap==null)return;
            items.clear();items.addAll(snap.getDocuments());itemCache=snap.getMetadata().isFromCache();itemPending=snap.getMetadata().hasPendingWrites();itemsLoaded=true;renderCurrent();
        });
    }
    private void renderBasket(){
        DocumentSnapshot d=currentBasket();if(d==null)return;if(yes(d,"deleting")||walletScope(d)){goHome();return;}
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
        for(int i=0;i<labels.size();i++){String selected=i==0?null:shops.get(i-1);Button b=btn(labels.get(i),Objects.equals(store,selected),()->{store=selected;renderBasket();});if(selected!=null)shopDrawable(b,selected,32); LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.setMargins(0,0,dp(6),0);chips.addView(b,p);}hs.addView(chips);body.addView(hs);gap(body,13);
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
        String sub=str(it,"store")+" · "+str(it,"author");if(done&&!str(it,"doneBy").isEmpty())sub+=" · koupil(a) "+str(it,"doneBy");TextView itemSub=txt(sub,12,GRAY,false);shopDrawable(itemSub,str(it,"store"),24);info.addView(itemSub);if(!str(it,"note").isEmpty())info.addView(txt(str(it,"note"),14,GRAY,false));
        if(history){com.google.firebase.Timestamp tm=it.getTimestamp("archivedAt");if(tm!=null)info.addView(txt(java.text.DateFormat.getDateInstance().format(tm.toDate()),12,GRAY,false));}
        r.addView(info,new LinearLayout.LayoutParams(0,-2,1));if(!str(it,"photo").isEmpty())r.addView(thumbnail(str(it,"photo"),56));Button more=btn(history?"＋":"⋮",false,()->{if(history)repeatItem(id,it);else itemMenu(id,it);});more.setContentDescription(history?"Znovu přidat položku":"Možnosti položky");r.addView(more,new LinearLayout.LayoutParams(dp(46),dp(47)));c.addView(r);
        info.setOnClickListener(v->{if(history)repeatItem(id,it);else editItem(id,it);});
    }
    private void itemMenu(String id,DocumentSnapshot it){new AppDialogs(this).setTitle(str(it,"name")).setItems(new String[]{"Upravit / přesunout","Smazat"},(a,n)->{if(n==0)editItem(id,it);else new AppDialogs(this).setMessage("Smazat položku "+str(it,"name")+"?").setNegativeButton("Zrušit",null).setPositiveButton("Smazat",(z,w)->itemRef(id).document(it.getId()).delete().addOnFailureListener(this,this::fail)).show();}).show();}
    private void editItem(String id,DocumentSnapshot it){
        DocumentSnapshot b=currentBasket();if(b==null)return;List<String> shops=stores(b);if(shops.isEmpty())shops.add("Ostatní");
        LinearLayout form=column();pad(form,20);AutoCompleteTextView n=new AutoCompleteTextView(this);n.setHint("Co koupit?");n.setTextSize(17);n.setSingleLine(true);n.setFilters(new InputFilter[]{new InputFilter.LengthFilter(150)});n.setText(it==null?"":str(it,"name"));LinkedHashSet<String> suggestions=new LinkedHashSet<>();for(DocumentSnapshot v:items)suggestions.add(str(v,"name"));n.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_dropdown_item_1line,new ArrayList<>(suggestions)));n.setThreshold(1);AppDialogs.input(n);
        LinearLayout nr=row();LinearLayout.LayoutParams nameParams=new LinearLayout.LayoutParams(0,-2,1);nameParams.setMargins(0,dp(4),dp(8),dp(5));nr.addView(n,nameParams);nr.addView(btn("Diktovat",false,()->voice(n)));form.addView(nr);
        EditText quantity=field("Množství (např. 2 ks)",it==null?"":str(it,"quantity"),50), note=field("Poznámka",it==null?"":str(it,"note"),300);form.addView(quantity);form.addView(note);gap(form,8);form.addView(txt("Obchod",13,GRAY,true));
        Spinner spinner=new Spinner(this);ArrayAdapter<String> adapter=shopAdapter(shops,android.R.layout.simple_spinner_item);adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);spinner.setAdapter(adapter);String initial=it==null?store:str(it,"store");if(initial!=null&&shops.contains(initial))spinner.setSelection(shops.indexOf(initial));spinner.setMinimumHeight(dp(48));form.addView(spinner);
        String[] photo={it==null?"":str(it,"photo")};photoField(form,photo);
        AlertDialog d=new AppDialogs(this).setTitle(it==null?"Přidat položku":"Upravit položku").setView(scrollForm(form)).setNegativeButton("Zrušit",null).setPositiveButton("Uložit",null).create();
        AppDialogs.onShow(d,()->d.getButton(-1).setOnClickListener(v->{String title=value(n);if(title.isEmpty()){n.setError("Zadejte položku");return;}String sh=(String)spinner.getSelectedItem();if(it==null)createItem(id,title,value(quantity),value(note),sh,photo[0]);else {Map<String,Object> changes=new HashMap<>();changes.put("name",title);changes.put("quantity",value(quantity));changes.put("note",value(note));changes.put("store",sh);changes.put("photo",photo[0]);itemRef(id).document(it.getId()).update(changes).addOnFailureListener(this,this::fail);}d.dismiss();}));d.show();
    }
    private void createItem(String id,String n,String q,String note,String sh,String photo){
        Map<String,Object> data=new HashMap<>();data.put("name",n);data.put("photo",photo);data.put("quantity",q);data.put("note",note);data.put("store",sh);data.put("author",name);data.put("authorUid",uid);data.put("done",false);data.put("archived",false);data.put("createdAt",FieldValue.serverTimestamp());data.put("doneBy","");data.put("doneAt",null);data.put("archivedAt",null);itemRef(id).add(data).addOnFailureListener(this,this::fail);
    }
    private void repeatItem(String id,DocumentSnapshot it){createItem(id,str(it,"name"),str(it,"quantity"),str(it,"note"),str(it,"store"),str(it,"photo"));toast("Položka znovu přidána do nákupu");}
    private void addStore(String id){EditText e=field("Název obchodu","",80);LinearLayout l=column();pad(l,20);l.addView(e);AlertDialog dialog=new AppDialogs(this).setTitle("Přidat obchod").setView(l).setNegativeButton("Zrušit",null).setPositiveButton("Přidat",null).create();AppDialogs.onShow(dialog,()->dialog.getButton(-1).setOnClickListener(w->{String n=value(e);if(n.isEmpty()){e.setError("Zadejte obchod");return;}DocumentSnapshot d=currentBasket();if(d!=null&&stores(d).stream().anyMatch(x->x.equalsIgnoreCase(n))){e.setError("Obchod už existuje");return;}basketRef(id).update("stores",FieldValue.arrayUnion(n)).addOnFailureListener(this,this::fail);dialog.dismiss();}));dialog.show();}
    private void finishPurchase(String id,List<DocumentSnapshot> visible){
        List<DocumentSnapshot> checked=new ArrayList<>();for(DocumentSnapshot i:visible)if(yes(i,"done"))checked.add(i);
        if(checked.isEmpty()){toast("Nejdříve odškrtněte zakoupené položky.");return;}
        new AppDialogs(this).setTitle("Dokončit nákup").setMessage("Přesunout "+checked.size()+" zakoupených položek do historie? Nezakoupené zůstanou v seznamu.").setNegativeButton("Zrušit",null).setPositiveButton("Dokončit",(d,w)->{
            // Each batch is independently atomic; Firestore permits at most 500 writes.
            for(int start=0;start<checked.size();start+=400){WriteBatch batch=db.batch();for(int k=start;k<Math.min(start+400,checked.size());k++){DocumentReference ref=itemRef(id).document(checked.get(k).getId());Map<String,Object> m=new HashMap<>();m.put("archived",true);m.put("archivedAt",FieldValue.serverTimestamp());batch.update(ref,m);}batch.commit().addOnFailureListener(this,this::fail);}
        }).show();
    }
    private void invite(String id){invite(id,false);}
    private void invite(String id,boolean isWallet){
        new AppDialogs(this).setTitle("Pozvánkový kód").setMessage((isWallet?"Sdílejte pouze s lidmi, kteří mají mít přístup k peněžence.":"Sdílejte pouze s lidmi, kteří mají mít přístup ke košíku.")+"\n\n"+id)
        .setNegativeButton("Zavřít",null).setNeutralButton("Kopírovat",(d,w)->{((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Pozvánka",id));toast("Kód zkopírován");})
        .setPositiveButton("Sdílet",(d,w)->{Intent i=new Intent(Intent.ACTION_SEND);i.setType("text/plain");i.putExtra(Intent.EXTRA_TEXT,"Připoj se "+(isWallet?"ke sdílené peněžence ":"")+"v aplikaci Společný nákup pomocí kódu: "+id);startActivity(Intent.createChooser(i,"Sdílet pozvánku"));}).show();
    }
    private final Set<String> deletingNow=new HashSet<>();
    private void basketMenu(DocumentSnapshot original){
        DocumentSnapshot b=findBasket(original.getId());if(b==null)return;if(walletScope(b)){walletGroupMenu(b);return;}
        boolean owner=uid.equals(str(b,"owner"));
        if(yes(b,"deleting")){
            if(owner)new AppDialogs(this).setTitle("Nedokončené mazání").setMessage("Košík se již ruší. Dokončete odstranění všech jeho položek, historie, fotografií, poukazů a karet.").setNegativeButton("Později",null).setPositiveButton("Dokončit mazání",(d,w)->deleteBasket(b)).show();
            return;
        }
        if(owner){
            new AppDialogs(this).setTitle(str(b,"name")).setItems(new String[]{"Přejmenovat košík",yes(b,"shared")?"Změnit na soukromý":"Změnit na sdílený","Smazat košík","Převést na peněženku"},(d,n)->{
                if(n==0){EditText e=field("Název",str(b,"name"),80);new AppDialogs(this).setTitle("Přejmenovat košík").setView(fieldBox(e)).setNegativeButton("Zrušit",null).setPositiveButton("Uložit",(a,w)->{if(!value(e).isEmpty())basketRef(b.getId()).update("name",value(e)).addOnFailureListener(this,this::fail);}).show();}
                else if(n==1)changeBasketType(b);
                else if(n==3)convertLegacy(b,true);
                else new AppDialogs(this).setTitle("Trvale smazat košík?").setMessage("Košík „"+str(b,"name")+"“ včetně nákupních položek, historie, fotografií, poukazů, kuponů a karet bude odstraněn pro všechny členy. Tuto akci nelze vrátit. Je nutné připojení k internetu.").setNegativeButton("Zrušit",null).setPositiveButton("Trvale smazat",(a,w)->deleteBasket(b)).show();
            }).show();
        }else if(yes(b,"shared")){
            new AppDialogs(this).setTitle(str(b,"name")).setItems(new String[]{"Opustit košík"},(d,n)->new AppDialogs(this).setMessage("Opravdu chcete opustit košík? Ostatním členům zůstane zachován.").setNegativeButton("Zrušit",null).setPositiveButton("Opustit",(a,w)->{basketRef(b.getId()).update("memberIds",FieldValue.arrayRemove(uid)).addOnFailureListener(this,this::fail);if(b.getId().equals(basketId))goHome();}).show()).show();
        }
    }
    private void changeBasketType(DocumentSnapshot b){
        boolean shared=!yes(b,"shared");boolean isWallet=walletScope(b);
        String message=isWallet?(shared?"Peněženku budete moci sdílet pozvánkou. Dřívější pozvánkový kód bude znovu platný.":"Ostatní členové ztratí přístup k této peněžence, všechny záznamy zůstanou vám. Již uložené kopie na jiných zařízeních nelze vzdáleně odstranit."):shared?"Košík můžete sdílet pozvánkou. Pokud už byl dříve sdílený, dřívější pozvánkový kód bude znovu platný.":"Ostatní členové ztratí přístup ke košíku, jeho položkám, historii, poukazům i kartám. Košík i jeho obsah zůstanou vám. Již uložené kopie na jiných zařízeních nelze vzdáleně odstranit.";
        new AppDialogs(this).setTitle(isWallet?(shared?"Změnit na sdílenou?":"Změnit na soukromou?"):(shared?"Změnit na sdílený?":"Změnit na soukromý?")).setMessage(message).setNegativeButton("Zrušit",null).setPositiveButton("Změnit",(d,w)->{
            Map<String,Object> changes=new HashMap<>();changes.put("shared",shared);changes.put("memberIds",Collections.singletonList(uid));
            db.runTransaction(tx->{DocumentSnapshot latest=tx.get(b.getReference());if(!latest.exists()||yes(latest,"deleting")||!uid.equals(str(latest,"owner")))throw new IllegalStateException("Košík již není dostupný.");
                if(yes(latest,"shared")!=shared)tx.update(b.getReference(),changes);return null;
            }).addOnSuccessListener(this,x->{toast(isWallet?(shared?"Peněženka je nyní sdílená.":"Peněženka je nyní soukromá."):(shared?"Košík je nyní sdílený.":"Košík je nyní soukromý."));if(isWallet&&walletOpen)openWallet(shared);if(shared)invite(b.getId(),isWallet);}).addOnFailureListener(this,this::fail);
        }).show();
    }
    private void deleteBasket(DocumentSnapshot b){
        String id=b.getId();if(!deletingNow.add(id)){toast("Mazání již probíhá.");return;}
        if(id.equals(basketId))goHome();toast(walletScope(b)?"Mažu peněženku, vyčkejte…":"Mažu košík, vyčkejte…");
        DocumentReference ref=b.getReference();Map<String,Object> mark=new HashMap<>();mark.put("deleting",true);mark.put("shared",false);mark.put("memberIds",Collections.singletonList(uid));
        db.runTransaction(tx->{DocumentSnapshot current=tx.get(ref);if(!current.exists()||!uid.equals(str(current,"owner")))throw new IllegalStateException("Košík nelze smazat.");
            if(!yes(current,"deleting"))tx.update(ref,mark);return null;
        }).addOnSuccessListener(x->purgeCollection(ref,0)).addOnFailureListener(e->deleteFailed(id,e));
    }
    private void purgeCollection(DocumentReference ref,int index){
        String[] collections={"items","wallet"};
        if(index==collections.length){
            Map<String,Object> tombstone=new HashMap<>();tombstone.put("owner",uid);tombstone.put("memberIds",Collections.emptyList());tombstone.put("deleted",true);
            ref.set(tombstone).addOnSuccessListener(x->{deletingNow.remove(ref.getId());toast("Smazání dokončeno.");}).addOnFailureListener(e->deleteFailed(ref.getId(),e));return;
        }
        ref.collection(collections[index]).limit(8).get(Source.SERVER).addOnSuccessListener(snap->{
            if(snap.isEmpty()){purgeCollection(ref,index+1);return;}
            WriteBatch batch=db.batch();for(DocumentSnapshot entry:snap.getDocuments())batch.delete(entry.getReference());
            batch.commit().addOnSuccessListener(x->purgeCollection(ref,index)).addOnFailureListener(e->deleteFailed(ref.getId(),e));
        }).addOnFailureListener(e->deleteFailed(ref.getId(),e));
    }
    private void deleteFailed(String id,Exception error){deletingNow.remove(id);toast("Mazání nebylo dokončeno. Zkontrolujte připojení a zkuste znovu. "+error.getLocalizedMessage());}
    private void settings(){
        List<String> labels=new ArrayList<>(Arrays.asList("Změnit jméno","O aplikaci","Zkontrolovat aktualizace","Upozornění na expiraci"));DocumentSnapshot b=currentBasket();
        if(b!=null)labels.add("Správa košíku");
        new AppDialogs(this).setTitle("Nastavení").setItems(labels.toArray(new String[0]),(d,n)->{
            if(n==0){EditText e=field("Jméno",name,60);new AppDialogs(this).setTitle("Změnit jméno").setView(fieldBox(e)).setNegativeButton("Zrušit",null).setPositiveButton("Uložit",(a,w)->{if(!value(e).isEmpty()){name=value(e);prefs.edit().putString("name",name).apply();if(walletOpen)renderWallet();else if(basketId==null)renderHome();else renderCurrent();}}).show();}
            else if(n==1){new AppDialogs(this).setTitle("Společný nákup "+BuildConfig.VERSION_NAME).setMessage("Jan Carbol / OpenAI\n\nAnonymní Firebase účet je vázán na tuto instalaci. Při smazání dat aplikace může být přístup k soukromým košíkům ztracen.\n\nZdrojový kód a verze: GitHub.").setNegativeButton("Zavřít",null).setPositiveButton("GitHub",(a,w)->startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://github.com/carbik007/Spolecny-nakup/releases")))).show();}
            else if(n==2){checkUpdates(true);}
            else if(n==3){expirySettings();}
            else if(b!=null)basketMenu(b);
        }).show();
    }
    private ScrollView scrollForm(LinearLayout form){ScrollView scroll=new ScrollView(this);scroll.addView(form);return scroll;}
    private ImageView thumbnail(String photo,int size){
        ImageView view=new ImageView(this);view.setImageBitmap(Photos.thumbnail(photo,dp(size)));view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));view.setContentDescription("Zobrazit fotografii");view.setOnClickListener(v->photos.show(photo));return view;
    }
    private void photoField(LinearLayout form,String[] photo){
        gap(form,10);LinearLayout holder=column();form.addView(holder);
        Runnable[] redraw=new Runnable[1];redraw[0]=()->{
            holder.removeAllViews();LinearLayout actions=row();
            weighted(actions,btn(photo[0].isEmpty()?"Přidat fotografii":"Změnit fotografii",false,()->photos.choose(p->{photo[0]=p;redraw[0].run();})));
            if(!photo[0].isEmpty()){holder.addView(thumbnail(photo[0],100));weighted(actions,btn("Odebrat",false,()->{photo[0]="";redraw[0].run();}));}
            holder.addView(actions);
        };redraw[0].run();
    }
    private void renderCurrent(){DocumentSnapshot b=currentBasket();if(b!=null&&(yes(b,"deleting")||walletScope(b))){goHome();return;}if(walletOpen)renderWallet();else renderBasket();}
    private void backScreen(){goHome();}
    private void closeWalletListener(){
        for(ListenerRegistration r:walletListeners.values())r.remove();
        walletListeners.clear();walletDocs.clear();walletMeta.clear();walletErrors.clear();wallet.clear();
        walletLoaded=false;walletCache=false;walletPending=false;
    }
    private CollectionReference walletRef(String id){return basketRef(id).collection("wallet");}
    private int walletTab=-1;
    private static final String[] WALLET_TYPES={"gift","coupon","loyalty"};
    private static final String[] WALLET_NAMES={"Dárkové poukazy","Slevové kupony","Věrnostní karty"};
    private static final String[] FORMATS={"Ručně / bez čárového kódu","EAN_13","EAN_8","CODE_128","CODE_39","UPC_A","UPC_E","QR_CODE","ITF","CODABAR","DATA_MATRIX","AZTEC","PDF_417"};
    private void openWallet(boolean shared){
        closeDashboard();if(itemsListener!=null){itemsListener.remove();itemsListener=null;}
        basketId=null;store=null;history=false;items.clear();closeWalletListener();
        walletOpen=true;walletShared=shared;walletTab=-1;syncWalletListeners();renderWallet();
        if(!prefs.getBoolean("expiry_explained",false)){
            prefs.edit().putBoolean("expiry_explained",true).apply();
            new AppDialogs(this).setTitle("Připomenutí platnosti").setMessage("Chcete dostávat upozornění na nevyužité poukazy a kupony, kterým končí platnost? Předstih lze změnit v nastavení.").setNegativeButton("Ne",null).setPositiveButton("Povolit",(d,w)->enableExpiry()).show();
        }
    }
    private void syncWalletListeners(){
        if(!walletOpen)return;
        Set<String> desired=new HashSet<>();
        for(DocumentSnapshot b:baskets)if(!yes(b,"deleting")&&yes(b,"shared")==walletShared)desired.add(b.getId());
        for(String id:new ArrayList<>(walletListeners.keySet()))if(!desired.contains(id)){
            walletListeners.remove(id).remove();walletDocs.remove(id);walletMeta.remove(id);walletErrors.remove(id);
        }
        for(String id:desired)if(!walletListeners.containsKey(id)){
            ListenerRegistration registration=walletRef(id).addSnapshotListener(MetadataChanges.INCLUDE,(snap,error)->{
                DocumentSnapshot b=findBasket(id);
                if(!walletOpen||b==null||yes(b,"deleting")||yes(b,"shared")!=walletShared||isFinishing())return;
                if(error!=null){walletDocs.remove(id);walletMeta.remove(id);walletErrors.add(id);refreshWallet();renderWallet();return;}
                if(snap==null)return;walletErrors.remove(id);walletDocs.put(id,snap.getDocuments());walletMeta.put(id,snap.getMetadata());refreshWallet();renderWallet();
            });
            walletListeners.put(id,registration);
        }
        refreshWallet();
    }
    private void refreshWallet(){
        wallet.clear();walletCache=cache;walletPending=pending;
        for(List<DocumentSnapshot> docs:walletDocs.values())wallet.addAll(docs);
        for(SnapshotMetadata m:walletMeta.values()){walletCache|=m.isFromCache();walletPending|=m.hasPendingWrites();}
        walletLoaded=basketsLoaded&&walletMeta.size()+walletErrors.size()>=walletListeners.size();
    }
    private List<DocumentSnapshot> walletGroups(boolean shared){
        List<DocumentSnapshot> groups=new ArrayList<>();
        for(DocumentSnapshot b:baskets)if(walletScope(b)&&!yes(b,"deleting")&&yes(b,"shared")==shared)groups.add(b);
        return groups;
    }
    private void addWalletEntry(){
        if(walletTab>=0)chooseWalletDestination(WALLET_TYPES[walletTab]);else
            new AppDialogs(this).setTitle("Co přidat?").setItems(new String[]{"Dárkový poukaz","Slevový kupon","Věrnostní karta"},(d,i)->chooseWalletDestination(WALLET_TYPES[i])).show();
    }
    private void chooseWalletDestination(String type){
        if(!basketsLoaded){toast("Počkejte na načtení peněženky.");return;}
        List<DocumentSnapshot> groups=walletGroups(walletShared);
        if(groups.isEmpty()){
            if(walletShared)newSharedWallet(id->editWallet(null,id,type));
            else createWalletScope(false,"Soukromá peněženka",id->editWallet(null,id,type));
        }else if(groups.size()==1||!walletShared)editWallet(null,groups.get(0).getId(),type);
        else new AppDialogs(this).setTitle("S kým záznam sdílet?").setItems(groups.stream().map(b->str(b,"name")).toArray(String[]::new),(d,i)->editWallet(null,groups.get(i).getId(),type)).show();
    }
    private boolean walletCreating=false;
    private void createWalletScope(boolean shared,String title,java.util.function.Consumer<String> ready){
        if(walletCreating){toast("Peněženka se již vytváří.");return;}walletCreating=true;
        String id=UUID.randomUUID().toString().replace("-","");
        Map<String,Object> data=new HashMap<>();data.put("name",title);data.put("kind","wallet");data.put("owner",uid);data.put("shared",shared);
        data.put("memberIds",Collections.singletonList(uid));data.put("stores",Collections.emptyList());data.put("createdAt",FieldValue.serverTimestamp());
        toast("Vytvářím "+(shared?"sdílenou":"soukromou")+" peněženku…");
        basketRef(id).set(data).addOnSuccessListener(this,x->{walletCreating=false;if(walletOpen&&walletShared==shared)ready.accept(id);}).addOnFailureListener(this,e->{walletCreating=false;fail(e);});
    }
    private void newSharedWallet(java.util.function.Consumer<String> ready){
        EditText title=field("Název skupiny","Rodina",80);LinearLayout l=column();pad(l,20);l.addView(title);
        AlertDialog d=new AppDialogs(this).setTitle("Nová sdílená peněženka").setView(l).setNegativeButton("Zrušit",null).setPositiveButton("Vytvořit",null).create();
        AppDialogs.onShow(d,()->d.getButton(-1).setOnClickListener(v->{if(value(title).isEmpty()){title.setError("Zadejte název");return;}createWalletScope(true,value(title),ready);d.dismiss();}));d.show();
    }
    private void walletSharing(){
        List<DocumentSnapshot> groups=new ArrayList<>();for(DocumentSnapshot b:baskets)if(walletScope(b)&&(yes(b,"shared")==walletShared||walletShared&&yes(b,"deleting")))groups.add(b);
        List<String> options=new ArrayList<>();
        if(walletShared){options.add("Nová sdílená peněženka");options.add("Připojit se pozvánkou");}
        for(DocumentSnapshot b:groups)options.add(str(b,"name")+(yes(b,"deleting")?" · nedokončené mazání":""));
        if(options.isEmpty()){toast("Žádná peněženka k nastavení.");return;}
        new AppDialogs(this).setTitle(walletShared?"Správa sdílení":"Správa soukromé peněženky").setItems(options.toArray(new String[0]),(d,n)->{
            if(walletShared&&n==0){newSharedWallet(id->invite(id,true));return;}if(walletShared&&n==1){joinByCode(true);return;}
            walletGroupMenu(groups.get(n-(walletShared?2:0)));
        }).show();
    }
    private void walletGroupMenu(DocumentSnapshot b){
        if(yes(b,"deleting")){new AppDialogs(this).setTitle("Nedokončené mazání").setMessage("Dokončit smazání peněženky?").setNegativeButton("Později",null).setPositiveButton("Dokončit",(d,w)->deleteBasket(b)).show();return;}
        boolean owner=uid.equals(str(b,"owner"));
        List<String> actions=new ArrayList<>();if(yes(b,"shared"))actions.add("Pozvat člena");
        if(owner){actions.add("Přejmenovat");actions.add(yes(b,"shared")?"Změnit na soukromou":"Změnit na sdílenou");actions.add("Smazat peněženku");}else actions.add("Opustit peněženku");
        new AppDialogs(this).setTitle(str(b,"name")).setItems(actions.toArray(new String[0]),(d,n)->{
            String action=actions.get(n);
            if(action.equals("Pozvat člena"))invite(b.getId(),true);
            else if(action.equals("Přejmenovat")){EditText e=field("Název",str(b,"name"),80);new AppDialogs(this).setTitle("Přejmenovat peněženku").setView(fieldBox(e)).setNegativeButton("Zrušit",null).setPositiveButton("Uložit",(a,w)->{if(!value(e).isEmpty())b.getReference().update("name",value(e)).addOnFailureListener(this,this::fail);}).show();}
            else if(action.startsWith("Změnit"))changeBasketType(b);
            else if(owner)new AppDialogs(this).setTitle("Smazat peněženku?").setMessage("Všechny její poukazy, kupony a karty budou odstraněny pro všechny členy. Tuto akci nelze vrátit.").setNegativeButton("Zrušit",null).setPositiveButton("Smazat",(a,w)->deleteBasket(b)).show();
            else new AppDialogs(this).setTitle("Opustit peněženku?").setMessage("Ostatním členům záznamy zůstanou.").setNegativeButton("Zrušit",null).setPositiveButton("Opustit",(a,w)->b.getReference().update("memberIds",FieldValue.arrayRemove(uid)).addOnFailureListener(this,this::fail)).show();
        }).show();
    }
    private void maybeConvertLegacy(DocumentSnapshot b){
        if(walletScope(b)||yes(b,"deleting")||!uid.equals(str(b,"owner")))return;
        String n=java.text.Normalizer.normalize(str(b,"name"),java.text.Normalizer.Form.NFD).replaceAll("\\p{M}","").toLowerCase(Locale.ROOT).trim();
        if(!(n.equals("vernostni karty")||n.equals("vernosnti karty")))return;
        if(!migrationChecked.add(b.getId()))return;
        convertLegacy(b,false);
    }
    private void convertLegacy(DocumentSnapshot b,boolean manual){
        if(!uid.equals(str(b,"owner"))||walletScope(b)||yes(b,"deleting"))return;
        itemRef(b.getId()).limit(1).get(Source.SERVER).addOnSuccessListener(this,itemsSnap->{
            if(!itemsSnap.isEmpty()){if(manual)toast("Tento košík obsahuje nákupní položky nebo historii. Nelze jej převést.");return;}
            walletRef(b.getId()).limit(1).get(Source.SERVER).addOnSuccessListener(this,entries->{
                if(entries.isEmpty()){if(manual)toast("Košík neobsahuje žádné karty, poukazy ani kupony.");return;}
                Runnable convert=()->b.getReference().update("kind","wallet").addOnSuccessListener(this,x->{toast("Poukazy a karty byly převedeny do samostatné peněženky.");}).addOnFailureListener(this,e->{if(manual)fail(e);else migrationChecked.remove(b.getId());});
                if(manual)new AppDialogs(this).setTitle("Převést na peněženku?").setMessage("Nákupní košík zmizí ze seznamu košíků. Všechny poukazy, kupony, karty, členové a pozvánka zůstanou zachovány.").setNegativeButton("Zrušit",null).setPositiveButton("Převést",(d,w)->convert.run()).show();else convert.run();
            }).addOnFailureListener(this,e->{if(manual)fail(e);else migrationChecked.remove(b.getId());});
        }).addOnFailureListener(this,e->{if(manual)fail(e);else migrationChecked.remove(b.getId());});
    }
    private static long remainingDays(String date){return ExpiryStatus.days(date,java.time.LocalDate.now());}
    private void renderWallet(){
        if(!walletOpen)return;
        shell("Poukazy a karty",true);status.setText((walletShared?"Sdílené":"Soukromé")+" · "+(walletPending?"Čeká na synchronizaci":walletCache?"Offline":!walletErrors.isEmpty()?"Některé záznamy nelze načíst":walletLoaded?"Synchronizováno":"Načítání"));
        LinearLayout scope=row();weighted(scope,btn("Soukromé",!walletShared,()->openWallet(false)));weighted(scope,btn("Sdílené",walletShared,()->openWallet(true)));body.addView(scope);
        if(walletShared||baskets.stream().anyMatch(b->walletScope(b)&&!yes(b,"shared")))body.addView(btn(walletShared?"Správa sdílení":"Správa peněženky",false,this::walletSharing));gap(body,8);
        LinearLayout tabs=row();
        for(int i=-1;i<WALLET_TYPES.length;i++){final int index=i;Button tab=btn(new String[]{"Vše","Poukazy","Kupony","Karty"}[i+1],walletTab==i,()->{walletTab=index;renderWallet();});tab.setTextSize(13);tab.setPadding(dp(4),dp(8),dp(4),dp(8));weighted(tabs,tab);}body.addView(tabs);gap(body,12);
        ArrayList<DocumentSnapshot> entries=new ArrayList<>();for(DocumentSnapshot d:wallet)if(walletTab<0||WALLET_TYPES[walletTab].equals(str(d,"type")))entries.add(d);
        entries.sort(Comparator.comparing((DocumentSnapshot d)->yes(d,"used")).thenComparingLong(d->remainingDays(str(d,"expiry"))).thenComparing(d->str(d,"title")));
        if(entries.isEmpty()){LinearLayout c=card(body);c.addView(txt(walletLoaded?"Zatím žádné položky":"Načítám…",17,DARK,true));}
        for(DocumentSnapshot d:entries){
            LinearLayout c=card(body);LinearLayout r=row();LinearLayout info=column();info.addView(txt(str(d,"title"),19,DARK,true));String shop=str(d,"store");if(!shop.isEmpty()){r.addView(shopImage(shop,44));info.addView(txt(shop,14,GRAY,false));}
            String typeLabel="gift".equals(str(d,"type"))?"Dárkový poukaz":"coupon".equals(str(d,"type"))?"Slevový kupon":"Věrnostní karta";
            if(walletTab<0)info.addView(txt(typeLabel,12,GRAY,false));
            if(walletShared){DocumentSnapshot parent=findBasket(d.getReference().getParent().getParent().getId());if(walletScope(parent))info.addView(txt("Sdíleno: "+str(parent,"name"),12,GRAY,false));else if(parent!=null)info.addView(txt("Sdílený záznam z dřívější verze",12,GRAY,false));}
            if(!str(d,"amount").isEmpty())info.addView(txt(str(d,"amount"),17,GREEN,true));
            String expiry=str(d,"expiry");long days=remainingDays(expiry);
            if(yes(d,"used"))info.addView(txt("Využito",14,GRAY,true));
            else if(!expiry.isEmpty()){TextView validity=txt("Platnost do "+expiry+" · "+ExpiryStatus.label(days),13,expiryColor(days),true);validity.setPadding(dp(6),dp(4),dp(6),dp(4));validity.setBackground(shape(expiryBackground(days),6,0));info.addView(validity);}
            if(!str(d,"note").isEmpty())info.addView(txt(str(d,"note"),14,GRAY,false));
            r.addView(info,new LinearLayout.LayoutParams(0,-2,1));if(!str(d,"photo").isEmpty())r.addView(thumbnail(str(d,"photo"),65));r.addView(btn("⋮",false,()->walletMenu(d)));c.addView(r);
            if(!str(d,"code").isEmpty()||!str(d,"photo").isEmpty()){gap(c,8);c.addView(btn("Zobrazit kód / kartu",false,()->showWalletCode(d)));}
            else info.setOnClickListener(v->editWallet(d));
        }
        root.addView(btn(walletTab<0?"+ Přidat":("+ Přidat "+new String[]{"poukaz","kupon","kartu"}[walletTab]),true,this::addWalletEntry));
    }
    private void walletMenu(DocumentSnapshot d){
        boolean loyalty="loyalty".equals(str(d,"type"));
        String[] options=loyalty?new String[]{"Upravit","Smazat"}:new String[]{"Upravit",yes(d,"used")?"Označit jako nevyužité":"Označit jako využité","Smazat"};
        final DocumentReference ref=d.getReference();
        new AppDialogs(this).setTitle(str(d,"title")).setItems(options,(a,i)->{
            if(i==0)editWallet(d);else if(!loyalty&&i==1)ref.update("used",!yes(d,"used")).addOnFailureListener(this,this::fail);
            else new AppDialogs(this).setMessage("Smazat tento záznam pro všechny, kteří k němu mají přístup?").setNegativeButton("Zrušit",null).setPositiveButton("Smazat",(x,y)->ref.delete().addOnFailureListener(this,this::fail)).show();
        }).show();
    }
    private void selectFormat(Spinner spinner,String format){if(spinner==null)return;for(int i=1;i<FORMATS.length;i++)if(FORMATS[i].equals(format)){spinner.setSelection(i);return;}spinner.setSelection(0);}
    private void editWallet(DocumentSnapshot item){if(item!=null)editWallet(item,item.getReference().getParent().getParent().getId(),str(item,"type"));}
    private void editWallet(DocumentSnapshot item,String id,String type){
        boolean loyalty=type.equals("loyalty");
        LinearLayout form=column();pad(form,20);
        EditText title=field("Název",item==null?"":str(item,"title"),100);
        AutoCompleteTextView shop=new AutoCompleteTextView(this);shop.setHint("Obchod");shop.setSingleLine(true);shop.setTextSize(16);shop.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});shop.setText(item==null?"":str(item,"store"));shop.setAdapter(shopAdapter(Arrays.asList(DEFAULT_STORES),android.R.layout.simple_dropdown_item_1line));shop.setThreshold(1);AppDialogs.input(shop);
        form.addView(title);form.addView(shop);
        EditText amount=field(type.equals("gift")?"Hodnota / zbývající hodnota":"Sleva (např. 20 %)",item==null?"":str(item,"amount"),80);if(!loyalty)form.addView(amount);
        String[] expiry={item==null?"":str(item,"expiry")};LinearLayout dates=row();Button date=btn(expiry[0].isEmpty()?"Platnost: bez omezení":expiry[0],false,()->{});
        date.setOnClickListener(v->{java.time.LocalDate selected=expiry[0].isEmpty()?java.time.LocalDate.now():java.time.LocalDate.parse(expiry[0]);
            DatePickerDialog picker=new DatePickerDialog(this,(p,y,m,d)->{expiry[0]=java.time.LocalDate.of(y,m+1,d).toString();date.setText(expiry[0]);},selected.getYear(),selected.getMonthValue()-1,selected.getDayOfMonth());picker.show();AppDialogs.style(picker);});
        weighted(dates,date);weighted(dates,btn("Bez data",false,()->{expiry[0]="";date.setText("Platnost: bez omezení");}));form.addView(dates);
        EditText code=field("EAN / čárový kód / kód kuponu",item==null?"":str(item,"code"),500);form.addView(code);
        Spinner format=new Spinner(this);ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,FORMATS);adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);format.setAdapter(adapter);selectFormat(format,item==null?"":str(item,"format"));form.addView(format);
        form.addView(btn("Naskenovat čárový kód / EAN",false,()->{
            scanTarget=code;scanFormat=format;new com.google.zxing.integration.android.IntentIntegrator(this).setPrompt("Namiřte na čárový nebo QR kód").setBeepEnabled(false).setOrientationLocked(false).initiateScan();
        }));
        EditText note=field("Poznámka / podmínky",item==null?"":str(item,"note"),300);form.addView(note);
        String[] photo={item==null?"":str(item,"photo")};photoField(form,photo);
        AlertDialog dialog=new AppDialogs(this).setTitle(item==null?"Přidat záznam":"Upravit záznam").setView(scrollForm(form)).setNegativeButton("Zrušit",null).setPositiveButton("Uložit",null).create();
        AppDialogs.onShow(dialog,()->dialog.getButton(-1).setOnClickListener(v->{
            if(value(title).isEmpty()){title.setError("Zadejte název");return;}
            Map<String,Object> data=new HashMap<>();data.put("title",value(title));data.put("store",value(shop));data.put("type",type);data.put("expiry",expiry[0]);data.put("amount",loyalty?"":value(amount));data.put("code",value(code));
            String fmt=format.getSelectedItemPosition()==0?"":(String)format.getSelectedItem();
            if(loyalty&&fmt.isEmpty()&&value(code).matches("[0-9]{13}")&&barcode(value(code),"EAN_13")!=null)fmt="EAN_13";else if(loyalty&&fmt.isEmpty()&&value(code).matches("[0-9]{8}")&&barcode(value(code),"EAN_8")!=null)fmt="EAN_8";
            if(!fmt.isEmpty()&&!value(code).isEmpty()){if(barcode(value(code),fmt)==null){code.setError("Kód neodpovídá zvolenému formátu");return;}}
            data.put("format",fmt);data.put("note",value(note));data.put("photo",photo[0]);
            if(item==null){data.put("used",false);data.put("authorUid",uid);data.put("createdAt",FieldValue.serverTimestamp());walletRef(id).add(data).addOnFailureListener(this,this::fail);}
            else item.getReference().update(data).addOnFailureListener(this,this::fail);dialog.dismiss();
        }));dialog.show();
    }
    private android.graphics.Bitmap barcode(String code,String fmt){
        try{
            com.google.zxing.BarcodeFormat f=com.google.zxing.BarcodeFormat.valueOf(fmt);
            boolean square=f==com.google.zxing.BarcodeFormat.QR_CODE||f==com.google.zxing.BarcodeFormat.DATA_MATRIX||f==com.google.zxing.BarcodeFormat.AZTEC;
            com.google.zxing.common.BitMatrix bits=new com.google.zxing.MultiFormatWriter().encode(code,f,square?650:1000,square?650:320);
            int w=bits.getWidth(),h=bits.getHeight();int[] colors=new int[w*h];
            for(int y=0;y<h;y++)for(int x=0;x<w;x++)colors[y*w+x]=bits.get(x,y)?Color.BLACK:Color.WHITE;
            return android.graphics.Bitmap.createBitmap(colors,w,h,android.graphics.Bitmap.Config.ARGB_8888);
        }catch(Exception e){return null;}
    }
    private void showWalletCode(DocumentSnapshot d){
        LinearLayout l=column();pad(l,16);String code=str(d,"code"),fmt=str(d,"format");
        String shop=str(d,"store");if(!shop.isEmpty()){LinearLayout shopRow=row();shopRow.addView(shopImage(shop,48));shopRow.addView(txt(shop,15,GRAY,false));l.addView(shopRow);}
        if(!str(d,"amount").isEmpty())l.addView(txt(str(d,"amount"),20,GREEN,true));
        String expiry=str(d,"expiry");long days=remainingDays(expiry);if(yes(d,"used"))l.addView(chip("Využito",GRAY,Color.rgb(235,238,235)));
        else if(!expiry.isEmpty()){l.addView(txt("Platnost do "+expiry+" · "+ExpiryStatus.label(days),15,expiryColor(days),true));}
        if(!str(d,"note").isEmpty())l.addView(txt(str(d,"note"),14,GRAY,false));gap(l,8);
        if(!code.isEmpty()){
            android.graphics.Bitmap bitmap=barcode(code,fmt);
            if(bitmap!=null){ImageView image=new ImageView(this);image.setImageBitmap(bitmap);image.setAdjustViewBounds(true);image.setBackgroundColor(Color.WHITE);l.addView(image,new LinearLayout.LayoutParams(-1,-2));}
            TextView t=txt(code,20,DARK,true);t.setGravity(Gravity.CENTER);t.setTextIsSelectable(true);l.addView(t);gap(l,8);
            l.addView(btn("Kopírovat kód",false,()->{((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Kód",code));toast("Zkopírováno");}));
        }
        if(!str(d,"photo").isEmpty()){gap(l,8);ImageView img=new ImageView(this);img.setImageBitmap(Photos.bitmap(str(d,"photo")));img.setAdjustViewBounds(true);img.setOnClickListener(v->photos.show(str(d,"photo")));l.addView(img);}
        AlertDialog dialog=new AppDialogs(this).setTitle(str(d,"title")).setView(scrollForm(l)).setNeutralButton("Upravit",(x,w)->editWallet(d)).setPositiveButton("Zavřít",null).create();
        dialog.show();Window window=dialog.getWindow();if(window!=null){WindowManager.LayoutParams params=window.getAttributes();params.screenBrightness=1f;window.setAttributes(params);}
    }
    private void enableExpiry(){
        prefs.edit().putBoolean("expiry_notifications",true).apply();
        if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},606);
        ExpiryWorker.schedule(this);
    }
    private void expirySettings(){
        LinearLayout form=column();pad(form,20);form.addView(txt("Upozornit před vypršením platnosti",16,DARK,true));
        int[] days={3,7,14,30};String[] labels={"3 dny","7 dní","14 dní","30 dní"};RadioGroup options=new RadioGroup(this);
        for(int i=0;i<days.length;i++){RadioButton option=new RadioButton(this);option.setId(View.generateViewId());option.setText(labels[i]);option.setTag(days[i]);options.addView(option);if(days[i]==expiryDays())options.check(option.getId());}
        form.addView(options);gap(form,8);CheckBox notifications=new CheckBox(this);notifications.setText("Denní upozornění Androidu");notifications.setChecked(prefs.getBoolean("expiry_notifications",false));form.addView(notifications);
        form.addView(txt("Upozornění na úvodní obrazovce zůstávají viditelná i při vypnutých oznámeních telefonu.",13,GRAY,false));
        new AppDialogs(this).setTitle("Upozornění na expiraci").setView(form).setNegativeButton("Zrušit",null).setPositiveButton("Uložit",(d,w)->{
            View selected=options.findViewById(options.getCheckedRadioButtonId());int threshold=selected==null?7:(Integer)selected.getTag();
            prefs.edit().putInt("expiry_days",threshold).putBoolean("expiry_notifications",notifications.isChecked()).apply();
            if(notifications.isChecked())enableExpiry();else {androidx.work.WorkManager.getInstance(this).cancelUniqueWork("expiry");getSystemService(NotificationManager.class).cancel(110);}
            if(isHome())renderHome();else if(walletOpen)renderWallet();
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
                if(v!=null&&u!=null)new AppDialogs(this).setTitle("Dostupná aktualizace "+v)
                    .setMessage("Stáhne se podepsaná APK z GitHubu. Po stažení potvrďte instalaci aktualizace Androidem. Stávající košíky zůstanou zachovány.")
                    .setNegativeButton("Později",null).setPositiveButton("Stáhnout",(d,w)->startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(u)))).show();
                else if(manual)toast(err==null?"Máte aktuální verzi.":err);
            });
        }).start();
    }
    private void voice(AutoCompleteTextView field){speechTarget=field;Intent i=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);i.putExtra(RecognizerIntent.EXTRA_LANGUAGE,"cs-CZ");i.putExtra(RecognizerIntent.EXTRA_PROMPT,"Co koupit?");try{startActivityForResult(i,SPEECH);}catch(ActivityNotFoundException e){toast("Rozpoznávání řeči není na zařízení dostupné.");}}
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){super.onActivityResult(requestCode,resultCode,data);
        if(photos.result(requestCode,resultCode,data))return;
        com.google.zxing.integration.android.IntentResult scan=com.google.zxing.integration.android.IntentIntegrator.parseActivityResult(requestCode,resultCode,data);
        if(scan!=null){if(scan.getContents()!=null&&scanTarget!=null){scanTarget.setText(scan.getContents());selectFormat(scanFormat,scan.getFormatName());}scanTarget=null;scanFormat=null;return;}
        if(resultCode!=RESULT_OK||data==null)return;
        if(requestCode==PICK_CONFIG){try(InputStream in=getContentResolver().openInputStream(data.getData())){connect(readLimited(in));}catch(Exception e){showConfig("Soubor se nepodařilo načíst.");}}
        else if(requestCode==SPEECH&&speechTarget!=null){ArrayList<String> matches=data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);if(matches!=null&&!matches.isEmpty())speechTarget.setText(matches.get(0));speechTarget=null;}
    }
    @Override protected void onResume(){super.onResume();if(isHome())renderHome();else if(walletOpen)renderWallet();}
    @Override public void onBackPressed(){if(walletOpen||basketId!=null)backScreen();else super.onBackPressed();}
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){super.onRequestPermissionsResult(code,permissions,results);photos.permission(code,results);}
    @Override protected void onDestroy(){if(basketsListener!=null)basketsListener.remove();if(itemsListener!=null)itemsListener.remove();closeWalletListener();closeDashboard();super.onDestroy();}
}
