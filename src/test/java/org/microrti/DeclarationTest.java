package org.microrti;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.AttributeHandleSet;
import hla.rti1516_2025.AttributeHandleValueMap;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.InteractionClassHandleSet;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.ParameterHandleValueMap;
import hla.rti1516_2025.TransportationTypeHandle;
import hla.rti1516_2025.exceptions.AttributeNotDefined;
import hla.rti1516_2025.exceptions.AttributeNotOwned;
import hla.rti1516_2025.exceptions.DeletePrivilegeNotHeld;
import hla.rti1516_2025.exceptions.FederateServiceInvocationsAreBeingReportedViaMOM;
import hla.rti1516_2025.exceptions.InteractionClassNotDefined;
import hla.rti1516_2025.exceptions.InteractionClassNotPublished;
import hla.rti1516_2025.exceptions.InvalidUpdateRateDesignator;
import hla.rti1516_2025.exceptions.ObjectClassNotDefined;
import hla.rti1516_2025.exceptions.ObjectClassNotPublished;
import hla.rti1516_2025.exceptions.OwnershipAcquisitionPending;
import java.util.HashMap;
import java.util.HashSet;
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

/**
 * Declaration management (clause 5 of IEEE Std 1516.1-2025) through the standard API, between federates of
 * one process on an embedded RTI: every alternative of every service, what the other federates see of it,
 * the advisories with their switches (5.14 to 5.17, 10.35, 10.41) and the exceptions a federate can cause.
 */
class DeclarationTest {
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

   // ---- Publish and Unpublish Object Class Attributes (5.2, 5.3) ----

   @Test
   void publishingDecidesWhatAFederateRegistersAndOwns() throws Exception {
      Federate owner = harbor.join("owner");
      Federate watcher = harbor.join("watcher");
      Harbor h = new Harbor(owner.rti);
      Harbor w = new Harbor(watcher.rti);
      watcher.rti.subscribeObjectClassAttributes(w.ship, w.attributes(w.name, w.position));

      assertThrows(ObjectClassNotPublished.class, () -> owner.rti.registerObjectInstance(h.ship));
      owner.rti.publishObjectClassAttributes(h.ship, h.attributes(h.name));
      ObjectInstanceHandle first = owner.rti.registerObjectInstance(h.ship);
      assertTrue(owner.rti.isAttributeOwnedByFederate(first, h.name));
      assertFalse(owner.rti.isAttributeOwnedByFederate(first, h.position));
      // The privilege to delete is published with the class.
      assertTrue(owner.rti.isAttributeOwnedByFederate(first, h.privilege));
      // The publication is the one of that class, not of its subclass.
      assertThrows(ObjectClassNotPublished.class, () -> owner.rti.registerObjectInstance(h.tanker));
      // Publishing adds, for the instances registered from then on.
      owner.rti.publishObjectClassAttributes(h.ship, h.attributes(h.position));
      ObjectInstanceHandle second = owner.rti.registerObjectInstance(h.ship);
      assertTrue(owner.rti.isAttributeOwnedByFederate(second, h.name));
      assertTrue(owner.rti.isAttributeOwnedByFederate(second, h.position));
      assertFalse(owner.rti.isAttributeOwnedByFederate(first, h.position));
      // An empty set publishes nothing.
      owner.rti.publishObjectClassAttributes(h.buoy, h.attributes());
      assertThrows(ObjectClassNotPublished.class, () -> owner.rti.registerObjectInstance(h.buoy));
      harbor.exactly(watcher, "discoverObjectInstance", "discoverObjectInstance");

      // Unpublishing one attribute ends its ownership and keeps the rest.
      owner.rti.unpublishObjectClassAttributes(h.ship, h.attributes(h.position));
      assertFalse(owner.rti.isAttributeOwnedByFederate(second, h.position));
      assertTrue(owner.rti.isAttributeOwnedByFederate(second, h.name));
      assertThrows(AttributeNotOwned.class,
         () -> owner.rti.updateAttributeValues(second, h.values(h.position, "nowhere"), NO_TAG));
      // The other federate sees it: one attribute has an owner, the other has none.
      watcher.rti.queryAttributeOwnership(second, w.attributes(w.name, w.position));
      List<Recorder.Event> owners = harbor.exactly(watcher, "informAttributeOwnership", "attributeIsNotOwned");
      assertEquals(Set.of(w.name), owners.get(0).argument(1));
      assertEquals(owner.handle, owners.get(0).argument(2));
      assertEquals(second, owners.get(1).argument(0));
      assertEquals(Set.of(w.position), owners.get(1).argument(1));
      // The class is still published, without that attribute.
      ObjectInstanceHandle third = owner.rti.registerObjectInstance(h.ship);
      assertTrue(owner.rti.isAttributeOwnedByFederate(third, h.name));
      assertFalse(owner.rti.isAttributeOwnedByFederate(third, h.position));
      assertEquals(third, harbor.one(watcher, "discoverObjectInstance").argument(0));

      // Unpublishing the class ends every ownership, the privilege to delete included, and registration.
      owner.rti.unpublishObjectClass(h.ship);
      for (ObjectInstanceHandle instance : List.of(first, second, third)) {
         assertFalse(owner.rti.isAttributeOwnedByFederate(instance, h.name));
         assertFalse(owner.rti.isAttributeOwnedByFederate(instance, h.privilege));
      }
      assertThrows(DeletePrivilegeNotHeld.class, () -> owner.rti.deleteObjectInstance(first, NO_TAG));
      assertThrows(ObjectClassNotPublished.class, () -> owner.rti.registerObjectInstance(h.ship));
      watcher.rti.queryAttributeOwnership(third, w.attributes(w.name));
      assertEquals(Set.of(w.name), harbor.one(watcher, "attributeIsNotOwned").argument(1));
      // Both federates still know the instances, and nobody was told anything.
      assertEquals(h.ship, owner.rti.getKnownObjectClassHandle(first));
      assertEquals(w.ship, watcher.rti.getKnownObjectClassHandle(first));
      harbor.nothing(owner);
      // Unpublishing what is not published has no effect.
      owner.rti.unpublishObjectClass(h.ship);
      owner.rti.unpublishObjectClassAttributes(h.tanker, h.attributes(h.cargo));
   }

