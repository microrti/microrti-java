package org.microrti.internal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.AttributeHandleValueMap;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.DimensionHandle;
import hla.rti1516_2025.FederateAmbassador;
import hla.rti1516_2025.FederateRestoreStatus;
import hla.rti1516_2025.NullFederateAmbassador;
import hla.rti1516_2025.OrderType;
import hla.rti1516_2025.RangeBounds;
import hla.rti1516_2025.RegionHandle;
import hla.rti1516_2025.RegionHandleSet;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.RestoreStatus;
import hla.rti1516_2025.auth.HLAplainTextPassword;
import hla.rti1516_2025.exceptions.AlreadyConnected;
import hla.rti1516_2025.exceptions.CallNotAllowedFromWithinCallback;
import hla.rti1516_2025.exceptions.ConnectionFailed;
import hla.rti1516_2025.exceptions.CouldNotCreateLogicalTimeFactory;
import hla.rti1516_2025.exceptions.FederateInternalError;
import hla.rti1516_2025.exceptions.FederateIsExecutionMember;
import hla.rti1516_2025.exceptions.FederateNameAlreadyInUse;
import hla.rti1516_2025.exceptions.FederateOwnsAttributes;
import hla.rti1516_2025.exceptions.InvalidCredentials;
import hla.rti1516_2025.exceptions.InvalidRegion;
import hla.rti1516_2025.exceptions.NotConnected;
import hla.rti1516_2025.exceptions.RTIinternalError;
import hla.rti1516_2025.exceptions.RegionDoesNotContainSpecifiedDimension;
import hla.rti1516_2025.exceptions.RestoreInProgress;
import hla.rti1516_2025.exceptions.SaveInProgress;
import hla.rti1516_2025.exceptions.Unauthorized;
import hla.rti1516_2025.time.HLAfloat64Time;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.microrti.internal.wire.ProtoWriter;
import org.microrti.testing.Federate;
import org.microrti.testing.Recorder;

/**
 * Callback delivery against the scripted link, where the test plays the RTI: every callback of the Federate
 * Protocol, the values that have no value, the two callback models, failures, faults and the services a
 * callback may not invoke (12.8 of IEEE Std 1516.1-2025).
 */
class CallbackTest {
   private static final long WAIT = 20_000;

   private static byte[] sample(String message) {
      ProtoWriter w = new ProtoWriter(256);
      ProtoFiles.sample(w, message, new int[1]);
      return w.toByteArray();
   }

   private static byte[] label(String label) {
      ProtoWriter w = new ProtoWriter(32);
      w.string(1, label);
      return w.toByteArray();
   }

   /** Waits for a number of callbacks, delivered by the thread of the HLA_IMMEDIATE model. */
   private static void awaitCount(Recorder recorder, int count) throws InterruptedException {
      long deadline = System.nanoTime() + WAIT * 1_000_000;
      while (recorder.count() < count) {
         assertTrue(System.nanoTime() < deadline, "callbacks: " + recorder.events());
         recorder.awaitMore(recorder.count(), 50);
      }
   }

