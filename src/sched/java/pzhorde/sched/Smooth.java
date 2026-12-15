package pzhorde.sched;
import java.io.*; import java.nio.*; import java.nio.channels.FileChannel; import java.nio.file.*; import java.util.*; import java.lang.reflect.Field;
import pzhorde.core.*; import zombie.characters.*; import zombie.core.skinnedmodel.animation.*; import zombie.iso.*;
/** Покадровая запись того, что нарисовано (только -Dhorde.smooth=каталог): место, поворот и поза каждого зомби. Управление файлом smooth.cmd в том же каталоге: "rec имя", "stop", "shot имя". Разбор: build/alpha/Smo.java */
public final class Smooth {
  static final String DIR=System.getProperty("horde.smooth"); static final boolean ON=DIR!=null;
  static final class P { float ang,t,dur; int clip,drawn; }
  static final WeakHashMap<IsoZombie,P> m=new WeakHashMap<>(); static final IdentityHashMap<Object,Integer> st=new IdentityHashMap<>(), cl=new IdentityHashMap<>();
  static ByteBuffer b; static FileChannel out; static Field fSeen,fDrawn,fReady; static int shots; static String shotN=""; static int tick;
  static void cmd() throws Exception { if(++tick%10!=0) return; Path c=Path.of(DIR,"smooth.cmd"); if(!Files.exists(c)) return; String[] q=Files.readString(c).trim().split(" "); Files.delete(c);
    if(q[0].equals("shot")){ shotN=q[1]; shots=10; return; } flush(); if(out!=null){ out.close(); out=null; } m.clear();
    if(q[0].equals("rec")){ b=ByteBuffer.allocateDirect(1<<21).order(ByteOrder.LITTLE_ENDIAN); out=FileChannel.open(Path.of(DIR,q[1]),StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING,StandardOpenOption.WRITE); } }
  static void flush() throws Exception { if(out==null) return; b.flip(); while(b.hasRemaining()) out.write(b); b.clear(); }
  static int slot(Object o,int k) throws Exception { if(fSeen==null){ Class<?> c=o.getClass(); fSeen=c.getDeclaredField("seen"); fDrawn=c.getDeclaredField("drawn"); fReady=c.getDeclaredField("ready"); fSeen.setAccessible(true); fDrawn.setAccessible(true); fReady.setAccessible(true); } return (k==0?fSeen:fDrawn).getInt(o); }
  /** конец рисования мира: x,y,z и угол ещё подменены на нарисованные */
  static void frame(){ try{ cmd(); if(shots>0) grab(10-shots--); if(out==null) return; ArrayList<IsoZombie> l=IsoWorld.instance.currentCell.getZombieList(); IsoPlayer pl=IsoPlayer.players[0]; if(pl==null) return; if(b.remaining()<l.size()*32+32) flush();
      int at=b.position(); b.putInt(0x5A5A5A5A).putInt(Frame.no).putLong(System.nanoTime()).putFloat(pl.getX()).putFloat(pl.getY()).putInt(0); int n=0;
      for(int i=0;i<l.size();i++){ IsoZombie z=l.get(i); if(z.getAlpha(0)<0.3f||!z.isOnScreen()) continue; P p=m.computeIfAbsent(z,k->new P()); Z d=z.horde$ instanceof Z q?q:null; int fl=0; float x=z.x,y=z.y; boolean pose=true;
        if(Switch.render&&d!=null&&d.r!=null&&slot(d.r,0)==Frame.no){ fl|=1; if(Switch.sched){ x=d.sx; y=d.sy; } int w=slot(d.r,1); pose=w!=p.drawn; p.drawn=w; if(!fReady.getBoolean(d.r)) fl|=8; }
        if(z.isSceneCulled()) fl|=2; if(d!=null&&d.due) fl|=4; if(z.isOnFloor()) fl|=16;
        if(pose&&z.hasAnimationPlayer()){ AnimationPlayer a=z.getAnimationPlayer(); p.ang=a.angle; AnimationTrack t=null; var tr=a.getMultiTrack().getTracks(); for(int k=0;k<tr.size();k++){ AnimationTrack q=tr.get(k); if(q.currentClip!=null&&!q.isRagdoll()&&(t==null||q.getBlendWeight()>t.getBlendWeight())) t=q; }
          if(t!=null){ p.t=t.getCurrentAnimationTime(); p.dur=t.getDuration(); p.clip=id(cl,t.currentClip); } else p.clip=-1; }
        float real=z.hasAnimationPlayer()?z.getAnimationPlayer().angle:p.ang; Object s=z.getCurrentState(); b.putInt(z.getID()).putFloat(x).putFloat(y).putFloat(p.ang).putFloat(p.t).putFloat(p.dur).putShort((short)p.clip).putShort((short)id(st,s==null?"-":s.getClass())).put((byte)fl).put((byte)(d==null?1:Math.min(127,d.period))).putShort((short)(Float.isNaN(real)?0:Sched.wrap(real)*10000)); n++; }
      b.putInt(at+24,n); }catch(Throwable t){ Log.i("запись плавности: "+t); out=null; shots=0; } }
  static int id(IdentityHashMap<Object,Integer> m,Object o){ Integer i=m.get(o); if(i==null){ m.put(o,i=m.size()); Log.i("smooth "+(m==st?"состояние ":"клип ")+i+" "+(o instanceof Class<?> c?c.getSimpleName():o instanceof AnimationClip c?c.name:o)); } return i; }
  /** читает передний буфер (прошлый показанный кадр), пишет сырым файлом уже после десятого кадра */
  static void grab(int k){ String f=shotN+"-"+k+".raw"; zombie.core.opengl.RenderThread.queueInvokeOnRenderContext(()->{ try{ var dm=org.lwjglx.opengl.Display.getDisplayMode(); int w=dm.getWidth(),h=dm.getHeight(); ByteBuffer p=org.lwjgl.system.MemoryUtil.memAlloc(w*h*3+8); p.putInt(w).putInt(h);
      org.lwjgl.opengl.GL11.glPixelStorei(3333,1); org.lwjgl.opengl.GL11.glReadBuffer(1028); org.lwjgl.opengl.GL11.glReadPixels(0,0,w,h,6407,5121,p); p.position(0); p.limit(w*h*3+8); synchronized(pics){ pics.add(Map.entry(f,p)); if(pics.size()==10){ var c=new ArrayList<>(pics); pics.clear(); Thread t=new Thread(()->{ for(var e:c){ try(FileChannel o=FileChannel.open(Path.of(DIR,e.getKey()),StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING,StandardOpenOption.WRITE)){ while(e.getValue().hasRemaining()) o.write(e.getValue()); }catch(Throwable x){ Log.i("снимок: "+x); } org.lwjgl.system.MemoryUtil.memFree(e.getValue()); } }); t.setDaemon(true); t.start(); } } }catch(Throwable t){ Log.i("снимок: "+t); } }); }
  static final ArrayList<Map.Entry<String,ByteBuffer>> pics=new ArrayList<>();
}