   @Test
   void unpublishingIsRefusedWhileAnAcquisitionIsPending() throws Exception {
      Federate owner = harbor.join("owner");
      Federate taker = harbor.join("taker");
      Harbor h = new Harbor(owner.rti);
      Harbor t = new Harbor(taker.rti);
      owner.rti.publishObjectClassAttributes(h.ship, h.attributes(h.name));
      taker.rti.publishObjectClassAttributes(t.ship, t.attributes(t.name));
      taker.rti.subscribeObjectClassAttributes(t.ship, t.attributes(t.name));
      ObjectInstanceHandle ship = owner.rti.registerObjectInstance(h.ship);
      harbor.one(taker, "discoverObjectInstance");
      taker.rti.attributeOwnershipAcquisition(ship, t.attributes(t.name), NO_TAG);
      harbor.one(owner, "requestAttributeOwnershipRelease");

      assertThrows(OwnershipAcquisitionPending.class, () -> taker.rti.unpublishObjectClass(t.ship));
      assertThrows(OwnershipAcquisitionPending.class,
         () -> taker.rti.unpublishObjectClassAttributes(t.ship, t.attributes(t.name)));
      // The refused services changed nothing: the acquisition completes, which needs the publication.
      assertEquals(h.attributes(h.name),
         owner.rti.attributeOwnershipDivestitureIfWanted(ship, h.attributes(h.name), NO_TAG));
      harbor.one(taker, "attributeOwnershipAcquisitionNotification");
      assertTrue(taker.rti.isAttributeOwnedByFederate(ship, t.name));
      // Nothing is pending any more.
      taker.rti.unpublishObjectClassAttributes(t.ship, t.attributes(t.name));
      assertFalse(taker.rti.isAttributeOwnedByFederate(ship, t.name));
   }

