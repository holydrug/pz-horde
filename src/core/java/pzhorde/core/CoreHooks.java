package pzhorde.core;
import java.util.function.BooleanSupplier;
import zombie.characters.IsoZombie;
import zombie.core.SpriteRenderer;
import zombie.core.sprite.SpriteRenderState;
public final class CoreHooks {
  public static void reuse(IsoZombie z){ z.horde$=null; }
  public static void startFrame(Object scheduler){ Frame.begin(); }
  public static SpriteRenderState rtStart(SpriteRenderState ret, SpriteRenderer self, BooleanSupplier sup){
    if(ret!=null) Metrics.rtStart();
    return ret;
  }
  public static void rtEnd(SpriteRenderer self){ Metrics.rtEnd(); }
}
