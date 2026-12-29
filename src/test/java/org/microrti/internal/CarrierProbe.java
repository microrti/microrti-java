package org.microrti.internal;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.FederationExecutionInformationSet;
import hla.rti1516_2025.NullFederateAmbassador;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.microrti.EmbeddedRti;
import org.microrti.MicroRtiAmbassador;
import org.microrti.testing.Federate;

/**
 * Callbacks on virtual threads that end the connection another virtual thread is ending, run by {@link CircleTest}
 * in a virtual machine of its own, which has as few threads to carry them as the test wants.
 *
 * <p>A callback on a virtual thread keeps its carrier for as long as it lasts. Here such callbacks take all of them
 * as soon as the thread that has the turn lets go of its own.
 */
public final class CarrierProbe {
   private static final int ROUNDS = 25;

   private CarrierProbe() {
   }

   /** Takes the number of carriers. Writes {@code every connection ended}, or where it is stuck. */
   public static void main(String[] arguments) throws Exception {
      int carriers = Integer.parseInt(arguments[0]);
      for (int round = 1; round <= ROUNDS; round++) {
         if (!round(carriers, round % 2 == 0)) {
            System.out.println("stuck in round " + round + " with " + Native.waits() + " waits");
            Runtime.getRuntime().halt(2);
         }
      }
      System.out.println("every connection ended");
      Runtime.getRuntime().halt(0);
   }

   private static boolean round(int carriers, boolean disconnect) throws Exception {
      Method start = Thread.class.getMethod("startVirtualThread", Runnable.class);
      EmbeddedRti embedded = new EmbeddedRti();
      MicroRtiAmbassador ended = embedded.ambassador();
      CountDownLatch entered = new CountDownLatch(1);
      CountDownLatch release = new CountDownLatch(1);
      ended.connect(new NullFederateAmbassador() {
         @Override
         public void reportFederationExecutions(FederationExecutionInformationSet report) {
            entered.countDown();
            await(release);
         }
      }, CallbackModel.HLA_IMMEDIATE);
      ended.listFederationExecutions();
      await(entered);
      CountDownLatch done = new CountDownLatch(carriers + 1);

      // It has the turn, and waits in the native library for the callback on the thread of the connection.
      start.invoke(null, task(done, () -> {
         if (disconnect) {
            ended.disconnect();
         } else {
            ended.close();
         }
      }));
      awaitWaits(1);
      // Their callbacks wait for the turn, but for one, which has no carrier until who has the turn gives way.
      List<MicroRtiAmbassador> others = new ArrayList<>();
      for (int i = 0; i < carriers; i++) {
         MicroRtiAmbassador other = embedded.ambassador();
         others.add(other);
         other.connect(new NullFederateAmbassador() {
            @Override
            public void reportFederationExecutions(FederationExecutionInformationSet report) {
               ended.close();
            }
         }, CallbackModel.HLA_EVOKED);
         other.listFederationExecutions();
         start.invoke(null, task(done, () -> other.evokeCallback(20)));
      }
      awaitWaits(carriers);
      release.countDown();
      if (!done.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS)) {
         return false;
      }
      if (ended.isConnected()) {
         throw new AssertionError("still connected");
      }
      for (MicroRtiAmbassador other : others) {
         other.close();
      }
      embedded.close();
      return true;
   }

   private interface Action {
      void run() throws Exception;
   }

   private static Runnable task(CountDownLatch done, Action action) {
      return () -> {
         try {
            action.run();
            done.countDown();
         } catch (Exception e) {
            e.printStackTrace(System.out);
         }
      };
   }

   private static void await(CountDownLatch latch) {
      try {
         if (!latch.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS)) {
            throw new AssertionError("nothing comes");
         }
      } catch (InterruptedException e) {
         throw new AssertionError(e);
      }
   }

   private static void awaitWaits(int number) throws InterruptedException {
      long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
      while (Native.waits() != number) {
         if (System.nanoTime() > deadline) {
            throw new AssertionError(Native.waits() + " waits in place of " + number);
         }
         Thread.sleep(1);
      }
   }
}
