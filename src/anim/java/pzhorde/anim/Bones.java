package pzhorde.anim;
import java.util.ArrayList;
import org.lwjgl.util.vector.*;
import pzhorde.core.*;
import zombie.characters.*;
import zombie.core.Core;
import zombie.core.PerformanceSettings;
import zombie.core.skinnedmodel.HelperFunctions;
import zombie.core.skinnedmodel.animation.BoneAxis;
import zombie.core.skinnedmodel.animation.*;
import zombie.core.skinnedmodel.model.*;
import zombie.core.math.PZMath;
import zombie.debug.DebugOptions;
/** Кости зомби. В игровом потоке снимается копия дорожек (snapshot), сама математика считается позже: пачкой в Pool перед рисованием или по требованию (ensure). Кого не рисуют — не считаем. */
public final class Bones {
  static final boolean CHECK="1".equals(System.getProperty("horde.anim.check"));
  static final boolean STAT="1".equals(System.getProperty("horde.anim.stat"));
  static final int MT=32;
  static final class St {
    AnimationPlayer p; volatile boolean pend; boolean flat, first, queued; float dt;
    int nt; final Clips.Clip[] c=new Clips.Clip[MT]; final float[] time=new float[MT], wt=new float[MT], cx=new float[MT], cy=new float[MT], cz=new float[MT]; final int[] db=new int[MT]; final boolean[] cr=new boolean[MT], mask=new boolean[MT]; float[] bw=new float[60*8]; int used=-99;
    boolean needFirst, interp; int crb, root; Clips.Skel sk;
    int tn, shoulder; final int[] tw=new int[16]; float ta, twt; boolean twist;
    final float[] m=new float[60*12]; // матрицы модели
    float late; boolean skipped; Object lst; int lsub; // узлы анимации: пропущенное время и состояние при последнем расчёте
    int ver; final int[] pid=new int[4], pver=new int[4]; final float[][] pal=new float[4][]; final Clips.Skin[] ps=new Clips.Skin[4]; final int[] pfr=new int[4]; // готовые палитры: номер скелета одежды, версия костей, кадр последнего чтения
  }
  static final class Tmp { float[] pal=new float[60*16]; final float[] l=new float[60*12], a=new float[12], b=new float[12], k=new float[8], p=new float[4], e=new float[8]; final boolean[] v=new boolean[60]; final Vector3f pos=new Vector3f(), sc=new Vector3f(), eu=new Vector3f(); final Quaternion q=new Quaternion(); }
  static final ThreadLocal<Tmp> TMP=ThreadLocal.withInitial(Tmp::new);
  private static final ArrayList<St> queue=new ArrayList<>(512); private static St[] job=new St[256];
  private static int optFrame=-1; private static boolean optOk;
  public static long computed, batches, lazy, dropped, fallback, batchNs, fastN;
  static final long[] why=new long[13]; private static long said;
  /** раз в 10 с, если -Dhorde.anim.stat=1 */
  static void say(){ long t=System.currentTimeMillis(); if(t<said) return; said=t+10000; Log.i("кости: быстрых "+fastN+", старый путь "+fallback+" "+java.util.Arrays.toString(why)+", пачек "+batches+" в них "+computed+" за "+batchNs/1000000+" мс, поодиночке "+lazy+", не понадобились "+dropped+"; палитры "+Prep.fast+" (готовых "+Prep.ready+", на месте "+Prep.made+")"+" старых "+Prep.slow+"; узлы: посчитано "+Act.ran+", через раз "+Act.skips+"; нарисовано "+Draw.drawn+" частей "+Draw.parts+" палитр "+Draw.palettes); }

  static St get(AnimationPlayer p){ return p.character instanceof IsoZombie z && z.horde$!=null && Z.of(z).a instanceof St s && s.p==p ? s : null; }
  private static boolean opts(){ if(optFrame!=Frame.no){ if(STAT) say(); optFrame=Frame.no; var a=DebugOptions.instance.character.debug.animate; optOk=!a.noBoneTwists.getValue()&&!a.alwaysAimTwist.getValue()&&!a.noBoneMasks.getValue()&&!a.zeroCounterRotationBone.getValue(); } return optOk; }

