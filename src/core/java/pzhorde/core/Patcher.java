package pzhorde.core;
import java.io.*; import java.lang.classfile.*; import java.lang.classfile.instruction.*; import java.lang.constant.*; import java.util.*; import java.util.function.*;
import static java.lang.constant.ConstantDescs.*;
/** Собирает правленые классы из байтов, ничего не загружая. Один код для агента и для проверки при сборке. */
final class Patcher implements Patches {
  interface Op { byte[] run(byte[] b); }
  record Named(String module,String what,Op op){}
  final Function<String,byte[]> src; final ClassFile cf; final Map<String,List<Named>> ops=new TreeMap<>(); final Map<String,Set<String>> open=new TreeMap<>(); final Set<String> origs=new HashSet<>(); String module="?";
  static final List<String> ORDER=List.of("core","anim","sched","render");
  Patcher(Function<String,byte[]> src){ this.src=src;
    var hr=ClassHierarchyResolver.ofResourceParsing((ClassDesc d)->{ String n=d.descriptorString(); if(n.length()<3)return null; byte[] b=src.apply(n.substring(1,n.length()-1)); return b==null?null:new ByteArrayInputStream(b); }).cached();
    cf=ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(hr)); }
  static List<String> order(List<String> m){ List<String> r=new ArrayList<>(m); if(!r.contains("core"))r.add("core"); r.sort(Comparator.comparingInt(x->{int i=ORDER.indexOf(x);return i<0?9:i;})); return r; }
  static Module load(String m) throws Exception { String c=Character.toUpperCase(m.charAt(0))+m.substring(1); return (Module)Class.forName("pzhorde."+m+"."+c+"Module").getDeclaredConstructor().newInstance(); }
  void modules(List<String> l) throws Exception { for(String m:order(l)){ module=m; load(m).patch(this); } }
  /** строки: "C класс" | "F класс имя" | "W класс имя" (ещё и снять final) | "M класс имя дескриптор" */
  void open(List<String> l){ for(String s:l){ if(s.isBlank())continue; String[] a=s.trim().split(" ",3); Set<String> x=open.computeIfAbsent(a[1],k->new TreeSet<>()); if(!a[0].equals("C")) x.add(a[0]+" "+a[2]); } }
  Set<String> classes(){ Set<String> r=new TreeSet<>(open.keySet()); r.addAll(ops.keySet()); return r; }
  Map<String,byte[]> build(){ Map<String,byte[]> r=new TreeMap<>(); for(String c:classes()){ byte[] b=src.apply(c); if(b==null) throw new IllegalStateException("нет класса "+c); Set<String> o=open.get(c); if(o!=null) b=openClass(c,b,o);
      for(Named n:sorted(ops.getOrDefault(c,List.of()))) try{ b=n.op.run(b); }catch(RuntimeException e){ throw new IllegalStateException("модуль "+n.module+": "+n.what+": "+e.getMessage(),e); } r.put(c,b); } return r; }
  /** класс, который до нас уже кто-то правил: только открыть закрытое и добавить поле core, крючков нет */
  byte[] mild(String c,byte[] b){ Set<String> o=open.get(c); if(o!=null) b=openClass(c,b,o); for(Named n:ops.getOrDefault(c,List.of())) if(n.module.equals("core")&&n.what.startsWith("raw ")) b=n.op.run(b); return b; }
  /** head/guard вставляются в самое начало метода, поэтому их накладываем последними и с конца: первым в игре сработает core, потом anim, sched, render */
  static List<Named> sorted(List<Named> l){ List<Named> r=new ArrayList<>(),h=new ArrayList<>(); for(Named n:l) (n.what.startsWith("head ")||n.what.startsWith("guard ")?h:r).add(n); Collections.reverse(h); r.addAll(h); return r; }
  static int pub(int f){ return f&~(ClassFile.ACC_PRIVATE|ClassFile.ACC_PROTECTED)|ClassFile.ACC_PUBLIC; }
  byte[] openClass(String c,byte[] b,Set<String> o){ return cf.transformClass(cf.parse(b),(cb,e)->{ switch(e){
      case AccessFlags f -> cb.withFlags(pub(f.flagsMask()));
      case FieldModel f when o.contains("F "+f.fieldName().stringValue())||o.contains("W "+f.fieldName().stringValue()) -> { boolean w=o.contains("W "+f.fieldName().stringValue()); cb.withField(f.fieldName(),f.fieldType(),fb->{ for(var x:f) if(x instanceof AccessFlags g) fb.withFlags(pub(g.flagsMask())&(w?~ClassFile.ACC_FINAL:-1)); else fb.with(x); }); }
      case MethodModel m when o.contains("M "+m.methodName().stringValue()+" "+m.methodType().stringValue()) -> cb.withMethod(m.methodName(),m.methodType(),pub(m.flags().flagsMask()),mb->{ for(var x:m) if(!(x instanceof AccessFlags)) mb.with(x); });
      default -> cb.with(e); } }); }
  void add(String cls,String what,Op op){ ops.computeIfAbsent(cls.replace('.','/'),k->new ArrayList<>()).add(new Named(module,what,op)); }
  // ---- поиск целей ----
  MethodModel find(ClassModel m,String n,String d){ MethodModel r=null; for(MethodModel x:m.methods()) if(x.methodName().equalsString(n)&&(d==null||x.methodType().equalsString(d))){ if(r!=null) throw new IllegalStateException("методов "+n+" несколько, укажи дескриптор"); r=x; } if(r==null) throw new IllegalStateException("нет метода "+n+(d==null?"":d)+" в "+m.thisClass().asInternalName()); return r; }
  MethodTypeDesc hook(String hc,String h,int n){ hc=hc.replace('.','/'); byte[] b=src.apply(hc); if(b==null) throw new IllegalStateException("нет класса "+hc); ClassModel hm=cf.parse(b); if((hm.flags().flagsMask()&ClassFile.ACC_PUBLIC)==0) throw new IllegalStateException(hc+" должен быть public"); MethodModel m=find(hm,h,null);
    int need=ClassFile.ACC_STATIC|ClassFile.ACC_PUBLIC; if((m.flags().flagsMask()&need)!=need) throw new IllegalStateException(hc+"."+h+" должен быть public static"); MethodTypeDesc t=m.methodTypeSymbol(); if(t.parameterCount()!=n) throw new IllegalStateException(hc+"."+h+": параметров "+t.parameterCount()+", нужно "+n); return t; }
  static ClassDesc cd(String h){ return ClassDesc.ofInternalName(h.replace('.','/')); }
  static boolean st(MethodModel m){ return (m.flags().flagsMask()&ClassFile.ACC_STATIC)!=0; }
  static int np(MethodModel m){ return m.methodTypeSymbol().parameterCount()+(st(m)?0:1); }
  static void args(CodeBuilder b,MethodModel m){ if(!st(m)) b.aload(0); MethodTypeDesc t=m.methodTypeSymbol(); for(int i=0;i<t.parameterCount();i++) b.loadLocal(TypeKind.from(t.parameterType(i)),b.parameterSlot(i)); }
  static void cast(CodeBuilder b,ClassDesc have,ClassDesc want){ if(!have.equals(want)){ if(have.isPrimitive()||want.isPrimitive()) throw new IllegalStateException("тип результата "+have.displayName()+", нужен "+want.displayName()); b.checkcast(want); } }
  byte[] code(byte[] b,String m,String d,Function<MethodModel,CodeTransform> f){ ClassModel c=cf.parse(b); MethodModel t=find(c,m,d); if(t.code().isEmpty()) throw new IllegalStateException(m+": нет тела"); CodeTransform ct=f.apply(t); return cf.transformClass(c,(cb,e)->{ if(e==t) cb.transformMethod(t,MethodTransform.transformingCode(ct)); else cb.with(e); }); }
  static void noInit(String m){ if(m.startsWith("<")) throw new IllegalStateException("конструктор: только ret/call/raw"); }
  // ---- виды правок ----
  /** крючок под защитой: сбой → Err.off(сбой,модуль,место), и дальше идёт код игры. Без сбоя не стоит ничего: таблица исключений */
  static final ClassDesc ERR=cd("pzhorde/core/Err"); static final MethodTypeDesc OFF=MethodTypeDesc.of(CD_void,CD_Throwable,CD_String,CD_String);
  static void off(CodeBuilder b,String mod,String at){ b.ldc(mod); b.ldc(at); b.invokestatic(ERR,"off",OFF); }
  static void safe(CodeBuilder b,String mod,String at,Consumer<CodeBuilder> f){ b.trying(x->f.accept(x),c->c.catchingAll(x->off(x,mod,at))); }
  public void head(String cls,String m,String d,String hc,String h){ noInit(m); String mod=module; add(cls,"head "+cls+"."+m+" -> "+hc+"."+h,b->code(b,m,d,t->{ var ht=hook(hc,h,np(t)); if(!ht.returnType().equals(CD_void)) throw new IllegalStateException("head: hook должен быть void"); return start(cb->safe(cb,mod,m,x->{ args(x,t); x.invokestatic(cd(hc),h,ht); })); })); }
  public void guard(String cls,String m,String d,String hc,String h){ noInit(m); String mod=module; add(cls,"guard "+cls+"."+m+" -> "+hc+"."+h,b->code(b,m,d,t->{ if(!t.methodTypeSymbol().returnType().equals(CD_void)) throw new IllegalStateException("guard: метод не void, нужен replace"); var ht=hook(hc,h,np(t)); if(!ht.returnType().equals(CD_boolean)) throw new IllegalStateException("guard: hook должен быть boolean");
      return start(cb->safe(cb,mod,m,x->{ args(x,t); x.invokestatic(cd(hc),h,ht); x.ifThen(y->y.return_()); })); })); }
  public void ret(String cls,String m,String d,String hc,String h){ String mod=module; add(cls,"ret "+cls+"."+m+" -> "+hc+"."+h,b->code(b,m,d,t->{ ClassDesc r=t.methodTypeSymbol().returnType(); boolean v=r.equals(CD_void); var ht=hook(hc,h,np(t)+(v?0:1)); if(v!=ht.returnType().equals(CD_void)) throw new IllegalStateException("ret: тип результата hook"); TypeKind k=TypeKind.from(r);
      return (cb,e)->{ if(e instanceof ReturnInstruction){ if(v) safe(cb,mod,m,x->{ args(x,t); x.invokestatic(cd(hc),h,ht); }); else { int l=cb.allocateLocal(k); cb.storeLocal(k,l); safe(cb,mod,m,x->{ x.loadLocal(k,l); args(x,t); x.invokestatic(cd(hc),h,ht); cast(x,ht.returnType(),r); x.storeLocal(k,l); }); cb.loadLocal(k,l); } } cb.with(e); }; })); }
  public void call(String cls,String m,String d,String callee,String cn,String hc,String h){ add(cls,"call "+cls+"."+m+": "+callee+"."+cn+" -> "+hc+"."+h,b->{ int[] n={0}; byte[] r=code(b,m,d,t->(cb,e)->{
        if(e instanceof InvokeInstruction i&&i.name().equalsString(cn)&&(callee==null||i.owner().asInternalName().equals(callee.replace('.','/')))){ boolean s=i.opcode()==Opcode.INVOKESTATIC; MethodTypeDesc it=i.typeSymbol(); var ht=hook(hc,h,it.parameterCount()+(s?0:1)); n[0]++; cb.invokestatic(cd(hc),h,ht); if(it.returnType().equals(CD_void)!=ht.returnType().equals(CD_void)) throw new IllegalStateException("call: тип результата hook"); if(!it.returnType().equals(CD_void)) cast(cb,ht.returnType(),it.returnType()); }
        else cb.with(e); }); if(n[0]==0) throw new IllegalStateException("вызов не найден"); return r; }); }
  public void replace(String cls,String m,String d,String hc,String h){ noInit(m); String mod=module; add(cls,"replace "+cls+"."+m+" -> "+hc+"."+h,b->{ ClassModel c=cf.parse(b); MethodModel t=find(c,m,d); var ht=hook(hc,h,np(t)); ClassDesc r=t.methodTypeSymbol().returnType(); if(r.equals(CD_void)!=ht.returnType().equals(CD_void)) throw new IllegalStateException("replace: тип результата hook");
      if(!st(t)&&!origs.add(m+t.methodType().stringValue())) throw new IllegalStateException("метод "+m+"$orig уже есть в другом классе: возможна рекурсия через super");
      return cf.transformClass(c,(cb,e)->{ if(e!=t){ cb.with(e); return; } int fl=t.flags().flagsMask();
        cb.withMethod(m+"$orig",t.methodTypeSymbol(),pub(fl)&~ClassFile.ACC_SYNCHRONIZED,mb->{ for(var x:t) if(!(x instanceof AccessFlags)) mb.with(x); });
        cb.withMethodBody(m,t.methodTypeSymbol(),fl&~ClassFile.ACC_NATIVE,x->x.trying(y->{ args(y,t); y.invokestatic(cd(hc),h,ht); if(!r.equals(CD_void)) cast(y,ht.returnType(),r); y.return_(TypeKind.from(r)); },
          q->q.catching(cd("java/lang/LinkageError"),y->{ off(y,mod,m); args(y,t); if(st(t)) y.invokestatic(c.thisClass().asSymbol(),m+"$orig",t.methodTypeSymbol()); else y.invokevirtual(c.thisClass().asSymbol(),m+"$orig",t.methodTypeSymbol()); y.return_(TypeKind.from(r)); }))); }); }); } // наш класс не загрузился; остальные сбои ловит сам hook, чтобы не проглотить исключения игры
  public void raw(String cls,ClassTransform t){ add(cls,"raw "+cls,b->cf.transformClass(cf.parse(b),t)); }
  static CodeTransform start(Consumer<CodeBuilder> f){ return new CodeTransform(){ public void atStart(CodeBuilder b){ f.accept(b); } public void accept(CodeBuilder b,CodeElement e){ b.with(e); } }; }
}
