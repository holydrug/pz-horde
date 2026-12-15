package pzhorde.anim;
import java.util.ArrayList;
import pzhorde.core.*;
import zombie.characters.IsoGameCharacter;
import zombie.characters.action.*;
import zombie.characters.action.conditions.CharacterVariableCondition;
import zombie.core.skinnedmodel.advancedanimation.*;
/** Условия переходов между состояниями без строк. Ответ тот же, что у игры: всё, что не сводится к простому сравнению, считает она сама ($orig). */
public final class Act {
  static final boolean CHECK=Bones.CHECK;
  static void patch(Patches p){
    p.replace("zombie/characters/action/conditions/CharacterVariableCondition","passes",null,"pzhorde/anim/Act","passes");
    p.replace("zombie/characters/action/ActionStateContainer","evaluateCurrentState",null,"pzhorde/anim/Act","evaluate");
    p.replace("zombie/core/skinnedmodel/advancedanimation/AdvancedAnimator","update",null,"pzhorde/anim/Act","animator");
    p.replace("zombie/core/skinnedmodel/advancedanimation/AnimationVariableHandlePool","getOrCreate",null,"pzhorde/anim/Act","handle");
  }
  static final java.util.concurrent.ConcurrentHashMap<String,AnimationVariableHandle> names=new java.util.concurrent.ConcurrentHashMap<>();
  /** имя переменной → номер. Номера вечные, а игра каждый раз ищет в дереве без учёта регистра и под замком. */
  public static AnimationVariableHandle handle(String n){ if(n==null||!Switch.anim) return AnimationVariableHandlePool.getOrCreate$orig(n); AnimationVariableHandle h=null; try{ h=names.get(n); }catch(Throwable t){ Err.off(t,"anim","getOrCreate"); } if(h==null){ h=AnimationVariableHandlePool.getOrCreate$orig(n); if(h!=null&&names.size()<20000) names.put(n,h); } return h; }
  // одна и та же переменная (bOnFloor, bClient, isFacingTarget…) стоит в десятках переходов: за один просмотр читаем её один раз. Только игровой поток.
  static int[] mEp=new int[4096]; static boolean[] mVal=new boolean[4096]; static int ep; static boolean memo;
  static long checked, bad; static boolean slow=Slow.MS<=0;
  public static boolean passes(CharacterVariableCondition c,ActionContext x,ActionState st){
    if(!Switch.anim) return c.passes$orig(x,st);
    int r; try{ r=fast(c,x); }catch(Throwable t){ Err.hit("anim","passes",t); r=-1; }
    if(r<0) return c.passes$orig(x,st);
    if(CHECK){ boolean g=c.passes$orig(x,st); checked++; if(g!=(r==1)){ if(bad++<20) Log.i("сверка условий: расхождение "+c.getDescription()+" игра="+g); return g; } if(checked%5000000==0) Log.i("сверка условий: "+checked+", расхождений "+bad); }
    return r==1; }
  static int cmp(CharacterVariableCondition.Operator op,int r){ boolean b=switch(op){ case Equal->r==0; case NotEqual->r!=0; case Less->r<0; case Greater->r>0; case LessEqual->r<=0; case GreaterEqual->r>=0; }; return b?1:0; }
  /** 1 да, 0 нет, -1 пусть считает игра */
  static int fast(CharacterVariableCondition c,ActionContext x){
    if(!(c.lhsValue instanceof CharacterVariableCondition.CharacterVariableLookup l)) return -1;
    var ref=l.variableReference; var h=ref.variableHandle; if(h==null||ref.subVariableSourceName!=null||!(x.owner instanceof IsoGameCharacter ch)) return -1;
    Object r=c.rhsValue; int vi=-1;
    if(memo&&r instanceof Boolean b){ vi=h.getVariableIndex(); if(vi<0||vi>=65536) vi=-1; else { if(vi>=mEp.length){ mEp=java.util.Arrays.copyOf(mEp,vi*2+1); mVal=java.util.Arrays.copyOf(mVal,vi*2+1); } if(mEp[vi]==ep) return cmp(c.op,Boolean.compare(mVal[vi],b)); } }
    IAnimationVariableSlot s=x.actionStateContainer.getVariable(h); if(s==null) s=ch.getGameVariablesInternal().getVariable(h);
    if(r instanceof Boolean b){
      if(s==null) return 0;
      if(s instanceof AnimationVariableSlotBool||s instanceof AnimationVariableSlotCallbackBool){ boolean v=s.getValueBool(); if(vi>=0){ mEp[vi]=ep; mVal[vi]=v; } return cmp(c.op,Boolean.compare(v,b)); }
      return -1; }
    if(s==null) return r instanceof String q?(q.isEmpty()?(c.op==CharacterVariableCondition.Operator.Equal?1:0):0):r instanceof Number?0:-1;
    if(r instanceof String q){
      if(!(s instanceof AnimationVariableSlotString||s instanceof AnimationVariableSlotCallbackString)) return -1;
      String v=s.getValueString(); if(v==null) return -1;
      if(!v.isEmpty()){ char f=v.charAt(0); if(f=='-'||f=='+'||f>='0'&&f<='9') return -1; int n=v.length(); if(n<=5&&(v.equalsIgnoreCase("true")||v.equalsIgnoreCase("yes")||v.equalsIgnoreCase("false")||v.equalsIgnoreCase("no"))) return -1; }
      return cmp(c.op,v.compareTo(q)); }
    if(s instanceof AnimationVariableSlotFloat||s instanceof AnimationVariableSlotCallbackFloat){
      float v=s.getValueFloat(), a=Math.abs(v); boolean whole=v==(int)v&&a<1e6f&&(v!=0||1/v>0);
      if(!whole&&!(a>=1e-3f&&a<1e6f)) return -1;
      if(r instanceof Float q){ if(!whole&&Math.abs(v-q)<=1e-4f*Math.max(1,a)) return -1; return cmp(c.op,Float.compare(v,q)); }
      if(r instanceof Integer q){ if(!whole&&Math.abs(v-Math.round(v))<=1e-4f*Math.max(1,a)) return -1; return cmp(c.op,Integer.compare((int)v,q)); } }
    return -1; }
  static boolean pass(ActionTransition t,ActionContext x,ActionState st){ ArrayList<IActionCondition> l=(ArrayList<IActionCondition>)(Object)t.conditions; for(int i=0,n=l.size();i<n;i++){ IActionCondition c=l.get(i); if(!(c instanceof CharacterVariableCondition v?passes(v,x,st):c.passes(x,st))) return false; } return true; }
  /** Почти всегда ни один переход не проходит. Условия ничего не меняют, поэтому сначала только смотрим; прошёл хоть один — всё заново делает игра, в своём порядке. */
  public static void evaluate(ActionStateContainer a,ActionContext x){
    if(!slow){ slow=true; try{ Slow.start(Thread.currentThread()); }catch(Throwable t){ Err.hit("anim","Slow",t); } }
    ActionState s=a.currentState; if(s==null) return;
    if(Switch.anim&&x.actionGroup!=null){ boolean go=true; ep++; memo=true; try{ go=any(a,x,s); } catch(Throwable t){ Err.off(t,"anim","evaluateCurrentState"); } finally { memo=false; } if(!go) return; }
    a.evaluateCurrentState$orig(x); }
  static boolean any(ActionStateContainer a,ActionContext x,ActionState s){
    var tr=s.transitions; for(int i=0,n=tr.size();i<n;i++){ ActionTransition t=tr.get(i); if(pass(t,x,s)&&!(t.asSubstate&&!t.transitionOut&&t.transitionTo!=null&&has(a,x.actionGroup.findState(t.transitionTo)))) return true; }
    var ch=a.childStates; for(int k=0,m=ch.size();k<m;k++){ ActionState c=ch.get(k); var ct=c.transitions; for(int i=0,n=ct.size();i<n;i++) if(pass(ct.get(i),x,c)) return true; }
    return false; }
  static boolean has(ActionStateContainer a,ActionState s){ if(s==null) return false; var ch=a.childStates; for(int i=0,n=ch.size();i<n;i++) if(ch.get(i)==s) return true; return false; }
  static long ran, skips;
  /** Узлы анимации зомби-картинки, у которого ничего не меняется (одно состояние, без переходов и смешивания), считаем через раз. Время копится: события по проценту проигрывания берут весь промежуток и приходят все, в том же порядке. */
  public static void animator(Object o,float dt){ AdvancedAnimator a=(AdvancedAnimator)o; if(!Switch.anim){ a.update$orig(dt); return; }
    Bones.St s=a.character instanceof zombie.characters.IsoZombie z&&z.horde$ instanceof Z d&&d.a instanceof Bones.St q?q:null;
    if(s!=null) try{ if(!s.skipped&&calm(a,s)){ s.skipped=true; s.late=dt; skips++; return; } if(s.skipped){ dt+=s.late; s.late=0; s.skipped=false; } s.lst=a.rootLayer==null?null:a.rootLayer.state; s.lsub=a.subLayers.size(); }catch(Throwable t){ Err.off(t,"anim","AdvancedAnimator.update"); }
    ran++; a.updateInternal(dt); }
  private static boolean calm(AdvancedAnimator a,Bones.St s){ zombie.characters.IsoZombie z=(zombie.characters.IsoZombie)a.character; Z d=(Z)z.horde$; if(d.draw==Z.MODEL||d.forced||a.rootLayer==null||a.rootLayer.state==null||a.rootLayer.state!=s.lst||s.lsub!=0||!a.subLayers.isEmpty()||z.isBeingGrappled()) return false;
    var l=a.rootLayer.liveAnimNodes; int n=l.size(); if(n==0) return false; for(int i=0;i<n;i++){ LiveAnimNode q=l.get(i); if(q.isNew||!q.active||!q.wasActive||q.transitioningOut||q.blendingIn||q.blendingOut||q.transitionIn.active||q.runningRagdollTrack!=null) return false; String v=q.sourceNode.trackTimeToVariable; if(v!=null&&!v.isEmpty()) return false; } return true; }
}
