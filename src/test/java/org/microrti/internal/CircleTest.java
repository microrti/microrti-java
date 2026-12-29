package org.microrti.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.FederationExecutionInformationSet;
import hla.rti1516_2025.NullFederateAmbassador;
import hla.rti1516_2025.exceptions.AlreadyConnected;
import hla.rti1516_2025.exceptions.FederateIsExecutionMember;
import hla.rti1516_2025.exceptions.RTIinternalError;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.microrti.EmbeddedRti;
import org.microrti.MicroRtiAmbassador;
import org.microrti.testing.Federate;
import org.microrti.testing.Jvm;

/**
 * Callbacks in progress that wait for each other. The end of a connection, Disable Callbacks and the Evoke
 * services wait for the callback in progress of their RTI ambassador; when that callback waits for the caller,
 * directly or through others, they return without waiting.
 */
class CircleTest {
   /** What a callback does on the RTI ambassador of another federate. */
   private enum Operation {
      DISCONNECT, CLOSE, DISABLE_CALLBACKS, EVOKE_CALLBACK, EVOKE_MULTIPLE_CALLBACKS;

      void run(MicroRtiAmbassador other) throws Exception {
         switch (this) {
            case DISCONNECT:
               other.disconnect();
               break;
            case CLOSE:
               other.close();
               break;
            case DISABLE_CALLBACKS:
               other.disableCallbacks();
               break;
            case EVOKE_CALLBACK:
               other.evokeCallback(0);
               break;
            default:
               other.evokeMultipleCallbacks(0, 0);
         }
      }

      boolean endsTheConnection() {
         return this == DISCONNECT || this == CLOSE;
      }
   }

   private interface Action {
      void run() throws Exception;
   }

   /** A federate whose first callback acts; the later ones are only counted. */
   private static final class Member extends NullFederateAmbassador {
      final MicroRtiAmbassador rti;
      final AtomicInteger received = new AtomicInteger();
      final CountDownLatch entered = new CountDownLatch(1);
      final CountDownLatch returned = new CountDownLatch(1);
      final List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
      volatile Thread thread;
      volatile Action action;

      Member(EmbeddedRti embedded) {
         rti = embedded.ambassador();
      }

      @Override
      public void reportFederationExecutions(FederationExecutionInformationSet report) {
         if (received.incrementAndGet() > 1) {
            return;
         }
         thread = Thread.currentThread();
         entered.countDown();
         try {
            action.run();
         } catch (Throwable e) {
            failures.add(e);
         }
         returned.countDown();
      }

      /** Has two callbacks on their way, and the first one delivered on a thread of its own. */
      void begin(CallbackModel model) throws Exception {
         rti.connect(this, model);
         rti.listFederationExecutions();
         rti.listFederationExecutions();
         if (model == CallbackModel.HLA_EVOKED) {
            start(() -> rti.evokeCallback(20), failures);
         }
      }

      void awaitReturn(String what) throws InterruptedException {
         assertTrue(returned.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS), what + " does not return");
         assertEquals(Collections.emptyList(), failures, what);
      }