  // ---- перехваты AnimationPlayer ----
  /** вместо updateAnimation_StandardAnimation */
  public static void standard(Object o,float dt){ AnimationPlayer p=(AnimationPlayer)o;
    if(Switch.anim && p.character instanceof IsoZombie z && p.parentPlayer==null){
      St s=null; boolean done=false;
      try{ if(fits(p)){ Z d=Z.of(z); if(d.a instanceof St x) s=x; else d.a=s=new St(); if(s.p!=p){ synchronized(s){ s.p=p; s.pend=false; s.flat=false; s.first=false; s.dt=0; } }
          if(CHECK&&Check.turn()){ ensure(p); s.flat=false; Check.run(p,s,dt); return; }
          done=fast(p,s,dt); } }
      catch(Throwable t){ Err.hit("anim","standard",t); if(s!=null){ s.pend=false; s.flat=false; } }
      if(done){ fastN++; return; } fallback++; }
    try{ ensure(p); }catch(Throwable t){ Err.off(t,"anim","ensure"); } p.updateAnimation_StandardAnimation$orig(dt); }
  private static boolean no(int r){ why[r]++; return false; }
  private static boolean fits(AnimationPlayer p){ if(!opts()) return no(0); if(!p.reparentedBoneBindings.isEmpty()) return no(1); if(p.isRecording()) return no(2); if(p.twistBones.size()>16) return no(3); if(p.isRagdolling()) return no(4); if(p.boneTransforms==null||p.boneTransforms.length>60) return no(5);
    var tr=p.multiTrack.getTracks(); for(int i=0,n=tr.size();i<n;i++){ AnimationTrack t=tr.get(i); if(t.isRagdoll()||t.currentClip==null) return no(6); if(t.poseAdjustments!=null&&!t.poseAdjustments.isEmpty()) return no(7); } return true; }
  private static boolean fast(AnimationPlayer p,St s,float dt){
    synchronized(s){ p.updateLayerBlendWeightings(); if(p.liveAnimationTrackEntries.count()==0) return no(8); if(!tracks(p,s)) return false;
      p.boneTransformsTimeDelta=dt; s.dt+=dt; p.boneTransformsNeedFirstFrame=false; s.pend=true; s.flat=false; s.twist=false; }
    // дальше порядок игры: углы и смещение сразу, кости потом
    p.DoAngles(dt); p.calculateDeferredMovement();
    synchronized(s){ twist(p,s); } p.UpdateSkinTransforms();
    if(!s.queued){ s.queued=true; queue.add(s); } return true; }
  /** снимок дорожек; false — случай не наш */
  static boolean tracks(AnimationPlayer p,St s){ var e=p.liveAnimationTrackEntries; int n=e.count(); if(n>MT) return no(9); s.sk=Clips.skel(p.skinningData); if(!s.sk.ok||s.sk.n!=p.boneTransforms.length||p.modelTransforms.length<s.sk.n) return no(10);
    if(s.bw.length<n*60) s.bw=new float[n*60+120]; AnimationBoneBinding cb=p.counterRotationBone; SkinningBone b=cb==null?null:cb.getBone(); s.crb=b==null?-1:b.index; s.root=SkeletonBone.Bip01.index(); s.interp=PerformanceSettings.interpolateAnims;
    for(int i=0;i<n;i++){ var en=e.get(i); AnimationTrack t=en.getTrack(); Clips.Clip c=Clips.clip(t.currentClip); if(c==Clips.NONE) return no(11);
      s.c[i]=c; s.time[i]=t.getCurrentAnimationTime(); s.wt[i]=en.getBlendWeight(); s.cr[i]=t.getUseDeferredRotation(); int d=s.db[i]=t.getDeferredMovementBoneIdx();
      if(d>=0){ Vector3f q=t.deferredMotion.targetDeferredPosition; s.cx[i]=-q.x; if(t.deferredBoneAxis==BoneAxis.Y){ s.cy[i]=0; s.cz[i]=q.z; } else { s.cy[i]=-q.y; s.cz[i]=0; } }
      if(!t.isInitialAdjustmentCalculated){ t.initialAdjustment.set(0,0,0); t.isInitialAdjustmentCalculated=true; } else if(t.initialAdjustment.x!=0||t.initialAdjustment.z!=0) return no(12);
      if(s.mask[i]=t.hasBoneMask()){ float[] w=t.boneWeights.array(); int l=w==null?0:Math.min(60,w.length); if(l>0) System.arraycopy(w,0,s.bw,i*60,l); for(int k=l;k<60;k++) s.bw[i*60+k]=0; } }
    for(int i=n;i<s.nt;i++) s.c[i]=null; s.nt=n; s.needFirst=p.boneTransformsNeedFirstFrame; if(s.needFirst) s.first=true; return true; }
  static void twist(AnimationPlayer p,St s){ int n=p.twistBones.size(); s.twist=n>0&&p.characterAllowsTwist; if(!s.twist) return; s.tn=n; int sh=-1;
    for(int i=0;i<n;i++){ AnimationBoneBinding b=p.twistBones.get(i); SkinningBone k=b.getBone(); s.tw[i]=k==null?-1:k.index; if(sh<0&&b.isBoneName("Bip01_Spine1")) sh=i; }
    if(sh<0) sh=n-3; if(sh<0) sh=n-1; s.shoulder=p.isAiming()?sh:n-1; s.ta=p.shoulderTwistAngle; s.twt=p.shoulderTwistWeight; }

