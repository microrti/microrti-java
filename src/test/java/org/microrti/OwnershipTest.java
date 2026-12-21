package org.microrti;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.AttributeHandle;
import hla.rti1516_2025.AttributeHandleSet;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.ObjectClassHandle;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.exceptions.AttributeAcquisitionWasNotRequested;
import hla.rti1516_2025.exceptions.AttributeAlreadyBeingAcquired;
import hla.rti1516_2025.exceptions.AttributeAlreadyBeingDivested;
import hla.rti1516_2025.exceptions.AttributeAlreadyOwned;
import hla.rti1516_2025.exceptions.AttributeDivestitureWasNotRequested;
import hla.rti1516_2025.exceptions.AttributeNotDefined;
import hla.rti1516_2025.exceptions.AttributeNotOwned;
import hla.rti1516_2025.exceptions.AttributeNotPublished;
import hla.rti1516_2025.exceptions.DeletePrivilegeNotHeld;
import hla.rti1516_2025.exceptions.FederateOwnsAttributes;
import hla.rti1516_2025.exceptions.NoAcquisitionPending;
import hla.rti1516_2025.exceptions.ObjectClassNotPublished;
import hla.rti1516_2025.exceptions.ObjectInstanceNotKnown;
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

/**
 * Ownership management (clause 7 of IEEE Std 1516.1-2025) through the standard API, between federates of one
 * process on an embedded RTI: the five ways to divest and the two to acquire (7.1.2), their cancellations,
 * every callback with its user-supplied tag (7.1.4), the queries, and the exceptions a federate can cause.
 */
class OwnershipTest {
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

   /** Asserts the object instance, the attributes and the tag of an ownership callback. */
   private static void assertCallback(Recorder.Event event, ObjectInstanceHandle instance,
      Set<AttributeHandle> attributes, String tag) {
      assertEquals(instance, event.argument(0), event::toString);
      assertEquals(attributes, event.argument(1), event::toString);
      assertEquals(tag, Harbor.text(event.argument(2)), event::toString);
   }

   // ---- Unconditional Attribute Ownership Divestiture (7.2), Request Attribute Ownership Assumption (7.4) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void anUnconditionalDivestitureLeavesTheAttributesUnownedAndOffersThem(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate taker = harbor.join("taker", model);
      Federate late = harbor.join("late", model);
      Federate stranger = harbor.join("stranger", model);
      Harbor o = new Harbor(owner.rti);
      Harbor t = new Harbor(taker.rti);
      Harbor l = new Harbor(late.rti);
      Harbor x = new Harbor(stranger.rti);
      owner.rti.publishObjectClassAttributes(o.ship, o.attributes(o.name, o.position));
      taker.rti.publishObjectClassAttributes(t.ship, t.attributes(t.name, t.position));
      taker.rti.subscribeObjectClassAttributes(t.ship, t.attributes(t.name, t.position));
      late.rti.subscribeObjectClassAttributes(l.ship, l.attributes(l.name));
      // Publishes, but does not know the instance: not eligible (7.4).
      stranger.rti.publishObjectClassAttributes(x.ship, x.attributes(x.name, x.position));
      ObjectInstanceHandle ship = owner.rti.registerObjectInstance(o.ship);
      harbor.one(taker, "discoverObjectInstance");
      harbor.one(late, "discoverObjectInstance");

      // 7.1.5: one attribute of the set the federate does not own (Course has no owner) refuses all.
      assertThrows(AttributeNotOwned.class, () -> owner.rti.unconditionalAttributeOwnershipDivestiture(ship,
         o.attributes(o.name, o.course), NO_TAG));
      assertTrue(owner.rti.isAttributeOwnedByFederate(ship, o.name));

      // The attributes leave the owner at once; each federate that publishes them at its known class
      // and knows the instance is offered them, with the tag. Not the divesting federate.
      owner.rti.unconditionalAttributeOwnershipDivestiture(ship, o.attributes(o.name, o.position),
         Harbor.bytes("yours"));
      assertFalse(owner.rti.isAttributeOwnedByFederate(ship, o.name));
      assertFalse(owner.rti.isAttributeOwnedByFederate(ship, o.position));
      assertCallback(harbor.one(taker, "requestAttributeOwnershipAssumption"), ship, Set.of(t.name, t.position),
         "yours");
      harbor.nothing(owner);
      harbor.nothing(late);
      harbor.nothing(stranger);
      late.rti.queryAttributeOwnership(ship, l.attributes(l.name, l.position));
      Recorder.Event unowned = harbor.one(late, "attributeIsNotOwned");
      assertEquals(ship, unowned.argument(0));
      assertEquals(Set.of(l.name, l.position), unowned.argument(1));

      // As long as an attribute is unowned, a federate that becomes eligible is offered it, once.
      late.rti.publishObjectClassAttributes(l.ship, l.attributes(l.name));
      assertCallback(harbor.one(late, "requestAttributeOwnershipAssumption"), ship, Set.of(l.name), "yours");
      late.rti.unpublishObjectClassAttributes(l.ship, l.attributes(l.name));
      late.rti.publishObjectClassAttributes(l.ship, l.attributes(l.name));
      harbor.nothing(late);

