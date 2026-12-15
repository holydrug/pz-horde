package pzhorde.core;
import java.util.*;
/** Выход из мира в меню: модули отпускают ссылки на старый мир и видеопамять. */
public final class World {
  private record Bye(String module,Runnable r){}
  private static final List<Bye> list=new ArrayList<>();
  public static synchronized void onExit(String module,Runnable r){ list.add(new Bye(module,r)); }
  /** конец IngameState.exit, игровой поток */
  public static synchronized void exit(Object state){ for(Bye b:list) try{ b.r.run(); }catch(Throwable t){ Err.hit(b.module,"выход из мира",t); } Log.i("выход из мира: данные о нём отпущены"); }
}
