package pzhorde.core;
/** Реализация: pzhorde.<модуль>.<Модуль>Module, конструктор без аргументов. Класс обязан не грузить классы игры: patch() вызывается в premain и при сборке. */
public interface Module { String name(); void patch(Patches p); }
