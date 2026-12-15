package pzhorde.perf;
import java.lang.classfile.*;
import java.lang.constant.*;
import pzhorde.core.Switch;
import se.krka.kahlua.j2se.KahluaTableImpl;
import zombie.core.Core;
/** Чтение таблицы Lua: игра ищет ключ дважды (containsKey, потом get), здесь один раз. Ответ тот же. */
public final class Tab {
  public static final Object NO=new Object();
  /** NO = пусть ищет код игры */
  public static Object get(KahluaTableImpl t,Object k){
    if(!Opt.on(Opt.TAB)||k==null||t.reloadReplace!=null||Core.debug) return NO;
    Object v=t.delegate.get(k); if(v!=null||t.metatable==null) return v;
    return t.delegate.containsKey(k)?null:t.metatable.rawget(k); }
  /** в начало rawget(Object): r=Tab.get(this,k); if(r!=NO) return r; */
  static ClassTransform patch(){ ClassDesc me=ClassDesc.of("pzhorde.perf.Tab"),O=ConstantDescs.CD_Object,T=ClassDesc.of("se.krka.kahlua.j2se.KahluaTableImpl");
    return ClassTransform.transformingMethodBodies(m->m.methodName().equalsString("rawget")&&m.methodType().equalsString("(Ljava/lang/Object;)Ljava/lang/Object;"),CodeTransform.ofStateful(()->new CodeTransform(){
      public void atStart(CodeBuilder c){ int s=c.allocateLocal(TypeKind.REFERENCE); Label go=c.newLabel(); c.aload(0).aload(1).invokestatic(me,"get",MethodTypeDesc.of(O,T,O)).astore(s).aload(s).getstatic(me,"NO",O).if_acmpeq(go).aload(s).areturn().labelBinding(go); }
      public void accept(CodeBuilder c,CodeElement e){ c.with(e); } })); }
}
