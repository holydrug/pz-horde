package pzhorde.core;
import java.lang.classfile.*; import java.lang.constant.*;
public final class CoreModule implements Module {
  public String name(){ return "core"; }
  public void patch(Patches p){
    p.raw("zombie/characters/IsoZombie",ClassTransform.endHandler(cb->cb.withField("horde$",ConstantDescs.CD_Object,ClassFile.ACC_PUBLIC)));
    p.head("zombie/characters/IsoZombie","resetForReuse",null,"pzhorde/core/CoreHooks","reuse");
    p.head("zombie/MovingObjectUpdateScheduler","startFrame",null,"pzhorde/core/CoreHooks","startFrame");
    p.ret("zombie/gameStates/IngameState","exit",null,"pzhorde/core/World","exit");
    p.ret("zombie/core/SpriteRenderer","acquireStateForRendering",null,"pzhorde/core/CoreHooks","rtStart");
    p.ret("zombie/core/SpriteRenderer","postRender",null,"pzhorde/core/CoreHooks","rtEnd");
  }
}
