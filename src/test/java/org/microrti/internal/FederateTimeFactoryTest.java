package org.microrti.internal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.exceptions.CouldNotCreateLogicalTimeFactory;
import hla.rti1516_2025.exceptions.FederateNotExecutionMember;
import hla.rti1516_2025.time.LogicalTimeFactory;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.microrti.internal.time.Float64TimeFactory;
import org.microrti.internal.time.Integer64TimeFactory;
import org.microrti.internal.wire.ProtoWriter;
import org.microrti.testing.Federate;
import org.microrti.testing.Recorder;
import org.microrti.testing.TickTimes;

/**
 * A logical time implementation of the federate's own (4.1.5 of IEEE Std 1516.1-2025), against the scripted
 * link of the native library playing an RTI whose federation execution uses it: the factory is found by
 * the name the RTI gives at Join, its times are sent as it encodes them and the times of callbacks are
 * decoded with it, by the name the native library gives with each callback.
 */
class FederateTimeFactoryTest {
   private static final String SERVICE = "META-INF/services/" + LogicalTimeFactory.class.getName();

   /** A Time Advance Grant callback with this encoded time. */
   private static byte[] grant(byte[] time) {
      ProtoWriter w = new ProtoWriter(32);
      Codec.data(w, 1, time);
      return w.toByteArray();
   }

   private static long ticksGranted(MockRti mock, int index) {
      Recorder.Event granted = mock.recorder.named("timeAdvanceGrant").get(index);
      return granted.<TickTimes.Time>argument(0).ticks;
   }

   @Test
   void theFactoryOfTheFederateIsFoundByNameAndServesTheFederationExecution() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED).join(TickTimes.NAME);
      LogicalTimeFactory<?, ?> factory = mock.rti.getTimeFactory();
      assertSame(TickTimes.class, factory.getClass());
      assertEquals(TickTimes.NAME, factory.getName());

      // Its times are sent as it encodes them; a time of another implementation is not.
      assertArrayEquals(TickTimes.encoded(42), mock.rti.timeBytes(TickTimes.time(42)));
      assertArrayEquals(TickTimes.encoded(3), mock.rti.intervalBytes(TickTimes.interval(3)));
      assertEquals(0, mock.rti.timeBytes(new Integer64TimeFactory().makeTime(42)).length);
      assertEquals(0, mock.rti.timeBytes(new Float64TimeFactory().makeTime(42)).length);
      assertEquals(0, mock.rti.intervalBytes(new Integer64TimeFactory().makeInterval(3)).length);
      mock.rti.timeAdvanceRequest(TickTimes.time(42));
      mock.rti.enableTimeRegulation(TickTimes.interval(3));
      assertEquals(Arrays.asList("TimeAdvanceRequestRequest", "EnableTimeRegulationRequest"), mock.takeRequests());

      // The callbacks are decoded with it.
      mock.pushCallback("TimeAdvanceGrant", grant(TickTimes.encoded(43)));
      mock.rti.evokeCallback(1.0);
      assertEquals(43, ticksGranted(mock, 0));

      // After the resignation, a callback the RTI sent before it still is.
      mock.rti.resignFederationExecution(ResignAction.NO_ACTION);
      mock.pushCallback("TimeAdvanceGrant", grant(TickTimes.encoded(44)));
      mock.rti.evokeCallback(1.0);
      assertEquals(44, ticksGranted(mock, 1));
      assertEquals(Arrays.asList("ok", "ok"), mock.callbackResponses());
      mock.rti.close();
   }

   @Test
   void anImplementationNobodyProvidesIsRefusedAndTheJoinUndone() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED);
      mock.pushJoinReply("TestNowhereTime");
      CouldNotCreateLogicalTimeFactory refused = assertThrows(CouldNotCreateLogicalTimeFactory.class,
         () -> mock.rti.joinFederationExecution("Mock", "test", "Scripted"));
      assertTrue(refused.getMessage().contains("TestNowhereTime"), refused.getMessage());
      assertEquals(Arrays.asList("JoinFederationExecutionWithNameRequest", "ResignFederationExecutionRequest"),
         mock.takeRequests());
      assertThrows(FederateNotExecutionMember.class, mock.rti::getTimeFactory);

      // The same ambassador joins a federation execution whose implementation it finds.
      mock.join(TickTimes.NAME);
      assertSame(TickTimes.class, mock.rti.getTimeFactory().getClass());
      mock.rti.close();
   }

   /** A class loader that holds back whoever looks the logical time factories up until the test lets go. */
   private static final class Holding extends ClassLoader {
      final CountDownLatch entered = new CountDownLatch(1);
      final CountDownLatch release = new CountDownLatch(1);

      Holding() {
         super(FederateTimeFactoryTest.class.getClassLoader());
      }

      @Override
      public Enumeration<URL> getResources(String name) throws IOException {
         if (name.equals(SERVICE)) {
            entered.countDown();
            try {
               release.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
               Thread.currentThread().interrupt();
            }
         }
         return super.getResources(name);
      }
   }

   /**
    * The native library has the outcome of the Join and delivers a callback of that federation execution
    * while the Java side of the Join is still looking its factory up: the callback does not wait for it, and
    * is decoded with the implementation the native library names with it.
    */
   @Test
   void aCallbackDeliveredWhileTheJoinLooksItsFactoryUpIsDecodedWithIt() throws Exception {
      Holding loader = new Holding();
      MockRti mock = new MockRti().connect(CallbackModel.HLA_IMMEDIATE);
      mock.pushJoinReply(TickTimes.NAME);
      List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
      Thread joining = new Thread(() -> {
         try {
            mock.rti.joinFederationExecution("Mock", "test", "Scripted");
         } catch (Throwable e) {
            failures.add(e);
         }
      }, "joining");
      joining.setContextClassLoader(loader);
      joining.start();
      try {
         assertTrue(loader.entered.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS), "the join looks it up");
         mock.pushCallback("TimeAdvanceGrant", grant(TickTimes.encoded(42)));
         long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
         while (mock.callbackResponses().isEmpty()) {
            assertTrue(System.nanoTime() < deadline, "the callback is answered");
            mock.recorder.awaitMore(mock.recorder.count(), 20);
         }
         // Answered while the Join is still held on the Java side.
         assertTrue(joining.isAlive());
         assertEquals(Collections.singletonList("ok"), mock.callbackResponses());
         assertEquals(42, ticksGranted(mock, 0));
      } finally {
         loader.release.countDown();
         joining.join(Federate.WAIT_MILLIS);
      }
      assertEquals(Collections.emptyList(), failures);
      assertSame(TickTimes.class, mock.rti.getTimeFactory().getClass());
      mock.rti.close();
   }
}