   @Test
   void everyCallbackReachesItsMethodWithEveryArgument() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED).join("HLAfloat64Time");
      List<String> order = new ArrayList<>(Arrays.asList(GeneratedTables.CALLBACKS));
      // Connection Lost ends the connection: it goes last.
      order.sort((a, b) -> Boolean.compare(a.startsWith("ConnectionLost="), b.startsWith("ConnectionLost=")));
      int delivered = 0;
      for (String entry : order) {
         String message = entry.substring(0, entry.indexOf('='));
         String method = entry.substring(entry.indexOf('=') + 1, entry.indexOf('('));
         mock.pushCallback(message, sample(message));
         assertFalse(mock.rti.evokeMultipleCallbacks(0.0, 1.0), message);
         List<Recorder.Event> events = mock.recorder.events();
         assertEquals(++delivered, events.size(), message);
         Recorder.Event event = events.get(events.size() - 1);
         assertEquals(method, event.name, message);
         assertEquals(ProtoFiles.MESSAGES.get(message).size(), event.arguments.length, message);
         for (Object argument : event.arguments) {
            assertNotNull(argument, message);
         }
         assertSame(Thread.currentThread(), event.thread);
      }
      assertEquals(62, delivered);
      assertEquals(Collections.nCopies(62, "ok"), mock.callbackResponses());
      assertFalse(mock.rti.isConnected(), "the RTI announced the end of the connection");
   }

   /**
    * Each field of each callback reaches its argument with its value: the message is read by its schema alone
    * ({@link FieldValues}) and compared with the arguments the federate ambassador received, in both logical
    * time implementations. Every value of the sample differs from the others, so two fields that swapped their
    * arguments, a value read as another kind, a wrong enumerator or a lost element of a set are all seen.
    */
   @Test
   void everyCallbackCarriesEachFieldToItsArgument() throws Exception {
      for (String timeName : new String[] {"HLAfloat64Time", "HLAinteger64Time"}) {
         MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED).join(timeName);
         List<String> order = new ArrayList<>(Arrays.asList(GeneratedTables.CALLBACKS));
         // Federate Resigned ends the membership, which the ranges of a conveyed region need, and Connection
         // Lost the connection: they go last.
         order.sort(Comparator.comparingInt(entry -> entry.startsWith("ConnectionLost=") ? 2
            : entry.startsWith("FederateResigned=") ? 1 : 0));
         int compared = 0;
         for (String entry : order) {
            String message = entry.substring(0, entry.indexOf('='));
            byte[] body = FieldValues.sample(message);
            int before = mock.recorder.count();
            mock.pushCallback(message, body);
            mock.rti.evokeMultipleCallbacks(0.0, 1.0);
            List<Recorder.Event> events = mock.recorder.events();
            assertEquals(before + 1, events.size(), message);
            Object[] arguments = events.get(before).arguments;
            List<String> expected = FieldValues.fields(message, body);
            assertEquals(expected.size(), arguments.length, message);
            for (int i = 0; i < arguments.length; i++) {
               assertEquals(expected.get(i), FieldValues.of(mock.rti, arguments[i]),
                  timeName + ", " + message + ", argument " + i);
               compared++;
            }
         }
         assertTrue(compared > 62, "arguments compared: " + compared);
         assertEquals(Collections.nCopies(62, "ok"), mock.callbackResponses(), timeName);
      }
   }

   @Test
   void aReflectionWithATimestampCarriesEveryValue() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED).join("HLAfloat64Time");
      mock.pushCallback("ReflectAttributeValuesWithTime", sample("ReflectAttributeValuesWithTime"));
      mock.rti.evokeCallback(1.0);
      Recorder.Event event = mock.recorder.named("reflectAttributeValues").get(0);
      assertEquals(new Handles.ObjectInstance(new byte[] {1, 1, 9}), event.argument(0));
      AttributeHandleValueMap values = event.argument(1);
      assertEquals(2, values.size());
      assertArrayEquals(new byte[] {2, 3, 9}, values.get(new Handles.Attribute(new byte[] {1, 2, 9})));
      assertArrayEquals(new byte[] {2, 5, 9}, values.get(new Handles.Attribute(new byte[] {1, 4, 9})));
      assertEquals(new Handles.Federate(new byte[] {1, 8, 9}), event.argument(4));
      assertArrayEquals(new byte[] {3, 6, 9}, event.<byte[]>argument(2));
      assertEquals("TransportationTypeHandle(010709)", event.argument(3).toString());
      assertEquals(9.5, ((HLAfloat64Time) event.argument(6)).getValue());
      assertSame(OrderType.TIMESTAMP, event.argument(7));
      assertSame(OrderType.TIMESTAMP, event.argument(8));
      assertEquals(new Handles.MessageRetraction(new byte[] {1, 21, 9}), event.argument(9));

      // The conveyed regions are handles of the library, which answers for their ranges itself; the RTI only
      // says that neither a save nor a restore is in progress.
      RegionHandleSet regions = event.argument(5);
      assertEquals(2, regions.size(), regions.toString());
      for (RegionHandle region : regions) {
         assertEquals(2, mock.rti.getDimensionHandleSet(region).size(), region.toString());
         for (DimensionHandle dimension : mock.rti.getDimensionHandleSet(region)) {
            RangeBounds bounds = mock.rti.getRangeBounds(region, dimension);
            assertTrue(bounds.lower > 0 && bounds.upper > bounds.lower, region.toString());
         }
         assertThrows(RegionDoesNotContainSpecifiedDimension.class,
            () -> mock.rti.getRangeBounds(region, new Handles.Dimension(new byte[] {99})));
         // The handle stays usable after it travelled as bytes.
         byte[] encoded = new byte[region.encodedLength() + 3];
         region.encode(encoded, 3);
         RegionHandle decoded = mock.rti.getRegionHandleFactory().decode(encoded, 3);
         assertEquals(region, decoded);
         assertEquals(region.hashCode(), decoded.hashCode());
         assertEquals(mock.rti.getDimensionHandleSet(region), mock.rti.getDimensionHandleSet(decoded));
      }
      assertEquals(Collections.singleton("QueryLogicalTimeRequest"), new HashSet<>(mock.takeRequests()),
         "the RTI was asked nothing about the regions");
      // Any other service gives the handle to the RTI, which does not know it.
      mock.pushException("InvalidRegion", "unknown region");
      assertThrows(InvalidRegion.class, () -> mock.rti.deleteRegion(regions.iterator().next()));
   }

   /**
    * A callback connects again another RTI ambassador with the same federate ambassador, whose Connection Lost
    * waits for that callback to return: it is delivered while Connect waits for it.
    */
   @Test
   void aCallbackMayConnectAgainAnAmbassadorWhoseConnectionLostWaitsForIt() throws Exception {
      MockRti first = new MockRti();
      MockRti second = new MockRti();
      List<String> steps = Collections.synchronizedList(new ArrayList<>());
      CountDownLatch inside = new CountDownLatch(1);
      FederateAmbassador shared = new NullFederateAmbassador() {
         @Override
         public void federationSaved() throws FederateInternalError {
            inside.countDown();
            try {
               Federate.awaitAtTheGate();
               steps.add("begins");
               // The scripted link serves one connection: this one fails, after the same wait.
               assertThrows(ConnectionFailed.class, () -> second.rti.connect(this, CallbackModel.HLA_EVOKED));
               steps.add("ends");
            } catch (Exception e) {
               throw new FederateInternalError(e.toString(), e);
            }
         }

         @Override
         public void connectionLost(String faultDescription) {
            steps.add(faultDescription);
         }
      };
      first.connect(shared, CallbackModel.HLA_EVOKED);
      second.connect(shared, CallbackModel.HLA_EVOKED);
      first.pushCallback("FederationSaved", new byte[0]);
      second.loseConnection("cut");
      ExecutorService pool = Executors.newCachedThreadPool(task -> {
         Thread thread = new Thread(task);
         thread.setDaemon(true);
         return thread;
      });
      try {
         Future<Boolean> evoke = pool.submit(() -> first.rti.evokeCallback(0));
         assertTrue(inside.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS), "the callback began");
         Future<Boolean> lost = pool.submit(() -> second.rti.evokeCallback(0));
         evoke.get(2 * Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS);
         lost.get(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS);
         assertEquals(3, steps.size(), steps + " " + first.callbackResponses());
         assertEquals("begins", steps.get(0));
         assertTrue(steps.get(1).contains("cut"), steps.toString());
         assertEquals("ends", steps.get(2));
      } finally {
         pool.shutdownNow();
      }
   }

   @Test
   void whatHasNoValueIsNull() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED).join("HLAfloat64Time");
      // A reflection without conveyed regions, then one with an empty set of them (9.1.7, 12.10).
      ProtoWriter w = new ProtoWriter(64);
      Codec.data(w, 1, new byte[] {1});
      w.end(w.begin(2));
      Codec.data(w, 4, new byte[] {4});
      Codec.data(w, 5, new byte[] {5});
      mock.pushCallback("ReflectAttributeValues", w.toByteArray());
      w.end(w.begin(6));
      mock.pushCallback("ReflectAttributeValues", w.toByteArray());
      // A removal in receive order: no retraction handle; received order RECEIVE is the default value.
      ProtoWriter removal = new ProtoWriter(64);
      Codec.data(removal, 1, new byte[] {1});
      Codec.data(removal, 3, new byte[] {5});
      Codec.data(removal, 4, ProtoFiles.time(4.0));
      removal.int32(5, 1);
      mock.pushCallback("RemoveObjectInstanceWithTime", removal.toByteArray());
      // A federate that takes no part in a restore has no handle after it (4.35).
      ProtoWriter status = new ProtoWriter(64);
      int array = status.begin(1);
      int entry = status.begin(1);
      Codec.data(status, 1, new byte[] {7});
      status.int32(3, 2);
      status.end(entry);
      status.end(array);
      mock.pushCallback("FederationRestoreStatusResponse", status.toByteArray());
      mock.rti.evokeMultipleCallbacks(0.0, 1.0);

      List<Recorder.Event> reflections = mock.recorder.named("reflectAttributeValues");
      assertEquals(2, reflections.size());
      assertNull(reflections.get(0).argument(5));
      assertEquals(0, reflections.get(0).<byte[]>argument(2).length, "an empty tag is an empty array");
      assertEquals(0, reflections.get(0).<AttributeHandleValueMap>argument(1).size());
      assertEquals(0, reflections.get(1).<RegionHandleSet>argument(5).size());
      Recorder.Event removed = mock.recorder.named("removeObjectInstance").get(0);
      assertEquals(7, removed.arguments.length);
      assertSame(OrderType.TIMESTAMP, removed.argument(4));
      assertSame(OrderType.RECEIVE, removed.argument(5));
      assertNull(removed.argument(6));
      FederateRestoreStatus[] statuses = mock.recorder.named("federationRestoreStatusResponse").get(0).argument(0);
      assertEquals(1, statuses.length);
      assertEquals(new Handles.Federate(new byte[] {7}), statuses[0].preRestoreHandle);
      assertNull(statuses[0].postRestoreHandle);
      assertSame(RestoreStatus.FEDERATE_WAITING_FOR_RESTORE_TO_BEGIN, statuses[0].status);
   }

   @Test
   void evokeCallbackDeliversOneCallbackAndTellsWhetherMoreArePending() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED);
      assertFalse(mock.rti.evokeCallback(0.0));
      for (String label : new String[] {"one", "two", "three"}) {
         mock.pushCallback("SynchronizationPointRegistrationSucceeded", label(label));
      }
      assertTrue(mock.rti.evokeCallback(0.0), "two more are pending");
      assertEquals(1, mock.recorder.count());
      assertFalse(mock.rti.evokeMultipleCallbacks(0.0, 5.0));
      assertEquals(3, mock.recorder.count());
      assertEquals("three", mock.recorder.events().get(2).argument(0));
      // Disabled callbacks stay queued until they are enabled again (10.59, 10.60).
      mock.rti.disableCallbacks();
      mock.pushCallback("SynchronizationPointRegistrationSucceeded", label("four"));
      mock.rti.evokeMultipleCallbacks(0.0, 0.01);
      assertEquals(3, mock.recorder.count());
      mock.rti.enableCallbacks();
      mock.rti.evokeMultipleCallbacks(0.0, 5.0);
      assertEquals(4, mock.recorder.count());
      // Durations that are no durations are taken as none; one beyond the clock has no end but ends with
      // the callback it waits for.
      assertFalse(mock.rti.evokeCallback(-1.0));
      assertFalse(mock.rti.evokeCallback(Double.NaN));
      mock.pushCallback("SynchronizationPointRegistrationSucceeded", label("five"));
      assertFalse(mock.rti.evokeCallback(Double.POSITIVE_INFINITY));
      assertEquals(5, mock.recorder.count());
      mock.rti.disconnect();
      assertFalse(mock.rti.evokeCallback(0.0), "nothing to evoke without a connection");
   }

   @Test
   void callbacksCannotBeSwitchedDuringAFederateSaveOrRestore() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED).join("HLAfloat64Time");
      mock.pushCallback("InitiateFederateSave", label("backup"));
      mock.rti.evokeCallback(1.0);
      assertThrows(SaveInProgress.class, mock.rti::enableCallbacks);
      assertThrows(SaveInProgress.class, mock.rti::disableCallbacks);
      mock.pushCallback("FederationSaved", new byte[0]);
      mock.pushCallback("FederationRestoreBegun", new byte[0]);
      mock.rti.evokeMultipleCallbacks(0.0, 1.0);
      assertThrows(RestoreInProgress.class, mock.rti::enableCallbacks);
      assertThrows(RestoreInProgress.class, mock.rti::disableCallbacks);
      mock.pushCallback("FederationRestored", new byte[0]);
      mock.rti.evokeMultipleCallbacks(0.0, 1.0);
      mock.rti.disableCallbacks();
      mock.rti.enableCallbacks();
      assertEquals(4, mock.recorder.count());
   }

   @Test
   void anExceptionInACallbackIsAFailedCallbackForTheRti() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED);
      mock.recorder.hook(event -> {
         if (event.argument(0).equals("bad")) {
            throw new IllegalStateException("cannot use this label");
         }
         if (event.argument(0).equals("internal")) {
            throw new FederateInternalError("gave up");
         }
         if (event.argument(0).equals("error")) {
            throw new StackOverflowError("too deep");
         }
      });
      for (String label : new String[] {"good", "bad", "internal", "error", "after"}) {
         mock.pushCallback("SynchronizationPointRegistrationSucceeded", label(label));
      }
      // The exception does not reach the caller of evoke, and the next callbacks are delivered.
      assertFalse(mock.rti.evokeMultipleCallbacks(0.0, 5.0));
      assertEquals(5, mock.recorder.count());
      assertEquals(Arrays.asList("ok",
         "FederateInternalError: java.lang.IllegalStateException: cannot use this label",
         "FederateInternalError: gave up",
         "FederateInternalError: java.lang.StackOverflowError: too deep",
         "ok"), mock.callbackResponses());
      assertTrue(mock.rti.isConnected());
   }

   @Test
   void connectionLostIsDeliveredOnceAndEndsTheConnection() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED);
      mock.loseConnection("the cable was cut");
      // A service meets the fault first: the ambassador leaves the connected state, as if the service had
      // gone through it.
      assertThrows(NotConnected.class, () -> mock.rti.getObjectClassHandle("Vehicle"));
      assertFalse(mock.rti.isConnected());
      assertEquals(0, mock.recorder.count(), "Connection Lost waits for an evocation");
      mock.rti.evokeMultipleCallbacks(0.0, 5.0);
      mock.rti.evokeMultipleCallbacks(0.0, 0.05);
      List<Recorder.Event> events = mock.recorder.events();
      assertEquals(1, events.size(), events.toString());
      assertEquals("connectionLost", events.get(0).name);
      assertEquals("the cable was cut", events.get(0).argument(0));
      assertThrows(NotConnected.class, () -> mock.rti.queryLogicalTime());
      // The scripted link is gone: there is nothing to connect to again.
      assertThrows(ConnectionFailed.class,
         () -> mock.rti.connect(mock.recorder.ambassador, CallbackModel.HLA_EVOKED));
   }

   /** What keeps the Connection Lost of a connection in the model HLA_IMMEDIATE from its federate. */
   private enum Untold {
      CALLBACKS_DISABLED, CALLBACK_IN_PROGRESS, CONNECT_THAT_FAILED
   }

   private static Stream<Arguments> untoldAndNextModels() {
      return Stream.of(Untold.values())
         .flatMap(untold -> Stream.of(CallbackModel.values()).map(model -> Arguments.of(untold, model)));
   }

   /**
    * A connection in the model HLA_IMMEDIATE is lost, and the ambassador connects again before its federate was
    * told. The thread of the lost connection delivers nothing of the new one: in the model HLA_EVOKED its
    * callbacks wait for an evoke, in the model HLA_IMMEDIATE they come on the thread of the new connection.
    */
   @ParameterizedTest(name = "{0}, then {1}")
   @MethodSource("untoldAndNextModels")
   void theThreadOfALostConnectionDeliversNothingOfTheNextOne(Untold untold, CallbackModel model) throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_IMMEDIATE);
      CountDownLatch release = new CountDownLatch(untold == Untold.CALLBACK_IN_PROGRESS ? 1 : 0);
      mock.recorder.hook(event -> assertTrue(release.await(WAIT, TimeUnit.MILLISECONDS)));
      mock.pushCallback("SynchronizationPointRegistrationSucceeded", label("first"));
      awaitCount(mock.recorder, 1);
      Thread old = mock.recorder.events().get(0).thread;
      if (untold != Untold.CALLBACK_IN_PROGRESS) {
         mock.rti.disableCallbacks();
      }
      mock.loseConnection("the cable was cut");
      assertThrows(NotConnected.class, () -> mock.rti.getObjectClassHandle("Vehicle"));
      if (untold == Untold.CONNECT_THAT_FAILED) {
         assertThrows(ConnectionFailed.class, () -> mock.rti.connect(new NullFederateAmbassador(), model));
      }
      mock.renew();

      Recorder next = new Recorder();
      ExecutorService pool = Executors.newSingleThreadExecutor();
      try {
         Future<?> connect = pool.submit(() -> mock.rti.connect(next.ambassador, model));
         if (untold == Untold.CALLBACK_IN_PROGRESS) {
            // Connect waits for the callback of the lost connection, and is known to.
            awaitOneWait();
            release.countDown();
         }
         connect.get(WAIT, TimeUnit.MILLISECONDS);
      } finally {
         release.countDown();
         pool.shutdownNow();
      }
      mock.pushCallback("SynchronizationPointRegistrationSucceeded", label("next"));
      old.join(WAIT);
      assertFalse(old.isAlive(), "the thread of the lost connection ends");
      if (model == CallbackModel.HLA_EVOKED) {
         assertEquals(Collections.emptyList(), next.events(), "nobody has evoked");
         mock.rti.evokeMultipleCallbacks(0.0, 5.0);
      }
      awaitCount(next, 1);
      Thread deliverer = next.events().get(0).thread;
      assertNotSame(old, deliverer);
      assertEquals(model == CallbackModel.HLA_EVOKED, deliverer == Thread.currentThread(), deliverer.getName());
      assertEquals("next", next.events().get(0).argument(0));
      mock.rti.disconnect();
      assertEquals(1, next.count(), next.events().toString());
      assertEquals(1, mock.recorder.count(), "Connect ends what is left of the lost connection");
   }

   private static void awaitOneWait() throws InterruptedException {
      long deadline = System.nanoTime() + WAIT * 1_000_000;
      while (Native.waits() != 1) {
         assertTrue(System.nanoTime() < deadline, () -> Native.waits() + " waits in place of one");
         Thread.sleep(2);
      }
   }

   /**
    * The connection is lost and nobody has noticed: the ambassador is still connected for its federate, Connect
    * is refused as such (4.2.5), and the federate is told of the loss by the next evocation (4.4).
    */
   @Test
   void aConnectBeforeALossWasToldDoesNotReplaceTheConnectionLost() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED);
      Recorder second = new Recorder();
      mock.loseConnection("the cable was cut");
      assertThrows(AlreadyConnected.class, () -> mock.rti.connect(second.ambassador, CallbackModel.HLA_EVOKED));
      mock.rti.evokeMultipleCallbacks(0.0, 5.0);
      List<Recorder.Event> events = mock.recorder.events();
      assertEquals(1, events.size(), events.toString());
      assertEquals("connectionLost", events.get(0).name);
      assertEquals(0, second.count(), "the federate that was refused hears nothing");
   }

   @Test
   void aCallbackMayInvokeServicesExceptTheSixOf12Point8() throws Exception {
      for (CallbackModel model : CallbackModel.values()) {
         MockRti mock = new MockRti().connect(model);
         List<String> refused = new ArrayList<>();
         List<Throwable> unexpected = new ArrayList<>();
         mock.recorder.hook(event -> {
            try {
               mock.rti.getObjectClassHandle("Vehicle");
               mock.rti.disableCallbacks();
               mock.rti.enableCallbacks();
               assertTrue(mock.rti.isConnected());
            } catch (Throwable e) {
               unexpected.add(e);
            }
            Recorder other = new Recorder();
            String[] names = {"connect", "disconnect", "join", "join with modules", "resign", "evoke", "evoke multiple"};
            for (int service = 0; service < names.length; service++) {
               try {
                  switch (service) {
                     case 0:
                        mock.rti.connect(other.ambassador, CallbackModel.HLA_EVOKED);
                        break;
                     case 1:
                        mock.rti.disconnect();
                        break;
                     case 2:
                        mock.rti.joinFederationExecution("test", "Scripted");
                        break;
                     case 3:
                        // Refused before the module is looked for.
                        mock.rti.joinFederationExecution("test", "Scripted", new String[] {"no such file.xml"});
                        break;
                     case 4:
                        mock.rti.resignFederationExecution(ResignAction.NO_ACTION);
                        break;
                     case 5:
                        mock.rti.evokeCallback(0.0);
                        break;
                     default:
                        mock.rti.evokeMultipleCallbacks(0.0, 0.0);
                  }
                  unexpected.add(new AssertionError(names[service] + " was allowed"));
               } catch (CallNotAllowedFromWithinCallback e) {
                  refused.add(names[service]);
               } catch (Throwable e) {
                  unexpected.add(e);
               }
            }
         });
         mock.pushCallback("SynchronizationPointRegistrationSucceeded", label("now"));
         if (model == CallbackModel.HLA_EVOKED) {
            mock.rti.evokeCallback(5.0);
         } else {
            awaitCount(mock.recorder, 1);
         }
         // The callback has returned once its response is there. The recorder notes a callback before it runs
         // the hook: the hook is removed only after the callback has returned.
         long deadline = System.nanoTime() + WAIT * 1_000_000;
         while (mock.callbackResponses().isEmpty()) {
            assertTrue(System.nanoTime() < deadline);
            Thread.sleep(5);
         }
         mock.recorder.hook(null);
         assertEquals(Collections.emptyList(), unexpected, model.toString());
         assertEquals(Arrays.asList("connect", "disconnect", "join", "join with modules", "resign", "evoke",
            "evoke multiple"), refused, model.toString());
         assertEquals(Collections.singletonList("GetObjectClassHandleRequest"), mock.takeRequests());
         assertEquals(Collections.singletonList("ok"), mock.callbackResponses());
         // Outside the callback the same thread may invoke them again.
         mock.rti.resignFederationExecution(ResignAction.NO_ACTION);
         mock.rti.disconnect();
      }
   }

   @Test
   void closeInsideACallbackEndsTheConnectionAtOnce() throws Exception {
      for (CallbackModel model : CallbackModel.values()) {
         MockRti mock = new MockRti().connect(model);
         List<Object> seen = new ArrayList<>();
         mock.recorder.hook(event -> {
            mock.rti.close();
            seen.add(mock.rti.isConnected());
            try {
               mock.rti.getObjectClassHandle("Vehicle");
               seen.add("allowed");
            } catch (NotConnected e) {
               seen.add("not connected");
            }
         });
         mock.pushCallback("SynchronizationPointRegistrationSucceeded", label("first"));
         mock.pushCallback("SynchronizationPointRegistrationSucceeded", label("second"));
         if (model == CallbackModel.HLA_EVOKED) {
            mock.rti.evokeMultipleCallbacks(0.0, 1.0);
         } else {
            awaitCount(mock.recorder, 1);
            long deadline = System.nanoTime() + WAIT * 1_000_000;
            while (seen.size() < 2) {
               assertTrue(System.nanoTime() < deadline);
               Thread.sleep(5);
            }
         }
         assertEquals(Arrays.asList(false, "not connected"), seen, model.toString());
         assertEquals(1, mock.recorder.count(), "no other callback is delivered");
         assertFalse(mock.rti.isConnected());
         mock.rti.close();
      }
   }

   @Test
   void immediateCallbacksRunOnADaemonThreadOfTheAmbassador() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_IMMEDIATE);
      mock.recorder.hook(event -> {
         if (event.argument(0).equals("bad")) {
            throw new IllegalStateException("cannot use this label");
         }
      });
      for (String label : new String[] {"one", "bad", "three"}) {
         mock.pushCallback("SynchronizationPointRegistrationSucceeded", label(label));
      }
      // Evoke Callback has no effect in this model: the callbacks come without it.
      assertFalse(mock.rti.evokeCallback(0.0));
      assertFalse(mock.rti.evokeMultipleCallbacks(0.0, 0.0));
      awaitCount(mock.recorder, 3);
      List<Recorder.Event> events = mock.recorder.events();
      Thread thread = events.get(0).thread;
      assertNotSame(Thread.currentThread(), thread);
      assertTrue(thread.isDaemon());
      assertTrue(thread.getName().startsWith("microrti-callbacks-"), thread.getName());
      // A failed callback does not stop the thread.
      assertSame(thread, events.get(2).thread);
      assertEquals("three", events.get(2).argument(0));
      // Disconnect returns once the thread has ended.
      mock.rti.disconnect();
      assertFalse(thread.isAlive());
      assertEquals(Arrays.asList("ok", "FederateInternalError: java.lang.IllegalStateException: cannot use this label",
         "ok"), mock.callbackResponses());
   }

   @Test
   void disableCallbacksWaitsForTheCallbackInProgress() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_IMMEDIATE);
      List<String> order = Collections.synchronizedList(new ArrayList<>());
      CountDownLatch entered = new CountDownLatch(1);
      CountDownLatch release = new CountDownLatch(1);
      mock.recorder.hook(event -> {
         entered.countDown();
         release.await(WAIT, TimeUnit.MILLISECONDS);
         order.add("the callback ends");
      });
      mock.pushCallback("SynchronizationPointRegistrationSucceeded", label("slow"));
      assertTrue(entered.await(WAIT, TimeUnit.MILLISECONDS));
      Thread disabler = new Thread(() -> {
         try {
            mock.rti.disableCallbacks();
            order.add("callbacks are disabled");
         } catch (Exception e) {
            order.add(e.toString());
         }
      });
      disabler.start();
      // Time for a wrong Disable Callbacks to return early; a right one is still waiting, however long this is.
      disabler.join(200);
      release.countDown();
      disabler.join(WAIT);
      assertEquals(Arrays.asList("the callback ends", "callbacks are disabled"), order);
      // Nothing is delivered while disabled.
      mock.recorder.hook(null);
      mock.pushCallback("SynchronizationPointRegistrationSucceeded", label("held"));
      Thread.sleep(50);
      assertEquals(1, mock.recorder.count());
      mock.rti.enableCallbacks();
      awaitCount(mock.recorder, 2);
      mock.rti.close();
   }

   @Test
   void theServicesWrittenByHandRaiseTheExceptionsOfTheirSignatures() throws Exception {
      Recorder recorder = new Recorder();
      MockRti refused = new MockRti();
      refused.pushException("Unauthorized", "no entry");
      assertThrows(Unauthorized.class, () -> refused.rti.connect(recorder.ambassador, CallbackModel.HLA_EVOKED));
      assertFalse(refused.rti.isConnected());
      // Invalid Credentials belongs to the variants of Connect that take credentials only.
      MockRti plain = new MockRti();
      plain.pushException("InvalidCredentials", "malformed");
      RTIinternalError internal = assertThrows(RTIinternalError.class,
         () -> plain.rti.connect(recorder.ambassador, CallbackModel.HLA_EVOKED));
      assertTrue(internal.getMessage().contains("InvalidCredentials"), internal.getMessage());
      MockRti withCredentials = new MockRti();
      withCredentials.pushException("InvalidCredentials", "malformed");
      assertThrows(InvalidCredentials.class, () -> withCredentials.rti.connect(recorder.ambassador,
         CallbackModel.HLA_EVOKED, new HLAplainTextPassword("secret")));

      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED);
      mock.pushException("FederateNameAlreadyInUse", "taken");
      assertThrows(FederateNameAlreadyInUse.class, () -> mock.rti.joinFederationExecution("A", "test", "Scripted"));
      mock.pushException("FederateNameAlreadyInUse", "taken");
      assertThrows(RTIinternalError.class, () -> mock.rti.joinFederationExecution("test", "Scripted"));
      // A logical time implementation this API does not have: the federate is resigned again at once.
      mock.takeRequests();
      assertThrows(CouldNotCreateLogicalTimeFactory.class, () -> mock.join("SomeOtherTime"));
      assertEquals(Arrays.asList("JoinFederationExecutionWithNameRequest", "ResignFederationExecutionRequest"),
         mock.takeRequests());
      mock.join("HLAinteger64Time");
      assertEquals("HLAinteger64Time", mock.rti.getTimeFactory().getName());
      mock.pushException("FederateOwnsAttributes", "still owning");
      assertThrows(FederateOwnsAttributes.class, () -> mock.rti.resignFederationExecution(ResignAction.NO_ACTION));
      mock.pushException("FederateIsExecutionMember", "resign first");
      assertThrows(FederateIsExecutionMember.class, mock.rti::disconnect);
      assertTrue(mock.rti.isConnected(), "a refused Disconnect leaves the connection");
      mock.rti.disconnect();
      assertFalse(mock.rti.isConnected());
   }
}
