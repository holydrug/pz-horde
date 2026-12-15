package pzhorde.perf;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import pzhorde.core.*;
import zombie.asset.*;
import zombie.characters.animals.AnimalDefinitions;
import zombie.core.Core;
import zombie.core.skinnedmodel.advancedanimation.AnimationSet;
import zombie.core.textures.*;
import zombie.iso.IsoWorld;
/** Разовые остановки игры, перенесённые туда, где их не видно. Считает всё код игры, меняется только время. */
public final class Early {
  private static volatile int bad; private static boolean on(int b){ return (bad&b)==0&&Opt.on(b); } // после своей ошибки — обычный путь игры до перезапуска
  private static final ConcurrentHashMap<String,Integer> big=new ConcurrentHashMap<>();
  /** начало TextureIDAssetManager.startLoading: каким пределом размера игра потом урежет картинку */
  public static void ask(TextureIDAssetManager m,Asset a){
    if(!on(Opt.MIPS)) return;
    try{ if(a instanceof TextureID t&&t.assetParams!=null&&t.assetParams.subTexture==null&&(t.assetParams.flags&384)!=0){ if(big.size()>20000) big.clear(); big.put(a.getPath().getPath(),t.assetParams.flags); } }catch(Throwable t){ bad|=Opt.MIPS; Err.hit("perf","Early.ask",t); } }
  /** конец чтения файла, поток загрузки: уменьшенные копии, которые TextureID.limitMaxSize попросит первым делом в игровом потоке */
  public static Object mips(Object v,FileTask_LoadImageData f){
    Integer g=f.imageName==null?null:big.remove(f.imageName); if(g==null||!on(Opt.MIPS)||!(v instanceof ImageData d)) return v;
    try{ int max=Core.getInstance().getMaxTextureSizeFromFlags(g); if(max<=0||d.getData()==null||d.getWidth()<=max&&d.getHeight()<=max) return v;
      long t=System.nanoTime(); d.preserveTransparentColor=true; d.getMipMapData(1); Log.i("perf: уменьшенные копии "+d.getWidth()+"x"+d.getHeight()+" заранее, "+(System.nanoTime()-t)/1_000_000+" мс, "+f.imageName.substring(f.imageName.replace('\\','/').lastIndexOf('/')+1)); }
    catch(Throwable t){ bad|=Opt.MIPS; Err.hit("perf","Early.mips",t); } return v; }
  /** конец IsoWorld.init, поток загрузки мира: наборы анимаций животных */
  public static void beasts(IsoWorld w){
    if(!on(Opt.BEASTS)) return;
    try{ long t=System.nanoTime(); int n=0; TreeSet<String> s=new TreeSet<>(); s.add("cow"); for(AnimalDefinitions d:AnimalDefinitions.getAnimalDefs().values()) if(d.animset!=null) s.add(d.animset);
      for(String a:s) if(!AnimationSet.setMap.containsKey(a)){ AnimationSet.GetAnimationSet(a,false); n++; }
      if(n>0) Log.i("perf: наборы анимаций животных заранее: "+n+" из "+s.size()+", "+(System.nanoTime()-t)/1_000_000+" мс"); }
    catch(Throwable t){ bad|=Opt.BEASTS; Err.hit("perf","Early.beasts",t); } }
}
