package org.microrti;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.ParameterHandleValueMap;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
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
}
