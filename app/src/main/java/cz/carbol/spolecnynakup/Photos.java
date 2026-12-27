package cz.carbol.spolecnynakup;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.net.Uri;
import android.provider.MediaStore;
import android.util.Base64;
import android.widget.*;
import androidx.core.content.FileProvider;
import androidx.exifinterface.media.ExifInterface;
import java.io.*;
import java.util.function.Consumer;

final class Photos {
    static final int GALLERY=603, CAMERA=604, CAMERA_PERMISSION=605;
    final Activity activity;
    private Consumer<String> receiver;
    private File cameraFile;
    Photos(Activity a){activity=a;}
    void choose(Consumer<String> callback){
        receiver=callback;
        new AlertDialog.Builder(activity).setTitle("Přidat fotografii")
            .setItems(new String[]{"Vyfotit","Vybrat z galerie"},(d,n)->{
                if(n==0){if(activity.checkSelfPermission(android.Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)
                    activity.requestPermissions(new String[]{android.Manifest.permission.CAMERA},CAMERA_PERMISSION);
                    else camera();}
                else {Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("image/*");i.addCategory(Intent.CATEGORY_OPENABLE);
                    try{activity.startActivityForResult(i,GALLERY);}catch(Exception e){message("Galerie není dostupná.");}}
            }).show();
    }
    void permission(int code,int[] results){if(code==CAMERA_PERMISSION){if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)camera();else message("Fotoaparát nebyl povolen.");}}
    private void camera(){
        try{
            File folder=new File(activity.getCacheDir(),"photos");folder.mkdirs();
            cameraFile=File.createTempFile("photo-",".jpg",folder);
            Uri uri=FileProvider.getUriForFile(activity,activity.getPackageName()+".photos",cameraFile);
            Intent i=new Intent(MediaStore.ACTION_IMAGE_CAPTURE);i.putExtra(MediaStore.EXTRA_OUTPUT,uri);
            i.setClipData(ClipData.newRawUri("Fotografie",uri));i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            activity.startActivityForResult(i,CAMERA);
        }catch(Exception e){message("Fotoaparát není dostupný.");if(cameraFile!=null)cameraFile.delete();}
    }
    boolean result(int request,int result,Intent data){
        if(request!=GALLERY&&request!=CAMERA)return false;
        File file=cameraFile;cameraFile=null;
        if(result!=Activity.RESULT_OK){if(file!=null)file.delete();return true;}
        Uri uri=request==CAMERA&&file!=null?Uri.fromFile(file):data==null?null:data.getData();
        Consumer<String> callback=receiver;receiver=null;
        if(uri==null||callback==null){if(file!=null)file.delete();return true;}
        new Thread(()->{
            try{String encoded=compress(uri);activity.runOnUiThread(()->{if(!activity.isFinishing()&&!activity.isDestroyed())callback.accept(encoded);});}
            catch(Exception e){activity.runOnUiThread(()->message("Fotografii se nepodařilo načíst."));}
            finally{if(file!=null)file.delete();}
        }).start();
        return true;
    }
    private InputStream open(Uri u)throws IOException{return activity.getContentResolver().openInputStream(u);}
    private String compress(Uri uri)throws IOException{
        BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
        try(InputStream in=open(uri)){BitmapFactory.decodeStream(in,null,opts);}
        if(opts.outWidth<=0||opts.outHeight<=0)throw new IOException("Invalid image");
        opts.inSampleSize=1;while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>2200)opts.inSampleSize*=2;
        opts.inJustDecodeBounds=false;
        Bitmap image;try(InputStream in=open(uri)){image=BitmapFactory.decodeStream(in,null,opts);}
        if(image==null)throw new IOException("Invalid image");
        try(InputStream in=open(uri)){ExifInterface exif=new ExifInterface(in);Matrix m=new Matrix();
            if(exif.isFlipped())m.postScale(-1,1);m.postRotate(exif.getRotationDegrees());
            if(!m.isIdentity())image=Bitmap.createBitmap(image,0,0,image.getWidth(),image.getHeight(),m,true);
        }catch(Exception ignored){}
        int limit=1500;int max=Math.max(image.getWidth(),image.getHeight());
        if(max>limit)image=Bitmap.createScaledBitmap(image,Math.max(1,image.getWidth()*limit/max),Math.max(1,image.getHeight()*limit/max),true);
        while(true){
            for(int q=86;q>=40;q-=10){ByteArrayOutputStream out=new ByteArrayOutputStream();image.compress(Bitmap.CompressFormat.JPEG,q,out);if(out.size()<=175000)return Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP);}
            int w=Math.max(1,image.getWidth()*3/4),h=Math.max(1,image.getHeight()*3/4);
            image=Bitmap.createScaledBitmap(image,w,h,true);
        }
    }
    static Bitmap bitmap(String encoded){try{if(encoded==null||encoded.isEmpty())return null;byte[] b=Base64.decode(encoded,Base64.DEFAULT);return BitmapFactory.decodeByteArray(b,0,b.length);}catch(Exception e){return null;}}
    static Bitmap thumbnail(String encoded,int max){try{byte[] b=Base64.decode(encoded,Base64.DEFAULT);BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(b,0,b.length,o);o.inSampleSize=1;while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>max*2)o.inSampleSize*=2;o.inJustDecodeBounds=false;return BitmapFactory.decodeByteArray(b,0,b.length,o);}catch(Exception e){return null;}}
    void show(String encoded){Bitmap b=bitmap(encoded);if(b==null)return;ImageView image=new ImageView(activity);image.setImageBitmap(b);image.setAdjustViewBounds(true);image.setScaleType(ImageView.ScaleType.FIT_CENTER);new AlertDialog.Builder(activity).setView(image).setPositiveButton("Zavřít",null).show();}
    private void message(String s){Toast.makeText(activity,s,Toast.LENGTH_LONG).show();}
}
