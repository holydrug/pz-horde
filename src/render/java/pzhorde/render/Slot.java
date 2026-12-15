package pzhorde.render;
import pzhorde.core.Z;
import zombie.characters.IsoZombie;
/** Место в атласе, закреплённое за одним зомби. Всё, кроме ready, miss и света, пишет и читает игровой поток. */
final class Slot {
  final Page page; final int ix, px, py;           // px,py — левый нижний угол тайла в текстуре
  IsoZombie zombie; Z z;
  volatile int gen;                                // номер хозяина: заказ для прежнего не должен объявить картинку готовой
  int dir;                                         // куда смотрит: для подмены похожей картинкой
  long at; float ang;                              // когда заказана картинка, нс, и поворот модели в ней, радианы
  long litAt; int litGen; Object litBy;             // когда, для какого хозяина и какой модели посчитан свет
  Slot lent; int lentGen;                          // чья картинка показана, пока своей нет (поток рендера)
  int seen, drawn;                                 // последний кадр, когда зомби был в кадре / когда заказана картинка
  float lr=0, mr=1, mg=1, mb=1;                    // точечный свет в картинке; множители перехода к текущему свету. Пишет и читает поток рендера вместе с самой картинкой
  Slot next; int nextGen;                          // место под картинку другого размера: пока она не готова, показываем эту
  volatile boolean miss;                           // заказ пропущен, картинка осталась прежней
  float w=0.65f, fm=1.4f, bm=1.125f;               // тень
  volatile boolean bad;                            // модель не удалось нарисовать в картинку
  volatile boolean ready;                          // картинка нарисована (пишет поток рендера)
  Slot(Page p,int i){ page=p; ix=i; px=(i%p.cols)*p.tw; py=(i/p.cols)*p.th; }
}
