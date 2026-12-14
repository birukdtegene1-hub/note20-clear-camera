package local.phoenix.clearcamera;

import android.graphics.*;
import android.media.ExifInterface;
import java.io.*;

final class Effects {
    static byte[] jpeg(Bitmap bmp)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        if(!bmp.compress(Bitmap.CompressFormat.JPEG,95,bytes))throw new IOException("JPEG encoder");
        return bytes.toByteArray();
    }
    static byte[] process(byte[] data,Mode mode)throws IOException{
        return process(data,mode,0);
    }
    static byte[] process(byte[] data,Mode mode,int filter)throws IOException{
        boolean vivid=mode==Mode.FOOD||filter==1;
        if(!vivid&&mode!=Mode.PORTRAIT)return data;
        int rotation=new ExifInterface(new ByteArrayInputStream(data)).getAttributeInt(ExifInterface.TAG_ORIENTATION,1);
        Bitmap source=BitmapFactory.decodeByteArray(data,0,data.length);
        if(source==null)throw new IOException("JPEG decoder");
        int w=source.getWidth(),h=source.getHeight();
        boolean swap=rotation==6||rotation==8;
        Bitmap target=Bitmap.createBitmap(swap?h:w,swap?w:h,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(target);
        canvas.translate(target.getWidth()*0.5f,target.getHeight()*0.5f);
        canvas.rotate(rotation==6?90:rotation==8?-90:rotation==3?180:0);
        canvas.translate(-w*0.5f,-h*0.5f);
        Paint p=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG);
        if(mode==Mode.PORTRAIT){
            Bitmap tiny=Bitmap.createScaledBitmap(source,w/32,h/32,true);
            canvas.drawBitmap(tiny,null,new Rect(0,0,w,h),p);tiny.recycle();
            BitmapShader original=new BitmapShader(source,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
            RadialGradient mask=new RadialGradient(w*.5f,h*.5f,Math.min(w,h)*.54f,
                new int[]{Color.WHITE,Color.WHITE,Color.TRANSPARENT},new float[]{0,.48f,1},Shader.TileMode.CLAMP);
            p.setShader(new ComposeShader(original,mask,PorterDuff.Mode.DST_IN));
            if(vivid){
                ColorMatrix tone=new ColorMatrix();tone.setSaturation(1.18f);
                p.setColorFilter(new ColorMatrixColorFilter(tone));
            }
            canvas.drawRect(0,0,w,h,p);
        }else{
            ColorMatrix tone=new ColorMatrix();tone.setSaturation(1.23f);
            tone.postConcat(new ColorMatrix(new float[]{1.04f,0,0,0,3,0,1.01f,0,0,1,0,0,0.94f,0,0,0,0,0,1,0}));
            p.setColorFilter(new ColorMatrixColorFilter(tone));
            canvas.drawBitmap(source,0,0,p);
        }
        source.recycle();
        byte[] output=jpeg(target);target.recycle();return output;
    }
}
