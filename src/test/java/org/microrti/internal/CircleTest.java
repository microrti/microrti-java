package org.microrti.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.FederationExecutionInformationSet;
import hla.rti1516_2025.NullFederateAmbassador;
import hla.rti1516_2025.exceptions.AlreadyConnected;
import hla.rti1516_2025.exceptions.RTIinternalError;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.microrti.EmbeddedRti;
import org.microrti.MicroRtiAmbassador;
import org.microrti.testing.Federate;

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
    * Waits until one callback in progress waits for another one: until it is known to, not only about to. Asks
    * from outside, because a second wait would change what the first one finds.
    */
   private static void awaitOneWait() throws InterruptedException {
      long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
      while (Native.waits() != 1) {
         assertTrue(System.nanoTime() < deadline, "the other callback does not wait for this one");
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
               awaitOneWait();
            }
            second.rti.disconnect();
         };
         second.action = () -> {
            assertTrue(ending.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS));
            if (last == Last.THE_CALLBACK_THAT_IS_ENDED) {
               awaitOneWait();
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
            awaitOneWait();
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
            awaitOneWait();
            // The thread outside ends the connection first, then waits for its callback.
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
}