   @Test
   void objectClassDeclarationsRefuseWhatTheFomDoesNotDefine() throws Exception {
      Federate federate = harbor.join("only");
      MicroRtiAmbassador rti = federate.rti;
      Harbor h = new Harbor(rti);
      AttributeHandleSet names = h.attributes(h.name);
      // 5.2. Cargo is an attribute of the subclass, Light of another class.
      assertThrows(ObjectClassNotDefined.class, () -> rti.publishObjectClassAttributes(h.noObjectClass(), names));
      assertThrows(AttributeNotDefined.class, () -> rti.publishObjectClassAttributes(h.ship, h.attributes(h.cargo)));
      assertThrows(AttributeNotDefined.class,
         () -> rti.publishObjectClassAttributes(h.ship, h.attributes(h.name, h.noAttribute())));
      // One attribute that is not defined refuses the whole set.
      assertThrows(ObjectClassNotPublished.class, () -> rti.registerObjectInstance(h.ship));
      // 5.3.
      assertThrows(ObjectClassNotDefined.class, () -> rti.unpublishObjectClass(h.noObjectClass()));
      assertThrows(ObjectClassNotDefined.class,
         () -> rti.unpublishObjectClassAttributes(h.noObjectClass(), names));
      assertThrows(AttributeNotDefined.class,
         () -> rti.unpublishObjectClassAttributes(h.ship, h.attributes(h.light)));
      // 5.8, every alternative. The update rate designators of the FOM are Slow and Fast, as written.
      assertThrows(ObjectClassNotDefined.class, () -> rti.subscribeObjectClassAttributes(h.noObjectClass(), names));
      assertThrows(ObjectClassNotDefined.class,
         () -> rti.subscribeObjectClassAttributes(h.noObjectClass(), names, "Slow"));
      assertThrows(ObjectClassNotDefined.class,
         () -> rti.subscribeObjectClassAttributesPassively(h.noObjectClass(), names));
      assertThrows(ObjectClassNotDefined.class,
         () -> rti.subscribeObjectClassAttributesPassively(h.noObjectClass(), names, "Fast"));
      AttributeHandleSet cargo = h.attributes(h.cargo);
      assertThrows(AttributeNotDefined.class, () -> rti.subscribeObjectClassAttributes(h.ship, cargo));
      assertThrows(AttributeNotDefined.class, () -> rti.subscribeObjectClassAttributes(h.ship, cargo, "Slow"));
      assertThrows(AttributeNotDefined.class, () -> rti.subscribeObjectClassAttributesPassively(h.ship, cargo));
      assertThrows(AttributeNotDefined.class,
         () -> rti.subscribeObjectClassAttributesPassively(h.ship, cargo, "Fast"));
      assertThrows(InvalidUpdateRateDesignator.class,
         () -> rti.subscribeObjectClassAttributes(h.ship, names, "Hasty"));
      assertThrows(InvalidUpdateRateDesignator.class,
         () -> rti.subscribeObjectClassAttributesPassively(h.ship, names, "slow"));
      // 5.9.
      assertThrows(ObjectClassNotDefined.class, () -> rti.unsubscribeObjectClass(h.noObjectClass()));
      assertThrows(ObjectClassNotDefined.class,
         () -> rti.unsubscribeObjectClassAttributes(h.noObjectClass(), names));
      assertThrows(AttributeNotDefined.class, () -> rti.unsubscribeObjectClassAttributes(h.ship, cargo));
      harbor.nothing(federate);
   }

   // ---- Subscribe and Unsubscribe Object Class Attributes (5.8, 5.9) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void subscriptionsDecideDiscoveryAndReflection(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate watcher = harbor.join("watcher", model);
      Harbor h = new Harbor(owner.rti);
      Harbor w = new Harbor(watcher.rti);
      owner.rti.publishObjectClassAttributes(h.tanker, h.attributes(h.name, h.position, h.cargo));
      ObjectInstanceHandle tanker = owner.rti.registerObjectInstance(h.tanker);
      harbor.nothing(watcher);

      // A late subscriber discovers the instance, as the superclass it subscribed.
      watcher.rti.subscribeObjectClassAttributes(w.ship, w.attributes(w.name));
      Recorder.Event discovered = harbor.one(watcher, "discoverObjectInstance");
      assertEquals(tanker, discovered.argument(0));
      assertEquals(w.ship, discovered.argument(1));
      assertEquals(owner.handle, discovered.argument(3));
      owner.rti.updateAttributeValues(tanker, h.values(h.name, "Aurora", h.position, "12N", h.cargo, "oil"),
         Harbor.bytes("one"));
      Recorder.Event reflected = harbor.one(watcher, "reflectAttributeValues");
      assertEquals(Map.of(w.name, "Aurora"), Harbor.texts(reflected.<AttributeHandleValueMap>argument(1)));
      assertEquals("one", Harbor.text(reflected.argument(2)));

      // Subscriptions add up; this one has an update rate, which the federate reads back (10.12).
      watcher.rti.subscribeObjectClassAttributes(w.ship, w.attributes(w.position), "Slow");
      assertEquals(0.5, watcher.rti.getUpdateRateValueForAttribute(tanker, w.position));
      assertEquals(0.0, watcher.rti.getUpdateRateValueForAttribute(tanker, w.name));
      owner.rti.updateAttributeValues(tanker, h.values(h.name, "Aurora", h.position, "13N", h.cargo, "oil"),
         Harbor.bytes("two"));
      // Name is reliable and Position best effort in the FOM: one reflection per transportation type.
      Map<TransportationTypeHandle, Map<?, String>> passels = new HashMap<>();
      for (Recorder.Event passel : harbor.exactly(watcher, "reflectAttributeValues", "reflectAttributeValues")) {
         assertEquals("two", Harbor.text(passel.argument(2)));
         passels.put(passel.argument(3), Harbor.texts(passel.<AttributeHandleValueMap>argument(1)));
      }
      assertEquals(Map.of(w.reliable, Map.of(w.name, "Aurora"), w.bestEffort, Map.of(w.position, "13N")), passels);
      // A new subscription replaces the update rate, the passive alternatives like the active ones.
      watcher.rti.subscribeObjectClassAttributesPassively(w.ship, w.attributes(w.position), "Fast");
      assertEquals(20.0, watcher.rti.getUpdateRateValueForAttribute(tanker, w.position));
      watcher.rti.subscribeObjectClassAttributesPassively(w.ship, w.attributes(w.position));
      assertEquals(0.0, watcher.rti.getUpdateRateValueForAttribute(tanker, w.position));