      // The offer is taken with 7.8: an unowned attribute is granted at once. 7.1.4 names no tag for
      // this notification; MicroRTI passes the one of the divestiture that left the attribute unowned.
      taker.rti.attributeOwnershipAcquisition(ship, t.attributes(t.name), Harbor.bytes("mine"));
      assertCallback(harbor.one(taker, "attributeOwnershipAcquisitionNotification"), ship, Set.of(t.name),
         "yours");
      assertTrue(taker.rti.isAttributeOwnedByFederate(ship, t.name));
      // Once owned, the attribute is offered to nobody else; Position still is.
      stranger.rti.subscribeObjectClassAttributes(x.ship, x.attributes(x.name));
      List<Recorder.Event> told = harbor.exactly(stranger, "discoverObjectInstance",
         "requestAttributeOwnershipAssumption");
      assertCallback(told.get(1), ship, Set.of(x.position), "yours");
      // The new owner updates; the federate that divested subscribes nothing and reflects nothing.
      taker.rti.updateAttributeValues(ship, t.values(t.name, "Aurora"), NO_TAG);
      for (Federate subscriber : List.of(late, stranger)) {
         assertEquals(taker.handle, harbor.one(subscriber, "reflectAttributeValues").argument(4));
      }
      harbor.nothing(owner);

      // An unconditional divestiture goes at once to a federate that is acquiring, with its own tag.
      stranger.rti.attributeOwnershipAcquisition(ship, x.attributes(x.name), Harbor.bytes("after you"));
      assertCallback(harbor.one(taker, "requestAttributeOwnershipRelease"), ship, Set.of(t.name), "after you");
      taker.rti.unconditionalAttributeOwnershipDivestiture(ship, t.attributes(t.name), Harbor.bytes("bye"));
      assertCallback(harbor.one(stranger, "attributeOwnershipAcquisitionNotification"), ship, Set.of(x.name),
         "bye");
      assertTrue(stranger.rti.isAttributeOwnedByFederate(ship, x.name));
      harbor.nothing(taker);
      harbor.nothing(late);

