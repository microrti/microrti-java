package org.microrti;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.ConfigurationResult;
import hla.rti1516_2025.NullFederateAmbassador;
import hla.rti1516_2025.exceptions.NotConnected;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
    * A thread evokes without end before Connect, with Evoke Callback or Evoke Multiple Callbacks. Connect from
    * a second thread does not wait for that evoke: the native library ends the wait of an evoke that has no
    * connection as soon as a Connect begins, and the evoke returns without a callback. Close from a third
    * thread then ends the connection without waiting either.
    */
   @ParameterizedTest(name = "multiple = {0}")
   @ValueSource(booleans = {false, true})
   void anEvokeWithoutEndHoldsBackNeitherConnectNorClose(boolean multiple) throws Exception {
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
            return multiple
               ? rti.evokeMultipleCallbacks(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY)
               : rti.evokeCallback(Double.POSITIVE_INFINITY);
         });
         awaitInNative(evoker, multiple ? "evokeMultipleCallbacks" : "evokeCallback");
         Future<ConfigurationResult> connect =
            pool.submit(() -> rti.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED));
         assertNotNull(connect.get(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS), "Connect gives its result");
         assertTrue(rti.isConnected(), "connected while the evoke had no end");
         assertFalse(evoke.get(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS), "the evoke delivered nothing");
         Future<?> close = pool.submit(() -> {
            rti.close();
            return null;
         });
         close.get(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS);
         assertFalse(rti.isConnected(), "closed");
         // The ambassador works as before.
         rti.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED);
         rti.createFederationExecution("After close", Foms.fleet());
         rti.destroyFederationExecution("After close");
         rti.disconnect();
      } finally {
         pool.shutdownNow();
      }
   }

   /**
    * The thread of the HLA_IMMEDIATE model ends otherwise than with its connection (here a {@link ThreadDeath}
    * while it waits in the native library): nothing would deliver the callbacks of the connection any more,
    * so the connection ends with it rather than leave a federate that hears nothing.
    */
   @Test
   @SuppressWarnings("deprecation")
   void anImmediateConnectionWhoseThreadStopsIsClosed() throws Exception {
      assumeTrue(Runtime.version().feature() < 20, "Thread.stop throws UnsupportedOperationException from Java 20");
      try (EmbeddedRti embedded = new EmbeddedRti()) {
         Federate federate = Federate.connected(embedded, CallbackModel.HLA_IMMEDIATE);
         federate.rti.createFederationExecution("Stopped", Foms.fleet());
         federate.rti.joinFederationExecution("test", "Stopped");
         federate.rti.registerFederationSynchronizationPoint("point", new byte[0]);
         Thread thread = federate.await("synchronizationPointRegistrationSucceeded").thread;
         federate.await("announceSynchronizationPoint");
         assertTrue(thread.getName().startsWith("microrti-callbacks-"), thread.getName());
         // The last callback is recorded before it returns, and an error inside a callback is a failed callback
         // that does not stop the thread: it is stopped once it waits in the native library, out of any callback.
         awaitInNative(new AtomicReference<>(thread), "evokeMultipleCallbacks");
         thread.stop();
         thread.join(Federate.WAIT_MILLIS);
         assertFalse(thread.isAlive());
         assertFalse(federate.rti.isConnected(), "the connection ended with its thread");
         assertThrows(NotConnected.class, () -> federate.rti.getObjectClassHandle("Vehicle"));
         assertEquals(2, federate.recorder.count(), federate.recorder.events().toString());
         // The RTI resigned the federate as for any connection that ends; the ambassador connects again.
         federate.rti.connect(federate.recorder.ambassador, CallbackModel.HLA_IMMEDIATE);
         federate.rti.destroyFederationExecution("Stopped");
         federate.rti.disconnect();
      }
   }
}