      /** Waits until `count` callbacks have come, and evokes them in the EVOKED model. */
      void awaitCallbacks(int count, CallbackModel model) throws Exception {
         long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
         while (received.get() < count) {
            assertTrue(System.nanoTime() < deadline, received + " callbacks of " + count);
            if (model == CallbackModel.HLA_EVOKED) {
               rti.evokeCallback(0.01);
            } else {
               Thread.sleep(2);
            }
         }
      }
   }

   private static Thread start(Action action, List<Throwable> failures) {
      Thread thread = new Thread(() -> {
         try {
            action.run();
         } catch (Throwable e) {
            failures.add(e);
         }
      });
      thread.setDaemon(true);
      thread.start();
      return thread;
   }

   /** Waits until the thread is ending a connection: it has the turn, and waits for the callback in progress. */
   private static void awaitClosing(Thread thread) throws InterruptedException {
      long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
      while (true) {
         StackTraceElement[] stack = thread.getStackTrace();
         if (stack.length > 0 && stack[0].isNativeMethod() && stack[0].getMethodName().equals("close")) {
            return;
         }
         assertTrue(System.nanoTime() < deadline, "the thread does not end the connection");
         Thread.sleep(2);
      }
   }

   /**
    * Waits until so many threads wait for another one, each inside a callback or with a turn: until they are
    * known to, not only about to. Asks from outside, because one more wait would change what the others find.
    */
   private static void awaitWaits(int number) throws InterruptedException {
      long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
      while (Native.waits() != number) {
         assertTrue(System.nanoTime() < deadline, () -> Native.waits() + " waits in place of " + number);
         Thread.sleep(2);
      }
   }

   private static void awaitNotConnected(MicroRtiAmbassador rti) throws InterruptedException {
      long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
      while (rti.isConnected()) {
         assertTrue(System.nanoTime() < deadline, "the connection does not end");
         Thread.sleep(2);
      }
   }

   private static Stream<Arguments> circles() {
      return Stream.of(Operation.values()).flatMap(operation -> Stream.of(2, 3).flatMap(size -> Stream
         .of(CallbackModel.HLA_EVOKED, CallbackModel.HLA_IMMEDIATE)
         .map(model -> Arguments.of(operation, size, model))));
   }

   /** All the callbacks are in progress when each one acts on the RTI ambassador of the next federate. */
   @ParameterizedTest
   @MethodSource("circles")
   void callbacksThatWaitForEachOtherInACircleAllReturn(Operation operation, int size, CallbackModel model)
      throws Exception {
      try (EmbeddedRti embedded = new EmbeddedRti()) {
         // The callbacks and this thread: they act once every federate has its two callbacks on their way.
         CyclicBarrier all = new CyclicBarrier(size + 1);
         List<Member> members = new ArrayList<>();
         for (int index = 0; index < size; index++) {
            members.add(new Member(embedded));
         }
         for (int index = 0; index < size; index++) {
            MicroRtiAmbassador next = members.get((index + 1) % size).rti;
            members.get(index).action = () -> {
               all.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS);
               operation.run(next);
            };
         }
         for (Member member : members) {
            member.begin(model);
         }
         all.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS);
         for (Member member : members) {
            member.awaitReturn("the callback that invokes " + operation);
         }
         for (Member member : members) {
            // The thread that delivered the callback has left the library, or has nothing more to deliver.
            if (model == CallbackModel.HLA_EVOKED || operation.endsTheConnection()) {
               member.thread.join(Federate.WAIT_MILLIS);
               assertFalse(member.thread.isAlive(), "the thread of the callback goes on");
            }
            assertEquals(!operation.endsTheConnection(), member.rti.isConnected());
            if (operation.endsTheConnection()) {
               member.rti.evokeCallback(0);
               assertEquals(1, member.received.get(), "a callback after the end of the connection");
               // The ambassador works as before.
               member.rti.connect(member, model);
               member.rti.listFederationExecutions();
            } else if (operation == Operation.DISABLE_CALLBACKS) {
               member.rti.evokeCallback(0);
               assertEquals(1, member.received.get(), "a callback after Disable Callbacks");
               member.rti.enableCallbacks();
            }
            member.awaitCallbacks(2, model);
            member.rti.close();
         }
      }
   }

   /** Who ends a connection first and is still waiting for its callback, here a thread outside any callback. */
   private enum Last {
      /** The callback of that connection closes the circle: the other one waits for the thread already. */
      THE_CALLBACK_THAT_IS_ENDED,
      /** The other callback closes the circle: it would wait for the thread. */
      THE_OTHER_CALLBACK
   }

   /**
    * A thread outside any callback ends the second connection and waits for its callback. The callback of the
    * first connection ends the second one too, so it waits for that thread; the callback of the second one ends
    * the first connection.
    */
   @ParameterizedTest
   @EnumSource(Last.class)
   void aCircleThroughAThreadThatEndsTheSameConnection(Last last) throws Exception {
      try (EmbeddedRti embedded = new EmbeddedRti()) {
         Member first = new Member(embedded);
         Member second = new Member(embedded);
         List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
         CountDownLatch ending = new CountDownLatch(1);
         first.action = () -> {
            assertTrue(ending.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS));
            if (last == Last.THE_OTHER_CALLBACK) {
               // The thread outside waits already.
               awaitWaits(2);
            }
            second.rti.disconnect();
         };
         second.action = () -> {
            assertTrue(ending.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS));
            if (last == Last.THE_CALLBACK_THAT_IS_ENDED) {
               // The thread outside waits already.
               awaitWaits(2);
            }
            first.rti.close();
         };
         first.begin(CallbackModel.HLA_IMMEDIATE);
         second.begin(CallbackModel.HLA_IMMEDIATE);
         assertTrue(first.entered.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS));
         assertTrue(second.entered.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS));
         Thread outside = start(second.rti::close, failures);
         awaitClosing(outside);
         ending.countDown();
         first.awaitReturn("the callback of the first connection");
         second.awaitReturn("the callback of the second connection");
         outside.join(Federate.WAIT_MILLIS);
         assertFalse(outside.isAlive(), "the thread outside any callback still waits");
         assertEquals(Collections.emptyList(), failures);
         for (Member member : List.of(first, second)) {
            assertFalse(member.rti.isConnected());
            member.thread.join(Federate.WAIT_MILLIS);
            assertFalse(member.thread.isAlive(), "the callback thread of an ended connection goes on");
            assertEquals(1, member.received.get(), "a callback after the end of the connection");
         }
      }
   }

   /**
    * Connect cannot do without the wait: in a circle it fails. An ambassador that is connected says so all the
    * same, which needs no wait.
    */
   @Test
   void connectInACircleFailsAndDoesNotWait() throws Exception {
      try (EmbeddedRti embedded = new EmbeddedRti()) {
         Member first = new Member(embedded);
         Member second = new Member(embedded);
         List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
         CountDownLatch ending = new CountDownLatch(1);
         first.action = () -> {
            assertTrue(second.entered.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS));
            // The callback of the second connection ends the first one: it waits for this callback.
            awaitWaits(1);
            assertThrows(AlreadyConnected.class,
               () -> second.rti.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED));
            ending.countDown();
            assertTrue(second.returned.getCount() == 1, "the second callback is still in progress");
         };
         second.action = first.rti::close;
         first.begin(CallbackModel.HLA_IMMEDIATE);
         assertTrue(first.entered.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS));
         second.begin(CallbackModel.HLA_IMMEDIATE);
         assertTrue(ending.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS), first.failures.toString());
         first.awaitReturn("the callback that connects");
         second.awaitReturn("the callback that closes");
         second.rti.close();

         // Again, with a thread that is ending the second connection: Connect would wait for that one.
         Member third = new Member(embedded);
         Member fourth = new Member(embedded);
         CountDownLatch closing = new CountDownLatch(1);
         third.action = () -> {
            assertTrue(closing.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS));
            // The thread outside, which ends the connection first, and the fourth callback.
            awaitWaits(2);
            awaitNotConnected(fourth.rti);
            assertThrows(RTIinternalError.class,
               () -> fourth.rti.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED));
         };
         fourth.action = () -> {
            assertTrue(closing.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS));
            third.rti.close();
         };
         third.begin(CallbackModel.HLA_IMMEDIATE);
         fourth.begin(CallbackModel.HLA_IMMEDIATE);
         assertTrue(third.entered.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS));
         assertTrue(fourth.entered.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS));
         Thread outside = start(fourth.rti::close, failures);
         awaitClosing(outside);
         closing.countDown();
         third.awaitReturn("the callback that connects");
         fourth.awaitReturn("the callback that closes");
         outside.join(Federate.WAIT_MILLIS);
         assertFalse(outside.isAlive());
         assertEquals(Collections.emptyList(), failures);
         // Once nothing waits any more, Connect succeeds.
         fourth.rti.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED);
         fourth.rti.disconnect();
      }
   }

   /** What a callback in progress does, and what is known of it from outside. */
   private static final class Scripted extends NullFederateAmbassador {
      final AtomicInteger begun = new AtomicInteger();
      final AtomicInteger inProgress = new AtomicInteger();
      final CountDownLatch entered = new CountDownLatch(1);
      final List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
      volatile Action action = () -> {
      };

      @Override
      public void federationSaved() {
         act();
      }

      @Override
      public void reportFederationExecutions(FederationExecutionInformationSet report) {
         act();
      }

      private void act() {
         inProgress.incrementAndGet();
         begun.incrementAndGet();
         entered.countDown();
         try {
            action.run();
         } catch (Throwable e) {
            failures.add(e);
         } finally {
            inProgress.decrementAndGet();
         }
      }
   }

   private interface Condition {
      boolean holds() throws Exception;
   }

   private static void await(Condition condition, String what) throws Exception {
      long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
      for (int turns = 0; !condition.holds(); turns++) {
         assertTrue(System.nanoTime() < deadline, what);
         if (turns > 1000) {
            Thread.sleep(1);
         }
      }
   }

   /** Long enough for a thread that does not wait to go on. */
   private static void grace() throws InterruptedException {
      Thread.sleep(50);
   }

   private static void spin(long nanoseconds) {
      long end = System.nanoTime() + nanoseconds;
      while (System.nanoTime() < end) {
         Thread.onSpinWait();
      }
   }

   private enum Refused {
      EVOKE_IN_THE_IMMEDIATE_MODEL, CONNECT_WHEN_CONNECTED, DISCONNECT_WHEN_JOINED;

      void run(MockRti other) throws Exception {
         switch (this) {
            case EVOKE_IN_THE_IMMEDIATE_MODEL:
               assertFalse(other.rti.evokeCallback(0));
               assertFalse(other.rti.evokeMultipleCallbacks(0, 0));
               break;
            case CONNECT_WHEN_CONNECTED:
               assertThrows(AlreadyConnected.class,
                  () -> other.rti.connect(new NullFederateAmbassador(), CallbackModel.HLA_IMMEDIATE));
               break;
            default:
               other.pushException("FederateIsExecutionMember", "joined");
               assertThrows(FederateIsExecutionMember.class, other.rti::disconnect);
         }
      }
   }

   /**
    * The callback of the first federate invokes again and again an operation of the second one that waits for no
    * callback, and the callback of the second one closes the first ambassador: it waits for that callback.
    */
   @ParameterizedTest
   @EnumSource(Refused.class)
   void anOperationThatWaitsForNoCallbackClosesNoCircle(Refused operation) throws Exception {
      int early = 0;
      for (int round = 0; round < 60; round++) {
         MockRti first = new MockRti();
         MockRti second = new MockRti();
         Scripted polling = new Scripted();
         Scripted closing = new Scripted();
         AtomicInteger seen = new AtomicInteger();
         CountDownLatch closed = new CountDownLatch(1);
         int delay = 500 + 40 * round;
         polling.action = () -> {
            long end = System.nanoTime() + 5_000_000;
            while (System.nanoTime() < end) {
               operation.run(second);
            }
         };
         closing.action = () -> {
            polling.entered.await();
            spin(delay * 1_000L);
            first.rti.close();
            seen.set(polling.inProgress.get());
            closed.countDown();
         };
         first.connect(polling, CallbackModel.HLA_IMMEDIATE);
         second.connect(closing, CallbackModel.HLA_IMMEDIATE);
         second.pushCallback("FederationSaved", new byte[0]);
         assertTrue(closing.entered.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS));
         first.pushCallback("FederationSaved", new byte[0]);
         assertTrue(closed.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS), "a close without a circle");
         await(() -> polling.inProgress.get() == 0, "the callback that polls");
         assertEquals(Collections.emptyList(), polling.failures);
         assertEquals(Collections.emptyList(), closing.failures);
         early += seen.get();
         second.rti.close();
      }
      assertEquals(0, early, "closes that returned with the callback of their ambassador in progress");
   }

   /**
    * A thread has begun to disconnect the second federate, and waits for the RTI. The callback of the first one
    * waits for its turn to close the second one too, and the callback of the second one for that of the first. No
    * circle yet: it is closed when the thread waits for the callback of the second federate, and nobody in it waits
    * for the thread but for its turn. That thread waits, also when it is inside a callback itself.
    */
   @ParameterizedTest
   @ValueSource(booleans = {false, true})
   void whoHasTheTurnWaitsAndTheCallbackThatWaitsForThisTurnDoesNot(boolean withinCallback) throws Exception {
      MockRti first = new MockRti();
      MockRti second = new MockRti();
      MockRti third = new MockRti();
      Scripted takesTurn = new Scripted();
      Scripted ended = new Scripted();
      Scripted ending = new Scripted();
      List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
      CountDownLatch disconnected = new CountDownLatch(1);
      CountDownLatch gaveUp = new CountDownLatch(1);
      AtomicInteger waited = new AtomicInteger();
      takesTurn.action = () -> {
         second.rti.close();
         gaveUp.countDown();
      };
      ended.action = () -> {
         assertTrue(takesTurn.entered.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS));
         grace();
         first.rti.close();
         grace();
         waited.set(disconnected.getCount() == 1 ? 1 : 0);
      };
      Action disconnect = () -> {
         second.rti.disconnect();
         disconnected.countDown();
      };
      ending.action = disconnect;
      first.connect(takesTurn, CallbackModel.HLA_IMMEDIATE);
      second.connect(ended, CallbackModel.HLA_IMMEDIATE);
      third.connect(ending, CallbackModel.HLA_IMMEDIATE);
      second.pushCallback("FederationSaved", new byte[0]);
      assertTrue(ended.entered.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS));
      Native.mockPushNoReply(second.rti.handle);
      if (withinCallback) {
         third.pushCallback("FederationSaved", new byte[0]);
      } else {
         start(disconnect, failures);
      }
      await(() -> !second.takeRequests().isEmpty(), "the Disconnect does not reach the RTI");
      first.pushCallback("FederationSaved", new byte[0]);
      assertTrue(takesTurn.entered.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS));
      grace();
      grace();
      assertEquals(1, gaveUp.getCount());
      assertEquals(1, disconnected.getCount());
      second.loseConnection("the RTI vanished");
      assertTrue(gaveUp.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS), "the callback that waits for the turn");
      assertTrue(disconnected.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS), "the thread that has the turn");
      await(() -> ended.inProgress.get() == 0, "the callback of the connection that is ended");
      assertEquals(1, waited.get(), "Disconnect returned with the callback in progress");
      for (Scripted federate : List.of(takesTurn, ended, ending)) {
         assertEquals(Collections.emptyList(), federate.failures);
      }
      assertEquals(Collections.emptyList(), failures);
      third.rti.close();
   }

   /** The operations that wait for a callback in progress, with who delivers the callbacks of the other federate. */
   private static Stream<Arguments> endsAndModels() {
      return Stream.of(Operation.DISCONNECT, Operation.CLOSE, Operation.DISABLE_CALLBACKS)
         .flatMap(operation -> Stream.of(CallbackModel.values()).map(model -> Arguments.of(operation, model)));
   }

   /**
    * The callback of the first federate connects the second one, or closes it while another thread waits to connect
    * it again. The callback of that new connection ends the first federate's: it waits for the callback of the
    * first federate, which waits for no callback of the second one any more.
    */
   @ParameterizedTest
   @MethodSource("endsAndModels")
   void anAmbassadorDoneWithItsLastConnectionClosesNoCircle(Operation operation, CallbackModel model)
      throws Exception {
      for (boolean connected : new boolean[] {false, true}) {
         EmbeddedRti embedded = new EmbeddedRti();
         MockRti first = new MockRti();
         MockRti scripted = new MockRti();
         MicroRtiAmbassador second = connected ? embedded.ambassador() : scripted.rti;
         Scripted calling = new Scripted();
         Scripted next = new Scripted();
         List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
         CountDownLatch ended = new CountDownLatch(1);
         AtomicInteger early = new AtomicInteger();
         calling.action = () -> {
            if (connected) {
               second.close();
            } else {
               second.connect(next, model);
            }
            grace();
         };
         next.action = () -> {
            operation.run(first.rti);
            early.set(calling.inProgress.get());
            ended.countDown();
         };
         first.connect(calling, CallbackModel.HLA_IMMEDIATE);
         if (connected) {
            second.connect(new NullFederateAmbassador(), CallbackModel.HLA_IMMEDIATE);
            start(() -> {
               awaitNotConnected(second);
               second.connect(next, model);
               second.listFederationExecutions();
            }, failures);
         } else {
            // Delivered as soon as there is a connection.
            scripted.pushCallback("FederationSaved", new byte[0]);
         }
         if (model == CallbackModel.HLA_EVOKED) {
            start(() -> {
               while (next.begun.get() == 0) {
                  second.evokeCallback(0);
               }
            }, failures);
         }
         first.pushCallback("FederationSaved", new byte[0]);
         assertTrue(ended.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS), "an end without a circle: " + failures);
         assertEquals(0, early.get(), operation + " returned with the callback in progress, connected: " + connected);
         await(() -> next.inProgress.get() == 0, "the callback of the new connection");
         assertEquals(Collections.emptyList(), failures);
         assertEquals(Collections.emptyList(), calling.failures);
         assertEquals(Collections.emptyList(), next.failures);
         first.rti.close();
         second.close();
         embedded.close();
      }
   }

   /**
    * The callbacks of two federates disable each other's, while a third thread ends the connection of the first one
    * and makes the next one again and again. Every callback returns.
    */
   @Test
   void aCircleIsSeenWhenAnAmbassadorInItHasConnectedAgainMeanwhile() throws Exception {
      // Not closed when the test fails: the callbacks would be waited for.
      EmbeddedRti embedded = new EmbeddedRti();
      MicroRtiAmbassador first = embedded.ambassador();
      MicroRtiAmbassador second = embedded.ambassador();
      Scripted one = new Scripted();
      Scripted two = new Scripted();
      // In some rounds nobody disables the callbacks of the first federate.
      AtomicBoolean alone = new AtomicBoolean();
      AtomicInteger disabling = new AtomicInteger();
      one.action = second::disableCallbacks;
      two.action = () -> {
         disabling.incrementAndGet();
         try {
            if (!alone.get()) {
               first.disableCallbacks();
            }
         } finally {
            disabling.decrementAndGet();
         }
      };
      List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
      AtomicBoolean stop = new AtomicBoolean();
      AtomicInteger rounds = new AtomicInteger();
      second.connect(two, CallbackModel.HLA_IMMEDIATE);
      Thread busy = start(() -> {
         while (!stop.get()) {
            second.enableCallbacks();
            second.listFederationExecutions();
            spin(20_000);
         }
      }, failures);
      Thread again = start(() -> {
         while (!stop.get()) {
            // What was done to a connection is over with it: the callback of the next one comes, unless its callbacks
            // are disabled in their turn, which chance may have happen to all the others.
            alone.set(rounds.get() % 10 == 0);
            if (alone.get()) {
               await(() -> disabling.get() == 0, "a Disable Callbacks of the round before");
            }
            int before = one.begun.get();
            // This thread delivers the callback: the next one begins as soon as can be after the end of the last.
            first.connect(one, CallbackModel.HLA_EVOKED);
            first.listFederationExecutions();
            first.evokeCallback(alone.get() ? 20 : 0);
            if (alone.get()) {
               assertEquals(before + 1, one.begun.get(), "callbacks of a connection that nobody disables");
            }
            first.close();
            rounds.incrementAndGet();
         }
      }, failures);
      long end = System.nanoTime() + 5_000_000_000L;
      while (System.nanoTime() < end) {
         int before = rounds.get();
         await(() -> rounds.get() > before, "a circle through a new connection: " + failures);
      }
      stop.set(true);
      busy.join(Federate.WAIT_MILLIS);
      again.join(Federate.WAIT_MILLIS);
      assertFalse(busy.isAlive() || again.isAlive());
      assertEquals(Collections.emptyList(), failures);
      assertEquals(Collections.emptyList(), one.failures);
      assertEquals(Collections.emptyList(), two.failures);
      assertTrue(one.begun.get() > 0 && two.begun.get() > 0);
      second.close();
      embedded.close();
   }

   /**
    * In a circle the callback in progress of the first federate is left to disable the callbacks: not after the
    * thread that called has enabled them again.
    */
   @Test
   void callbacksEnabledLastStayEnabled() throws Exception {
      EmbeddedRti embedded = new EmbeddedRti();
      MicroRtiAmbassador first = embedded.ambassador();
      MicroRtiAmbassador second = embedded.ambassador();
      Scripted one = new Scripted();
      Scripted two = new Scripted();
      AtomicInteger phase = new AtomicInteger();
      AtomicBoolean circle = new AtomicBoolean();
      one.action = () -> {
         if (circle.get()) {
            phase.set(1);
            second.disableCallbacks();
         }
      };
      two.action = () -> {
         if (circle.get()) {
            await(() -> phase.get() == 1, "the two callbacks of a circle do not both begin");
            spin(3_000);
            first.disableCallbacks();
            phase.set(2);
         }
      };
      first.connect(one, CallbackModel.HLA_IMMEDIATE);
      second.connect(two, CallbackModel.HLA_IMMEDIATE);
      for (int round = 0; round < 3000; round++) {
         // The last callbacks of the round before have read `circle`.
         await(() -> one.inProgress.get() == 0 && two.inProgress.get() == 0, "a callback does not end");
         int ones = one.begun.get();
         int twos = two.begun.get();
         phase.set(0);
         circle.set(true);
         second.listFederationExecutions();
         await(() -> two.begun.get() == twos + 1, "the callback of the second federate");
         first.listFederationExecutions();
         await(() -> phase.get() == 2, "a circle of two that disable");
         spin(round % 1000 * 50L);
         first.enableCallbacks();
         circle.set(false);
         first.listFederationExecutions();
         await(() -> one.begun.get() == ones + 2, "callbacks still disabled after Enable Callbacks, round " + round);
         // What was left to the callback of the second federate is done once that callback has returned.
         await(() -> two.inProgress.get() == 0, "a callback does not end");
         Thread.sleep(0, 200_000);
         second.enableCallbacks();
         second.listFederationExecutions();
         await(() -> two.begun.get() == twos + 2, "the callback after the round");
      }
      assertEquals(Collections.emptyList(), one.failures);
      assertEquals(Collections.emptyList(), two.failures);
      first.close();
      second.close();
      embedded.close();
   }

   /**
    * More virtual threads than there are processors connect and end one RTI ambassador. A virtual thread that waits
    * inside the native library keeps the thread that carries it, which the others need to go on: they do not all
    * wait there.
    */
   @Test
   @EnabledForJreRange(min = JRE.JAVA_21)
   void virtualThreadsTakeTurnsWhateverTheirNumber() throws Exception {
      Method start = Thread.class.getMethod("startVirtualThread", Runnable.class);
      EmbeddedRti embedded = new EmbeddedRti();
      MicroRtiAmbassador rti = embedded.ambassador();
      List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
      AtomicInteger connections = new AtomicInteger();
      List<Thread> threads = new ArrayList<>();
      for (int i = 0; i < 4 * Runtime.getRuntime().availableProcessors(); i++) {
         threads.add((Thread) start.invoke(null, (Runnable) () -> {
            try {
               for (int round = 0; round < 20; round++) {
                  try {
                     rti.connect(new NullFederateAmbassador(), CallbackModel.HLA_IMMEDIATE);
                     connections.incrementAndGet();
                  } catch (AlreadyConnected e) {
                     // By another thread.
                  }
                  rti.close();
               }
            } catch (Throwable e) {
               failures.add(e);
            }
         }));
      }
      long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
      for (Thread thread : threads) {
         thread.join(Math.max(1, (deadline - System.nanoTime()) / 1_000_000));
         assertFalse(thread.isAlive(), () -> "the turn is lost after " + connections + " connections");
      }
      assertEquals(Collections.emptyList(), failures);
      assertTrue(connections.get() > 0);
      embedded.close();
   }

   /**
    * Callbacks on virtual threads, as many as there are threads to carry them, end the connection another virtual
    * thread is ending: each keeps its carrier while it waits for that one, which therefore gives up its own only
    * once it has let the next one in.
    */
   @ParameterizedTest(name = "{0} carriers")
   @EnabledForJreRange(min = JRE.JAVA_21)
   @ValueSource(ints = {1, 2, 5})
   void whoEndsAConnectionNeedsNoCarrierTheCallbacksKeep(int carriers) throws Exception {
      List<String> options = Arrays.asList("-Djdk.virtualThreadScheduler.parallelism=" + carriers,
         "-Djdk.virtualThreadScheduler.maxPoolSize=" + carriers);
      Jvm.Outcome outcome = Jvm.run(options, CarrierProbe.class, Integer.toString(carriers));
      assertEquals(0, outcome.exitCode, outcome.toString());
      assertTrue(outcome.output.contains("every connection ended"), outcome.toString());
   }
}