  // ---- когда считать ----
  /** перед любым чтением костей */
  public static void ensure(Object o){ AnimationPlayer p=(AnimationPlayer)o; if(!(p.character instanceof IsoZombie z)||z.horde$==null) return; St s=get(p); if(s==null) return; s.used=Frame.no; if(!s.pend) return; lazy++; run(s); }
  static void run(St s){ synchronized(s){ if(!s.pend) return; s.pend=false; AnimationPlayer p=s.p; if(p.boneTransforms==null||p.boneTransforms.length!=s.sk.n) return;
      try{ calc(p,s,TMP.get()); s.ver++; } catch(Throwable t){ Err.hit("anim","кости",t); } } }
  private static final IntRange JOB=(a,b)->{ for(int i=a;i<b;i++){ St s=job[i]; run(s); Prep.warm(s); } };
  /** первая подготовка модели в кадре: досчитать всех, кого нарисуют */
  static { World.onExit("anim",()->{ for(St s:queue){ s.queued=false; s.pend=false; } queue.clear(); java.util.Arrays.fill(job,null); }); }
  public static void batch(){ int n=queue.size(); if(n==0) return; long t=System.nanoTime(); if(job.length<n) job=new St[n*2]; int k=0, f=Frame.no;
    for(int i=0;i<n;i++){ St s=queue.get(i); s.queued=false; if(!s.pend) continue; Z z=s.p.character instanceof IsoZombie q&&q.horde$!=null?Z.of(q):null; if(z==null||z.a!=s||z.draw!=Z.MODEL||!z.onScreen||f-s.used>30) continue; job[k++]=s; }
    queue.clear(); if(k>0){ Pool.run(k,2,JOB); java.util.Arrays.fill(job,0,k,null); computed+=k; batches++; } batchNs+=System.nanoTime()-t; }
  /** кости сброшены или возвращены в пул: отложенное уже не нужно */
  public static void drop(Object o){ AnimationPlayer p=(AnimationPlayer)o; St s=get(p); if(s!=null) synchronized(s){ if(s.pend) dropped++; s.pend=false; s.flat=false; s.first=false; s.dt=0; } }
  /** матрицы сейчас перепишет игра */
  public static void game(Object o){ ensure(o); St s=get((AnimationPlayer)o); if(s!=null) s.flat=false; }
  public static void gameF(Object o,float dt){ game(o); }
  public static void game3(Object o,Object a,float b,float c){ game(o); }
  public static void game2(Object o,Object a,Object b){ game(o); }
  public static void ensureI(Object o,int i){ ensure(o); }
  public static void ensureIO(Object o,int i,Object r){ ensure(o); }
  public static void ensureO(Object o,Object r){ ensure(o); }
  public static void parent(Object o){ AnimationPlayer p=(AnimationPlayer)o; if(p.parentPlayer!=null) ensure(p.parentPlayer); }
  /** вне кадра игре нужны только веса дорожек и смещение; кость смещения никто не читает */
  public static boolean deferredOnly(Object o){ AnimationPlayer p=(AnimationPlayer)o; if(!Switch.anim||p.parentPlayer!=null||!(p.character instanceof IsoZombie)) return false; p.deferredMovementFromRagdoll.set(0,0,0); p.updateLayerBlendWeightings(); return true; }
  /** 60 поисков кадра на дорожку нужны только старому пути; get() ищет сам */
  public static boolean skipPose(Object o){ return Switch.anim&&!((AnimationTrack)o).isRagdoll(); }
  public static void trackGet(Object o,int bone,Object a,Object b,Object c){ AnimationTrack t=(AnimationTrack)o; if(!t.isRagdoll()) t.getKeyframeSpan(bone,t.getCurrentAnimationTime(),t.pose[bone]); }

