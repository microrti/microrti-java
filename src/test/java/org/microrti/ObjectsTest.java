package org.microrti;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.AttributeHandle;
import hla.rti1516_2025.AttributeHandleSet;
import hla.rti1516_2025.AttributeHandleValueMap;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.MessageRetractionReturn;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.OrderType;
import hla.rti1516_2025.ParameterHandleValueMap;
import hla.rti1516_2025.TransportationTypeHandle;
import hla.rti1516_2025.exceptions.AttributeNotDefined;
import hla.rti1516_2025.exceptions.AttributeNotOwned;
import hla.rti1516_2025.exceptions.DeletePrivilegeNotHeld;
import hla.rti1516_2025.exceptions.FederateOwnsAttributes;
import hla.rti1516_2025.exceptions.IllegalName;
import hla.rti1516_2025.exceptions.InteractionClassNotDefined;
import hla.rti1516_2025.exceptions.InteractionClassNotPublished;
import hla.rti1516_2025.exceptions.InteractionParameterNotDefined;
import hla.rti1516_2025.exceptions.InvalidLogicalTime;
import hla.rti1516_2025.exceptions.InvalidTransportationTypeHandle;
import hla.rti1516_2025.exceptions.NameSetWasEmpty;
import hla.rti1516_2025.exceptions.ObjectClassNotDefined;
import hla.rti1516_2025.exceptions.ObjectClassNotPublished;
import hla.rti1516_2025.exceptions.ObjectInstanceNameInUse;
import hla.rti1516_2025.exceptions.ObjectInstanceNameNotReserved;
import hla.rti1516_2025.exceptions.ObjectInstanceNotKnown;
import hla.rti1516_2025.exceptions.OwnershipAcquisitionPending;
import hla.rti1516_2025.exceptions.RTIinternalError;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.microrti.testing.Federate;
import org.microrti.testing.Harbor;
import org.microrti.testing.HarborFederation;
import org.microrti.testing.Recorder;
import org.microrti.testing.Times;

/**
 * Object management (clause 6 of IEEE Std 1516.1-2025) through the standard API, between federates of one
 * process on an embedded RTI: every alternative of every service, every callback with all its arguments,
 * the advisories with their switches (6.19, 6.20, 6.23, 6.24, 10.37, 10.39), update rates (6.1.13),
 * transportation types (6.25 to 6.33) and the exceptions a federate can cause.
 */
class ObjectsTest {
   private static final byte[] NO_TAG = new byte[0];

   private HarborFederation harbor;

   @BeforeEach
   void createFederation() throws Exception {
      harbor = new HarborFederation();
   }

   @AfterEach
   void leave() {
      harbor.close();
   }

   // ---- Object instance names (6.2 to 6.7) and registration with a name (6.8) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void objectInstanceNamesAreReservedAndReleased(CallbackModel model) throws Exception {
      Federate first = harbor.join("first", model);
      Federate second = harbor.join("second", model);
      Harbor f = new Harbor(first.rti);

      // 6.2, 6.3: the result goes to the reserving federate; a name is reserved once.
      first.rti.reserveObjectInstanceName("dock-1");
      assertEquals("dock-1", harbor.one(first, "objectInstanceNameReservationSucceeded").argument(0));
      harbor.nothing(second);
      second.rti.reserveObjectInstanceName("dock-1");
      assertEquals("dock-1", harbor.one(second, "objectInstanceNameReservationFailed").argument(0));
      first.rti.reserveObjectInstanceName("dock-1");
      assertEquals("dock-1", harbor.one(first, "objectInstanceNameReservationFailed").argument(0));
      assertThrows(IllegalName.class, () -> first.rti.reserveObjectInstanceName("HLAdock"));
      // 6.2 forbids only the prefix HLA; MicroRTI refuses the empty name as well.
      assertThrows(IllegalName.class, () -> first.rti.reserveObjectInstanceName(""));

      // 6.4: only the federate that holds the reservation releases it; then the name is free.
      assertThrows(ObjectInstanceNameNotReserved.class, () -> second.rti.releaseObjectInstanceName("dock-1"));
      first.rti.releaseObjectInstanceName("dock-1");
      assertThrows(ObjectInstanceNameNotReserved.class, () -> first.rti.releaseObjectInstanceName("dock-1"));
      second.rti.reserveObjectInstanceName("dock-1");
      assertEquals("dock-1", harbor.one(second, "objectInstanceNameReservationSucceeded").argument(0));

      // 6.5, 6.6: several names succeed or fail as a whole.
      Set<String> piers = Set.of("pier-1", "pier-2", "pier-3");
      first.rti.reserveMultipleObjectInstanceNames(piers);
      assertEquals(piers, harbor.one(first, "multipleObjectInstanceNameReservationSucceeded").argument(0));
      second.rti.reserveMultipleObjectInstanceNames(Set.of("pier-3", "pier-4"));
      assertEquals(Set.of("pier-3", "pier-4"),
         harbor.one(second, "multipleObjectInstanceNameReservationFailed").argument(0));
      assertThrows(ObjectInstanceNameNotReserved.class, () -> second.rti.releaseObjectInstanceName("pier-4"));
      assertThrows(NameSetWasEmpty.class, () -> first.rti.reserveMultipleObjectInstanceNames(Set.of()));
      assertThrows(IllegalName.class,
         () -> first.rti.reserveMultipleObjectInstanceNames(Set.of("pier-5", "HLApier")));

      // 6.7: one name the federate does not hold refuses the release of all.
      assertThrows(ObjectInstanceNameNotReserved.class,
         () -> first.rti.releaseMultipleObjectInstanceNames(Set.of("pier-1", "pier-9")));
      assertThrows(ObjectInstanceNameNotReserved.class,
         () -> second.rti.releaseMultipleObjectInstanceNames(Set.of("pier-1")));
      first.rti.releaseMultipleObjectInstanceNames(Set.of("pier-1", "pier-2"));
      // The other federate gets the released names, and the one the refused set did not reserve.
      Set<String> released = Set.of("pier-1", "pier-2", "pier-5");
      second.rti.reserveMultipleObjectInstanceNames(released);
      assertEquals(released, harbor.one(second, "multipleObjectInstanceNameReservationSucceeded").argument(0));
      harbor.nothing(first);

