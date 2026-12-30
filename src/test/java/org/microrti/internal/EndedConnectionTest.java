package org.microrti.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.NullFederateAmbassador;
import hla.rti1516_2025.exceptions.ConnectionFailed;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.microrti.testing.Federate;

/**
 * No callback begins once Close or Disconnect has returned, wherever it was invoked: also where it cannot wait for the
 * callback in progress. Short rounds, in which the end falls at any moment of a stream of callbacks.
 */
class EndedConnectionTest {
   /** Who ends the connection of the first federate. */
   private enum End {
      /** A thread inside no callback. */
      BY_A_THREAD,
      /** A callback of the second federate. */
      BY_A_CALLBACK,
      /** A callback of the second federate, whose connection a callback of the first one ends: one does not wait. */
      IN_A_CIRCLE,
      /**
       * The same, but the callback of the first federate has ended its own connection before, and another thread is
       * connecting that federate again. Nobody waits for that Connect: it succeeds before the end or after it, or
       * fails when the end comes while the connection is being opened.
       */
      IN_A_CIRCLE_THROUGH_THE_LAST_CONNECTION
   }

   private interface Action {
      void run() throws Exception;
   }

   private static Stream<Arguments> endsAndModels() {
      return Stream.of(End.values())
         .flatMap(end -> Stream.of(CallbackModel.values()).map(model -> Arguments.of(end, model)));
   }

   private final List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
   /** The rounds in which the other thread has connected the first federate again, and those in which it could not. */
   private int madeAgain;
   private int cutShort;

   /** One federate for each connection: a callback of an ended one is told apart from those of the next. */
   private final class Connected extends NullFederateAmbassador {
      final AtomicBoolean over = new AtomicBoolean();
      /** What the callback with this number does; the others do nothing. */
      final int acting;
      final Action action;
      volatile int received;
      volatile boolean late;

      Connected(int acting, Action action) {
         this.acting = acting;
         this.action = action;
      }

      @Override
      public void federationSaved() {
         late |= over.get();
         if (++received == acting) {
            attempt(action);
         } else {
            spin(2_000);
         }
      }
   }

   private void attempt(Action action) {
      try {
         action.run();
      } catch (Throwable e) {
         failures.add(e);
      }
   }

   private Thread start(Action action) {
      Thread thread = new Thread(() -> attempt(action));
      thread.setDaemon(true);
      thread.start();
      return thread;
   }

   private static void spin(long nanoseconds) {
      long end = System.nanoTime() + nanoseconds;
      while (System.nanoTime() < end) {
         Thread.onSpinWait();
      }
   }

