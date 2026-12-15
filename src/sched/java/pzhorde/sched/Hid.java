package pzhorde.sched;
import java.util.*; import pzhorde.core.*; import zombie.characters.IsoZombie;
final class Hid {
  // прозрачные в кадре: почему игрок не видит зомби (пересчитано сейчас теми же проверками игры)
  static final int[] hid=new int[6]; static int hidMax,n,near; static final String[] HID={"клетку не видно","темно/далеко","isVisibleToPlayer устарел","los устарел","упал/мёртв","зомби без клетки"};
  static void hid(ArrayList<IsoZombie> l){ zombie.characters.IsoPlayer p=zombie.characters.IsoPlayer.players[0]; if(p==null||Frame.no%20!=0) return; n++; zombie.core.Core c=zombie.core.Core.getInstance();
    for(int i=0;i<l.size();i++){ IsoZombie z=l.get(i); if(z.getAlpha(0)>=0.25f||z.getTargetAlpha(0)>=0.25f) continue; float x=z.getScreenProperX(0),y=z.getScreenProperY(0); if(x<0||y<0||x>c.getOffscreenWidth(0)||y>c.getOffscreenHeight(0)) continue;
      zombie.iso.IsoGridSquare q=z.current; if(q==null){ hid[5]++; continue; } boolean could=q.isCouldSee(0)||z.couldSeeHeadSquare(p),can=q.isCanSee(0)||z.canSeeHeadSquare(p); int k; Z d=Z.of(z);
      if(!can&&!(could&&z.DistTo(p)<p.getDetectionRange())) k=0; else if(!z.TestIfSeen(0,p)) k=1; else if(!z.isVisibleToPlayer[0]){ k=2; hidMax=Math.max(hidMax,Frame.no-d.lastFrame); } else k=z.isOnFloor()?4:3;
      hid[k]++; if(d.dist2<100) near++; } }
}