      // 6.8 with a name: reserved by this federate, and used by one object instance at a time.
      assertThrows(ObjectClassNotPublished.class, () -> first.rti.registerObjectInstance(f.ship, "pier-3"));
      assertThrows(ObjectClassNotPublished.class, () -> first.rti.registerObjectInstance(f.ship));
      first.rti.publishObjectClassAttributes(f.ship, f.attributes(f.name));
      assertThrows(ObjectClassNotPublished.class, () -> first.rti.registerObjectInstance(f.buoy, "pier-3"));
      assertThrows(ObjectClassNotPublished.class, () -> first.rti.registerObjectInstance(f.tanker));
      assertThrows(ObjectInstanceNameNotReserved.class, () -> first.rti.registerObjectInstance(f.ship, "pier-1"));
      ObjectInstanceHandle pier = first.rti.registerObjectInstance(f.ship, "pier-3");
      assertEquals("pier-3", first.rti.getObjectInstanceName(pier));
      assertEquals(pier, first.rti.getObjectInstanceHandle("pier-3"));
      // The other federate subscribes nothing: it does not know the instance (10.7).
      assertThrows(ObjectInstanceNotKnown.class, () -> second.rti.getObjectInstanceHandle("pier-3"));
      assertThrows(ObjectInstanceNameInUse.class, () -> first.rti.registerObjectInstance(f.ship, "pier-3"));
      // The instance keeps its name when the reservation is released. 6.4 makes a released name available
      // to reserve, 6.2 allows one object instance with a name at a time: the standard does not say which
      // wins while the instance exists. MicroRTI refuses the reservation until the instance is deleted.
      first.rti.releaseObjectInstanceName("pier-3");
      second.rti.reserveObjectInstanceName("pier-3");
      assertEquals("pier-3", harbor.one(second, "objectInstanceNameReservationFailed").argument(0));
      assertEquals("pier-3", first.rti.getObjectInstanceName(pier));
      // Once the instance is deleted the name is free.
      first.rti.deleteObjectInstance(pier, NO_TAG);
      second.rti.reserveObjectInstanceName("pier-3");
      assertEquals("pier-3", harbor.one(second, "objectInstanceNameReservationSucceeded").argument(0));
      assertThrows(ObjectClassNotDefined.class, () -> first.rti.registerObjectInstance(f.noObjectClass()));
      assertThrows(ObjectClassNotDefined.class,
         () -> first.rti.registerObjectInstance(f.noObjectClass(), "pier-3"));
   }

   // ---- Update and Reflect Attribute Values (6.10, 6.11) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void updatesAreReflectedWithTagProducerAndTransportationType(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate watcher = harbor.join("watcher", model);
      Harbor h = new Harbor(owner.rti);
      Harbor w = new Harbor(watcher.rti);
      owner.rti.publishObjectClassAttributes(h.tanker, h.attributes(h.name, h.position, h.cargo));
      watcher.rti.subscribeObjectClassAttributes(w.tanker, w.attributes(w.name, w.position, w.cargo));
      ObjectInstanceHandle tanker = owner.rti.registerObjectInstance(h.tanker);
      harbor.one(watcher, "discoverObjectInstance");

      // One reflection per transportation type, each with the tag of the update (6.1.12).
      owner.rti.updateAttributeValues(tanker, h.values(h.name, "Aurora", h.position, "12N", h.cargo, "oil"),
         Harbor.bytes("all"));
      Map<TransportationTypeHandle, Map<AttributeHandle, String>> passels = new HashMap<>();
      for (Recorder.Event passel : harbor.exactly(watcher, "reflectAttributeValues", "reflectAttributeValues")) {
         assertEquals(6, passel.arguments.length, "the callback without a timestamp");
         assertEquals(tanker, passel.argument(0));
         assertEquals("all", Harbor.text(passel.argument(2)));
         assertEquals(owner.handle, passel.argument(4));
         assertNull(passel.argument(5), "no regions are conveyed by default");
         passels.put(passel.argument(3), Harbor.texts(passel.<AttributeHandleValueMap>argument(1)));
      }
      assertEquals(Map.of(w.reliable, Map.of(w.name, "Aurora", w.cargo, "oil"), w.bestEffort,
         Map.of(w.position, "12N")), passels);

      // Values and tags are bytes the RTI does not look into; an empty value is a value.
      byte[] binary = new byte[256];
      for (int index = 0; index < binary.length; index++) {
         binary[index] = (byte) index;
      }
      AttributeHandleValueMap raw = owner.rti.getAttributeHandleValueMapFactory().create(2);
      raw.put(h.name, new byte[0]);
      raw.put(h.cargo, binary);
      owner.rti.updateAttributeValues(tanker, raw, binary);
      Recorder.Event reflected = harbor.one(watcher, "reflectAttributeValues");
      AttributeHandleValueMap values = reflected.argument(1);
      assertEquals(Set.of(w.name, w.cargo), values.keySet());
      assertArrayEquals(new byte[0], values.get(w.name));
      assertArrayEquals(binary, values.get(w.cargo));
      assertArrayEquals(binary, reflected.<byte[]>argument(2));
      // An update without values makes no passel (6.1.12): it reaches nobody.
      owner.rti.updateAttributeValues(tanker, h.values(), Harbor.bytes("nothing"));
      harbor.nothing(watcher);

      // With a timestamp while nobody regulates time: sent in receive order, reflected by the callback
      // with a timestamp, and not retractable.
      MessageRetractionReturn sent = owner.rti.updateAttributeValues(tanker, h.values(h.cargo, "gas"),
         Harbor.bytes("timed"), Times.floatTime(12.5));
      assertFalse(sent.retractionHandleIsValid);
      assertNull(sent.handle);
      reflected = harbor.one(watcher, "reflectAttributeValues");
      assertEquals(10, reflected.arguments.length, "the callback with a timestamp");
      assertEquals(tanker, reflected.argument(0));
      assertEquals(Map.of(w.cargo, "gas"), Harbor.texts(reflected.<AttributeHandleValueMap>argument(1)));
      assertEquals("timed", Harbor.text(reflected.argument(2)));
      assertEquals(w.reliable, reflected.argument(3));
      assertEquals(owner.handle, reflected.argument(4));
      assertNull(reflected.argument(5));
      assertEquals(Times.floatTime(12.5), reflected.argument(6));
      assertSame(OrderType.RECEIVE, reflected.argument(7));
      assertSame(OrderType.RECEIVE, reflected.argument(8));
      assertNull(reflected.argument(9), "a message in receive order has no retraction handle");

      // The exceptions of both alternatives. Light is an attribute of another object class.
      ObjectInstanceHandle unknown = h.noObjectInstance(tanker);
      AttributeHandleValueMap cargo = h.values(h.cargo, "?");
      assertThrows(ObjectInstanceNotKnown.class, () -> owner.rti.updateAttributeValues(unknown, cargo, NO_TAG));
      assertThrows(ObjectInstanceNotKnown.class,
         () -> owner.rti.updateAttributeValues(unknown, cargo, NO_TAG, Times.floatTime(1.0)));
      assertThrows(AttributeNotDefined.class,
         () -> owner.rti.updateAttributeValues(tanker, h.values(h.cargo, "?", h.light, "?"), NO_TAG));
      assertThrows(AttributeNotDefined.class, () -> owner.rti.updateAttributeValues(tanker,
         h.values(h.noAttribute(), "?"), NO_TAG, Times.floatTime(1.0)));
      assertThrows(AttributeNotOwned.class,
         () -> watcher.rti.updateAttributeValues(tanker, w.values(w.cargo, "mine"), NO_TAG));
      assertThrows(AttributeNotOwned.class,
         () -> watcher.rti.updateAttributeValues(tanker, w.values(w.cargo, "mine"), NO_TAG, Times.floatTime(1.0)));
      // The federation execution uses float times: an integer time is not one of its logical times.
      assertThrows(InvalidLogicalTime.class,
         () -> owner.rti.updateAttributeValues(tanker, cargo, NO_TAG, Times.integerTime(1)));
      assertThrows(InvalidLogicalTime.class, () -> owner.rti.updateAttributeValues(tanker, cargo, NO_TAG, null));
      // None of the refused updates reached anybody.
      harbor.nothing(watcher);
      harbor.nothing(owner);
   }

   @Test
   void aTimestampKeepsItsOrderTypeFromARegulatingSenderToEachReceiver() throws Exception {
      Federate owner = harbor.join("owner");
      Federate constrained = harbor.join("constrained");
      Federate free = harbor.join("free");
      Harbor o = new Harbor(owner.rti);
      Harbor c = new Harbor(constrained.rti);
      Harbor f = new Harbor(free.rti);
      owner.rti.publishObjectClassAttributes(o.ship, o.attributes(o.name, o.course));
      constrained.rti.subscribeObjectClassAttributes(c.ship, c.attributes(c.name, c.course));
      free.rti.subscribeObjectClassAttributes(f.ship, f.attributes(f.name, f.course));
      ObjectInstanceHandle ship = owner.rti.registerObjectInstance(o.ship);
      harbor.one(constrained, "discoverObjectInstance");
      harbor.one(free, "discoverObjectInstance");
      owner.rti.enableTimeRegulation(Times.floatInterval(1.0));
      harbor.one(owner, "timeRegulationEnabled");
      constrained.rti.enableTimeConstrained();
      harbor.one(constrained, "timeConstrainedEnabled");

      // Course is sent in timestamp order and Name in receive order (the FOM): two messages. The
      // retraction handle the service returns is the one of the message in timestamp order.
      MessageRetractionReturn sent = owner.rti.updateAttributeValues(ship,
         o.values(o.name, "Aurora", o.course, "090"), Harbor.bytes("both"), Times.floatTime(5.0));
      assertTrue(sent.retractionHandleIsValid);
      // The federate that is not time-constrained receives both at once, in receive order.
      Map<OrderType, Recorder.Event> bySentOrder = new HashMap<>();
      for (Recorder.Event passel : harbor.exactly(free, "reflectAttributeValues", "reflectAttributeValues")) {
         assertEquals(10, passel.arguments.length);
         assertEquals(Times.floatTime(5.0), passel.argument(6));
         assertSame(OrderType.RECEIVE, passel.argument(8));
         bySentOrder.put(passel.argument(7), passel);
      }
      Recorder.Event inReceiveOrder = bySentOrder.get(OrderType.RECEIVE);
      assertEquals(Map.of(f.name, "Aurora"), Harbor.texts(inReceiveOrder.<AttributeHandleValueMap>argument(1)));
      assertNull(inReceiveOrder.argument(9));
      Recorder.Event inTimestampOrder = bySentOrder.get(OrderType.TIMESTAMP);
      assertEquals(Map.of(f.course, "090"), Harbor.texts(inTimestampOrder.<AttributeHandleValueMap>argument(1)));
      assertEquals(sent.handle, inTimestampOrder.argument(9));

      // The time-constrained federate receives the message in receive order when it asks to advance,
      // and the one in timestamp order when its logical time gets there, before the grant.
      harbor.nothing(constrained);
      constrained.rti.timeAdvanceRequest(Times.floatTime(3.0));
      owner.rti.timeAdvanceRequest(Times.floatTime(9.0));
      assertEquals(Times.floatTime(9.0), harbor.one(owner, "timeAdvanceGrant").argument(0));
      List<Recorder.Event> early = harbor.exactly(constrained, "reflectAttributeValues", "timeAdvanceGrant");
      assertEquals(Map.of(c.name, "Aurora"), Harbor.texts(early.get(0).<AttributeHandleValueMap>argument(1)));
      assertSame(OrderType.RECEIVE, early.get(0).argument(7));
      assertSame(OrderType.RECEIVE, early.get(0).argument(8));
      assertEquals(Times.floatTime(3.0), early.get(1).argument(0));
      constrained.rti.timeAdvanceRequest(Times.floatTime(6.0));
      List<Recorder.Event> due = harbor.exactly(constrained, "reflectAttributeValues", "timeAdvanceGrant");
      assertEquals(Map.of(c.course, "090"), Harbor.texts(due.get(0).<AttributeHandleValueMap>argument(1)));
      assertEquals("both", Harbor.text(due.get(0).argument(2)));
      assertEquals(owner.handle, due.get(0).argument(4));
      assertEquals(Times.floatTime(5.0), due.get(0).argument(6));
      assertSame(OrderType.TIMESTAMP, due.get(0).argument(7));
      assertSame(OrderType.TIMESTAMP, due.get(0).argument(8));
      assertEquals(sent.handle, due.get(0).argument(9));

      // The owner is at 9 with a lookahead of 1: an earlier timestamp is refused, by both services.
      assertThrows(InvalidLogicalTime.class, () -> owner.rti.updateAttributeValues(ship,
         o.values(o.course, "180"), NO_TAG, Times.floatTime(9.5)));
      assertThrows(InvalidLogicalTime.class,
         () -> owner.rti.deleteObjectInstance(ship, NO_TAG, Times.floatTime(9.5)));

      // A deletion with a timestamp is a message in timestamp order too (6.16, 6.17).
      MessageRetractionReturn deletion =
         owner.rti.deleteObjectInstance(ship, Harbor.bytes("sunk"), Times.floatTime(12.0));
      assertTrue(deletion.retractionHandleIsValid);
      Recorder.Event removed = harbor.one(free, "removeObjectInstance");
      assertEquals(7, removed.arguments.length, "the callback with a timestamp");
      assertEquals(ship, removed.argument(0));
      assertEquals("sunk", Harbor.text(removed.argument(1)));
      assertEquals(owner.handle, removed.argument(2));
      assertEquals(Times.floatTime(12.0), removed.argument(3));
      assertSame(OrderType.TIMESTAMP, removed.argument(4));
      assertSame(OrderType.RECEIVE, removed.argument(5));
      assertEquals(deletion.handle, removed.argument(6));
      owner.rti.timeAdvanceRequest(Times.floatTime(20.0));
      harbor.one(owner, "timeAdvanceGrant");
      constrained.rti.timeAdvanceRequest(Times.floatTime(15.0));
      removed = harbor.exactly(constrained, "removeObjectInstance", "timeAdvanceGrant").get(0);
      assertEquals(ship, removed.argument(0));
      assertEquals(Times.floatTime(12.0), removed.argument(3));
      assertSame(OrderType.TIMESTAMP, removed.argument(4));
      assertSame(OrderType.TIMESTAMP, removed.argument(5));
      assertEquals(deletion.handle, removed.argument(6));
   }

   @Test
   void bestEffortUpdatesAreReducedToTheSubscribedRate() throws Exception {
      Federate owner = harbor.join("owner");
      Federate reduced = harbor.join("reduced");
      Federate full = harbor.join("full");
      Harbor h = new Harbor(owner.rti);
      Harbor r = new Harbor(reduced.rti);
      Harbor f = new Harbor(full.rti);
      owner.rti.publishObjectClassAttributes(h.ship, h.attributes(h.name, h.position));
      // The rate Rare of the FOM leaves more than a quarter of an hour between two updates.
      assertEquals(0.001, owner.rti.getUpdateRateValue("Rare"));
      reduced.rti.subscribeObjectClassAttributes(r.ship, r.attributes(r.name, r.position), "Rare");
      full.rti.subscribeObjectClassAttributes(f.ship, f.attributes(f.name, f.position));
      ObjectInstanceHandle ship = owner.rti.registerObjectInstance(h.ship);
      harbor.one(reduced, "discoverObjectInstance");
      harbor.one(full, "discoverObjectInstance");
      assertEquals(0.001, reduced.rti.getUpdateRateValueForAttribute(ship, r.position));
      assertEquals(0.0, full.rti.getUpdateRateValueForAttribute(ship, f.position));

      for (String value : List.of("1", "2", "3")) {
         owner.rti.updateAttributeValues(ship, h.values(h.position, "p" + value), NO_TAG);
         owner.rti.updateAttributeValues(ship, h.values(h.name, "n" + value), NO_TAG);
      }
      // Position is best effort: the federate with the rate gets the first update only (6.1.13). Name
      // is reliable: nothing is dropped. The federate without rate gets everything.
      List<String> got = new ArrayList<>();
      for (Recorder.Event reflected : harbor.told(reduced)) {
         got.addAll(Harbor.texts(reflected.<AttributeHandleValueMap>argument(1)).values());
      }
      assertEquals(List.of("p1", "n1", "n2", "n3"), got);
      got.clear();
      for (Recorder.Event reflected : harbor.told(full)) {
         got.addAll(Harbor.texts(reflected.<AttributeHandleValueMap>argument(1)).values());
      }
      assertEquals(List.of("p1", "n1", "p2", "n2", "p3", "n3"), got);
   }

   // ---- Send and Receive Interaction (6.12, 6.13) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void interactionsAreReceivedInTheOrderSentWithOrWithoutATimestamp(CallbackModel model) throws Exception {
      Federate sender = harbor.join("sender", model);
      Federate receiver = harbor.join("receiver", model);
      Harbor s = new Harbor(sender.rti);
      Harbor r = new Harbor(receiver.rti);
      sender.rti.publishInteractionClass(s.unload);
      receiver.rti.subscribeInteractionClass(r.unload);

      // With a timestamp while nobody regulates time: receive order, the callback with a timestamp.
      MessageRetractionReturn sent = sender.rti.sendInteraction(s.unload, s.parameters(s.quay, "east"),
         Harbor.bytes("timed"), Times.floatTime(7.0));
      assertFalse(sent.retractionHandleIsValid);
      assertNull(sent.handle);
      Recorder.Event received = harbor.one(receiver, "receiveInteraction");
      assertEquals(10, received.arguments.length, "the callback with a timestamp");
      assertEquals(r.unload, received.argument(0));
      assertEquals(Map.of(r.quay, "east"), Harbor.texts(received.<ParameterHandleValueMap>argument(1)));
      assertEquals("timed", Harbor.text(received.argument(2)));
      assertEquals(r.bestEffort, received.argument(3));
      assertEquals(sender.handle, received.argument(4));
      assertNull(received.argument(5));
      assertEquals(Times.floatTime(7.0), received.argument(6));
      assertSame(OrderType.RECEIVE, received.argument(7));
      assertSame(OrderType.RECEIVE, received.argument(8));
      assertNull(received.argument(9));

      // Interactions arrive in the order they were sent.
      for (String tag : List.of("one", "two", "three")) {
         sender.rti.sendInteraction(s.unload, s.parameters(), Harbor.bytes(tag));
      }
      List<String> tags = new ArrayList<>();
      for (Recorder.Event event : harbor.exactly(receiver, "receiveInteraction", "receiveInteraction",
         "receiveInteraction")) {
         assertEquals(6, event.arguments.length);
         tags.add(Harbor.text(event.argument(2)));
      }
      assertEquals(List.of("one", "two", "three"), tags);

      // The exceptions of both alternatives. Text is a parameter of another interaction class, Quay the
      // parameter of the subclass of Order.
      InteractionClassHandle none = s.noInteractionClass();
      assertThrows(InteractionClassNotDefined.class, () -> sender.rti.sendInteraction(none, s.parameters(), NO_TAG));
      assertThrows(InteractionClassNotDefined.class,
         () -> sender.rti.sendInteraction(none, s.parameters(), NO_TAG, Times.floatTime(1.0)));
      assertThrows(InteractionParameterNotDefined.class,
         () -> sender.rti.sendInteraction(s.unload, s.parameters(s.text, "?"), NO_TAG));
      assertThrows(InteractionParameterNotDefined.class,
         () -> sender.rti.sendInteraction(s.unload, s.parameters(s.noParameter(), "?"), NO_TAG, Times.floatTime(1.0)));
      assertThrows(InteractionParameterNotDefined.class,
         () -> sender.rti.sendInteraction(s.order, s.parameters(s.quay, "?"), NO_TAG));
      assertThrows(InteractionClassNotPublished.class,
         () -> sender.rti.sendInteraction(s.bell, s.parameters(), NO_TAG));
      assertThrows(InteractionClassNotPublished.class,
         () -> sender.rti.sendInteraction(s.bell, s.parameters(), NO_TAG, Times.floatTime(1.0)));
      assertThrows(InvalidLogicalTime.class,
         () -> sender.rti.sendInteraction(s.unload, s.parameters(), NO_TAG, Times.integerTime(1)));
      assertThrows(InvalidLogicalTime.class,
         () -> sender.rti.sendInteraction(s.unload, s.parameters(), NO_TAG, null));
      harbor.nothing(receiver);
      harbor.nothing(sender);
   }

   // ---- Send and Receive Directed Interaction (6.14, 6.15) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void directedInteractionsReachTheSubscribersOfTheirTarget(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate commander = harbor.join("commander", model);
      Federate stranger = harbor.join("stranger", model);
      Harbor o = new Harbor(owner.rti);
      Harbor c = new Harbor(commander.rti);
      Harbor x = new Harbor(stranger.rti);
      owner.rti.publishObjectClassAttributes(o.tanker, o.attributes(o.name));
      commander.rti.subscribeObjectClassAttributes(c.tanker, c.attributes(c.name));
      ObjectInstanceHandle tanker = owner.rti.registerObjectInstance(o.tanker);
      harbor.one(commander, "discoverObjectInstance");
      owner.rti.subscribeObjectClassDirectedInteractions(o.tanker, o.interactions(o.order, o.unload));
      commander.rti.publishObjectClassDirectedInteractions(c.tanker, c.interactions(c.order, c.unload));

      // Without a timestamp: the transportation type is the one of the interaction class that was sent.
      commander.rti.sendDirectedInteraction(c.unload, tanker, c.parameters(c.priority, "1", c.quay, "north"),
         Harbor.bytes("plain"));
      Recorder.Event received = harbor.one(owner, "receiveDirectedInteraction");
      assertEquals(6, received.arguments.length, "the callback without a timestamp");
      assertEquals(o.unload, received.argument(0));
      assertEquals(tanker, received.argument(1));
      assertEquals(Map.of(o.priority, "1", o.quay, "north"),
         Harbor.texts(received.<ParameterHandleValueMap>argument(2)));
      assertEquals("plain", Harbor.text(received.argument(3)));
      assertEquals(o.bestEffort, received.argument(4));
      assertEquals(commander.handle, received.argument(5));

      // With a timestamp while nobody regulates time: receive order, the callback with a timestamp.
      MessageRetractionReturn sent = commander.rti.sendDirectedInteraction(c.order, tanker,
         c.parameters(c.priority, "3"), Harbor.bytes("timed"), Times.floatTime(4.0));
      assertFalse(sent.retractionHandleIsValid);
      assertNull(sent.handle);
      received = harbor.one(owner, "receiveDirectedInteraction");
      assertEquals(10, received.arguments.length, "the callback with a timestamp");
      assertEquals(o.order, received.argument(0));
      assertEquals(tanker, received.argument(1));
      assertEquals(Map.of(o.priority, "3"), Harbor.texts(received.<ParameterHandleValueMap>argument(2)));
      assertEquals("timed", Harbor.text(received.argument(3)));
      assertEquals(o.reliable, received.argument(4));
      assertEquals(commander.handle, received.argument(5));
      assertEquals(Times.floatTime(4.0), received.argument(6));
      assertSame(OrderType.RECEIVE, received.argument(7));
      assertSame(OrderType.RECEIVE, received.argument(8));
      assertNull(received.argument(9));

      // The sender never receives its own directed interaction.
      owner.rti.publishObjectClassDirectedInteractions(o.tanker, o.interactions(o.order));
      owner.rti.sendDirectedInteraction(o.order, tanker, o.parameters(), Harbor.bytes("to myself"));
      harbor.nothing(owner);

      // The exceptions of both alternatives.
      InteractionClassHandle none = c.noInteractionClass();
      assertThrows(InteractionClassNotDefined.class,
         () -> commander.rti.sendDirectedInteraction(none, tanker, c.parameters(), NO_TAG));
      assertThrows(InteractionClassNotDefined.class,
         () -> commander.rti.sendDirectedInteraction(none, tanker, c.parameters(), NO_TAG, Times.floatTime(1.0)));
      assertThrows(InteractionParameterNotDefined.class,
         () -> commander.rti.sendDirectedInteraction(c.order, tanker, c.parameters(c.quay, "?"), NO_TAG));
      assertThrows(InteractionParameterNotDefined.class, () -> commander.rti.sendDirectedInteraction(c.order,
         tanker, c.parameters(c.noParameter(), "?"), NO_TAG, Times.floatTime(1.0)));
      // A federate that publishes the class at no object class cannot send it at all.
      assertThrows(InteractionClassNotPublished.class,
         () -> stranger.rti.sendDirectedInteraction(x.order, tanker, x.parameters(), NO_TAG));
      assertThrows(InteractionClassNotPublished.class,
         () -> stranger.rti.sendDirectedInteraction(x.order, tanker, x.parameters(), NO_TAG, Times.floatTime(1.0)));
      // A target that does not exist, and one that exists and that the sender does not know.
      ObjectInstanceHandle unknown = c.noObjectInstance(tanker);
      assertThrows(ObjectInstanceNotKnown.class,
         () -> commander.rti.sendDirectedInteraction(c.order, unknown, c.parameters(), NO_TAG));
      assertThrows(ObjectInstanceNotKnown.class,
         () -> commander.rti.sendDirectedInteraction(c.order, unknown, c.parameters(), NO_TAG, Times.floatTime(1.0)));
      stranger.rti.publishObjectClassDirectedInteractions(x.tanker, x.interactions(x.order));
      assertThrows(ObjectInstanceNotKnown.class,
         () -> stranger.rti.sendDirectedInteraction(x.order, tanker, x.parameters(), NO_TAG));
      assertThrows(InvalidLogicalTime.class, () -> commander.rti.sendDirectedInteraction(c.order, tanker,
         c.parameters(), NO_TAG, Times.integerTime(1)));
      assertThrows(InvalidLogicalTime.class,
         () -> commander.rti.sendDirectedInteraction(c.order, tanker, c.parameters(), NO_TAG, null));
      harbor.nothing(owner);
      harbor.nothing(commander);
      harbor.nothing(stranger);
   }

   // ---- Delete and Remove Object Instance (6.16, 6.17), Local Delete Object Instance (6.18) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void deletingRemovesTheInstanceForEveryFederateThatKnowsIt(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate watcher = harbor.join("watcher", model);
      Federate stranger = harbor.join("stranger", model);
      Harbor h = new Harbor(owner.rti);
      Harbor w = new Harbor(watcher.rti);
      Harbor x = new Harbor(stranger.rti);
      owner.rti.publishObjectClassAttributes(h.ship, h.attributes(h.name));
      watcher.rti.subscribeObjectClassAttributes(w.ship, w.attributes(w.name));
      ObjectInstanceHandle first = owner.rti.registerObjectInstance(h.ship);
      ObjectInstanceHandle second = owner.rti.registerObjectInstance(h.ship);
      harbor.exactly(watcher, "discoverObjectInstance", "discoverObjectInstance");

      // The exceptions of both alternatives: an instance that does not exist, one the federate does not
      // know, one whose privilege to delete another federate holds.
      ObjectInstanceHandle unknown = h.noObjectInstance(first);
      assertThrows(ObjectInstanceNotKnown.class, () -> owner.rti.deleteObjectInstance(unknown, NO_TAG));
      assertThrows(ObjectInstanceNotKnown.class,
         () -> owner.rti.deleteObjectInstance(unknown, NO_TAG, Times.floatTime(1.0)));
      assertThrows(ObjectInstanceNotKnown.class, () -> stranger.rti.deleteObjectInstance(first, NO_TAG));
      assertThrows(DeletePrivilegeNotHeld.class, () -> watcher.rti.deleteObjectInstance(first, NO_TAG));
      assertThrows(DeletePrivilegeNotHeld.class,
         () -> watcher.rti.deleteObjectInstance(first, NO_TAG, Times.floatTime(1.0)));
      assertThrows(InvalidLogicalTime.class,
         () -> owner.rti.deleteObjectInstance(first, NO_TAG, Times.integerTime(1)));
      assertThrows(InvalidLogicalTime.class, () -> owner.rti.deleteObjectInstance(first, NO_TAG, null));
      harbor.nothing(watcher);

      owner.rti.deleteObjectInstance(first, Harbor.bytes("scrapped"));
      Recorder.Event removed = harbor.one(watcher, "removeObjectInstance");
      assertEquals(3, removed.arguments.length, "the callback without a timestamp");
      assertEquals(first, removed.argument(0));
      assertEquals("scrapped", Harbor.text(removed.argument(1)));
      assertEquals(owner.handle, removed.argument(2));
      // Nobody knows the instance any more.
      assertThrows(ObjectInstanceNotKnown.class, () -> owner.rti.getObjectInstanceName(first));
      assertThrows(ObjectInstanceNotKnown.class, () -> watcher.rti.getObjectInstanceName(first));
      assertThrows(ObjectInstanceNotKnown.class, () -> owner.rti.deleteObjectInstance(first, NO_TAG));

      // With a timestamp while nobody regulates time: receive order, the callback with a timestamp.
      MessageRetractionReturn sent =
         owner.rti.deleteObjectInstance(second, Harbor.bytes("sold"), Times.floatTime(10.0));
      assertFalse(sent.retractionHandleIsValid);
      assertNull(sent.handle);
      removed = harbor.one(watcher, "removeObjectInstance");
      assertEquals(7, removed.arguments.length, "the callback with a timestamp");
      assertEquals(second, removed.argument(0));
      assertEquals("sold", Harbor.text(removed.argument(1)));
      assertEquals(owner.handle, removed.argument(2));
      assertEquals(Times.floatTime(10.0), removed.argument(3));
      assertSame(OrderType.RECEIVE, removed.argument(4));
      assertSame(OrderType.RECEIVE, removed.argument(5));
      assertNull(removed.argument(6));

      // A late subscriber discovers the instance that is left, and neither of the deleted ones.
      ObjectInstanceHandle third = owner.rti.registerObjectInstance(h.ship);
      stranger.rti.subscribeObjectClassAttributes(x.ship, x.attributes(x.name));
      assertEquals(third, harbor.one(stranger, "discoverObjectInstance").argument(0));
      harbor.nothing(owner);
   }

   @Test
   void aLocallyDeletedInstanceIsForgottenAndDiscoveredAgain() throws Exception {
      Federate owner = harbor.join("owner");
      Federate watcher = harbor.join("watcher");
      Federate stranger = harbor.join("stranger");
      Harbor h = new Harbor(owner.rti);
      Harbor w = new Harbor(watcher.rti);
      owner.rti.publishObjectClassAttributes(h.tanker, h.attributes(h.name, h.cargo));
      watcher.rti.subscribeObjectClassAttributes(w.ship, w.attributes(w.name));
      ObjectInstanceHandle tanker = owner.rti.registerObjectInstance(h.tanker);
      assertEquals(w.ship, harbor.one(watcher, "discoverObjectInstance").argument(1));
      // A subscription at the subclass does not change the class the instance is known at.
      watcher.rti.subscribeObjectClassAttributes(w.tanker, w.attributes(w.cargo));
      harbor.nothing(watcher);
      assertEquals(w.ship, watcher.rti.getKnownObjectClassHandle(tanker));

      // After the local delete the federate discovers the instance again, at the class of that moment.
      watcher.rti.localDeleteObjectInstance(tanker);
      Recorder.Event discovered = harbor.one(watcher, "discoverObjectInstance");
      assertEquals(tanker, discovered.argument(0));
      assertEquals(w.tanker, discovered.argument(1));
      assertEquals(owner.rti.getObjectInstanceName(tanker), discovered.argument(2));
      assertEquals(owner.handle, discovered.argument(3));
      assertEquals(w.tanker, watcher.rti.getKnownObjectClassHandle(tanker));

      // Without a subscription the instance stays unknown to the federate, and exists for the others.
      watcher.rti.unsubscribeObjectClass(w.tanker);
      watcher.rti.unsubscribeObjectClass(w.ship);
      watcher.rti.localDeleteObjectInstance(tanker);
      harbor.nothing(watcher);
      assertThrows(ObjectInstanceNotKnown.class, () -> watcher.rti.getKnownObjectClassHandle(tanker));
      assertThrows(ObjectInstanceNotKnown.class, () -> watcher.rti.localDeleteObjectInstance(tanker));
      assertEquals(h.tanker, owner.rti.getKnownObjectClassHandle(tanker));

      // The exceptions: the owner of an attribute, a federate that never knew the instance, an instance
      // that does not exist, a federate that is acquiring an attribute of the instance.
      assertThrows(FederateOwnsAttributes.class, () -> owner.rti.localDeleteObjectInstance(tanker));
      assertThrows(ObjectInstanceNotKnown.class, () -> stranger.rti.localDeleteObjectInstance(tanker));
      assertThrows(ObjectInstanceNotKnown.class,
         () -> owner.rti.localDeleteObjectInstance(h.noObjectInstance(tanker)));
      watcher.rti.publishObjectClassAttributes(w.tanker, w.attributes(w.name));
      watcher.rti.subscribeObjectClassAttributes(w.tanker, w.attributes(w.name));
      harbor.one(watcher, "discoverObjectInstance");
      watcher.rti.attributeOwnershipAcquisition(tanker, w.attributes(w.name), NO_TAG);
      harbor.one(owner, "requestAttributeOwnershipRelease");
      assertThrows(OwnershipAcquisitionPending.class, () -> watcher.rti.localDeleteObjectInstance(tanker));
      assertEquals(w.tanker, watcher.rti.getKnownObjectClassHandle(tanker));
      watcher.rti.cancelAttributeOwnershipAcquisition(tanker, w.attributes(w.name));
      harbor.one(watcher, "confirmAttributeOwnershipAcquisitionCancellation");
      watcher.rti.localDeleteObjectInstance(tanker);
      harbor.one(watcher, "discoverObjectInstance");
      harbor.nothing(owner);
   }

   // ---- Attributes In Scope and Out Of Scope (6.19, 6.20) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void attributesComeIntoScopeAndGoOutOfScope(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate watcher = harbor.join("watcher", model);
      Harbor h = new Harbor(owner.rti);
      Harbor w = new Harbor(watcher.rti);
      // The FOM has no switches table: the advisory switch starts disabled (10.38).
      assertFalse(watcher.rti.getAttributeScopeAdvisorySwitch());
      watcher.rti.setAttributeScopeAdvisorySwitch(true);
      owner.rti.setAttributeScopeAdvisorySwitch(true);
      owner.rti.publishObjectClassAttributes(h.ship, h.attributes(h.name, h.position));
      watcher.rti.subscribeObjectClassAttributes(w.ship, w.attributes(w.name));

      // In scope with the discovery, for the subscribed attribute that has an owner.
      ObjectInstanceHandle ship = owner.rti.registerObjectInstance(h.ship);
      List<Recorder.Event> told = harbor.exactly(watcher, "discoverObjectInstance", "attributesInScope");
      assertEquals(ship, told.get(1).argument(0));
      assertEquals(Set.of(w.name), told.get(1).argument(1));
      // One more subscribed attribute comes into scope; subscribing it again changes nothing.
      watcher.rti.subscribeObjectClassAttributes(w.ship, w.attributes(w.position));
      Recorder.Event in = harbor.one(watcher, "attributesInScope");
      assertEquals(ship, in.argument(0));
      assertEquals(Set.of(w.position), in.argument(1));
      watcher.rti.subscribeObjectClassAttributes(w.ship, w.attributes(w.name, w.position));
      harbor.nothing(watcher);

      // The owner unpublishes Position: without owner the attribute is out of scope.
      owner.rti.unpublishObjectClassAttributes(h.ship, h.attributes(h.position));
      Recorder.Event out = harbor.one(watcher, "attributesOutOfScope");
      assertEquals(ship, out.argument(0));
      assertEquals(Set.of(w.position), out.argument(1));
      // A federate is not told what its own unsubscription takes out of scope (10.1.2.1); it is told
      // when it subscribes again.
      watcher.rti.unsubscribeObjectClassAttributes(w.ship, w.attributes(w.name));
      harbor.nothing(watcher);
      watcher.rti.subscribeObjectClassAttributes(w.ship, w.attributes(w.name));
      assertEquals(Set.of(w.name), harbor.one(watcher, "attributesInScope").argument(1));

      // With the switch disabled the change is not told, and it is not told later either.
      watcher.rti.setAttributeScopeAdvisorySwitch(false);
      owner.rti.unpublishObjectClass(h.ship);
      harbor.nothing(watcher);
      watcher.rti.setAttributeScopeAdvisorySwitch(true);
      harbor.nothing(watcher);
      // The owner was told nothing: the attributes a federate owns are never in scope for it.
      harbor.nothing(owner);
   }

   // ---- Turn Updates On and Off For Object Instance (6.23, 6.24) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void updatesAreTurnedOnWhileAnotherFederateSubscribesActively(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate slow = harbor.join("slow", model);
      Federate fast = harbor.join("fast", model);
      Harbor h = new Harbor(owner.rti);
      Harbor s = new Harbor(slow.rti);
      Harbor f = new Harbor(fast.rti);
      // The FOM has no switches table: the advisory switch starts disabled (10.36).
      assertFalse(owner.rti.getAttributeRelevanceAdvisorySwitch());
      owner.rti.setAttributeRelevanceAdvisorySwitch(true);
      owner.rti.publishObjectClassAttributes(h.ship, h.attributes(h.name, h.position));
      ObjectInstanceHandle ship = owner.rti.registerObjectInstance(h.ship);
      harbor.nothing(owner);

      // A passive subscription does not turn the updates on.
      slow.rti.subscribeObjectClassAttributesPassively(s.ship, s.attributes(s.name));
      harbor.one(slow, "discoverObjectInstance");
      harbor.nothing(owner);
      // An active one does, and its update rate is told.
      slow.rti.subscribeObjectClassAttributes(s.ship, s.attributes(s.name), "Slow");
      Recorder.Event on = harbor.one(owner, "turnUpdatesOnForObjectInstance");
      assertEquals(3, on.arguments.length, "the callback with an update rate designator");
      assertEquals(ship, on.argument(0));
      assertEquals(Set.of(h.name), on.argument(1));
      assertEquals("Slow", on.argument(2));
      // The highest subscribed rate is the one the owner is told.
      fast.rti.subscribeObjectClassAttributes(f.ship, f.attributes(f.name), "Fast");
      harbor.one(fast, "discoverObjectInstance");
      on = harbor.one(owner, "turnUpdatesOnForObjectInstance");
      assertEquals(Set.of(h.name), on.argument(1));
      assertEquals("Fast", on.argument(2));
      // A subscription without rate wants every update: the callback without designator.
      fast.rti.subscribeObjectClassAttributes(f.ship, f.attributes(f.name));
      on = harbor.one(owner, "turnUpdatesOnForObjectInstance");
      assertEquals(2, on.arguments.length, "the callback without an update rate designator");
      assertEquals(ship, on.argument(0));
      assertEquals(Set.of(h.name), on.argument(1));
      // That subscriber gone, the rate of the one that is left counts again.
      fast.rti.unsubscribeObjectClass(f.ship);
      on = harbor.one(owner, "turnUpdatesOnForObjectInstance");
      assertEquals("Slow", on.argument(2));
      // The last active subscriber gone, the updates are turned off.
      slow.rti.unsubscribeObjectClassAttributes(s.ship, s.attributes(s.name));
      Recorder.Event off = harbor.one(owner, "turnUpdatesOffForObjectInstance");
      assertEquals(ship, off.argument(0));
      assertEquals(Set.of(h.name), off.argument(1));

      // With the switch disabled a change is not told, and it is not told later either (10.1.2.1).
      owner.rti.setAttributeRelevanceAdvisorySwitch(false);
      slow.rti.subscribeObjectClassAttributes(s.ship, s.attributes(s.name, s.position));
      harbor.nothing(owner);
      owner.rti.setAttributeRelevanceAdvisorySwitch(true);
      harbor.nothing(owner);
      // The next change is told, for the attributes it concerns.
      slow.rti.unsubscribeObjectClassAttributes(s.ship, s.attributes(s.position));
      off = harbor.one(owner, "turnUpdatesOffForObjectInstance");
      assertEquals(Set.of(h.position), off.argument(1));
      // The subscribers were told nothing of all this.
      harbor.nothing(slow);
      harbor.nothing(fast);
   }

   // ---- Request and Provide Attribute Value Update (6.21, 6.22) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void attributeValueUpdatesAreRequestedByInstanceAndByClass(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate other = harbor.join("other", model);
      Federate asker = harbor.join("asker", model);
      Harbor o = new Harbor(owner.rti);
      Harbor p = new Harbor(other.rti);
      Harbor a = new Harbor(asker.rti);
      owner.rti.publishObjectClassAttributes(o.tanker, o.attributes(o.name, o.cargo));
      other.rti.publishObjectClassAttributes(p.ship, p.attributes(p.name));
      asker.rti.subscribeObjectClassAttributes(a.ship, a.attributes(a.name));
      ObjectInstanceHandle tanker = owner.rti.registerObjectInstance(o.tanker);
      ObjectInstanceHandle ship = other.rti.registerObjectInstance(p.ship);
      harbor.exactly(asker, "discoverObjectInstance", "discoverObjectInstance");

      // 6.21 for an object instance: its owner is asked, with the tag.
      asker.rti.requestAttributeValueUpdate(tanker, a.attributes(a.name), Harbor.bytes("now"));
      Recorder.Event provide = harbor.one(owner, "provideAttributeValueUpdate");
      assertEquals(tanker, provide.argument(0));
      assertEquals(Set.of(o.name), provide.argument(1));
      assertEquals("now", Harbor.text(provide.argument(2)));
      harbor.nothing(other);
      // Position of the ship has no owner: it is asked from nobody.
      asker.rti.requestAttributeValueUpdate(ship, a.attributes(a.name, a.position), Harbor.bytes("again"));
      provide = harbor.one(other, "provideAttributeValueUpdate");
      assertEquals(ship, provide.argument(0));
      assertEquals(Set.of(p.name), provide.argument(1));
      assertEquals("again", Harbor.text(provide.argument(2)));

      // 6.21 for an object class: the instances of the class and of its subclasses, each owner once per
      // instance.
      asker.rti.requestAttributeValueUpdate(a.ship, a.attributes(a.name), Harbor.bytes("all"));
      provide = harbor.one(owner, "provideAttributeValueUpdate");
      assertEquals(tanker, provide.argument(0));
      assertEquals("all", Harbor.text(provide.argument(2)));
      provide = harbor.one(other, "provideAttributeValueUpdate");
      assertEquals(ship, provide.argument(0));
      assertEquals("all", Harbor.text(provide.argument(2)));
      // By the subclass, with an attribute the asker does not even subscribe.
      asker.rti.requestAttributeValueUpdate(a.tanker, a.attributes(a.cargo), Harbor.bytes("cargo"));
      provide = harbor.one(owner, "provideAttributeValueUpdate");
      assertEquals(tanker, provide.argument(0));
      assertEquals(Set.of(o.cargo), provide.argument(1));
      harbor.nothing(other);
      // An owner that asks is not asked for its own instances.
      owner.rti.requestAttributeValueUpdate(o.ship, o.attributes(o.name), NO_TAG);
      harbor.nothing(owner);
      assertEquals(ship, harbor.one(other, "provideAttributeValueUpdate").argument(0));
      // The owner answers with an update, which is reflected as usual.
      owner.rti.updateAttributeValues(tanker, o.values(o.name, "Aurora"), Harbor.bytes("answer"));
      assertEquals("answer", Harbor.text(harbor.one(asker, "reflectAttributeValues").argument(2)));

      // The exceptions. The asker knows the tanker as a Ship, which has no Cargo.
      AttributeHandleSet names = a.attributes(a.name);
      assertThrows(ObjectInstanceNotKnown.class,
         () -> asker.rti.requestAttributeValueUpdate(a.noObjectInstance(tanker), names, NO_TAG));
      assertThrows(AttributeNotDefined.class,
         () -> asker.rti.requestAttributeValueUpdate(tanker, a.attributes(a.cargo), NO_TAG));
      assertThrows(AttributeNotDefined.class,
         () -> asker.rti.requestAttributeValueUpdate(tanker, a.attributes(a.noAttribute()), NO_TAG));
      assertThrows(ObjectClassNotDefined.class,
         () -> asker.rti.requestAttributeValueUpdate(a.noObjectClass(), names, NO_TAG));
      assertThrows(AttributeNotDefined.class,
         () -> asker.rti.requestAttributeValueUpdate(a.ship, a.attributes(a.cargo), NO_TAG));
      assertThrows(AttributeNotDefined.class,
         () -> asker.rti.requestAttributeValueUpdate(a.buoy, names, NO_TAG));
      harbor.nothing(owner);
      harbor.nothing(other);
   }

   // ---- Transportation types of attributes (6.25 to 6.29) ----

   /** Query Attribute Transportation Type (6.28) and the type of its report (6.29). */
   private TransportationTypeHandle inUse(Federate federate, ObjectInstanceHandle instance,
      AttributeHandle attribute) throws Exception {
      federate.rti.queryAttributeTransportationType(instance, attribute);
      Recorder.Event report = harbor.one(federate, "reportAttributeTransportationType");
      assertEquals(instance, report.argument(0));
      assertEquals(attribute, report.argument(1));
      return report.argument(2);
   }

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void theTransportationTypeOfAttributesIsChangedConfirmedAndReported(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate watcher = harbor.join("watcher", model);
      Harbor h = new Harbor(owner.rti);
      Harbor w = new Harbor(watcher.rti);
      owner.rti.publishObjectClassAttributes(h.ship, h.attributes(h.name, h.position));
      watcher.rti.subscribeObjectClassAttributes(w.ship, w.attributes(w.name, w.position));
      ObjectInstanceHandle first = owner.rti.registerObjectInstance(h.ship);
      harbor.one(watcher, "discoverObjectInstance");
      // Whoever knows the instance can ask what is in use: at first the types of the FOM.
      assertEquals(w.reliable, inUse(watcher, first, w.name));
      assertEquals(w.bestEffort, inUse(watcher, first, w.position));
      assertEquals(h.bestEffort, inUse(owner, first, h.position));

      // 6.25, 6.26: the change is confirmed to the owner, with all the attributes of the request.
      owner.rti.requestAttributeTransportationTypeChange(first, h.attributes(h.position), h.reliable);
      Recorder.Event confirmed = harbor.one(owner, "confirmAttributeTransportationTypeChange");
      assertEquals(first, confirmed.argument(0));
      assertEquals(Set.of(h.position), confirmed.argument(1));
      assertEquals(h.reliable, confirmed.argument(2));
      harbor.nothing(watcher);
      assertEquals(w.reliable, inUse(watcher, first, w.position));
      // Both attributes have the same type now: one reflection, of that type.
      owner.rti.updateAttributeValues(first, h.values(h.name, "Aurora", h.position, "12N"), NO_TAG);
      Recorder.Event reflected = harbor.one(watcher, "reflectAttributeValues");
      assertEquals(Set.of(w.name, w.position), reflected.<AttributeHandleValueMap>argument(1).keySet());
      assertEquals(w.reliable, reflected.argument(3));

      // 6.27: the default is for the instances this federate registers from then on.
      owner.rti.changeDefaultAttributeTransportationType(h.ship, h.attributes(h.name), h.bestEffort);
      harbor.nothing(owner);
      assertEquals(h.reliable, inUse(owner, first, h.name));
      ObjectInstanceHandle second = owner.rti.registerObjectInstance(h.ship);
      harbor.one(watcher, "discoverObjectInstance");
      assertEquals(w.bestEffort, inUse(watcher, second, w.name));
      assertEquals(w.bestEffort, inUse(watcher, second, w.position));
      owner.rti.updateAttributeValues(second, h.values(h.name, "Boreas", h.position, "40S"), NO_TAG);
      reflected = harbor.one(watcher, "reflectAttributeValues");
      assertEquals(Set.of(w.name, w.position), reflected.<AttributeHandleValueMap>argument(1).keySet());
      assertEquals(w.bestEffort, reflected.argument(3));

      // 6.25. Cargo is not an attribute of the class the instance is known at.
      AttributeHandleSet names = h.attributes(h.name);
      TransportationTypeHandle none = h.noTransportationType();
      assertThrows(InvalidTransportationTypeHandle.class,
         () -> owner.rti.requestAttributeTransportationTypeChange(first, names, none));
      assertThrows(ObjectInstanceNotKnown.class,
         () -> owner.rti.requestAttributeTransportationTypeChange(h.noObjectInstance(first), names, h.reliable));
      assertThrows(AttributeNotDefined.class,
         () -> owner.rti.requestAttributeTransportationTypeChange(first, h.attributes(h.cargo), h.reliable));
      assertThrows(AttributeNotOwned.class,
         () -> watcher.rti.requestAttributeTransportationTypeChange(first, w.attributes(w.name), w.bestEffort));
      // 6.27.
      assertThrows(InvalidTransportationTypeHandle.class,
         () -> owner.rti.changeDefaultAttributeTransportationType(h.ship, names, none));
      assertThrows(ObjectClassNotDefined.class,
         () -> owner.rti.changeDefaultAttributeTransportationType(h.noObjectClass(), names, h.reliable));
      assertThrows(AttributeNotDefined.class,
         () -> owner.rti.changeDefaultAttributeTransportationType(h.ship, h.attributes(h.cargo), h.reliable));
      // 6.28.
      assertThrows(ObjectInstanceNotKnown.class,
         () -> watcher.rti.queryAttributeTransportationType(w.noObjectInstance(first), w.name));
      assertThrows(AttributeNotDefined.class,
         () -> watcher.rti.queryAttributeTransportationType(first, w.cargo));
      // None of the refused services changed or confirmed anything.
      harbor.nothing(owner);
      assertEquals(w.reliable, inUse(watcher, first, w.name));
   }

   // ---- Transportation types of interactions (6.30 to 6.33) ----

   /** Query Interaction Transportation Type (6.32) and the type of its report (6.33). */
   private TransportationTypeHandle inUse(Federate asking, FederateHandle federate,
      InteractionClassHandle interactionClass) throws Exception {
      asking.rti.queryInteractionTransportationType(federate, interactionClass);
      Recorder.Event report = harbor.one(asking, "reportInteractionTransportationType");
      assertEquals(federate, report.argument(0));
      assertEquals(interactionClass, report.argument(1));
      return report.argument(2);
   }

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void theTransportationTypeOfInteractionsIsTheOneOfTheirSender(CallbackModel model) throws Exception {
      Federate sender = harbor.join("sender", model);
      Federate other = harbor.join("other", model);
      Federate receiver = harbor.join("receiver", model);
      Harbor s = new Harbor(sender.rti);
      Harbor p = new Harbor(other.rti);
      Harbor r = new Harbor(receiver.rti);
      sender.rti.publishInteractionClass(s.bell);
      other.rti.publishInteractionClass(p.bell);
      receiver.rti.subscribeInteractionClass(r.bell);
      sender.rti.sendInteraction(s.bell, s.parameters(), NO_TAG);
      assertEquals(r.bestEffort, harbor.one(receiver, "receiveInteraction").argument(3), "the type of the FOM");

      // 6.30, 6.31: the change is confirmed, and it is for the federate that asked only.
      sender.rti.requestInteractionTransportationTypeChange(s.bell, s.reliable);
      Recorder.Event confirmed = harbor.one(sender, "confirmInteractionTransportationTypeChange");
      assertEquals(s.bell, confirmed.argument(0));
      assertEquals(s.reliable, confirmed.argument(1));
      sender.rti.sendInteraction(s.bell, s.parameters(), NO_TAG);
      Recorder.Event received = harbor.one(receiver, "receiveInteraction");
      assertEquals(sender.handle, received.argument(4));
      assertEquals(r.reliable, received.argument(3));
      other.rti.sendInteraction(p.bell, p.parameters(), NO_TAG);
      received = harbor.one(receiver, "receiveInteraction");
      assertEquals(other.handle, received.argument(4));
      assertEquals(r.bestEffort, received.argument(3));

      // 6.32, 6.33: any federate asks for any federate; one that does not publish the class has the
      // type of the FOM.
      assertEquals(r.reliable, inUse(receiver, sender.handle, r.bell));
      assertEquals(r.bestEffort, inUse(receiver, other.handle, r.bell));
      assertEquals(r.bestEffort, inUse(receiver, receiver.handle, r.bell));
      assertEquals(s.reliable, inUse(sender, sender.handle, s.bell));

      // 6.30.
      TransportationTypeHandle none = s.noTransportationType();
      assertThrows(InvalidTransportationTypeHandle.class,
         () -> sender.rti.requestInteractionTransportationTypeChange(s.bell, none));
      assertThrows(InteractionClassNotDefined.class,
         () -> sender.rti.requestInteractionTransportationTypeChange(s.noInteractionClass(), s.reliable));
      assertThrows(InteractionClassNotPublished.class,
         () -> receiver.rti.requestInteractionTransportationTypeChange(r.bell, r.reliable));
      // 6.32. The service has no exception for the federate: bytes that are no federate handle are
      // answered by the internal error of the RTI.
      assertThrows(InteractionClassNotDefined.class,
         () -> receiver.rti.queryInteractionTransportationType(sender.handle, r.noInteractionClass()));
      FederateHandle malformed = receiver.rti.getFederateHandleFactory().decode(new byte[] {1, 2, 3}, 0);
      assertThrows(RTIinternalError.class,
         () -> receiver.rti.queryInteractionTransportationType(malformed, r.bell));
      harbor.nothing(sender);
      harbor.nothing(receiver);
   }

   // ---- The state of the federate ----

   @Test
   void everyServiceNeedsAJoinedFederateOutsideSaveAndRestore() throws Exception {
      Federate member = harbor.join("member");
      Harbor h = new Harbor(member.rti);
      member.rti.publishObjectClassAttributes(h.ship, h.attributes(h.name));
      member.rti.publishInteractionClass(h.order);
      member.rti.publishObjectClassDirectedInteractions(h.ship, h.interactions(h.order));
      ObjectInstanceHandle ship = member.rti.registerObjectInstance(h.ship);
      String shipName = member.rti.getObjectInstanceName(ship);
      member.rti.reserveObjectInstanceName("held");
      harbor.one(member, "objectInstanceNameReservationSucceeded");
      AttributeHandleSet names = h.attributes(h.name);
      AttributeHandleValueMap values = h.values(h.name, "Aurora");
      ParameterHandleValueMap parameters = h.parameters(h.priority, "1");
      Map<String, HarborFederation.Service> services = new LinkedHashMap<>();
      services.put("6.2", rti -> rti.reserveObjectInstanceName("wanted"));
      services.put("6.4", rti -> rti.releaseObjectInstanceName("held"));
      services.put("6.5", rti -> rti.reserveMultipleObjectInstanceNames(Set.of("wanted", "too")));
      services.put("6.7", rti -> rti.releaseMultipleObjectInstanceNames(Set.of("held")));
      services.put("6.8", rti -> rti.registerObjectInstance(h.ship));
      services.put("6.8 name", rti -> rti.registerObjectInstance(h.ship, "held"));
      services.put("6.10", rti -> rti.updateAttributeValues(ship, values, NO_TAG));
      services.put("6.10 time", rti -> rti.updateAttributeValues(ship, values, NO_TAG, Times.floatTime(1.0)));
      services.put("6.12", rti -> rti.sendInteraction(h.order, parameters, NO_TAG));
      services.put("6.12 time", rti -> rti.sendInteraction(h.order, parameters, NO_TAG, Times.floatTime(1.0)));
      services.put("6.14", rti -> rti.sendDirectedInteraction(h.order, ship, parameters, NO_TAG));
      services.put("6.14 time",
         rti -> rti.sendDirectedInteraction(h.order, ship, parameters, NO_TAG, Times.floatTime(1.0)));
      services.put("6.16", rti -> rti.deleteObjectInstance(ship, NO_TAG));
      services.put("6.16 time", rti -> rti.deleteObjectInstance(ship, NO_TAG, Times.floatTime(1.0)));
      services.put("6.18", rti -> rti.localDeleteObjectInstance(ship));
      services.put("6.21 instance", rti -> rti.requestAttributeValueUpdate(ship, names, NO_TAG));
      services.put("6.21 class", rti -> rti.requestAttributeValueUpdate(h.ship, names, NO_TAG));
      services.put("6.25", rti -> rti.requestAttributeTransportationTypeChange(ship, names, h.bestEffort));
      services.put("6.27", rti -> rti.changeDefaultAttributeTransportationType(h.ship, names, h.bestEffort));
      services.put("6.28", rti -> rti.queryAttributeTransportationType(ship, h.name));
      services.put("6.30", rti -> rti.requestInteractionTransportationTypeChange(h.order, h.bestEffort));
      services.put("6.32", rti -> rti.queryInteractionTransportationType(member.handle, h.order));
      harbor.assertNeedAJoinedFederate(services);
      harbor.assertRefusedDuringSaveAndRestore(member, services);
      // None of the refused invocations had an effect: the instance, the reservation and the
      // transportation types of the FOM are there, and no other instance was registered.
      harbor.told(member); // The callbacks of the save and of the restore.
      assertEquals(shipName, member.rti.getObjectInstanceName(ship));
      member.rti.releaseObjectInstanceName("held");
      ObjectInstanceHandle later = member.rti.registerObjectInstance(h.ship);
      for (ObjectInstanceHandle instance : List.of(ship, later)) {
         member.rti.queryAttributeTransportationType(instance, h.name);
         Recorder.Event report = harbor.one(member, "reportAttributeTransportationType");
         assertEquals(instance, report.argument(0));
         assertEquals(h.reliable, report.argument(2));
      }
      member.rti.queryInteractionTransportationType(member.handle, h.order);
      assertEquals(h.reliable, harbor.one(member, "reportInteractionTransportationType").argument(2));
   }
}
