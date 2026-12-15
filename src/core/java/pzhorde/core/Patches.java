package pzhorde.core;
/** Объявление перехватов. cls — "zombie/iso/IsoCell", desc — дескриптор метода игры или null, если имя одно. hookCls — "pzhorde/..." или "pzhorde. ...".
 *  Параметры hook могут быть шире, чем в игре (например Object вместо IsoZombie): дескриптор берётся из самого hook-метода. */
public interface Patches {
  /** static void hook(this,аргументы) в начале */
  void head(String cls,String m,String desc,String hookCls,String hook);
  /** static boolean hook(this,аргументы): true = тело не выполнять (только void-методы) */
  void guard(String cls,String m,String desc,String hookCls,String hook);
  /** тело = вызов static hook(this,аргументы); старое тело — метод m+"$orig" (public) */
  void replace(String cls,String m,String desc,String hookCls,String hook);
  /** перед каждым return: static T hook(T значение,this,аргументы) или void hook(this,аргументы) */
  void ret(String cls,String m,String desc,String hookCls,String hook);
  /** вызов calleeName внутри метода заменить на static hook(получатель,аргументы вызова) */
  void call(String cls,String m,String desc,String callee,String calleeName,String hookCls,String hook);
  /** произвольная правка класса */
  void raw(String cls, java.lang.classfile.ClassTransform t);
}
