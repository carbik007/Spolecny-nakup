package cz.carbol.spolecnynakup;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.annotation.NonNull;
import androidx.work.*;
import com.google.firebase.*;
import com.google.firebase.auth.*;
import com.google.firebase.firestore.*;
import com.google.android.gms.tasks.Tasks;
import org.json.*;
import java.util.concurrent.TimeUnit;
import java.time.*;
import java.time.temporal.ChronoUnit;

public class ExpiryWorker extends Worker {
    public ExpiryWorker(@NonNull Context context,@NonNull WorkerParameters parameters){super(context,parameters);}
    static void schedule(Context context){
        Constraints constraints=new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("expiry",ExistingPeriodicWorkPolicy.KEEP,new PeriodicWorkRequest.Builder(ExpiryWorker.class,1,TimeUnit.DAYS).setConstraints(constraints).build());
    }
    @NonNull @Override public Result doWork(){
        Context c=getApplicationContext();android.content.SharedPreferences prefs=c.getSharedPreferences("nakup",Context.MODE_PRIVATE);
        if(!prefs.getBoolean("expiry_notifications",false))return Result.success();
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return Result.success();
        try{
            if(FirebaseApp.getApps(c).isEmpty()){
                JSONObject raw=new JSONObject(prefs.getString("firebase_config",""));JSONObject p=raw.getJSONObject("project_info");JSONArray clients=raw.getJSONArray("client");
                for(int i=0;i<clients.length();i++){JSONObject client=clients.getJSONObject(i),ci=client.getJSONObject("client_info");
                    if(!c.getPackageName().equals(ci.getJSONObject("android_client_info").getString("package_name")))continue;
                    FirebaseApp.initializeApp(c,new FirebaseOptions.Builder().setApplicationId(ci.getString("mobilesdk_app_id")).setProjectId(p.getString("project_id")).setApiKey(client.getJSONArray("api_key").getJSONObject(0).getString("current_key")).setGcmSenderId(p.getString("project_number")).build());break;
                }
            }
            FirebaseUser user=FirebaseAuth.getInstance().getCurrentUser();if(user==null)return Result.success();
            FirebaseFirestore db=FirebaseFirestore.getInstance();
            QuerySnapshot baskets=Tasks.await(db.collection("baskets").whereArrayContains("memberIds",user.getUid()).get(Source.SERVER),25,TimeUnit.SECONDS);
            int count=0;int threshold=ExpiryStatus.threshold(prefs.getInt("expiry_days",ExpiryStatus.DEFAULT_DAYS));
            for(DocumentSnapshot basket:baskets.getDocuments()){
                if(Boolean.TRUE.equals(basket.getBoolean("deleting")))continue;
                QuerySnapshot wallet=Tasks.await(basket.getReference().collection("wallet").whereEqualTo("used",false).get(Source.SERVER),25,TimeUnit.SECONDS);
                for(DocumentSnapshot entry:wallet.getDocuments()){
                    if("loyalty".equals(entry.getString("type")))continue;
                    String expiry=entry.getString("expiry");if(expiry==null||expiry.isEmpty())continue;
                    long days=ExpiryStatus.days(expiry,LocalDate.now());if(ExpiryStatus.approaching(days,threshold))count++;
                }
            }
            NotificationManager nm=c.getSystemService(NotificationManager.class);
            if(count==0){nm.cancel(110);return Result.success();}
            nm.createNotificationChannel(new NotificationChannel("expiry","Platnost poukazů",NotificationManager.IMPORTANCE_DEFAULT));
            PendingIntent intent=PendingIntent.getActivity(c,110,new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            nm.notify(110,new Notification.Builder(c,"expiry").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Poukazy a kupony končí").setContentText("Počet nevyužitých záznamů s platností do "+threshold+" dnů: "+count).setAutoCancel(true).setContentIntent(intent).setVisibility(Notification.VISIBILITY_PRIVATE).build());
            return Result.success();
        }catch(Exception e){return Result.retry();}
    }
}
