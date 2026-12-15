package pzhorde.core;
/** near — считаются каждый кадр; full — рисуются настоящей моделью; остальные — картинка. */
public final class Cfg {
  public static volatile int near=Integer.getInteger("horde.near",40), full=Integer.getInteger("horde.full",150), targetFps=Integer.getInteger("horde.fps",60);
  /** меньше стольких зомби — считать всех каждый кадр */
  public static volatile int crowd=Integer.getInteger("horde.crowd",60);
}