   private static void await(CountDownLatch latch, String what) throws InterruptedException {
      assertTrue(latch.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS), what);
   }

   private static void join(Thread thread, String what) throws InterruptedException {
      thread.join(Federate.WAIT_MILLIS);
      assertFalse(thread.isAlive(), what);
   }

   /** Connects, with callbacks waiting to be delivered: by a thread of this test in the EVOKED model. */
   private void connect(MockRti rti, Connected federate, int callbacks, CallbackModel model) throws Exception {
      for (int number = 0; number < callbacks; number++) {
         rti.pushCallback("FederationSaved", new byte[0]);
      }
      rti.rti.connect(federate, model);
      if (model == CallbackModel.HLA_EVOKED) {
         start(() -> {
            while (!federate.over.get()) {
               rti.rti.evokeMultipleCallbacks(0, 0.001);
            }
         });
      }
   }

   private static void end(MockRti rti, Connected federate, boolean disconnect) throws Exception {
      if (disconnect) {
         rti.rti.disconnect();
      } else {
         rti.rti.close();
      }
      federate.over.set(true);
   }

   @ParameterizedTest
   @MethodSource("endsAndModels")
   void noCallbackBeginsAfterTheEnd(End end, CallbackModel model) throws Exception {
      long seed = System.nanoTime();
      Random random = new Random(seed);
      long until = System.nanoTime() + 1_000_000_000L;
      for (int round = 0; round < 20 || System.nanoTime() < until; round++) {
         String where = "round " + round + ", seed " + seed;
         List<Connected> connections = round(end, model, random);
         assertEquals(Collections.emptyList(), failures, where);
         for (Connected connection : connections) {
            assertFalse(connection.late, "a callback began after the end of its connection, " + where);
         }
      }
      if (end == End.IN_A_CIRCLE_THROUGH_THE_LAST_CONNECTION) {
         assertTrue(madeAgain > cutShort, madeAgain + " connections made again, " + cutShort + " cut short");
      }
   }

   private List<Connected> round(End end, CallbackModel model, Random random) throws Exception {
      MockRti first = new MockRti();
      MockRti second = new MockRti();
      CountDownLatch ready = new CountDownLatch(end == End.IN_A_CIRCLE ? 2 : 1);
      CountDownLatch ended = new CountDownLatch(1);
      boolean disconnect = random.nextBoolean();
      int delay = random.nextInt(30_000);
      int otherDelay = random.nextInt(30_000);
      int acting = 1 + random.nextInt(10);
      List<Connected> connections = new ArrayList<>();
      Connected[] of = new Connected[2];
      AtomicBoolean endsNow = new AtomicBoolean();
      Action ending = () -> {
         await(ready, "the other callback");
         spin(delay);
         endsNow.set(true);
         end(first, of[0], disconnect);
         ended.countDown();
      };
      of[1] = new Connected(1, ending);
      switch (end) {
         case BY_A_THREAD:
         case BY_A_CALLBACK:
            of[0] = new Connected(0, null);
            connect(first, of[0], 50, model);
            ready.countDown();
            if (end == End.BY_A_THREAD) {
               start(ending);
            } else {
               connect(second, of[1], 1, CallbackModel.HLA_IMMEDIATE);
            }
            await(ended, "the end of a connection does not return: " + failures);
            break;
         case IN_A_CIRCLE:
            CountDownLatch both = new CountDownLatch(1);
            of[0] = new Connected(acting, () -> {
               ready.countDown();
               await(ready, "the other callback");
               spin(otherDelay);
               end(second, of[1], !disconnect);
               both.countDown();
            });
            of[1] = new Connected(acting, () -> {
               ready.countDown();
               ending.run();
            });
            connect(first, of[0], 50, model);
            connect(second, of[1], 50, model);
            await(ended, "the end of a connection in a circle does not return: " + failures);
            await(both, "the end of the other connection in a circle does not return: " + failures);
            break;
         default:
            CountDownLatch inside = new CountDownLatch(1);
            of[1] = new Connected(1, () -> {
               inside.countDown();
               ending.run();
            });
            CountDownLatch itsOwn = new CountDownLatch(1);
            AtomicBoolean returned = new AtomicBoolean();
            of[0] = new Connected(1, () -> {
               end(first, of[0], false);
               itsOwn.countDown();
               second.rti.close();
               returned.set(true);
            });
            connect(second, of[1], 1, CallbackModel.HLA_IMMEDIATE);
            await(inside, "the callback of the second federate");
            connect(first, of[0], 2, model);
            await(itsOwn, "the callback of the first federate");
            Connected next = new Connected(0, null);
            first.renew();
            AtomicBoolean made = new AtomicBoolean();
            Thread again = start(() -> {
               try {
                  connect(first, next, 50, model);
               } catch (ConnectionFailed e) {
                  assertTrue(endsNow.get(), "Connect failed before anything ended its connection: " + e);
                  return;
               }
               made.set(true);
               assertTrue(returned.get(), "a connection was made with the callback of the last one in progress");
            });
            spin(otherDelay);
            ready.countDown();
            await(ended, "the end of a connection in a circle does not return: " + failures);
            join(again, "Connect does not return: " + failures);
            if (made.get()) {
               madeAgain++;
            } else {
               cutShort++;
            }
            end(first, next, false);
            connections.add(next);
      }
      spin(20_000);
      first.rti.close();
      second.rti.close();
      of[0].over.set(true);
      of[1].over.set(true);
      connections.add(of[0]);
      connections.add(of[1]);
      return connections;
   }
}