      // The exceptions. Light is an attribute of another class, Cargo one of a subclass.
      assertThrows(ObjectInstanceNotKnown.class, () -> owner.rti.unconditionalAttributeOwnershipDivestiture(
         o.noObjectInstance(ship), o.attributes(o.name), NO_TAG));
      assertThrows(AttributeNotDefined.class, () -> stranger.rti.unconditionalAttributeOwnershipDivestiture(ship,
         x.attributes(x.name, x.light), NO_TAG));
      assertThrows(AttributeNotDefined.class, () -> stranger.rti.unconditionalAttributeOwnershipDivestiture(ship,
         x.attributes(x.cargo), NO_TAG));
      assertThrows(AttributeNotOwned.class, () -> owner.rti.unconditionalAttributeOwnershipDivestiture(ship,
         o.attributes(o.name), NO_TAG));
      assertTrue(stranger.rti.isAttributeOwnedByFederate(ship, x.name));
      harbor.nothing(owner);
      harbor.nothing(taker);
   }

   // ---- Negotiated divestiture (7.3, 7.5, 7.6, 7.14) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void aNegotiatedDivestitureEndsWhenConfirmedOrCancelled(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate taker = harbor.join("taker", model);
      Federate other = harbor.join("other", model);
      Harbor o = new Harbor(owner.rti);
      Harbor t = new Harbor(taker.rti);
      Harbor p = new Harbor(other.rti);
      owner.rti.publishObjectClassAttributes(o.ship, o.attributes(o.name, o.position, o.course));
      taker.rti.publishObjectClassAttributes(t.ship, t.attributes(t.name, t.position, t.course));
      taker.rti.subscribeObjectClassAttributes(t.ship, t.attributes(t.name, t.position, t.course));
      ObjectInstanceHandle ship = owner.rti.registerObjectInstance(o.ship);
      harbor.one(taker, "discoverObjectInstance");

      // 7.3, 7.4: the owner keeps the attribute; the eligible federates are offered it, with the tag.
      owner.rti.negotiatedAttributeOwnershipDivestiture(ship, o.attributes(o.name), Harbor.bytes("offer"));
      assertTrue(owner.rti.isAttributeOwnedByFederate(ship, o.name));
      assertCallback(harbor.one(taker, "requestAttributeOwnershipAssumption"), ship, Set.of(t.name), "offer");
      harbor.nothing(owner);
      assertThrows(AttributeAlreadyBeingDivested.class, () -> owner.rti.negotiatedAttributeOwnershipDivestiture(
         ship, o.attributes(o.name), NO_TAG));
      // 7.8 during the divestiture: the owner is asked to confirm (7.5), with the tag of the acquisition.
      taker.rti.attributeOwnershipAcquisition(ship, t.attributes(t.name), Harbor.bytes("accept"));
      assertCallback(harbor.one(owner, "requestDivestitureConfirmation"), ship, Set.of(o.name), "accept");
      assertTrue(owner.rti.isAttributeOwnedByFederate(ship, o.name));
      harbor.nothing(taker);
      // 7.6, 7.7: the attribute moves with the tag of the confirmation.
      owner.rti.confirmDivestiture(ship, o.attributes(o.name), Harbor.bytes("done"));
      assertCallback(harbor.one(taker, "attributeOwnershipAcquisitionNotification"), ship, Set.of(t.name),
         "done");
      assertFalse(owner.rti.isAttributeOwnedByFederate(ship, o.name));
      assertTrue(taker.rti.isAttributeOwnedByFederate(ship, t.name));
      assertThrows(AttributeNotOwned.class,
         () -> owner.rti.confirmDivestiture(ship, o.attributes(o.name), NO_TAG));

      // 7.14: the cancellation always succeeds and is not told; the owner is back in Not Divesting.
      owner.rti.negotiatedAttributeOwnershipDivestiture(ship, o.attributes(o.position), Harbor.bytes("maybe"));
      assertCallback(harbor.one(taker, "requestAttributeOwnershipAssumption"), ship, Set.of(t.position), "maybe");
      owner.rti.cancelNegotiatedAttributeOwnershipDivestiture(ship, o.attributes(o.position));
      harbor.nothing(owner);
      harbor.nothing(taker);
      assertThrows(AttributeDivestitureWasNotRequested.class,
         () -> owner.rti.cancelNegotiatedAttributeOwnershipDivestiture(ship, o.attributes(o.position)));
      // Not Divesting: an acquisition asks for a release, not for a confirmation, and nothing waits for
      // a confirmation.
      taker.rti.attributeOwnershipAcquisition(ship, t.attributes(t.position), Harbor.bytes("please"));
      assertCallback(harbor.one(owner, "requestAttributeOwnershipRelease"), ship, Set.of(o.position), "please");
      assertThrows(AttributeDivestitureWasNotRequested.class,
         () -> owner.rti.confirmDivestiture(ship, o.attributes(o.position), NO_TAG));
      owner.rti.attributeOwnershipReleaseDenied(ship, o.attributes(o.position), Harbor.bytes("no"));
      assertCallback(harbor.one(taker, "attributeOwnershipUnavailable"), ship, Set.of(t.position), "no");

      // A federate willing to acquire (7.9) is told the attribute is unavailable when the divestiture
      // is cancelled. 7.1.4 names no tag for it: it is empty.
      owner.rti.negotiatedAttributeOwnershipDivestiture(ship, o.attributes(o.course), Harbor.bytes("course?"));
      harbor.one(taker, "requestAttributeOwnershipAssumption");
      taker.rti.attributeOwnershipAcquisitionIfAvailable(ship, t.attributes(t.course), Harbor.bytes("if free"));
      assertCallback(harbor.one(owner, "requestDivestitureConfirmation"), ship, Set.of(o.course), "if free");
      owner.rti.cancelNegotiatedAttributeOwnershipDivestiture(ship, o.attributes(o.course));
      assertCallback(harbor.one(taker, "attributeOwnershipUnavailable"), ship, Set.of(t.course), "");
      assertTrue(owner.rti.isAttributeOwnedByFederate(ship, o.course));
      harbor.nothing(owner);

      // 7.6 when the acquirer gave up meanwhile: No Acquisition Pending, nothing is divested and the
      // divestiture goes on. A federate that becomes eligible is offered the attribute and takes it.
      owner.rti.negotiatedAttributeOwnershipDivestiture(ship, o.attributes(o.course), Harbor.bytes("again"));
      assertCallback(harbor.one(taker, "requestAttributeOwnershipAssumption"), ship, Set.of(t.course), "again");
      taker.rti.attributeOwnershipAcquisition(ship, t.attributes(t.course), Harbor.bytes("take"));
      assertCallback(harbor.one(owner, "requestDivestitureConfirmation"), ship, Set.of(o.course), "take");
      taker.rti.cancelAttributeOwnershipAcquisition(ship, t.attributes(t.course));
      harbor.one(taker, "confirmAttributeOwnershipAcquisitionCancellation");
      assertThrows(NoAcquisitionPending.class,
         () -> owner.rti.confirmDivestiture(ship, o.attributes(o.course), Harbor.bytes("too late")));
      assertTrue(owner.rti.isAttributeOwnedByFederate(ship, o.course));
      assertThrows(AttributeAlreadyBeingDivested.class, () -> owner.rti.negotiatedAttributeOwnershipDivestiture(
         ship, o.attributes(o.course), NO_TAG));
      harbor.nothing(taker);
      other.rti.subscribeObjectClassAttributes(p.ship, p.attributes(p.course));
      harbor.one(other, "discoverObjectInstance");
      other.rti.publishObjectClassAttributes(p.ship, p.attributes(p.course));
      assertCallback(harbor.one(other, "requestAttributeOwnershipAssumption"), ship, Set.of(p.course), "again");
      other.rti.attributeOwnershipAcquisitionIfAvailable(ship, p.attributes(p.course), Harbor.bytes("mine?"));
      assertCallback(harbor.one(owner, "requestDivestitureConfirmation"), ship, Set.of(o.course), "mine?");
      owner.rti.confirmDivestiture(ship, o.attributes(o.course), Harbor.bytes("yours"));
      assertCallback(harbor.one(other, "attributeOwnershipAcquisitionNotification"), ship, Set.of(p.course),
         "yours");
      assertTrue(other.rti.isAttributeOwnedByFederate(ship, p.course));
      harbor.nothing(taker);

      // The exceptions of 7.3, 7.6 and 7.14. The owner still owns Position only.
      ObjectInstanceHandle unknown = o.noObjectInstance(ship);
      AttributeHandleSet position = o.attributes(o.position);
      AttributeHandleSet buoyLight = o.attributes(o.light);
      assertThrows(ObjectInstanceNotKnown.class,
         () -> owner.rti.negotiatedAttributeOwnershipDivestiture(unknown, position, NO_TAG));
      assertThrows(AttributeNotDefined.class,
         () -> owner.rti.negotiatedAttributeOwnershipDivestiture(ship, buoyLight, NO_TAG));
      assertThrows(AttributeNotOwned.class,
         () -> owner.rti.negotiatedAttributeOwnershipDivestiture(ship, o.attributes(o.position, o.course), NO_TAG));
      assertThrows(ObjectInstanceNotKnown.class, () -> owner.rti.confirmDivestiture(unknown, position, NO_TAG));
      assertThrows(AttributeNotDefined.class, () -> owner.rti.confirmDivestiture(ship, buoyLight, NO_TAG));
      assertThrows(AttributeNotOwned.class,
         () -> taker.rti.confirmDivestiture(ship, t.attributes(t.position), NO_TAG));
      assertThrows(ObjectInstanceNotKnown.class,
         () -> owner.rti.cancelNegotiatedAttributeOwnershipDivestiture(unknown, position));
      assertThrows(AttributeNotDefined.class,
         () -> owner.rti.cancelNegotiatedAttributeOwnershipDivestiture(ship, buoyLight));
      assertThrows(AttributeNotOwned.class,
         () -> taker.rti.cancelNegotiatedAttributeOwnershipDivestiture(ship, t.attributes(t.position)));
      assertTrue(owner.rti.isAttributeOwnedByFederate(ship, o.position));
      harbor.nothing(owner);
      harbor.nothing(taker);
      harbor.nothing(other);
   }

   // ---- Attribute Ownership Acquisition (7.8, 7.11), Release Denied (7.12), Divestiture If Wanted (7.13) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void anAcquisitionAsksTheOwnerWhoReleasesOrRefuses(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate first = harbor.join("first", model);
      Federate second = harbor.join("second", model);
      Harbor o = new Harbor(owner.rti);
      Harbor f = new Harbor(first.rti);
      Harbor s = new Harbor(second.rti);
      owner.rti.publishObjectClassAttributes(o.ship, o.attributes(o.name, o.position));
      for (Federate federate : List.of(first, second)) {
         Harbor h = new Harbor(federate.rti);
         federate.rti.publishObjectClassAttributes(h.ship, h.attributes(h.name, h.position, h.course));
         federate.rti.subscribeObjectClassAttributes(h.ship, h.attributes(h.name));
      }
      // Course is not published by the owner: it has no owner from the registration on.
      ObjectInstanceHandle ship = owner.rti.registerObjectInstance(o.ship);
      harbor.one(first, "discoverObjectInstance");
      harbor.one(second, "discoverObjectInstance");

      // 7.8, 7.11: the owner is asked to release, with the tag; asking again changes nothing.
      first.rti.attributeOwnershipAcquisition(ship, f.attributes(f.name), Harbor.bytes("first"));
      assertCallback(harbor.one(owner, "requestAttributeOwnershipRelease"), ship, Set.of(o.name), "first");
      first.rti.attributeOwnershipAcquisition(ship, f.attributes(f.name), Harbor.bytes("again"));
      harbor.nothing(owner);
      // 7.12: the request ends with the tag of the denial; the owner keeps the attribute.
      owner.rti.attributeOwnershipReleaseDenied(ship, o.attributes(o.name), Harbor.bytes("no"));
      assertCallback(harbor.one(first, "attributeOwnershipUnavailable"), ship, Set.of(f.name), "no");
      assertTrue(owner.rti.isAttributeOwnedByFederate(ship, o.name));
      // 7.13 when nobody is acquiring: nothing is divested.
      assertEquals(Set.of(),
         owner.rti.attributeOwnershipDivestitureIfWanted(ship, o.attributes(o.name, o.position), NO_TAG));
      assertTrue(owner.rti.isAttributeOwnedByFederate(ship, o.name));
      harbor.nothing(first);

      // Two acquirers: the federate that asked first is served first.
      first.rti.attributeOwnershipAcquisition(ship, f.attributes(f.name, f.position), Harbor.bytes("1"));
      assertCallback(harbor.one(owner, "requestAttributeOwnershipRelease"), ship, Set.of(o.name, o.position),
         "1");
      second.rti.attributeOwnershipAcquisition(ship, s.attributes(s.name), Harbor.bytes("2"));
      assertCallback(harbor.one(owner, "requestAttributeOwnershipRelease"), ship, Set.of(o.name), "2");
      // 7.13 divests what is wanted and asked, with its tag; the new owner is asked for the request that
      // is still pending, with the tag of that request.
      assertEquals(Set.of(o.name),
         owner.rti.attributeOwnershipDivestitureIfWanted(ship, o.attributes(o.name), Harbor.bytes("take it")));
      List<Recorder.Event> told = harbor.exactly(first, "attributeOwnershipAcquisitionNotification",
         "requestAttributeOwnershipRelease");
      assertCallback(told.get(0), ship, Set.of(f.name), "take it");
      assertCallback(told.get(1), ship, Set.of(f.name), "2");
      assertTrue(first.rti.isAttributeOwnedByFederate(ship, f.name));
      assertTrue(owner.rti.isAttributeOwnedByFederate(ship, o.position));
      harbor.nothing(second);
      // 7.2 with an acquirer: Position goes at once to the federate that is acquiring it.
      owner.rti.unconditionalAttributeOwnershipDivestiture(ship, o.attributes(o.position), Harbor.bytes("bye"));
      assertCallback(harbor.one(first, "attributeOwnershipAcquisitionNotification"), ship, Set.of(f.position),
         "bye");
      harbor.nothing(second);
      // The new owner refuses the other request.
      first.rti.attributeOwnershipReleaseDenied(ship, f.attributes(f.name), Harbor.bytes("mine"));
      assertCallback(harbor.one(second, "attributeOwnershipUnavailable"), ship, Set.of(s.name), "mine");
      // An attribute nobody ever owned is granted at once, with an empty tag (7.1.4 names none).
      second.rti.attributeOwnershipAcquisition(ship, s.attributes(s.course), Harbor.bytes("free?"));
      assertCallback(harbor.one(second, "attributeOwnershipAcquisitionNotification"), ship, Set.of(s.course), "");
      harbor.nothing(owner);
      harbor.nothing(first);

      // The exceptions of 7.8: a federate that knows the instance and publishes nothing of its class,
      // one that publishes the class without the attribute, one that does not know the instance.
      Federate watcher = harbor.join("watcher", model);
      Federate partial = harbor.join("partial", model);
      Federate stranger = harbor.join("stranger", model);
      Harbor w = new Harbor(watcher.rti);
      Harbor q = new Harbor(partial.rti);
      Harbor x = new Harbor(stranger.rti);
      watcher.rti.subscribeObjectClassAttributes(w.ship, w.attributes(w.name));
      partial.rti.subscribeObjectClassAttributes(q.ship, q.attributes(q.name));
      partial.rti.publishObjectClassAttributes(q.ship, q.attributes(q.name));
      stranger.rti.publishObjectClassAttributes(x.ship, x.attributes(x.name));
      harbor.one(watcher, "discoverObjectInstance");
      harbor.one(partial, "discoverObjectInstance");
      assertThrows(ObjectClassNotPublished.class,
         () -> watcher.rti.attributeOwnershipAcquisition(ship, w.attributes(w.name), NO_TAG));
      assertThrows(AttributeNotPublished.class,
         () -> partial.rti.attributeOwnershipAcquisition(ship, q.attributes(q.name, q.position), NO_TAG));
      assertThrows(ObjectInstanceNotKnown.class,
         () -> stranger.rti.attributeOwnershipAcquisition(ship, x.attributes(x.name), NO_TAG));
      assertThrows(ObjectInstanceNotKnown.class, () -> partial.rti.attributeOwnershipAcquisition(
         q.noObjectInstance(ship), q.attributes(q.name), NO_TAG));
      assertThrows(AttributeNotDefined.class,
         () -> partial.rti.attributeOwnershipAcquisition(ship, q.attributes(q.name, q.cargo), NO_TAG));
      assertThrows(FederateOwnsAttributes.class,
         () -> second.rti.attributeOwnershipAcquisition(ship, s.attributes(s.name, s.course), NO_TAG));
      // 7.12 and 7.13.
      assertThrows(AttributeNotOwned.class,
         () -> second.rti.attributeOwnershipReleaseDenied(ship, s.attributes(s.name), NO_TAG));
      assertThrows(AttributeNotDefined.class,
         () -> first.rti.attributeOwnershipReleaseDenied(ship, f.attributes(f.name, f.light), NO_TAG));
      assertThrows(ObjectInstanceNotKnown.class, () -> first.rti.attributeOwnershipReleaseDenied(
         f.noObjectInstance(ship), f.attributes(f.name), NO_TAG));
      assertThrows(AttributeNotOwned.class,
         () -> second.rti.attributeOwnershipDivestitureIfWanted(ship, s.attributes(s.name), NO_TAG));
      assertThrows(AttributeNotDefined.class,
         () -> first.rti.attributeOwnershipDivestitureIfWanted(ship, f.attributes(f.cargo), NO_TAG));
      assertThrows(ObjectInstanceNotKnown.class, () -> first.rti.attributeOwnershipDivestitureIfWanted(
         f.noObjectInstance(ship), f.attributes(f.name), NO_TAG));
      // None of the refused invocations asked or moved anything.
      assertTrue(first.rti.isAttributeOwnedByFederate(ship, f.name));
      for (Federate federate : List.of(owner, first, second, watcher, partial, stranger)) {
         harbor.nothing(federate);
      }
   }

   // ---- Attribute Ownership Acquisition If Available (7.9), Attribute Ownership Unavailable (7.10) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void anAcquisitionIfAvailableNeverDisturbsTheOwner(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate taker = harbor.join("taker", model);
      Harbor o = new Harbor(owner.rti);
      Harbor t = new Harbor(taker.rti);
      owner.rti.publishObjectClassAttributes(o.ship, o.attributes(o.name, o.position));
      taker.rti.publishObjectClassAttributes(t.ship, t.attributes(t.name, t.position, t.course));
      taker.rti.subscribeObjectClassAttributes(t.ship, t.attributes(t.name));
      ObjectInstanceHandle ship = owner.rti.registerObjectInstance(o.ship);
      harbor.one(taker, "discoverObjectInstance");

      // An owner that is not divesting is not asked: the attribute is unavailable at once, with an
      // empty tag (7.1.4 names none).
      taker.rti.attributeOwnershipAcquisitionIfAvailable(ship, t.attributes(t.name), Harbor.bytes("if you like"));
      assertCallback(harbor.one(taker, "attributeOwnershipUnavailable"), ship, Set.of(t.name), "");
      harbor.nothing(owner);
      // Each attribute is answered for itself (7.1.5): Course has no owner and is granted, Name is not.
      taker.rti.attributeOwnershipAcquisitionIfAvailable(ship, t.attributes(t.name, t.course), Harbor.bytes("both"));
      Map<String, Recorder.Event> answers = new HashMap<>();
      for (Recorder.Event event : harbor.told(taker)) {
         assertEquals(null, answers.put(event.name, event), "one answer of each kind");
      }
      assertEquals(Set.of("attributeOwnershipAcquisitionNotification", "attributeOwnershipUnavailable"),
         answers.keySet());
      assertCallback(answers.get("attributeOwnershipAcquisitionNotification"), ship, Set.of(t.course), "");
      assertCallback(answers.get("attributeOwnershipUnavailable"), ship, Set.of(t.name), "");
      assertTrue(taker.rti.isAttributeOwnedByFederate(ship, t.course));
      harbor.nothing(owner);

      // An owner that is divesting is asked to confirm, with the tag of 7.9.
      owner.rti.negotiatedAttributeOwnershipDivestiture(ship, o.attributes(o.position), Harbor.bytes("going"));
      assertCallback(harbor.one(taker, "requestAttributeOwnershipAssumption"), ship, Set.of(t.position), "going");
      taker.rti.attributeOwnershipAcquisitionIfAvailable(ship, t.attributes(t.position), Harbor.bytes("if so"));
      assertCallback(harbor.one(owner, "requestDivestitureConfirmation"), ship, Set.of(o.position), "if so");
      harbor.nothing(taker);
      // 7.9 cannot be cancelled (7.1.2.2), 7.8 overrides it and is not told the owner again, and 7.9 is
      // refused while a 7.8 request is pending.
      assertThrows(AttributeAcquisitionWasNotRequested.class,
         () -> taker.rti.cancelAttributeOwnershipAcquisition(ship, t.attributes(t.position)));
      taker.rti.attributeOwnershipAcquisition(ship, t.attributes(t.position), Harbor.bytes("really"));
      harbor.nothing(owner);
      assertThrows(AttributeAlreadyBeingAcquired.class, () -> taker.rti.attributeOwnershipAcquisitionIfAvailable(
         ship, t.attributes(t.position), NO_TAG));
      owner.rti.confirmDivestiture(ship, o.attributes(o.position), Harbor.bytes("there"));
      assertCallback(harbor.one(taker, "attributeOwnershipAcquisitionNotification"), ship, Set.of(t.position),
         "there");
      assertTrue(taker.rti.isAttributeOwnedByFederate(ship, t.position));

      // The exceptions.
      Federate watcher = harbor.join("watcher", model);
      Federate partial = harbor.join("partial", model);
      Harbor w = new Harbor(watcher.rti);
      Harbor q = new Harbor(partial.rti);
      watcher.rti.subscribeObjectClassAttributes(w.ship, w.attributes(w.name));
      partial.rti.subscribeObjectClassAttributes(q.ship, q.attributes(q.name));
      partial.rti.publishObjectClassAttributes(q.ship, q.attributes(q.name));
      harbor.one(watcher, "discoverObjectInstance");
      harbor.one(partial, "discoverObjectInstance");
      assertThrows(ObjectClassNotPublished.class,
         () -> watcher.rti.attributeOwnershipAcquisitionIfAvailable(ship, w.attributes(w.name), NO_TAG));
      assertThrows(AttributeNotPublished.class,
         () -> partial.rti.attributeOwnershipAcquisitionIfAvailable(ship, q.attributes(q.position), NO_TAG));
      assertThrows(FederateOwnsAttributes.class,
         () -> taker.rti.attributeOwnershipAcquisitionIfAvailable(ship, t.attributes(t.name, t.course), NO_TAG));
      assertThrows(AttributeNotDefined.class,
         () -> taker.rti.attributeOwnershipAcquisitionIfAvailable(ship, t.attributes(t.noAttribute()), NO_TAG));
      assertThrows(ObjectInstanceNotKnown.class, () -> taker.rti.attributeOwnershipAcquisitionIfAvailable(
         t.noObjectInstance(ship), t.attributes(t.name), NO_TAG));
      for (Federate federate : List.of(owner, taker, watcher, partial)) {
         harbor.nothing(federate);
      }
   }

   // ---- Cancel Attribute Ownership Acquisition (7.15), Confirm Cancellation (7.16) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void aPendingAcquisitionIsCancelled(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate taker = harbor.join("taker", model);
      Harbor o = new Harbor(owner.rti);
      Harbor t = new Harbor(taker.rti);
      owner.rti.publishObjectClassAttributes(o.ship, o.attributes(o.name, o.position));
      taker.rti.publishObjectClassAttributes(t.ship, t.attributes(t.name, t.position));
      taker.rti.subscribeObjectClassAttributes(t.ship, t.attributes(t.name));
      ObjectInstanceHandle ship = owner.rti.registerObjectInstance(o.ship);
      harbor.one(taker, "discoverObjectInstance");

      taker.rti.attributeOwnershipAcquisition(ship, t.attributes(t.name), Harbor.bytes("want"));
      harbor.one(owner, "requestAttributeOwnershipRelease");
      // 7.1.5: Position was not requested, so the whole set is refused.
      assertThrows(AttributeAcquisitionWasNotRequested.class,
         () -> taker.rti.cancelAttributeOwnershipAcquisition(ship, t.attributes(t.name, t.position)));
      taker.rti.attributeOwnershipAcquisition(ship, t.attributes(t.position), Harbor.bytes("want more"));
      harbor.one(owner, "requestAttributeOwnershipRelease");
      // One confirmation for the whole set; the owner is not told.
      taker.rti.cancelAttributeOwnershipAcquisition(ship, t.attributes(t.name, t.position));
      Recorder.Event cancelled = harbor.one(taker, "confirmAttributeOwnershipAcquisitionCancellation");
      assertEquals(ship, cancelled.argument(0));
      assertEquals(Set.of(t.name, t.position), cancelled.argument(1));
      harbor.nothing(owner);
      // Nobody is acquiring any more: the owner divests nothing if wanted, and there is nothing to cancel.
      assertEquals(Set.of(),
         owner.rti.attributeOwnershipDivestitureIfWanted(ship, o.attributes(o.name, o.position), NO_TAG));
      assertThrows(AttributeAcquisitionWasNotRequested.class,
         () -> taker.rti.cancelAttributeOwnershipAcquisition(ship, t.attributes(t.name)));
      // With no acquisition pending, the federate can stop publishing (7.1.1).
      taker.rti.unpublishObjectClassAttributes(t.ship, t.attributes(t.position));
      taker.rti.publishObjectClassAttributes(t.ship, t.attributes(t.position));

      // A federate that owns the attribute has nothing to cancel.
      owner.rti.unconditionalAttributeOwnershipDivestiture(ship, o.attributes(o.name), NO_TAG);
      harbor.one(taker, "requestAttributeOwnershipAssumption");
      taker.rti.attributeOwnershipAcquisition(ship, t.attributes(t.name), NO_TAG);
      harbor.one(taker, "attributeOwnershipAcquisitionNotification");
      assertThrows(AttributeAlreadyOwned.class,
         () -> taker.rti.cancelAttributeOwnershipAcquisition(ship, t.attributes(t.name)));
      assertThrows(AttributeNotDefined.class,
         () -> taker.rti.cancelAttributeOwnershipAcquisition(ship, t.attributes(t.light)));
      assertThrows(ObjectInstanceNotKnown.class,
         () -> taker.rti.cancelAttributeOwnershipAcquisition(t.noObjectInstance(ship), t.attributes(t.name)));
      harbor.nothing(owner);
      harbor.nothing(taker);
   }

   // ---- Query Attribute Ownership (7.17), Inform Attribute Ownership (7.18), Is Owned (7.19) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void ownershipIsQueriedByWhoeverKnowsTheInstance(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate other = harbor.join("other", model);
      Federate watcher = harbor.join("watcher", model);
      Harbor o = new Harbor(owner.rti);
      Harbor p = new Harbor(other.rti);
      Harbor w = new Harbor(watcher.rti);
      owner.rti.publishObjectClassAttributes(o.ship, o.attributes(o.name));
      other.rti.publishObjectClassAttributes(p.ship, p.attributes(p.position));
      other.rti.subscribeObjectClassAttributes(p.ship, p.attributes(p.name));
      watcher.rti.subscribeObjectClassAttributes(w.ship, w.attributes(w.name));
      ObjectInstanceHandle ship = owner.rti.registerObjectInstance(o.ship);
      harbor.one(other, "discoverObjectInstance");
      harbor.one(watcher, "discoverObjectInstance");
      other.rti.attributeOwnershipAcquisitionIfAvailable(ship, p.attributes(p.position), NO_TAG);
      harbor.one(other, "attributeOwnershipAcquisitionNotification");

      // One callback per owner; the order of the callbacks is not specified.
      watcher.rti.queryAttributeOwnership(ship, w.attributes(w.name, w.position, w.course));
      Map<FederateHandle, Set<AttributeHandle>> owners = new HashMap<>();
      Set<AttributeHandle> unowned = null;
      for (Recorder.Event event : harbor.told(watcher)) {
         assertEquals(ship, event.argument(0));
         if (event.name.equals("informAttributeOwnership")) {
            assertEquals(null, owners.put(event.argument(2), event.argument(1)), "one callback per owner");
         } else {
            assertEquals("attributeIsNotOwned", event.name);
            assertEquals(null, unowned);
            unowned = event.argument(1);
         }
      }
      assertEquals(Map.of(owner.handle, Set.of(w.name), other.handle, Set.of(w.position)), owners);
      assertEquals(Set.of(w.course), unowned);
      // The owner asks too, and is told it owns the attribute.
      owner.rti.queryAttributeOwnership(ship, o.attributes(o.name));
      Recorder.Event informed = harbor.one(owner, "informAttributeOwnership");
      assertEquals(Set.of(o.name), informed.argument(1));
      assertEquals(owner.handle, informed.argument(2));
      // 7.19 answers for the federate that asks.
      assertTrue(owner.rti.isAttributeOwnedByFederate(ship, o.name));
      assertFalse(owner.rti.isAttributeOwnedByFederate(ship, o.position));
      assertTrue(other.rti.isAttributeOwnedByFederate(ship, p.position));
      assertFalse(watcher.rti.isAttributeOwnedByFederate(ship, w.course));
      assertFalse(watcher.rti.isAttributeOwnedByFederate(ship, w.privilege));
      assertTrue(owner.rti.isAttributeOwnedByFederate(ship, o.privilege));

      // The RTI owns the attributes of the object instance of the Management Object Model that
      // represents the federation execution (11.2). Nobody acquires them.
      ObjectClassHandle federationClass = watcher.rti.getObjectClassHandle("HLAmanager.HLAfederation");
      AttributeHandle federationName = watcher.rti.getAttributeHandle(federationClass, "HLAfederationName");
      watcher.rti.subscribeObjectClassAttributes(federationClass, w.attributes(federationName));
      Recorder.Event discovered = harbor.one(watcher, "discoverObjectInstance");
      ObjectInstanceHandle federation = discovered.argument(0);
      watcher.rti.queryAttributeOwnership(federation, w.attributes(federationName));
      Recorder.Event byRti = harbor.one(watcher, "attributeIsOwnedByRTI");
      assertEquals(federation, byRti.argument(0));
      assertEquals(Set.of(federationName), byRti.argument(1));
      assertFalse(watcher.rti.isAttributeOwnedByFederate(federation, federationName));
      watcher.rti.publishObjectClassAttributes(federationClass, w.attributes(federationName));
      watcher.rti.attributeOwnershipAcquisitionIfAvailable(federation, w.attributes(federationName), NO_TAG);
      assertEquals(Set.of(federationName), harbor.one(watcher, "attributeOwnershipUnavailable").argument(1));

      // 7.1.3: the privilege to delete changes hands like any attribute, and with it the right to delete.
      other.rti.publishObjectClassAttributes(p.ship, p.attributes(p.privilege));
      other.rti.attributeOwnershipAcquisition(ship, p.attributes(p.privilege), Harbor.bytes("let me"));
      assertCallback(harbor.one(owner, "requestAttributeOwnershipRelease"), ship, Set.of(o.privilege), "let me");
      assertThrows(DeletePrivilegeNotHeld.class, () -> other.rti.deleteObjectInstance(ship, NO_TAG));
      assertEquals(Set.of(o.privilege),
         owner.rti.attributeOwnershipDivestitureIfWanted(ship, o.attributes(o.privilege), NO_TAG));
      harbor.one(other, "attributeOwnershipAcquisitionNotification");
      assertThrows(DeletePrivilegeNotHeld.class, () -> owner.rti.deleteObjectInstance(ship, NO_TAG));

      // The exceptions of 7.17 and 7.19: an attribute of another class, an instance that does not exist,
      // one the federate does not know.
      Federate stranger = harbor.join("stranger", model);
      Harbor x = new Harbor(stranger.rti);
      assertThrows(AttributeNotDefined.class,
         () -> watcher.rti.queryAttributeOwnership(ship, w.attributes(w.name, w.light)));
      assertThrows(AttributeNotDefined.class, () -> watcher.rti.isAttributeOwnedByFederate(ship, w.cargo));
      assertThrows(ObjectInstanceNotKnown.class,
         () -> watcher.rti.queryAttributeOwnership(w.noObjectInstance(ship), w.attributes(w.name)));
      assertThrows(ObjectInstanceNotKnown.class,
         () -> watcher.rti.isAttributeOwnedByFederate(w.noObjectInstance(ship), w.name));
      assertThrows(ObjectInstanceNotKnown.class,
         () -> stranger.rti.queryAttributeOwnership(ship, x.attributes(x.name)));
      assertThrows(ObjectInstanceNotKnown.class, () -> stranger.rti.isAttributeOwnedByFederate(ship, x.name));
      harbor.nothing(watcher);
      harbor.nothing(stranger);

      // The new holder of the privilege deletes the instance. The producing federate of the removal is
      // the one that registered the instance (6.17); the federate that deletes is not told.
      other.rti.deleteObjectInstance(ship, Harbor.bytes("scrapped"));
      for (Federate knowing : List.of(watcher, owner)) {
         Recorder.Event removed = harbor.one(knowing, "removeObjectInstance");
         assertEquals(ship, removed.argument(0));
         assertArrayEquals(Harbor.bytes("scrapped"), removed.argument(1));
         assertEquals(owner.handle, removed.argument(2));
      }
      harbor.nothing(other);
      assertThrows(ObjectInstanceNotKnown.class, () -> owner.rti.isAttributeOwnedByFederate(ship, o.name));
   }

   // ---- The state of the federate ----

   @Test
   void everyServiceNeedsAJoinedFederateOutsideSaveAndRestore() throws Exception {
      Federate member = harbor.join("member");
      Harbor h = new Harbor(member.rti);
      member.rti.publishObjectClassAttributes(h.ship, h.attributes(h.name));
      ObjectInstanceHandle ship = member.rti.registerObjectInstance(h.ship);
      // Position has no owner and the federate may acquire it.
      member.rti.publishObjectClassAttributes(h.ship, h.attributes(h.position));
      AttributeHandleSet names = h.attributes(h.name);
      AttributeHandleSet positions = h.attributes(h.position);
      Map<String, HarborFederation.Service> services = new LinkedHashMap<>();
      services.put("7.2", rti -> rti.unconditionalAttributeOwnershipDivestiture(ship, names, NO_TAG));
      services.put("7.3", rti -> rti.negotiatedAttributeOwnershipDivestiture(ship, names, NO_TAG));
      services.put("7.6", rti -> rti.confirmDivestiture(ship, names, NO_TAG));
      services.put("7.8", rti -> rti.attributeOwnershipAcquisition(ship, positions, NO_TAG));
      services.put("7.9", rti -> rti.attributeOwnershipAcquisitionIfAvailable(ship, positions, NO_TAG));
      services.put("7.12", rti -> rti.attributeOwnershipReleaseDenied(ship, names, NO_TAG));
      services.put("7.13", rti -> rti.attributeOwnershipDivestitureIfWanted(ship, names, NO_TAG));
      services.put("7.14", rti -> rti.cancelNegotiatedAttributeOwnershipDivestiture(ship, names));
      services.put("7.15", rti -> rti.cancelAttributeOwnershipAcquisition(ship, positions));
      services.put("7.17", rti -> rti.queryAttributeOwnership(ship, names));
      services.put("7.19", rti -> rti.isAttributeOwnedByFederate(ship, h.name));
      harbor.assertNeedAJoinedFederate(services);
      harbor.assertRefusedDuringSaveAndRestore(member, services);
      harbor.told(member); // The callbacks of the save and of the restore.

      // None of the refused invocations had an effect: Name is still owned, Position still has no owner.
      assertTrue(member.rti.isAttributeOwnedByFederate(ship, h.name));
      assertFalse(member.rti.isAttributeOwnedByFederate(ship, h.position));
      member.rti.queryAttributeOwnership(ship, h.attributes(h.name, h.position));
      List<Recorder.Event> owners = harbor.exactly(member, "informAttributeOwnership", "attributeIsNotOwned");
      assertEquals(Set.of(h.name), owners.get(0).argument(1));
      assertEquals(member.handle, owners.get(0).argument(2));
      assertEquals(Set.of(h.position), owners.get(1).argument(1));
   }
}
