package pzhorde.anim;
import org.lwjgl.util.vector.Matrix4f;
import pzhorde.core.*;
import zombie.core.skinnedmodel.advancedanimation.AnimatedModel;
import zombie.core.skinnedmodel.animation.*;
import zombie.core.skinnedmodel.model.SkinningData;
/** -Dhorde.anim.check=1: каждый расчёт костей делается старым и новым путём, матрицы сравниваются (допуск 1e-4). */
final class Check {
  static long n, bad, mats, pn, pbad; static float max, pmax; static int shown; static long next;
  private static AnimatorsBoneTransform[] save; private static final float[] exp=new float[60*12], one=new float[12], tw=new float[60];
  /** проверяется каждый восьмой, остальные идут обычным новым путём */
  static boolean turn(){ return java.util.concurrent.ThreadLocalRandom.current().nextInt(8)==0; }
  static void run(AnimationPlayer p,Bones.St s,float dt){ int c=p.boneTransforms.length; if(save==null){ save=new AnimatorsBoneTransform[60]; for(int i=0;i<60;i++) save[i]=AnimatorsBoneTransform.alloc(); }
    p.updateLayerBlendWeightings(); boolean ok=p.liveAnimationTrackEntries.count()!=0&&Bones.tracks(p,s); for(int i=0;i<c;i++) save[i].set(p.boneTransforms[i]);
    p.updateAnimation_StandardAnimation$orig(dt); if(!ok) return; Bones.twist(p,s); s.dt=dt;
    for(int i=0;i<c;i++){ M.put(p.modelTransforms[i],exp,i*12); tw[i]=p.boneTransforms[i].twist; } for(int i=0;i<c;i++) p.boneTransforms[i].set(save[i]);
    Bones.calc(p,s,Bones.TMP.get()); s.ver++; float d=0; int at=-1; for(int i=0;i<c;i++){ M.put(p.modelTransforms[i],one,0); float e=Math.abs(one(p.boneTransforms[i].twist-tw[i])); for(int j=0;j<12;j++){ float q=Math.abs(one[j]-exp[i*12+j]); if(!(q<=e)) e=q; } if(!(e<=d)){ d=e; at=i; } }
    n++; mats+=c; if(!(d<=1e-4f)){ bad++; if(shown++<12) Log.i("сверка костей: расхождение "+d+" кость "+at+" "+p.skinningData.getBoneAt(at).name+" дорожек "+s.nt+" первый="+s.needFirst+" поворот="+s.twist+" угол="+s.ta); } if(!(d<=max)) max=d; say(); }
  private static float one(float a){ return Math.abs(a)>6.28f?0:a; }
  static void palette(AnimatedModel.AnimatedModelInstanceRenderData d){ if(!d.matrixPaletteValid||d.modelInstance.model.isStatic) return; SkinningData to=(SkinningData)d.modelInstance.model.tag; float[] b=Prep.get(d.modelInstance.animPlayer,to); if(b==null) return;
    pn++; float e=0; var k=Clips.skin(to,d.modelInstance.animPlayer.skinningData); for(int t:k.map) if(t>=0) for(int j=t*16;j<t*16+16;j++){ float q=Math.abs(b[j]-d.matrixPalette.get(j)); if(!(q<=e)) e=q; } if(!(e<=1e-4f)) pbad++; if(!(e<=pmax)) pmax=e; }
  private static void say(){ long t=System.currentTimeMillis(); if(t<next) return; next=t+5000; Log.i("сверка костей: зомби "+n+", матриц "+mats+", расхождений "+bad+", максимум "+max+"; палитры "+pn+", расхождений "+pbad+", максимум "+pmax); }
}
