package pzhorde.anim;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

/**
 * Единственный пул рабочих потоков. run() раздаёт [0,n) кусками по grain; вызвавший поток считает вместе со всеми
 * и ждёт только уже взятые куски, поэтому спящий или вытесненный до взятия куска поток никого не держит.
 * Вложенный вызов и вызов из второго потока во время чужого run() выполняются последовательно на месте.
 */
public final class Pool {
   /** Потоков вместе с вызывающим. */
   public static final int THREADS = threads();
   /** Сколько рабочих потоков можно занять (автоподстройка может уменьшить). */
   public static volatile int limit = THREADS - 1;
   public static long runs, waitNs;

   private static final class Job extends AtomicInteger {
      final int n, grain;
      final IntRange body;
      final AtomicInteger done = new AtomicInteger();
      volatile Throwable err;

      Job(int n, int grain, IntRange body) {
         this.n = n;
         this.grain = grain;
         this.body = body;
      }

      void work() {
         for (;;) {
            int from = getAndAdd(grain);
            if (from >= n || from < 0) return;
            int to = Math.min(n, from + grain);
            try {
               body.run(from, to);
            } catch (Throwable t) {
               err = t;
            } finally {
               done.getAndAdd(to - from);
            }
         }
      }
   }

   private static final AtomicInteger busy = new AtomicInteger();
   private static volatile Job job;
   private static final Worker[] workers = new Worker[THREADS - 1];

   static {
      for (int i = 0; i < workers.length; i++) (workers[i] = new Worker(i)).start();
   }

   private Pool() {
   }

   private static int threads() {
      Integer f = Integer.getInteger("horde.threads");
      if (f != null) return Math.max(1, f);
      return Math.max(1, Math.min(6, Runtime.getRuntime().availableProcessors() - 2));
   }

   public static boolean isWorker() {
      return Thread.currentThread() instanceof Worker;
   }

   public static void run(int n, int grain, IntRange body) {
      if (n <= 0) return;
      if (grain < 1) grain = 1;
      int helpers = Math.min(Math.min(limit, workers.length), (n + grain - 1) / grain - 1);
      if (helpers <= 0 || !busy.compareAndSet(0, 1)) {
         body.run(0, n);
         return;
      }
      Throwable err;
      try {
         Job j = new Job(n, grain, body);
         job = j;
         for (int i = 0; i < helpers; i++) if (workers[i].idle) LockSupport.unpark(workers[i]);
         j.work();
         if (j.done.get() < n) {
            long t = System.nanoTime();
            for (int spin = 0; j.done.get() < n; spin++) {
               if (spin < 2000) Thread.onSpinWait();
               else Thread.yield();
            }
            waitNs += System.nanoTime() - t;
         }
         runs++;
         err = j.err;
      } finally {
         job = null;
         busy.set(0);
      }
      if (err instanceof RuntimeException r) throw r;
      if (err instanceof Error e) throw e;
      if (err != null) throw new RuntimeException(err);
   }

   private static final class Worker extends Thread {
      final int no;
      volatile boolean idle;

      Worker(int no) {
         super(null, null, "pzhorde-" + (no + 1), 0, false);
         this.no = no;
         setDaemon(true);
      }

      @Override
      public void run() {
         Job last = null;
         for (;;) {
            Job j = job;
            if (j != null && j != last && no < limit) {
               last = j;
               j.work();
               last = j;
               continue;
            }
            // несколько микросекунд покрутиться: пачки в кадре идут подряд, будить поток дороже
            int spin = 0;
            while (spin < 400 && ((j = job) == null || j == last)) {
               Thread.onSpinWait();
               spin++;
            }
            if (spin < 400 && no < limit) continue;
            idle = true;
            j = job;
            if (j == null || j == last || no >= limit) LockSupport.parkNanos(Pool.class, 1_000_000_000L);
            idle = false;
         }
      }
   }
}
