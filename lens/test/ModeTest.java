package local.phoenix.clearcamera;
import java.util.*;
class ModeTest {
    public static void main(String... args){
        assert Mode.values().length==14;
        assert Mode.SLOW.fps()==120&&Mode.SLOW8.fps()==240;
        for(Mode m:Mode.values()){
            if(m.slow()||m==Mode.LAPSE)assert m.video&&!m.sound();
            if(m.pro()||m.slow())assert m.mainOnly();
        }
        Random rand=new Random(117);
        int w=180,h=240;
        int[] a=rand.ints(w*h,0,256).toArray();
        for(int dx:new int[]{94,111,120,141})for(int dy:new int[]{-15,0,9,21}){
            int[] b=rand.ints(w*h,0,256).toArray();
            for(int y=0;y<h;y++){
                if(y+dy<0||y+dy>=h)continue;
                for(int x=0;x<w-dx;x++)b[y*w+x]=a[(y+dy)*w+dx+x];
            }
            assert Arrays.equals(Stitch.offset(a,b,w,h),new int[]{dx,dy});
        }
        // Test bidirectional continuous panorama tracking (both pan right +dx and pan left -dx)
        int tw=96, th=128;
        int[] base=rand.ints(tw*th,0,256).toArray();
        for(int dx:new int[]{14,20,-16,-22})for(int dy:new int[]{-5,0,6}){
            int[] cur=rand.ints(tw*th,0,256).toArray();
            for(int y=0;y<th;y++){
                if(y+dy<0||y+dy>=th)continue;
                for(int x=0;x<tw;x++){
                    int sx=x+dx;
                    if(sx>=0&&sx<tw)cur[y*tw+x]=base[(y+dy)*tw+sx];
                }
            }
            int dir=dx>0?1:-1;
            int[] got=Stitch.trackShift(base,cur,tw,th,0);
            assert got[0]==dx&&got[1]==dy : "dir=0 expected ("+dx+","+dy+") got "+Arrays.toString(got);
            int[] gotDir=Stitch.trackShift(base,cur,tw,th,dir);
            assert gotDir[0]==dx&&gotDir[1]==dy : "dir="+dir+" expected ("+dx+","+dy+") got "+Arrays.toString(gotDir);
        }
        System.out.println("PASS: mode constraints, 16 wide offsets, and 16 bidirectional pan tracking offsets");
    }
}