      // Unsubscribing one attribute keeps the other; a passive subscriber reflects like an active one.
      watcher.rti.unsubscribeObjectClassAttributes(w.ship, w.attributes(w.name));
      owner.rti.updateAttributeValues(tanker, h.values(h.name, "Aurora", h.position, "14N"), NO_TAG);
      reflected = harbor.one(watcher, "reflectAttributeValues");
      assertEquals(Map.of(w.position, "14N"), Harbor.texts(reflected.<AttributeHandleValueMap>argument(1)));
      // Unsubscribing the class: no reflection, no discovery; the instance stays known.
      watcher.rti.unsubscribeObjectClass(w.ship);
      owner.rti.updateAttributeValues(tanker, h.values(h.name, "Aurora", h.position, "15N"), NO_TAG);
      ObjectInstanceHandle second = owner.rti.registerObjectInstance(h.tanker);
      harbor.nothing(watcher);
      assertEquals(w.ship, watcher.rti.getKnownObjectClassHandle(tanker));
      // Subscribed at the subclass, the federate discovers there the instance it does not know yet.
      watcher.rti.subscribeObjectClassAttributes(w.tanker, w.attributes(w.cargo));
      discovered = harbor.one(watcher, "discoverObjectInstance");
      assertEquals(second, discovered.argument(0));
      assertEquals(w.tanker, discovered.argument(1));
      harbor.nothing(owner);
   }

   // ---- Start and Stop Registration For Object Class (5.14, 5.15) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void registrationIsAdvisedWhileAnotherFederateSubscribesActively(CallbackModel model) throws Exception {
      Federate publisher = harbor.join("publisher", model);
      Federate subscriber = harbor.join("subscriber", model);
      Harbor p = new Harbor(publisher.rti);
      Harbor s = new Harbor(subscriber.rti);
      // The FOM has no switches table: the advisory switch starts disabled (10.35).
      assertFalse(publisher.rti.getObjectClassRelevanceAdvisorySwitch());
      publisher.rti.setObjectClassRelevanceAdvisorySwitch(true);
      assertTrue(publisher.rti.getObjectClassRelevanceAdvisorySwitch());
      publisher.rti.publishObjectClassAttributes(p.ship, p.attributes(p.name));
      harbor.nothing(publisher);

      // A passive subscription advises nothing; an active one does.
      subscriber.rti.subscribeObjectClassAttributesPassively(s.ship, s.attributes(s.name));
      harbor.nothing(publisher);
      subscriber.rti.subscribeObjectClassAttributes(s.ship, s.attributes(s.name));
      assertEquals(p.ship, harbor.one(publisher, "startRegistrationForObjectClass").argument(0));
      // The condition holds already: subscribing more, or again, tells nothing.
      subscriber.rti.subscribeObjectClassAttributes(s.ship, s.attributes(s.name, s.position), "Slow");
      harbor.nothing(publisher);
      // The attribute the publisher does not publish goes, the published one stays.
      subscriber.rti.unsubscribeObjectClassAttributes(s.ship, s.attributes(s.position));
      harbor.nothing(publisher);
      subscriber.rti.unsubscribeObjectClassAttributes(s.ship, s.attributes(s.name));
      assertEquals(p.ship, harbor.one(publisher, "stopRegistrationForObjectClass").argument(0));

      // The alternatives with an update rate are active and passive in the same way.
      subscriber.rti.subscribeObjectClassAttributes(s.ship, s.attributes(s.name), "Fast");
      assertEquals(p.ship, harbor.one(publisher, "startRegistrationForObjectClass").argument(0));
      subscriber.rti.subscribeObjectClassAttributesPassively(s.ship, s.attributes(s.name), "Fast");
      assertEquals(p.ship, harbor.one(publisher, "stopRegistrationForObjectClass").argument(0));

      // With the switch disabled a change is not told, and it is not told later either (10.1.2.1).
      publisher.rti.setObjectClassRelevanceAdvisorySwitch(false);
      subscriber.rti.subscribeObjectClassAttributes(s.ship, s.attributes(s.name));
      harbor.nothing(publisher);
      publisher.rti.setObjectClassRelevanceAdvisorySwitch(true);
      harbor.nothing(publisher);
      // The next change is told, although its start never was.
      subscriber.rti.unsubscribeObjectClass(s.ship);
      assertEquals(p.ship, harbor.one(publisher, "stopRegistrationForObjectClass").argument(0));
      harbor.nothing(subscriber);
   }

   // ---- Interaction classes (5.4, 5.5, 5.10, 5.11) and Turn Interactions On and Off (5.16, 5.17) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void interactionsArePublishedSubscribedAndTurnedOn(CallbackModel model) throws Exception {
      Federate sender = harbor.join("sender", model);
      Federate receiver = harbor.join("receiver", model);
      Harbor s = new Harbor(sender.rti);
      Harbor r = new Harbor(receiver.rti);
      assertFalse(sender.rti.getInteractionRelevanceAdvisorySwitch());
      sender.rti.setInteractionRelevanceAdvisorySwitch(true);
      assertTrue(sender.rti.getInteractionRelevanceAdvisorySwitch());

      // Only a published interaction class can be sent, and the publication is the one of that class.
      assertThrows(InteractionClassNotPublished.class,
         () -> sender.rti.sendInteraction(s.unload, s.parameters(), NO_TAG));
      sender.rti.publishInteractionClass(s.order);
      assertThrows(InteractionClassNotPublished.class,
         () -> sender.rti.sendInteraction(s.unload, s.parameters(), NO_TAG));
      sender.rti.publishInteractionClass(s.unload);
      harbor.nothing(sender);

      // A passive subscription turns nothing on, and receives.
      receiver.rti.subscribeInteractionClassPassively(r.unload);
      harbor.nothing(sender);
      sender.rti.sendInteraction(s.unload, s.parameters(s.priority, "1", s.quay, "north"), Harbor.bytes("first"));
      Recorder.Event received = harbor.one(receiver, "receiveInteraction");
      assertEquals(6, received.arguments.length, "the callback without a timestamp");
      assertEquals(r.unload, received.argument(0));
      assertEquals(Map.of(r.priority, "1", r.quay, "north"),
         Harbor.texts(received.<ParameterHandleValueMap>argument(1)));
      assertEquals("first", Harbor.text(received.argument(2)));
      assertEquals(r.bestEffort, received.argument(3));
      assertEquals(sender.handle, received.argument(4));
      assertNull(received.argument(5));

      // An active subscription turns the interactions on, a passive one that replaces it turns them off.
      receiver.rti.subscribeInteractionClass(r.unload);
      assertEquals(s.unload, harbor.one(sender, "turnInteractionsOn").argument(0));
      receiver.rti.subscribeInteractionClassPassively(r.unload);
      assertEquals(s.unload, harbor.one(sender, "turnInteractionsOff").argument(0));
      receiver.rti.unsubscribeInteractionClass(r.unload);
      harbor.nothing(sender);

      // Subscribed at the superclass: both published classes are relevant, and an interaction of the
      // subclass arrives as the subscribed class, with the parameters of that class.
      receiver.rti.subscribeInteractionClass(r.order);
      Set<InteractionClassHandle> turned = new HashSet<>();
      for (Recorder.Event on : harbor.exactly(sender, "turnInteractionsOn", "turnInteractionsOn")) {
         turned.add(on.argument(0));
      }
      assertEquals(Set.of(s.order, s.unload), turned);
      sender.rti.sendInteraction(s.unload, s.parameters(s.priority, "2", s.quay, "south"), Harbor.bytes("second"));
      received = harbor.one(receiver, "receiveInteraction");
      assertEquals(r.order, received.argument(0));
      assertEquals(Map.of(r.priority, "2"), Harbor.texts(received.<ParameterHandleValueMap>argument(1)));
      assertEquals("second", Harbor.text(received.argument(2)));

      // Unsubscribed: turned off, and nothing arrives.
      receiver.rti.unsubscribeInteractionClass(r.order);
      turned.clear();
      for (Recorder.Event off : harbor.exactly(sender, "turnInteractionsOff", "turnInteractionsOff")) {
         turned.add(off.argument(0));
      }
      assertEquals(Set.of(s.order, s.unload), turned);
      sender.rti.sendInteraction(s.unload, s.parameters(), Harbor.bytes("third"));
      harbor.nothing(receiver);

      // With the switch disabled the publisher is not told; the subscription is there all the same.
      sender.rti.setInteractionRelevanceAdvisorySwitch(false);
      receiver.rti.subscribeInteractionClass(r.unload);
      harbor.nothing(sender);
      sender.rti.sendInteraction(s.unload, s.parameters(), Harbor.bytes("fourth"));
      assertEquals("fourth", Harbor.text(harbor.one(receiver, "receiveInteraction").argument(2)));

      // Unpublishing ends the right to send; the superclass stays published.
      sender.rti.unpublishInteractionClass(s.unload);
      assertThrows(InteractionClassNotPublished.class,
         () -> sender.rti.sendInteraction(s.unload, s.parameters(), NO_TAG));
      sender.rti.sendInteraction(s.order, s.parameters(), NO_TAG);
      harbor.nothing(receiver);
      // Unpublishing and unsubscribing what is not published or subscribed has no effect.
      sender.rti.unpublishInteractionClass(s.unload);
      receiver.rti.unsubscribeInteractionClass(r.bell);
   }

   @Test
   void interactionClassDeclarationsRefuseWhatTheFomDoesNotDefine() throws Exception {
      Federate federate = harbor.join("only");
      MicroRtiAmbassador rti = federate.rti;
      Harbor h = new Harbor(rti);
      InteractionClassHandle none = h.noInteractionClass();
      assertThrows(InteractionClassNotDefined.class, () -> rti.publishInteractionClass(none));
      assertThrows(InteractionClassNotDefined.class, () -> rti.unpublishInteractionClass(none));
      assertThrows(InteractionClassNotDefined.class, () -> rti.subscribeInteractionClass(none));
      assertThrows(InteractionClassNotDefined.class, () -> rti.subscribeInteractionClassPassively(none));
      assertThrows(InteractionClassNotDefined.class, () -> rti.unsubscribeInteractionClass(none));
      harbor.nothing(federate);
   }

   @Test
   void aFederateWhoseServicesAreReportedCannotSubscribeToTheReports() throws Exception {
      Federate reported = harbor.join("reported");
      Federate other = harbor.join("other");
      String name = "HLAmanager.HLAfederate.HLAreport.HLAreportServiceInvocation";
      InteractionClassHandle reports = reported.rti.getInteractionClassHandle(name);
      reported.rti.setServiceReportingSwitch(true);
      assertThrows(FederateServiceInvocationsAreBeingReportedViaMOM.class,
         () -> reported.rti.subscribeInteractionClass(reports));
      assertThrows(FederateServiceInvocationsAreBeingReportedViaMOM.class,
         () -> reported.rti.subscribeInteractionClassPassively(reports));
      // The same subscription of another federate is not concerned: it receives the report of a service
      // the reported federate invokes.
      other.rti.subscribeInteractionClass(other.rti.getInteractionClassHandle(name));
      reported.rti.getInteractionClassHandle("Bell");
      Recorder.Event report = other.await("receiveInteraction");
      assertEquals(other.rti.getInteractionClassHandle(name), report.argument(0));
      // Without the switch the federate subscribes like any other.
      reported.rti.setServiceReportingSwitch(false);
      reported.rti.subscribeInteractionClass(reports);
   }

   // ---- Directed interactions of an object class (5.6, 5.7, 5.12, 5.13) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void directedInteractionsArePublishedAndSubscribedPerObjectClass(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate commander = harbor.join("commander", model);
      Federate observer = harbor.join("observer", model);
      Harbor o = new Harbor(owner.rti);
      Harbor c = new Harbor(commander.rti);
      Harbor b = new Harbor(observer.rti);
      owner.rti.publishObjectClassAttributes(o.tanker, o.attributes(o.name));
      commander.rti.subscribeObjectClassAttributes(c.tanker, c.attributes(c.name));
      observer.rti.subscribeObjectClassAttributes(b.tanker, b.attributes(b.name));
      ObjectInstanceHandle tanker = owner.rti.registerObjectInstance(o.tanker);
      harbor.one(commander, "discoverObjectInstance");
      harbor.one(observer, "discoverObjectInstance");
      ParameterHandleValueMap berth = c.parameters(c.priority, "1", c.quay, "north");

      // 5.6: only a class published at the known class of the target can be sent to it.
      assertThrows(InteractionClassNotPublished.class,
         () -> commander.rti.sendDirectedInteraction(c.unload, tanker, berth, NO_TAG));
      commander.rti.publishObjectClassDirectedInteractions(c.ship, c.interactions(c.order));
      assertThrows(InteractionClassNotPublished.class,
         () -> commander.rti.sendDirectedInteraction(c.order, tanker, c.parameters(), NO_TAG));
      commander.rti.publishObjectClassDirectedInteractions(c.tanker, c.interactions(c.order, c.unload));

      // 5.12 by ownership: the federate that owns an attribute of the target receives, the other does not.
      owner.rti.subscribeObjectClassDirectedInteractions(o.tanker, o.interactions(o.unload));
      observer.rti.subscribeObjectClassDirectedInteractions(b.tanker, b.interactions(b.order, b.unload));
      commander.rti.sendDirectedInteraction(c.unload, tanker, berth, Harbor.bytes("to the owner"));
      Recorder.Event received = harbor.one(owner, "receiveDirectedInteraction");
      assertEquals(6, received.arguments.length, "the callback without a timestamp");
      assertEquals(o.unload, received.argument(0));
      assertEquals(tanker, received.argument(1));
      assertEquals(Map.of(o.priority, "1", o.quay, "north"),
         Harbor.texts(received.<ParameterHandleValueMap>argument(2)));
      assertEquals("to the owner", Harbor.text(received.argument(3)));
      assertEquals(o.bestEffort, received.argument(4));
      assertEquals(commander.handle, received.argument(5));
      harbor.nothing(observer);

      // 5.12 universally: every federate that knows the target receives.
      observer.rti.subscribeObjectClassDirectedInteractionsUniversally(b.tanker, b.interactions(b.order, b.unload));
      commander.rti.sendDirectedInteraction(c.unload, tanker, berth, Harbor.bytes("to all"));
      assertEquals("to all", Harbor.text(harbor.one(owner, "receiveDirectedInteraction").argument(3)));
      received = harbor.one(observer, "receiveDirectedInteraction");
      assertEquals(b.unload, received.argument(0));
      assertEquals("to all", Harbor.text(received.argument(3)));

      // 5.13 with a set: those classes only. Without Unload the owner receives it as an Order.
      owner.rti.subscribeObjectClassDirectedInteractions(o.tanker, o.interactions(o.order));
      owner.rti.unsubscribeObjectClassDirectedInteractions(o.tanker, o.interactions(o.unload));
      commander.rti.sendDirectedInteraction(c.unload, tanker, berth, Harbor.bytes("promoted"));
      received = harbor.one(owner, "receiveDirectedInteraction");
      assertEquals(o.order, received.argument(0));
      assertEquals(Map.of(o.priority, "1"), Harbor.texts(received.<ParameterHandleValueMap>argument(2)));
      assertEquals(b.unload, harbor.one(observer, "receiveDirectedInteraction").argument(0));
      // 5.13 without a set: every directed interaction class of the object class.
      owner.rti.unsubscribeObjectClassDirectedInteractions(o.tanker);
      commander.rti.sendDirectedInteraction(c.unload, tanker, berth, Harbor.bytes("observer only"));
      assertEquals("observer only", Harbor.text(harbor.one(observer, "receiveDirectedInteraction").argument(3)));
      harbor.nothing(owner);

      // 5.7 with a set: those classes only. Order is still published at the class.
      commander.rti.unpublishObjectClassDirectedInteractions(c.tanker, c.interactions(c.unload));
      assertThrows(InteractionClassNotPublished.class,
         () -> commander.rti.sendDirectedInteraction(c.unload, tanker, berth, NO_TAG));
      commander.rti.sendDirectedInteraction(c.order, tanker, c.parameters(), Harbor.bytes("still published"));
      received = harbor.one(observer, "receiveDirectedInteraction");
      assertEquals(b.order, received.argument(0));
      assertEquals("still published", Harbor.text(received.argument(3)));
      // 5.7 without a set: every directed interaction class of that object class.
      commander.rti.unpublishObjectClassDirectedInteractions(c.tanker);
      assertThrows(InteractionClassNotPublished.class,
         () -> commander.rti.sendDirectedInteraction(c.order, tanker, c.parameters(), NO_TAG));
      harbor.nothing(observer);
      harbor.nothing(owner);
      harbor.nothing(commander);
      // Unpublishing and unsubscribing what is not published or subscribed has no effect.
      commander.rti.unpublishObjectClassDirectedInteractions(c.tanker);
      owner.rti.unsubscribeObjectClassDirectedInteractions(o.tanker, o.interactions(o.order));
   }

   @Test
   void directedInteractionDeclarationsRefuseWhatTheFomDoesNotDefine() throws Exception {
      Federate federate = harbor.join("only");
      MicroRtiAmbassador rti = federate.rti;
      Harbor h = new Harbor(rti);
      InteractionClassHandleSet orders = h.interactions(h.order);
      assertThrows(ObjectClassNotDefined.class,
         () -> rti.publishObjectClassDirectedInteractions(h.noObjectClass(), orders));
      assertThrows(ObjectClassNotDefined.class,
         () -> rti.unpublishObjectClassDirectedInteractions(h.noObjectClass()));
      assertThrows(ObjectClassNotDefined.class,
         () -> rti.unpublishObjectClassDirectedInteractions(h.noObjectClass(), orders));
      assertThrows(ObjectClassNotDefined.class,
         () -> rti.subscribeObjectClassDirectedInteractions(h.noObjectClass(), orders));
      assertThrows(ObjectClassNotDefined.class,
         () -> rti.subscribeObjectClassDirectedInteractionsUniversally(h.noObjectClass(), orders));
      assertThrows(ObjectClassNotDefined.class,
         () -> rti.unsubscribeObjectClassDirectedInteractions(h.noObjectClass()));
      assertThrows(ObjectClassNotDefined.class,
         () -> rti.unsubscribeObjectClassDirectedInteractions(h.noObjectClass(), orders));
      // Not a directed interaction class of that object class: Unload is one of the subclass only, Signal
      // of no object class, Buoy has none, and a handle the RTI never gave.
      Map<String, InteractionClassHandleSet> unavailable = new LinkedHashMap<>();
      unavailable.put("of the subclass", h.interactions(h.order, h.unload));
      unavailable.put("of no object class", h.interactions(h.signal));
      unavailable.put("not an interaction class", h.interactions(h.noInteractionClass()));
      for (Map.Entry<String, InteractionClassHandleSet> entry : unavailable.entrySet()) {
         InteractionClassHandleSet set = entry.getValue();
         String what = entry.getKey();
         assertThrows(InteractionClassNotDefined.class,
            () -> rti.publishObjectClassDirectedInteractions(h.ship, set), what);
         assertThrows(InteractionClassNotDefined.class,
            () -> rti.unpublishObjectClassDirectedInteractions(h.ship, set), what);
         assertThrows(InteractionClassNotDefined.class,
            () -> rti.subscribeObjectClassDirectedInteractions(h.ship, set), what);
         assertThrows(InteractionClassNotDefined.class,
            () -> rti.subscribeObjectClassDirectedInteractionsUniversally(h.ship, set), what);
         assertThrows(InteractionClassNotDefined.class,
            () -> rti.unsubscribeObjectClassDirectedInteractions(h.ship, set), what);
      }
      assertThrows(InteractionClassNotDefined.class,
         () -> rti.publishObjectClassDirectedInteractions(h.buoy, orders));
      assertThrows(InteractionClassNotDefined.class,
         () -> rti.subscribeObjectClassDirectedInteractions(h.buoy, orders));
      harbor.nothing(federate);
   }

   // ---- The state of the federate ----

   @Test
   void everyServiceNeedsAJoinedFederateOutsideSaveAndRestore() throws Exception {
      Federate member = harbor.join("member");
      Harbor h = new Harbor(member.rti);
      AttributeHandleSet names = h.attributes(h.name);
      InteractionClassHandleSet orders = h.interactions(h.order);
      Map<String, HarborFederation.Service> services = new LinkedHashMap<>();
      services.put("5.2", rti -> rti.publishObjectClassAttributes(h.ship, names));
      services.put("5.3 class", rti -> rti.unpublishObjectClass(h.ship));
      services.put("5.3 attributes", rti -> rti.unpublishObjectClassAttributes(h.ship, names));
      services.put("5.4", rti -> rti.publishInteractionClass(h.order));
      services.put("5.5", rti -> rti.unpublishInteractionClass(h.order));
      services.put("5.6", rti -> rti.publishObjectClassDirectedInteractions(h.ship, orders));
      services.put("5.7 class", rti -> rti.unpublishObjectClassDirectedInteractions(h.ship));
      services.put("5.7 set", rti -> rti.unpublishObjectClassDirectedInteractions(h.ship, orders));
      services.put("5.8", rti -> rti.subscribeObjectClassAttributes(h.ship, names));
      services.put("5.8 rate", rti -> rti.subscribeObjectClassAttributes(h.ship, names, "Slow"));
      services.put("5.8 passive", rti -> rti.subscribeObjectClassAttributesPassively(h.ship, names));
      services.put("5.8 passive rate", rti -> rti.subscribeObjectClassAttributesPassively(h.ship, names, "Slow"));
      services.put("5.9 class", rti -> rti.unsubscribeObjectClass(h.ship));
      services.put("5.9 attributes", rti -> rti.unsubscribeObjectClassAttributes(h.ship, names));
      services.put("5.10", rti -> rti.subscribeInteractionClass(h.order));
      services.put("5.10 passive", rti -> rti.subscribeInteractionClassPassively(h.order));
      services.put("5.11", rti -> rti.unsubscribeInteractionClass(h.order));
      services.put("5.12", rti -> rti.subscribeObjectClassDirectedInteractions(h.ship, orders));
      services.put("5.12 universally",
         rti -> rti.subscribeObjectClassDirectedInteractionsUniversally(h.ship, orders));
      services.put("5.13 class", rti -> rti.unsubscribeObjectClassDirectedInteractions(h.ship));
      services.put("5.13 set", rti -> rti.unsubscribeObjectClassDirectedInteractions(h.ship, orders));
      harbor.assertNeedAJoinedFederate(services);
      harbor.assertRefusedDuringSaveAndRestore(member, services);
      // None of the refused invocations declared anything.
      assertThrows(ObjectClassNotPublished.class, () -> member.rti.registerObjectInstance(h.ship));
      assertThrows(InteractionClassNotPublished.class,
         () -> member.rti.sendInteraction(h.order, h.parameters(), NO_TAG));
   }
}
