package pzhorde.core;
import org.lwjgl.opengl.*;
/** Счётчики телеметрии патча (без выделения памяти). Пишут модули, раз в 10 с читает Watch. */
public final class Metrics {
  public static final String BUILD = readBuild();
  private static String readBuild(){
    try(var s=Metrics.class.getResourceAsStream("/horde/version")){
      if(s!=null){ String v=new String(s.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).trim(); if(!v.isEmpty()) return v; }
    }catch(Throwable ignored){}
    return "dev";
  }

  // ---- MainThread / RenderThread / GPU (накапливаются за окно Watch) ----
  public static volatile long mainWorkNs, mainFrames;
  public static volatile long rtWorkNs, rtFrames;
  public static volatile long gpuNsSum, gpuFrames;
  private static long rtT0;

  // 4-слотовый неблокирующий GL_TIMESTAMP (никогда не конфликтует с GL_TIME_ELAPSED)
  private static int[] gqA, gqB; private static boolean[] gqPend; private static int gqHead;
  private static boolean gpuInQ, gpuDead; private static long rtTotal;

  public static void mainSample(long workNs){
    if(workNs>0 && workNs<5_000_000_000L){ mainWorkNs+=workNs; mainFrames++; }
  }
  public static void rtStart(){
    rtT0=System.nanoTime(); rtTotal++;
    if(gpuDead||rtTotal<20||gpuInQ) return;
    try{
      if(gqA==null){ gqA=new int[4]; gqB=new int[4]; gqPend=new boolean[4]; for(int k=0;k<4;k++){ gqA[k]=GL15.glGenQueries(); gqB[k]=GL15.glGenQueries(); } }
      if(gqPend[gqHead]){
        if(GL15.glGetQueryObjecti(gqB[gqHead],GL15.GL_QUERY_RESULT_AVAILABLE)==0) return;
        long t0=GL33.glGetQueryObjectui64(gqA[gqHead],GL15.GL_QUERY_RESULT);
        long t1=GL33.glGetQueryObjectui64(gqB[gqHead],GL15.GL_QUERY_RESULT);
        gqPend[gqHead]=false; long ns=t1-t0;
        if(ns>0&&ns<5_000_000_000L){ gpuNsSum+=ns; gpuFrames++; }
      }
      GL33.glQueryCounter(gqA[gqHead],GL33.GL_TIMESTAMP); gpuInQ=true;
    }catch(Throwable t){ gpuDead=true; gpuInQ=false; }
  }
  public static void rtEnd(){
    long t0=rtT0;
    if(t0!=0){ long d=System.nanoTime()-t0; rtT0=0; if(d>0&&d<5_000_000_000L){ rtWorkNs+=d; rtFrames++; } }
    if(gpuDead||gqA==null) return;
    try{
      if(gpuInQ){ GL33.glQueryCounter(gqB[gqHead],GL33.GL_TIMESTAMP); gpuInQ=false; gqPend[gqHead]=true; gqHead=(gqHead+1)&3; }
      for(int k=0;k<4;k++){
        int i=(gqHead+k)&3;
        if(gqPend[i]&&GL15.glGetQueryObjecti(gqB[i],GL15.GL_QUERY_RESULT_AVAILABLE)!=0){
          long a=GL33.glGetQueryObjectui64(gqA[i],GL15.GL_QUERY_RESULT);
          long b=GL33.glGetQueryObjectui64(gqB[i],GL15.GL_QUERY_RESULT);
          gqPend[i]=false; long ns=b-a;
          if(ns>0&&ns<5_000_000_000L){ gpuNsSum+=ns; gpuFrames++; }
        }
      }
    }catch(Throwable t){ gpuDead=true; gpuInQ=false; }
  }

  // ---- Счётчики модулей (монотонные, Watch считает дельту за окно) ----
  public static volatile int models3d, impostors;
  public static volatile long atlasEvict, foreignLend, hiddenQuads;
  public static volatile long panelsReal, panelsRep;
  public static volatile long luaFiltered, luaCalled;

  public static String totals(){
    return "build="+BUILD+" atlas_evict="+atlasEvict+" foreign_lend="+foreignLend+" hidden_quads="+hiddenQuads
      +" models3d="+models3d+" impostors="+impostors
      +" panels_rep="+panelsRep+" panels_real="+panelsReal
      +" lua_filtered="+luaFiltered+" lua_called="+luaCalled;
  }
}
