package org.microrti;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.FederateAmbassador;
import hla.rti1516_2025.FederationExecutionInformationSet;
import hla.rti1516_2025.NullFederateAmbassador;
import hla.rti1516_2025.ParameterHandleValueMap;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.microrti.testing.Federate;
import org.microrti.testing.Fleet;
import org.microrti.testing.Foms;
import org.microrti.testing.Recorder;

/** Several RTI ambassadors in one process, each on its own thread, and one ambassador used by many threads. */
class ThreadsTest {
   private static final int FEDERATES = 4;
   private static final int MESSAGES = 50;

   @Test
   void federatesOnTheirOwnThreadsTalkToEachOther() throws Exception {
      try (EmbeddedRti embedded = EmbeddedRti.builder().tickPeriod(Duration.ofMillis(5)).build()) {
         Federate creator = Federate.connected(embedded, CallbackModel.HLA_EVOKED);
         creator.rti.createFederationExecution("Crowd", Foms.fleet());
         List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
         List<Set<String>> received = new ArrayList<>();
         CyclicBarrier everyoneSubscribed = new CyclicBarrier(FEDERATES);
         List<Thread> threads = new ArrayList<>();
         for (int index = 0; index < FEDERATES; index++) {
            int number = index;
            Set<String> texts = Collections.synchronizedSet(new HashSet<>());
            received.add(texts);
            Thread thread = new Thread(() -> {
               CallbackModel model = number % 2 == 0 ? CallbackModel.HLA_EVOKED : CallbackModel.HLA_IMMEDIATE;
               try {
                  Federate federate = Federate.joined(embedded, model, "federate-" + number, "Crowd");
                  Fleet fleet = new Fleet(federate.rti);
                  federate.recorder.hook(event -> {
                     if (event.name.equals("receiveInteraction")) {
                        texts.add(Fleet.text(event.<ParameterHandleValueMap>argument(1).get(fleet.text)));
                     }
                  });
                  federate.rti.publishInteractionClass(fleet.hail);
                  federate.rti.subscribeInteractionClass(fleet.hail);
                  everyoneSubscribed.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS);
                  for (int message = 0; message < MESSAGES; message++) {
                     federate.rti.sendInteraction(fleet.hail, fleet.parameters(fleet.text, number + ":" + message),
                        new byte[0]);
                     federate.pump();
                  }
                  long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
                  while (texts.size() < (FEDERATES - 1) * MESSAGES && System.nanoTime() < deadline) {
                     if (model == CallbackModel.HLA_EVOKED) {
                        federate.rti.evokeMultipleCallbacks(0.01, 0.05);
                     } else {
                        Thread.sleep(5);
                     }
                  }
                  federate.leave();
               } catch (Throwable e) {
                  failures.add(e);
               }
            }, "federate-" + number);
            threads.add(thread);
            thread.start();
         }
         for (Thread thread : threads) {
            thread.join(3 * Federate.WAIT_MILLIS);
         }
         assertEquals(Collections.emptyList(), failures);
         for (int index = 0; index < FEDERATES; index++) {
            // Every federate heard every message of the others, and none of its own.
            Set<String> expected = new HashSet<>();
            for (int other = 0; other < FEDERATES; other++) {
               for (int message = 0; other != index && message < MESSAGES; message++) {
                  expected.add(other + ":" + message);
               }
            }
            assertEquals(expected, received.get(index), "federate " + index);
         }
         creator.rti.destroyFederationExecution("Crowd");
         creator.leave();
      }
   }

   @Test
   void manyThreadsInvokeServicesWhileCallbacksAreDelivered() throws Exception {
      try (EmbeddedRti embedded = EmbeddedRti.builder().tickPeriod(Duration.ofMillis(5)).build()) {
         Federate sender = Federate.connected(embedded, CallbackModel.HLA_EVOKED);
         sender.rti.createFederationExecution("Busy", Foms.fleet());
         sender.rti.joinFederationExecution("sender", "test", "Busy");
         Federate busy = Federate.joined(embedded, CallbackModel.HLA_IMMEDIATE, "busy", "Busy");
         Fleet sending = new Fleet(sender.rti);
         Fleet fleet = new Fleet(busy.rti);
         List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
         // The callbacks invoke services too, on the callback thread.
         busy.recorder.hook(event -> {
            if (!"HLAinteractionRoot.Hail".equals(busy.rti.getInteractionClassName(event.argument(0)))) {
               failures.add(new AssertionError("wrong name inside a callback"));
            }
         });
         sender.rti.publishInteractionClass(sending.hail);
         busy.rti.subscribeInteractionClass(fleet.hail);
         List<Thread> threads = new ArrayList<>();
         for (int index = 0; index < 4; index++) {
            Thread thread = new Thread(() -> {
               try {
                  for (int call = 0; call < 500; call++) {
                     assertEquals("Text", busy.rti.getParameterName(fleet.hail, fleet.text));
                     assertEquals(fleet.vehicle, busy.rti.getObjectClassHandle("Vehicle"));
                  }
               } catch (Throwable e) {
                  failures.add(e);
               }
            });
            threads.add(thread);
            thread.start();
         }
         for (int message = 0; message < 200; message++) {
            sender.rti.sendInteraction(sending.hail, sending.parameters(sending.text, "" + message), new byte[0]);
         }
         for (Thread thread : threads) {
            thread.join(3 * Federate.WAIT_MILLIS);
         }
         long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
         while (busy.named("receiveInteraction").size() < 200) {
            assertTrue(System.nanoTime() < deadline, "received " + busy.named("receiveInteraction").size());
            busy.recorder.awaitMore(busy.recorder.count(), 50);
         }
         assertEquals(Collections.emptyList(), failures);
         List<Recorder.Event> received = busy.named("receiveInteraction");
         for (int message = 0; message < 200; message++) {
            assertEquals("" + message,
               Fleet.text(received.get(message).<ParameterHandleValueMap>argument(1).get(fleet.text)), "in order");
         }
         busy.leave();
         sender.leave();
      }
   }

   private static ExecutorService daemons() {
      return Executors.newCachedThreadPool(task -> {
         Thread thread = new Thread(task);
         thread.setDaemon(true);
         return thread;
      });
   }

   /**
    * One federate ambassador given to two RTI ambassadors is called by one of them at a time (12.8): the first
    * callback holds the instance until the thread of the other connection waits for it with its own.
    */
   @Test
   void oneFederateAmbassadorGivenToTwoConnectionsIsCalledByOneAtATime() throws Exception {
      CountDownLatch bothDone = new CountDownLatch(2);
      AtomicInteger begun = new AtomicInteger();
      AtomicInteger inside = new AtomicInteger();
      AtomicInteger most = new AtomicInteger();
      Set<Thread> threads = Collections.synchronizedSet(new HashSet<>());
      List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
      FederateAmbassador shared = new NullFederateAmbassador() {
         @Override
         public void announceSynchronizationPoint(String label, byte[] tag) {
            most.accumulateAndGet(inside.incrementAndGet(), Math::max);
            threads.add(Thread.currentThread());
            try {
               if (begun.incrementAndGet() == 1) {
                  Federate.awaitAtTheGate();
               }
            } catch (Throwable e) {
               failures.add(e);
            }
            inside.decrementAndGet();
            bothDone.countDown();
         }

         /** The instances are told apart by identity, not by what a federate makes of equality. */
         @Override
         public boolean equals(Object other) {
            throw new AssertionError("equals of the federate ambassador");
         }

         @Override
         public int hashCode() {
            throw new AssertionError("hashCode of the federate ambassador");
         }
      };
      try (EmbeddedRti embedded = EmbeddedRti.builder().tickPeriod(Duration.ofMillis(5)).build();
         MicroRtiAmbassador first = embedded.ambassador();
         MicroRtiAmbassador second = embedded.ambassador()) {
         first.connect(shared, CallbackModel.HLA_IMMEDIATE);
         second.connect(shared, CallbackModel.HLA_IMMEDIATE);
         first.createFederationExecution("Shared", Foms.fleet());
         first.joinFederationExecution("first", "test", "Shared");
         second.joinFederationExecution("second", "test", "Shared");
         first.registerFederationSynchronizationPoint("together", new byte[0]);
         assertTrue(bothDone.await(3 * Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS), "both are announced the point");
         assertEquals(Collections.emptyList(), failures);
         assertEquals(2, threads.size(), "each connection delivered on its own thread");
         assertEquals(1, most.get(), "one callback at a time");
      }
   }

   /** What a callback does on another connection that shares its federate ambassador. */
   private enum OnTheOther {
      DISCONNECT, CLOSE, EVOKE_CALLBACK, EVOKE_MULTIPLE_CALLBACKS, DISABLE_CALLBACKS;

      void run(MicroRtiAmbassador other) throws Exception {
         switch (this) {
            case DISCONNECT:
               other.disconnect();
               break;
            case CLOSE:
               other.close();
               break;
            case EVOKE_CALLBACK:
               other.evokeCallback(0);
               break;
            case EVOKE_MULTIPLE_CALLBACKS:
               other.evokeMultipleCallbacks(0, 0);
               break;
            default:
               other.disableCallbacks();
         }
      }
   }

   /**
    * A callback invokes, on another connection with the same federate ambassador, an operation that waits for
    * the callback in progress there, while that callback waits for the federate ambassador. The callback of the
    * other connection runs while the operation waits, and the operation returns.
    */
   @ParameterizedTest
   @EnumSource(OnTheOther.class)
   void aCallbackMayWaitForTheOtherConnectionOfItsFederateAmbassador(OnTheOther operation) throws Exception {
      ExecutorService pool = daemons();
      List<String> steps = Collections.synchronizedList(new ArrayList<>());
      List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
      CountDownLatch firstInside = new CountDownLatch(1);
      try (EmbeddedRti embedded = new EmbeddedRti()) {
         MicroRtiAmbassador first = embedded.ambassador();
         MicroRtiAmbassador second = embedded.ambassador();
         FederateAmbassador shared = new NullFederateAmbassador() {
            @Override
            public void reportFederationExecutions(FederationExecutionInformationSet report) {
               if (firstInside.getCount() == 0) {
                  steps.add("second");
                  return;
               }
               firstInside.countDown();
               try {
                  Federate.awaitAtTheGate();
                  steps.add("first begins");
                  operation.run(second);
                  steps.add("first ends");
               } catch (Throwable e) {
                  failures.add(e);
               }
            }
         };
         first.connect(shared, CallbackModel.HLA_EVOKED);
         second.connect(shared, CallbackModel.HLA_EVOKED);
         first.listFederationExecutions();
         second.listFederationExecutions();
         Future<Boolean> firstEvoke = pool.submit(() -> first.evokeCallback(20));
         assertTrue(firstInside.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS), "the first callback began");
         Future<Boolean> secondEvoke = pool.submit(() -> second.evokeCallback(20));
         firstEvoke.get(2 * Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS);
         secondEvoke.get(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS);
         assertEquals(Collections.emptyList(), failures);
         assertEquals(Arrays.asList("first begins", "second", "first ends"), steps);
         first.close();
         second.close();
      } finally {
         pool.shutdownNow();
      }
   }

   /**
    * Two federate ambassadors, each given to two connections, whose callbacks all invoke services on every other
    * connection, again and again. Those that wait for a callback are only invoked on a connection of a higher
    * number: two callbacks that wait for each other's connection never return, shared or not.
    */
   @Test
   void callbacksOfSharedFederateAmbassadorsInvokeServicesOnEachOther() throws Exception {
      int rounds = 200;
      ExecutorService pool = daemons();
      List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
      List<MicroRtiAmbassador> connections = new ArrayList<>();
      AtomicInteger delivered = new AtomicInteger();
      // The connection the thread evokes.
      ThreadLocal<Integer> evoked = new ThreadLocal<>();
      try (EmbeddedRti embedded = new EmbeddedRti()) {
         for (int index = 0; index < 4; index++) {
            connections.add(embedded.ambassador());
         }
         List<FederateAmbassador> federates = new ArrayList<>();
         for (int side = 0; side < 2; side++) {
            AtomicInteger inside = new AtomicInteger();
            federates.add(new NullFederateAmbassador() {
               @Override
               public void reportFederationExecutions(FederationExecutionInformationSet report) {
                  if (inside.incrementAndGet() != 1) {
                     failures.add(new AssertionError("two callbacks at once"));
                  }
                  Thread.yield();
                  inside.decrementAndGet();
                  int self = evoked.get();
                  try {
                     for (int index = 0; index < 4; index++) {
                        MicroRtiAmbassador target = connections.get(index);
                        if (index != self && delivered.get() < rounds) {
                           target.listFederationExecutions();
                        }
                        if (index == self + 2) {
                           // The other connection of the same federate ambassador; no other thread enables its
                           // callbacks meanwhile, so that the wait for the one in progress is a short one.
                           target.disableCallbacks();
                           target.enableCallbacks();
                        } else if (index == self + 1) {
                           evoked.set(index);
                           target.evokeCallback(0);
                           evoked.set(self);
                        }
                     }
                  } catch (Throwable e) {
                     failures.add(e);
                  }
                  delivered.incrementAndGet();
               }
            });
         }
         for (int index = 0; index < 4; index++) {
            connections.get(index).connect(federates.get(index % 2), CallbackModel.HLA_EVOKED);
         }
         List<Future<?>> evokers = new ArrayList<>();
         for (int index = 0; index < 4; index++) {
            int self = index;
            MicroRtiAmbassador connection = connections.get(index);
            connection.listFederationExecutions();
            evokers.add(pool.submit(() -> {
               evoked.set(self);
               while (delivered.get() < rounds && failures.isEmpty()) {
                  connection.evokeCallback(0.01);
               }
               return null;
            }));
         }
         for (Future<?> evoker : evokers) {
            evoker.get(3 * Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS);
         }
         assertEquals(Collections.emptyList(), failures);
         assertTrue(delivered.get() >= rounds, "delivered " + delivered);
         for (MicroRtiAmbassador connection : connections) {
            connection.close();
         }
      } finally {
         pool.shutdownNow();
      }
   }
}
