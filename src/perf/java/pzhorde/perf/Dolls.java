package pzhorde.perf;
import java.util.*;
import pzhorde.core.*;
import zombie.core.skinnedmodel.advancedanimation.AnimatedModel;
import zombie.core.skinnedmodel.model.*;
import zombie.core.skinnedmodel.visual.*;
/** Манекены, которые игра рисует без кэша плиток (полупрозрачные рядом с героем): игра каждый кадр заново собирает модель и текстуру одежды.
 *  Если тело, одежда и поза те же, оставляем собранное. Любое отличие, неготовая одежда и раз в REDO кадров — полный путь игры. */
public final class Dolls {
  static final int REDO=600;
  static final class D { long sig; ModelInstance mi; int at; }
  static final IdentityHashMap<AnimatedModel,D> map=new IdentityHashMap<>(); static int made,kept;
  static { World.onExit("perf",map::clear); }
  public static void set(AnimatedModel a,BaseVisual b,ItemVisuals v){
    if(!Opt.on(Opt.CLOTH)||!(b instanceof HumanVisual h)){ a.setModelData(b,v); return; }
    D d=map.get(a); long s=0; try{ s=sig(a,h,v); }catch(Throwable t){ Err.off(t,"perf","манекены"); }
    if(d!=null&&s!=0&&d.sig==s&&d.mi!=null&&d.mi==a.modelInstance&&Frame.no-d.at<REDO&&Frame.no>=d.at){ kept++; return; }
    a.setModelData(b,v); made++;
    if(d==null){ if(map.size()>500) map.clear(); map.put(a,d=new D()); } d.sig=s; d.at=Frame.no; d.mi=s!=0&&a.isReadyToRender()?a.modelInstance:null; }
  static long m(long h,Object o){ return h*31+(o==null?0:o.hashCode()); }
  static long m(long h,byte[] b){ return h*31+Arrays.hashCode(b); }
  /** 0 = одежда ещё грузится */
  static long sig(AnimatedModel a,HumanVisual h,ItemVisuals v){ long s=v.size()+1; s=m(s,h.skinTextureName); s=s*31+h.skinTexture; s=m(s,h.skinColor); s=m(s,h.hairModel); s=m(s,h.beardModel); s=m(s,h.hairColor); s=m(s,h.beardColor); s=s*31+h.bodyHair; s=s*31+h.zombieRotStage; s=m(s,h.forceModelScript); s=s*31+System.identityHashCode(h.getModel()); s=m(s,h.blood); s=m(s,h.dirt); s=m(s,h.holes); s=m(s,a.state); s=m(s,a.animSetName); s=s*31+(h.isFemale()?1:2);
    for(int i=0,n=v.size();i<n;i++){ s=one(s,v.get(i)); if(s==0) return 0; } ItemVisuals q=h.getBodyVisuals(); s=s*31+q.size(); for(int i=0,n=q.size();i<n;i++){ s=one(s,q.get(i)); if(s==0) return 0; } return s==0?1:s; }
  static long one(long s,ItemVisual i){ var c=i.getClothingItem(); if(c!=null&&!c.isReady()) return 0; s=s*31+System.identityHashCode(i); s=s*31+System.identityHashCode(c); s=m(s,i.alternateModelName); s=s*31+Float.floatToRawIntBits(i.hue); s=m(s,i.tint); s=s*31+i.baseTexture; s=s*31+i.textureChoice; s=m(s,i.decal); s=m(s,i.blood); s=m(s,i.dirt); s=m(s,i.holes); s=m(s,i.basicPatches); s=m(s,i.denimPatches); s=m(s,i.leatherPatches); return s==0?1:s; }
  /** поза меняется переменной Pose, без сброса модели её не видно */
  public static void sync(zombie.iso.objects.IsoMannequin q){ AnimatedModel a=q.animatedModel; if(a!=null){ D d=map.get(a); if(d!=null) d.mi=null; } }
}
