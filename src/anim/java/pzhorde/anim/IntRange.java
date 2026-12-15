package pzhorde.anim;

/** Кусок работы: элементы [from, to). Вызывается из любого потока пула. */
public interface IntRange {
   void run(int from, int to);
}
