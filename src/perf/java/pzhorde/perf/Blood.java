package pzhorde.perf;
import java.util.*;
import pzhorde.core.*;
import zombie.core.*;
import zombie.core.sprite.GenericSpriteRenderState;
import zombie.core.textures.*;
import zombie.iso.*;
import zombie.iso.fboRenderChunk.FBORenderChunkManager;
import zombie.iso.sprite.IsoSprite;
import zombie.tileDepth.TileDepthModifier;
/** Кровь на полу. Каждое новое пятно велит перерисовать весь чанк со всеми его пятнами (до 1000), и каждое пятно заново включает тот же шейдер, из-за чего на каждое идёт свой вызов видеокарты.
 *  1) пятна подряд рисуются без повторного включения — одним вызовом на текстуру; 2) перерисовка из-за одной только крови не чаще раза в GAP на чанк, последнее пятно всегда доходит. */
public final class Blood {
  static final long GAP=100_000_000L;
  private static final class C { IsoChunk c; int z,frame; long t; boolean wait; }
  private static final ArrayList<C> l=new ArrayList<>(); static int waiting,now,held,drawn,joined; static long log;
  private static GenericSpriteRenderState st; private static int num,frame;
  static { World.onExit("perf",Blood::clear); } static void clear(){ l.clear(); waiting=0; st=null; }
  public static void dirty(IsoChunk c,int z,long f){
    if(!Opt.on(Opt.BLOOD)){ c.invalidateRenderChunkLevel(z,f); return; }
    try{ long t=System.nanoTime(); C p=null; for(int i=0;i<l.size();i++){ C q=l.get(i); if(q.c==c&&q.z==z){ p=q; break; } }
      if(p==null){ if(l.size()>48) l.removeIf(q->!q.wait&&t-q.t>GAP); p=new C(); p.c=c; p.z=z; l.add(p); } else if(t-p.t<GAP){ held++; if(!p.wait){ p.wait=true; p.frame=Frame.no; waiting++; } return; }
      if(p.wait){ p.wait=false; waiting--; } p.t=t; now++; }catch(Throwable t){ clear(); Err.off(t,"perf","Blood.dirty"); }
    c.invalidateRenderChunkLevel(z,f); }
  /** каждый OnTick */
  static void flush(boolean all){ long t=System.nanoTime(); if(t>log){ if(log!=0) Log.i("кровь: перерисовок чанка "+now+", придержано пятен "+held+", нарисовано пятен "+drawn+", из них без шейдера "+joined); log=t+10_000_000_000L; now=held=drawn=joined=0; }
    for(int i=0;i<l.size();i++){ C p=l.get(i); if(!p.wait||!all&&t-p.t<GAP) continue; p.wait=false; waiting--; p.t=t; now++;
      int k=Frame.no-p.frame; List<IsoFloorBloodSplat> f=p.c.floorBloodSplatsFade; if(k>0) for(int n=0;n<f.size();n++){ IsoFloorBloodSplat b=f.get(n); if(b.fade>0) b.fade=Math.max(1,b.fade-k); } // исчезают в прежнем темпе
      p.c.invalidateRenderChunkLevel(p.z,1L); } }
  public static void splat(IsoSprite s,float x,float y,float z,ColorInfo i){
    if(!Opt.on(Opt.BLOOD)){ s.renderBloodSplat(x,y,z,i); return; }
    GenericSpriteRenderState g=SpriteRenderer.instance.states.getPopulatingActiveState(); drawn++;
    FBORenderChunkManager m=FBORenderChunkManager.instance; Texture t;
    if(g==st&&g.numSprites==num&&frame==Frame.no&&m.isCaching()&&(t=s.getTextureForCurrentFrame(IsoDirections.N))!=null){ joined++;
      x-=m.renderChunk.chunk.wx*8; y-=m.renderChunk.chunk.wy*8; float sx=(int)IsoUtils.XToScreen(x,y,z,0),sy=(int)IsoUtils.YToScreen(x,y,z,0);
      sx-=t.getWidth()/2.0F*2.0F; sy-=t.getHeight()/2.0F*2.0F; sx+=m.getXOffset(); sy+=m.getYOffset();
      t.render(sx,sy,t.getWidth(),t.getHeight(),i.r,i.g,i.b,i.a,TileDepthModifier.instance);
    } else s.renderBloodSplat(x,y,z,i);
    st=g; num=g.numSprites; frame=Frame.no; }
}
