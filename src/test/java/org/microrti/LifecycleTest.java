package org.microrti;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.NullFederateAmbassador;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.microrti.testing.Federate;
import org.microrti.testing.Foms;

/** Connect, Close and the thread of the HLA_IMMEDIATE model when something goes wrong around them. */
class LifecycleTest {
   /** Waits until the thread runs the native method of this name. */
   private static void awaitInNative(AtomicReference<Thread> thread, String method) throws InterruptedException {
      long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
      while (true) {
         Thread running = thread.get();
         if (running != null) {
            StackTraceElement[] stack = running.getStackTrace();
            if (stack.length > 0 && stack[0].isNativeMethod() && stack[0].getMethodName().equals(method)) {
               return;
            }
         }
         assertTrue(System.nanoTime() < deadline, "no thread in " + method);
         Thread.sleep(5);
      }
   }

   /**
    * A thread evokes without end before Connect: the native library makes Connect wait for that evoke. Close
    * from a third thread must not wait behind that Connect; it ends the evoke, and the ambassador is closed
    * once the Connect has returned.
    */
   @Test
   void closeIsNotHeldBackByAConnectThatWaitsForAnEvoke() throws Exception {
      ExecutorService pool = Executors.newCachedThreadPool(task -> {
         Thread thread = new Thread(task);
         thread.setDaemon(true);
         return thread;
      });
      try (EmbeddedRti embedded = new EmbeddedRti()) {
         MicroRtiAmbassador rti = embedded.ambassador();
         AtomicReference<Thread> evoker = new AtomicReference<>();
         Future<Boolean> evoke = pool.submit(() -> {
            evoker.set(Thread.currentThread());
            return rti.evokeCallback(Double.POSITIVE_INFINITY);
         });
         awaitInNative(evoker, "evokeCallback");
         AtomicReference<Thread> connector = new AtomicReference<>();
         Future<?> connect = pool.submit(() -> {
            connector.set(Thread.currentThread());
            return rti.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED);
         });
         awaitInNative(connector, "connect");
         Future<?> close = pool.submit(() -> {
            rti.close();
            return null;
         });
         close.get(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS);
         assertFalse(evoke.get(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS), "the evoke delivered nothing");
         connect.get(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS);
         assertFalse(rti.isConnected(), "the close came after the Connect");
         // The ambassador works as before.
         rti.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED);
         rti.createFederationExecution("After close", Foms.fleet());
         rti.destroyFederationExecution("After close");
         rti.disconnect();
      } finally {
         pool.shutdownNow();
      }
   }
}
