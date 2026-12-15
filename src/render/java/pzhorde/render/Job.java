package pzhorde.render;
import java.util.concurrent.Future;
import zombie.core.skinnedmodel.ModelManager;
import zombie.core.skinnedmodel.model.*;
/** Заказ на обновление одной картинки. Кости копируются в потоке подготовки игры, рисует поток рендера. */
final class Job implements Runnable {
  ModelSlotRenderData sd; ModelManager.ModelSlot ms; Slot slot; int gen; boolean first; Future<?> future; float ar,ag,ab,s,l;
  public void run(){ ModelSlotRenderData d=sd; synchronized(d){ d.init(ms); d.alpha=1f; d.ambientR=ar*s; d.ambientG=ag*s; d.ambientB=ab*s;
    if(s!=1f) for(ModelInstance.EffectLight el:d.effectLights){ el.r*=s; el.g*=s; el.b*=s; } } }
  /** картинка нарисована: проверяем gen ДО мутации света (устраняет гонку перезаписи света чужого слота) */
  void done(){
    Slot q=slot;
    if(q.gen!=gen) return;
    q.lr=l; q.mr=1f/(s*(ar+l)); q.mg=1f/(s*(ag+l)); q.mb=1f/(s*(ab+l));
    q.miss=false; q.ready=true;
  }
  void skip(){ if(slot.gen==gen) slot.miss=true; }
  void await() throws Exception { if(future!=null){ Future<?> f=future; future=null; f.get(); } }
}
