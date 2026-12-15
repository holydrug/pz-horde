package pzhorde.core;
import java.io.*; import java.lang.classfile.*; import java.lang.classfile.attribute.*; import java.lang.classfile.constantpool.*; import java.lang.classfile.instruction.*; import java.lang.constant.*; import java.nio.file.*; import java.util.*; import java.util.zip.*;
/** Только для сборки. stub <pz.jar> <out.jar> | finish <каталог классов> <pz.jar> <модули> */
public class Tool {
  static ZipFile z; static final ClassFile cf=ClassFile.of(); static final Map<String,ClassModel> mc=new HashMap<>();
  static byte[] game(String n){ try{ var e=z.getEntry(n+".class"); if(e==null) return null; try(var s=z.getInputStream(e)){ return s.readAllBytes(); } }catch(IOException x){ throw new UncheckedIOException(x); } }
  static byte[] any(String n){ byte[] b=game(n); if(b!=null) return b; try(var s=ClassLoader.getSystemResourceAsStream(n+".class")){ return s==null?null:s.readAllBytes(); }catch(IOException x){ return null; } }
  static ClassModel gm(String n){ return mc.computeIfAbsent(n,k->{ byte[] b=game(k); return b==null?null:cf.parse(b); }); }
  public static void main(String[] a) throws Exception { if(a[0].equals("stub")) stub(a[1],a[2]); else finish(Path.of(a[1]),a[2],List.of(a[3].split(","))); }
  static void stub(String in,String out) throws Exception { z=new ZipFile(in); int n=0; try(ZipOutputStream o=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(out)))){ o.setLevel(1); for(var en=z.entries();en.hasMoreElements();){ var e=en.nextElement(); String nm=e.getName(); if(!nm.endsWith(".class")||nm.startsWith("META-INF")||nm.equals("module-info.class")) continue; byte[] b=z.getInputStream(e).readAllBytes(); boolean pz=nm.startsWith("zombie/"); byte[] r;
        try{ r=strip(b,pz); }catch(Exception x){ r=b; } o.putNextEntry(new ZipEntry(nm)); o.write(r); n++; } } System.out.println("stub: "+n+" классов"); }
  static byte[] strip(byte[] b,boolean orig){ ClassModel m=cf.parse(b); boolean itf=(m.flags().flagsMask()&ClassFile.ACC_INTERFACE)!=0; return cf.build(m.thisClass().asSymbol(),cb->{ for(ClassElement e:m) switch(e){
      case AccessFlags f -> cb.withFlags(Patcher.pub(f.flagsMask())&~ClassFile.ACC_FINAL);
      case PermittedSubclassesAttribute p -> {}
      case InnerClassesAttribute ic -> cb.with(InnerClassesAttribute.of(ic.classes().stream().map(i->InnerClassInfo.of(i.innerClass(),i.outerClass(),i.innerName(),Patcher.pub(i.flagsMask())&~ClassFile.ACC_FINAL)).toList()));
      case FieldModel f -> cb.withField(f.fieldName(),f.fieldType(),fb->{ boolean keep=f.findAttribute(Attributes.constantValue()).isPresent()||(f.flags().flagsMask()&ClassFile.ACC_ENUM)!=0||itf; for(var x:f) if(x instanceof AccessFlags g) fb.withFlags(Patcher.pub(g.flagsMask())&(keep?-1:~ClassFile.ACC_FINAL)); else if(x instanceof ConstantValueAttribute||x instanceof SignatureAttribute) fb.with(x); });
      case MethodModel t -> { one(cb,t,t.methodName().stringValue()); if(orig&&!t.methodName().stringValue().startsWith("<")&&!itf&&(t.flags().flagsMask()&(ClassFile.ACC_ABSTRACT|ClassFile.ACC_SYNTHETIC))==0) one(cb,t,t.methodName().stringValue()+"$orig"); }
      case SourceFileAttribute s -> {} case SourceDebugExtensionAttribute s -> {}
      default -> cb.with(e); }
    if(m.thisClass().asInternalName().equals("zombie/characters/IsoZombie")) cb.withField("horde$",ConstantDescs.CD_Object,ClassFile.ACC_PUBLIC); }); }
  static void one(ClassBuilder cb,MethodModel t,String n){ cb.withMethod(n,t.methodTypeSymbol(),Patcher.pub(t.flags().flagsMask())&~ClassFile.ACC_FINAL,mb->{ for(var x:t) if(x instanceof ExceptionsAttribute||x instanceof SignatureAttribute||x instanceof AnnotationDefaultAttribute) mb.with((MethodElement)x); }); }
  static final Set<String> open=new TreeSet<>(); static final List<String> err=new ArrayList<>();
  static final Set<String> used=new TreeSet<>();
  static void cls(String n){ if(n.startsWith("[")){ n=n.replaceAll("^\\[+",""); if(!n.startsWith("L")) return; n=n.substring(1,n.length()-1); } ClassModel m=gm(n); if(m!=null&&n.startsWith("zombie/")) used.add(n); if(m!=null&&(m.flags().flagsMask()&ClassFile.ACC_PUBLIC)==0) open.add("C "+n); }
  static void field(String o,String n,boolean put,String from){ if(n.equals("horde$")) return; for(String c=o;c!=null;){ ClassModel m=gm(c); if(m==null) return; for(var f:m.fields()) if(f.fieldName().equalsString(n)){ int fl=f.flags().flagsMask(); if((fl&ClassFile.ACC_PUBLIC)==0||put&&(fl&ClassFile.ACC_FINAL)!=0) open.add((put&&(fl&ClassFile.ACC_FINAL)!=0?"W ":"F ")+c+" "+n); cls(c); return; } c=m.superclass().map(x->x.asInternalName()).orElse(null); } err.add(from+": нет поля "+o+"."+n); }
  static boolean method(String o,String n,String d,String from){ ClassModel m=gm(o); if(m==null) return true; for(var t:m.methods()) if(t.methodName().equalsString(n)&&t.methodType().equalsString(d)){ int fl=t.flags().flagsMask(); if((fl&ClassFile.ACC_PUBLIC)==0){ open.add("M "+o+" "+n+" "+d); if((fl&(ClassFile.ACC_PRIVATE|ClassFile.ACC_STATIC))==ClassFile.ACC_PRIVATE&&!n.startsWith("<")) clash.add(o+" "+n+" "+d); } cls(o); return true; }
    boolean r=false; var s=m.superclass(); if(s.isPresent()) r=gm(s.get().asInternalName())==null?false:method(s.get().asInternalName(),n,d,from); if(!r) for(var i:m.interfaces()) if(gm(i.asInternalName())!=null&&method(i.asInternalName(),n,d,from)) return true; return r; }
  static final Set<String> clash=new TreeSet<>();
  static void finish(Path dir,String jar,List<String> mods) throws Exception { z=new ZipFile(jar); List<Path> cl; try(var s=Files.walk(dir)){ cl=s.filter(x->x.toString().endsWith(".class")).sorted().toList(); }
    for(Path p:cl){ ClassModel m=cf.parse(Files.readAllBytes(p)); String from=m.thisClass().asInternalName(); for(PoolEntry e:m.constantPool()) switch(e){
          case ClassEntry c -> cls(c.asInternalName()); case FieldRefEntry f -> field(f.owner().asInternalName(),f.name().stringValue(),false,from);
          case MemberRefEntry r when !(r instanceof FieldRefEntry) -> { String n=r.name().stringValue(), o=r.owner().asInternalName(); if(n.endsWith("$orig")) n=n.substring(0,n.length()-5); if(gm(o)!=null&&!o.startsWith("[")&&!method(o,n,r.type().stringValue(),from)){ // может быть метод java.lang.Object и т.п.
              if(!lib(o,n)) err.add(from+": нет метода "+o+"."+n+r.type().stringValue()); } }
          default -> {} }
      for(var t:m.methods()) t.code().ifPresent(c->{ for(var e:c) if(e instanceof FieldInstruction f&&(f.opcode()==Opcode.PUTFIELD||f.opcode()==Opcode.PUTSTATIC)) field(f.owner().asInternalName(),f.name().stringValue(),true,from); }); }
    open.removeIf(s->s.startsWith("F ")&&open.contains("W"+s.substring(1)));
    if(!clash.isEmpty()) for(var en=z.entries();en.hasMoreElements();){ String n=en.nextElement().getName(); if(!n.startsWith("zombie/")||!n.endsWith(".class")) continue; n=n.substring(0,n.length()-6); for(String c:clash){ String[] q=c.split(" "); if(n.equals(q[0])) continue; ClassModel m=gm(n); boolean has=false; for(var t:m.methods()) if(t.methodName().equalsString(q[1])&&t.methodType().equalsString(q[2])&&(t.flags().flagsMask()&ClassFile.ACC_PRIVATE)==0) has=true; if(!has) continue; for(String s=n;s!=null;){ ClassModel x=gm(s); if(x==null)break; s=x.superclass().map(y->y.asInternalName()).orElse(null); if(q[0].equals(s)) err.add("закрытый метод "+c+" нельзя открыть: в наследнике "+n+" есть такой же"); } } }
    if(!err.isEmpty()){ err.forEach(x->System.err.println("ОШИБКА "+x)); System.exit(1); }
    Patcher p=new Patcher(Tool::any); p.open(new ArrayList<>(open)); p.modules(mods); Map<String,byte[]> r=p.build();
    Path h=Files.createDirectories(dir.resolve("horde")); StringBuilder hs=new StringBuilder(), ps=new StringBuilder(); int bad=0;
    for(var e:r.entrySet()){ byte[] g=game(e.getKey()); hs.append(e.getKey()).append(' ').append(Agent.sha(g)).append('\n'); ps.append(e.getKey()).append(' ').append(Agent.sha(e.getValue())).append('\n'); var o=p.cf.verify(g); for(var v:p.cf.verify(e.getValue())) if(o.stream().noneMatch(x->Objects.equals(x.getMessage(),v.getMessage()))&&!v.getMessage().contains("ccess")){ System.err.println("ПРОВЕРКА "+e.getKey()+": "+v.getMessage()); bad++; } }
    for(String c:used) if(!r.containsKey(c)) hs.append(c).append(' ').append(Agent.sha(game(c))).append('\n'); // классы, которые только вызываем
    Files.writeString(h.resolve("modules"),String.join("\n",mods)+"\n"); Files.writeString(h.resolve("open"),String.join("\n",open)+"\n"); Files.writeString(h.resolve("hash"),hs); Files.writeString(h.resolve("patched"),ps);
    if(bad>0) System.exit(1); int ops=p.ops.values().stream().mapToInt(List::size).sum(); System.out.println("модули "+mods+": правок "+ops+", классов "+r.size()+", открыто "+open.size()); }
  static boolean lib(String o,String n){ for(String c=o;c!=null;){ ClassModel m=gm(c); if(m==null) return true; if(!m.interfaces().isEmpty()) for(var i:m.interfaces()) if(gm(i.asInternalName())==null) return true; c=m.superclass().map(x->x.asInternalName()).orElse(null); } try{ for(var x:Object.class.getDeclaredMethods()) if(x.getName().equals(n)) return true; }catch(Exception e){} return false; }
}