  // ---- математика ----
  static void pose(Clips.Clip c,int b,float t,boolean interp,float[] d,int[] hint){ int s=c.at[b], n=c.at[b+1]-s; float[] v=c.v;
    if(n==0){ d[0]=d[1]=d[2]=d[4]=d[5]=d[6]=0; d[7]=1; return; }
    float[] T=c.t; int e=s+n-1, i, j; if(n==1||t<=T[s]&&t<T[e]){ one(v,s,d); return; }
    if(t>=T[e]){ i=e-1; j=e; } else { int lo=s, hi=e; while(hi-lo>1){ int m=lo+hi>>>1; if(T[m]<t) lo=m; else hi=m; } i=lo; j=hi; }
    float x=T[i], y=T[j]; if(x==y||!interp){ one(v,j,d); return; }
    float q=(t-x)/(y-x); int a=i*7, z=j*7; d[0]=v[a]+(v[z]-v[a])*q; d[1]=v[a+1]+(v[z+1]-v[a+1])*q; d[2]=v[a+2]+(v[z+2]-v[a+2])*q; M.slerp(v,a+3,v,z+3,q,d,4); }
  private static void one(float[] v,int i,float[] d){ i*=7; d[0]=v[i];d[1]=v[i+1];d[2]=v[i+2];d[4]=v[i+3];d[5]=v[i+4];d[6]=v[i+5];d[7]=v[i+6]; }
  static void calc(AnimationPlayer p,St s,Tmp x){ int n=s.sk.n; AnimatorsBoneTransform[] bt=p.boneTransforms; float[] k=x.k, e=x.e, l=x.l; boolean first=s.first; float dt=s.dt; s.dt=0; s.first=false;
    for(int b=0;b<n;b++){ AnimatorsBoneTransform o=bt[b]; o.nextFrame(dt); float tot=0, rem=1; k[0]=k[1]=k[2]=k[4]=k[5]=k[6]=0; k[7]=1;
      for(int i=s.nt-1;i>=0&&rem>0.001f;i--){ float w=s.mask[i]?s.bw[i*60+b]:1; if(w<=0.001f) continue; float raw=s.wt[i]*w; if(raw<=0.001f) continue; w=raw<rem?raw:rem; rem-=raw; if(rem<0) rem=0;
        pose(s.c[i],b,s.time[i],s.interp,e,null);
        if(b==s.crb&&s.cr[i]){ Quaternion q=x.q; q.x=e[4];q.y=e[5];q.z=e[6];q.w=e[7]; HelperFunctions.ToEulerAngles(q,x.eu); HelperFunctions.ToQuaternion(x.eu.x,x.eu.y,(float)(Math.PI/2),q); e[4]=q.x;e[5]=q.y;e[6]=q.z;e[7]=q.w; }
        if(s.db[i]==b){ e[0]+=s.cx[i]; e[1]+=s.cy[i]; e[2]+=s.cz[i]; }
        if(tot==0){ k[0]=e[0]*w;k[1]=e[1]*w;k[2]=e[2]*w;k[4]=e[4];k[5]=e[5];k[6]=e[6];k[7]=e[7]; tot=w; }
        else { float r=w/(w+tot); tot+=w; k[0]+=e[0]*w;k[1]+=e[1]*w;k[2]+=e[2]*w; M.slerp(k,4,e,4,r,k,4); } }
      if(rem>0){ if(!first){ o.getPRS(x.pos,x.q,x.sc); k[0]+=x.pos.x*rem;k[1]+=x.pos.y*rem;k[2]+=x.pos.z*rem; e[4]=x.q.x;e[5]=x.q.y;e[6]=x.q.z;e[7]=x.q.w; M.slerp(e,4,k,4,tot,k,4); }
        else if(!s.needFirst&&tot>0){ float r=1/tot; k[0]*=r;k[1]*=r;k[2]*=r; } }
      float q0=k[4],q1=k[5],q2=k[6],q3=k[7],q=q0*q0+q1*q1+q2*q2+q3*q3; if(q>0&&q<0.99999f||q>1.00001f){ q=1/(float)Math.sqrt(q); q0*=q;q1*=q;q2*=q;q3*=q; }
      o.pos.x=k[0];o.pos.y=k[1];o.pos.z=k[2];o.rot.x=q0;o.rot.y=q1;o.rot.z=q2;o.rot.w=q3;o.scale.x=1;o.scale.y=1;o.scale.z=1;o.prsValid=true;o.matrixValid=false;o.blendWeight=tot;
      int a=b*12; M.rot(q0,q1,q2,q3,l,a); l[a+3]=k[0];l[a+7]=k[1];l[a+11]=k[2]; }
    float[] m=s.m; boolean[] v=x.v; java.util.Arrays.fill(v,0,n,false);
    if(s.twist) twistCalc(bt,s,x,l,m,v);
    int[] par=s.sk.parent; Matrix4f[] mt=p.modelTransforms; for(int b=0;b<n;b++){ int a=b*12; if(b==0) System.arraycopy(l,0,m,0,12); else M.mul(m,par[b]*12,l,a,m,a); M.get(m,a,mt[b]); }
    s.flat=true; }
  private static void model(int b,St s,float[] l,float[] m,boolean[] v){ if(v[b]) return; int q=s.sk.parent[b]; if(q<0) System.arraycopy(l,b*12,m,b*12,12); else { model(q,s,l,m,v); M.mul(m,q*12,l,b*12,m,b*12); } v[b]=true; }
  private static void twistCalc(AnimatorsBoneTransform[] bt,St s,Tmp x,float[] l,float[] m,boolean[] v){ int head=s.tw[s.tn-1]; float qx=0,qy=0,qz=0,qw=1;
    if(head>=0){ model(head,s,l,m,v); int h=head*12; float dx=(float)Math.sin(s.ta), dz=(float)Math.cos(s.ta), fx=-m[h+2], fz=-m[h+10], len=(float)Math.sqrt(fx*fx+fz*fz); fx/=len; fz/=len;
      float ay=dz*fx-dx*fz; // desired x current: ось только Y
      if(!(ay*ay<1e-7f)){ float dot=dx*fx+dz*fz; dot=dot<-1?-1:dot>1?1:dot; double g=-Math.acos(dot)*0.5; qy=(float)Math.sin(g)*(ay<0?-1:1); qw=(float)Math.cos(g); } }
    float[] e=x.e; e[0]=e[1]=e[2]=0; e[3]=1; e[4]=qx;e[5]=qy;e[6]=qz;e[7]=qw; M.slerp(e,0,e,4,s.twt/(s.tn-1),e,0);
    float q=e[0]*e[0]+e[1]*e[1]+e[2]*e[2]+e[3]*e[3]; if(q>0&&q<0.99999f||q>1.00001f){ q=1/(float)Math.sqrt(q); for(int i=0;i<4;i++) e[i]*=q; }
    float[] r=x.a, iv=x.b; r[3]=r[7]=r[11]=0; M.rot(e[0],e[1],e[2],e[3],r,0);
    for(int i=0;i<s.tn;i++){ int b=i<s.tn-1?s.tw[i]:s.tw[s.shoulder]; if(b<0) continue; int pa=s.sk.parent[b]; if(pa<0) continue; model(b,s,l,m,v); int a=b*12; if(!M.inv(m,pa*12,iv,0)) continue;
      float px=m[a+3],py=m[a+7],pz=m[a+11]; m[a+3]=m[a+7]=m[a+11]=0; M.mul(r,0,m,a,m,a); m[a+3]=px;m[a+7]=py;m[a+11]=pz;
      AnimatorsBoneTransform o=bt[b]; M.mul(iv,0,m,a,l,a); M.get(l,a,o.matrix); o.matrixValid=true; o.prsValid=false;
      float c=(m[a]+m[a+10])/2, d=(m[a+8]-m[a+2])/2; o.twist=PZMath.wrap((float)Math.atan2(-d,c)-(float)Math.PI,(float)-Math.PI,(float)Math.PI);
      for(int j=b+1;j<s.sk.n;j++) v[j]=false; } }
}
