package org.microrti;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.AttributeHandle;
import hla.rti1516_2025.AttributeHandleSet;
import hla.rti1516_2025.AttributeSetRegionSetPairList;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.DimensionHandle;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.MessageRetractionReturn;
import hla.rti1516_2025.ObjectClassHandle;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.OrderType;
import hla.rti1516_2025.ParameterHandleValueMap;
import hla.rti1516_2025.RangeBounds;
import hla.rti1516_2025.RegionHandle;
import hla.rti1516_2025.RegionHandleSet;
import hla.rti1516_2025.exceptions.AttributeNotDefined;
import hla.rti1516_2025.exceptions.AttributeNotPublished;
import hla.rti1516_2025.exceptions.FederateServiceInvocationsAreBeingReportedViaMOM;
import hla.rti1516_2025.exceptions.InteractionClassNotDefined;
import hla.rti1516_2025.exceptions.InteractionClassNotPublished;
import hla.rti1516_2025.exceptions.InteractionParameterNotDefined;
import hla.rti1516_2025.exceptions.InvalidDimensionHandle;
import hla.rti1516_2025.exceptions.InvalidLogicalTime;
import hla.rti1516_2025.exceptions.InvalidRegion;
import hla.rti1516_2025.exceptions.InvalidRegionContext;
import hla.rti1516_2025.exceptions.InvalidUpdateRateDesignator;
import hla.rti1516_2025.exceptions.ObjectClassNotDefined;
import hla.rti1516_2025.exceptions.ObjectClassNotPublished;
import hla.rti1516_2025.exceptions.ObjectInstanceNameInUse;
import hla.rti1516_2025.exceptions.ObjectInstanceNameNotReserved;
import hla.rti1516_2025.exceptions.ObjectInstanceNotKnown;
import hla.rti1516_2025.exceptions.RegionInUseForUpdateOrSubscription;
import hla.rti1516_2025.exceptions.RegionNotCreatedByThisFederate;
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
import org.microrti.testing.Times;

/**
 * Data distribution management (clause 9 of IEEE Std 1516.1-2025) through the standard API, between federates
 * of one process on an embedded RTI: regions from template to deletion, updates, subscriptions, interactions
 * and requests with regions, region changes, the regions conveyed to the receivers (9.1.7) and the
 * exceptions a federate can cause.
 *
 * <p>In the FOM {@code Harbor.xml} Ship and Signal have the dimension Lane, their subclasses Tanker and
 * Distress add Depth, Buoy and Bell have none. Both dimensions cover their whole range when unspecified.
 */
class DdmTest {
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

   /** The ranges of each conveyed region by dimension, as the federate that received them reads them. */
   private static Set<Map<DimensionHandle, RangeBounds>> ranges(Federate federate, RegionHandleSet conveyed)
      throws Exception {
      Set<Map<DimensionHandle, RangeBounds>> regions = new HashSet<>();
      for (RegionHandle region : conveyed) {
         Map<DimensionHandle, RangeBounds> bounds = new HashMap<>();
         for (DimensionHandle dimension : federate.rti.getDimensionHandleSet(region)) {
            bounds.put(dimension, federate.rti.getRangeBounds(region, dimension));
         }
         regions.add(bounds);
      }
      assertEquals(conveyed.size(), regions.size(), "one region per range set");
      return regions;
   }

   /** One region on the dimension Lane. */
   private static Map<DimensionHandle, RangeBounds> lane(Harbor h, long lower, long upper) {
      return Map.of(h.lane, new RangeBounds(lower, upper));
   }

   /** The values of a reflection or of a received interaction, as texts. */
   private static <H> Map<H, String> values(Recorder.Event event) {
      return Harbor.texts(event.<Map<H, byte[]>>argument(1));
   }

   // ---- Create Region (9.2), Commit Region Modifications (9.3), Delete Region (9.4) ----

   @Test
   void aRegionGoesFromTemplateToSpecificationAndIsDeletedWhenNotInUse() throws Exception {
      Federate maker = harbor.join("maker");
      Federate other = harbor.join("other");
      Harbor m = new Harbor(maker.rti);
      Harbor p = new Harbor(other.rti);

      // 9.2: a template with the dimensions given, possibly none.
      RegionHandle both = maker.rti.createRegion(m.dimensions(m.lane, m.depth));
      assertEquals(Set.of(m.lane, m.depth), maker.rti.getDimensionHandleSet(both));
      RegionHandle none = maker.rti.createRegion(m.dimensions());
      assertEquals(Set.of(), maker.rti.getDimensionHandleSet(none));
      assertNotEquals(both, none);
      assertThrows(InvalidDimensionHandle.class,
         () -> maker.rti.createRegion(m.dimensions(m.lane, m.noDimension())));

      // 9.3: a template is committed once each of its dimensions has bounds (9.1.3.1 h); until then it
      // has no range to read (9.1.1).
      assertThrows(InvalidRegion.class, () -> maker.rti.commitRegionModifications(m.regions(both)));
      maker.rti.setRangeBounds(both, m.lane, new RangeBounds(10, 20));
      assertThrows(InvalidRegion.class, () -> maker.rti.commitRegionModifications(m.regions(both)));
      assertThrows(InvalidRegion.class, () -> maker.rti.getRangeBounds(both, m.lane));
      maker.rti.setRangeBounds(both, m.depth, new RangeBounds(0, 5));
      maker.rti.commitRegionModifications(m.regions(both, none));
      assertEquals(new RangeBounds(10, 20), maker.rti.getRangeBounds(both, m.lane));
      assertEquals(new RangeBounds(0, 5), maker.rti.getRangeBounds(both, m.depth));
      // New bounds wait for the next commit, and the last ones set count (9.1.3.1).
      maker.rti.setRangeBounds(both, m.lane, new RangeBounds(30, 40));
      maker.rti.setRangeBounds(both, m.lane, new RangeBounds(50, 60));
      assertEquals(new RangeBounds(10, 20), maker.rti.getRangeBounds(both, m.lane));
      // A commit is all or nothing.
      RegionHandle template = maker.rti.createRegion(m.dimensions(m.lane));
      assertThrows(InvalidRegion.class, () -> maker.rti.commitRegionModifications(m.regions(both, template)));
      assertEquals(new RangeBounds(10, 20), maker.rti.getRangeBounds(both, m.lane));
      RegionHandle theirs = p.lanes(0, 10);
      assertThrows(RegionNotCreatedByThisFederate.class,
         () -> maker.rti.commitRegionModifications(m.regions(both, theirs)));
      assertEquals(new RangeBounds(10, 20), maker.rti.getRangeBounds(both, m.lane));
      assertThrows(InvalidRegion.class,
         () -> maker.rti.commitRegionModifications(m.regions(both, m.noRegion(both))));
      maker.rti.commitRegionModifications(m.regions(both));
      assertEquals(new RangeBounds(50, 60), maker.rti.getRangeBounds(both, m.lane));

      // 9.4: templates and specifications are deleted, and are then invalid everywhere.
      maker.rti.deleteRegion(template);
      maker.rti.deleteRegion(none);
      assertThrows(InvalidRegion.class, () -> maker.rti.deleteRegion(template));
      assertThrows(InvalidRegion.class, () -> maker.rti.getDimensionHandleSet(none));
      assertThrows(InvalidRegion.class, () -> maker.rti.commitRegionModifications(m.regions(none)));
      assertThrows(RegionNotCreatedByThisFederate.class, () -> maker.rti.deleteRegion(theirs));
      assertThrows(InvalidRegion.class, () -> maker.rti.deleteRegion(m.noRegion(both)));
      assertEquals(new RangeBounds(0, 10), other.rti.getRangeBounds(theirs, p.lane));

      // A region in use for subscription or for update is kept until nothing uses it any more.
      AttributeSetRegionSetPairList cargo = m.pairs(m.attributes(m.cargo), m.regions(both));
      maker.rti.subscribeObjectClassAttributesWithRegions(m.tanker, cargo);
      assertThrows(RegionInUseForUpdateOrSubscription.class, () -> maker.rti.deleteRegion(both));
      maker.rti.unsubscribeObjectClassAttributesWithRegions(m.tanker, cargo);
      maker.rti.subscribeInteractionClassPassivelyWithRegions(m.distress, m.regions(both));
      assertThrows(RegionInUseForUpdateOrSubscription.class, () -> maker.rti.deleteRegion(both));
      maker.rti.unsubscribeInteractionClassWithRegions(m.distress, m.regions(both));
      maker.rti.publishObjectClassAttributes(m.tanker, m.attributes(m.cargo));
      ObjectInstanceHandle tanker = maker.rti.registerObjectInstanceWithRegions(m.tanker, cargo);
      assertThrows(RegionInUseForUpdateOrSubscription.class, () -> maker.rti.deleteRegion(both));
      maker.rti.unassociateRegionsForUpdates(tanker, cargo);
      // A region an interaction was sent with is not in use.
      maker.rti.publishInteractionClass(m.distress);
      maker.rti.sendInteractionWithRegions(m.distress, m.parameters(), m.regions(both), NO_TAG);
      maker.rti.deleteRegion(both);
      assertThrows(InvalidRegion.class, () -> maker.rti.getRangeBounds(both, m.lane));
      harbor.nothing(maker);
      harbor.nothing(other);
   }

   // ---- Register With Regions (9.5), Associate (9.6), Unassociate (9.7), Subscribe (9.8), Unsubscribe (9.9) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void updatesReachTheSubscriptionsTheirRegionsOverlap(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate watcher = harbor.join("watcher", model);
      Harbor o = new Harbor(owner.rti);
      Harbor w = new Harbor(watcher.rti);
      owner.rti.publishObjectClassAttributes(o.ship, o.attributes(o.name, o.position));
      watcher.rti.setConveyRegionDesignatorSetsSwitch(true);
      RegionHandle interest = w.lanes(10, 20);
      AttributeSetRegionSetPairList subscribed =
         w.pairs(w.attributes(w.name, w.position), w.regions(interest));
      watcher.rti.subscribeObjectClassAttributesWithRegions(w.ship, subscribed);
      RegionHandle far = o.lanes(50, 60);
      RegionHandle near = o.lanes(15, 16);

      // 9.5: the regions are used for update from the registration on. Nothing overlaps: the
      // instance is not discovered and its updates go nowhere.
      ObjectInstanceHandle ship = owner.rti.registerObjectInstanceWithRegions(o.ship,
         o.pairs(o.attributes(o.name, o.position), o.regions(far)));
      owner.rti.updateAttributeValues(ship, o.values(o.name, "n1", o.position, "p1"), NO_TAG);
      harbor.nothing(watcher);

      // 9.6: one more update region for Name overlaps: the instance is discovered, Name is reflected
      // and Position is not. The update region set of Name is conveyed as copies (9.1.7).
      owner.rti.associateRegionsForUpdates(ship, o.pairs(o.attributes(o.name), o.regions(near)));
      assertEquals(ship, harbor.one(watcher, "discoverObjectInstance").argument(0));
      owner.rti.updateAttributeValues(ship, o.values(o.name, "n2", o.position, "p2"), Harbor.bytes("two"));
      Recorder.Event reflected = harbor.one(watcher, "reflectAttributeValues");
      assertEquals(Map.of(w.name, "n2"), values(reflected));
      assertEquals("two", Harbor.text(reflected.argument(2)));
      assertEquals(Set.of(lane(w, 15, 16), lane(w, 50, 60)), ranges(watcher, reflected.argument(5)));

      // 9.7: without that region Name reaches nobody, and the instance stays known.
      owner.rti.unassociateRegionsForUpdates(ship, o.pairs(o.attributes(o.name), o.regions(near)));
      owner.rti.updateAttributeValues(ship, o.values(o.name, "n3"), NO_TAG);
      harbor.nothing(watcher);
      assertEquals(w.ship, watcher.rti.getKnownObjectClassHandle(ship));
      owner.rti.deleteRegion(near);

      // 9.3: a commit moves the region for what uses it, on either side.
      o.move(far, o.lane, 12, 14);
      owner.rti.updateAttributeValues(ship, o.values(o.name, "n4", o.position, "p4"), NO_TAG);
      Map<AttributeHandle, String> got = new HashMap<>();
      for (Recorder.Event passel : harbor.exactly(watcher, "reflectAttributeValues", "reflectAttributeValues")) {
         got.putAll(values(passel));
         assertEquals(Set.of(lane(w, 12, 14)), ranges(watcher, passel.argument(5)));
      }
      assertEquals(Map.of(w.name, "n4", w.position, "p4"), got);
      w.move(interest, w.lane, 80, 90);
      owner.rti.updateAttributeValues(ship, o.values(o.name, "n5"), NO_TAG);
      harbor.nothing(watcher);

      // A plain subscription uses the default region, which overlaps every region (9.1.3.2 b). It is
      // independent of the subscription with regions (9.1.5), and an update is reflected once even when
      // both subscriptions want it.
      watcher.rti.subscribeObjectClassAttributes(w.ship, w.attributes(w.name));
      owner.rti.updateAttributeValues(ship, o.values(o.name, "n6"), NO_TAG);
      assertEquals(Map.of(w.name, "n6"), values(harbor.one(watcher, "reflectAttributeValues")));
      w.move(interest, w.lane, 13, 14);
      owner.rti.updateAttributeValues(ship, o.values(o.name, "n7"), NO_TAG);
      assertEquals(Map.of(w.name, "n7"), values(harbor.one(watcher, "reflectAttributeValues")));
      // 9.9: the region is no longer used for subscription and can be deleted; the plain subscription
      // stays, for Name only.
      watcher.rti.unsubscribeObjectClassAttributesWithRegions(w.ship, subscribed);
      watcher.rti.deleteRegion(interest);
      owner.rti.updateAttributeValues(ship, o.values(o.name, "n8", o.position, "p8"), NO_TAG);
      assertEquals(Map.of(w.name, "n8"), values(harbor.one(watcher, "reflectAttributeValues")));
      watcher.rti.unsubscribeObjectClass(w.ship);
      owner.rti.updateAttributeValues(ship, o.values(o.name, "n9"), NO_TAG);
      harbor.nothing(watcher);
      harbor.nothing(owner);
   }

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void anAssociationWaitsForTheOwnershipOfTheAttribute(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate taker = harbor.join("taker", model);
      Federate watcher = harbor.join("watcher", model);
      Harbor o = new Harbor(owner.rti);
      Harbor t = new Harbor(taker.rti);
      Harbor w = new Harbor(watcher.rti);
      owner.rti.publishObjectClassAttributes(o.ship, o.attributes(o.name));
      taker.rti.publishObjectClassAttributes(t.ship, t.attributes(t.name));
      taker.rti.subscribeObjectClassAttributes(t.ship, t.attributes(t.name));
      watcher.rti.setConveyRegionDesignatorSetsSwitch(true);
      watcher.rti.subscribeObjectClassAttributesWithRegions(w.ship,
         w.pairs(w.attributes(w.name), w.regions(w.lanes(30, 40))));
      ObjectInstanceHandle ship = owner.rti.registerObjectInstanceWithRegions(o.ship,
         o.pairs(o.attributes(o.name), o.regions(o.lanes(10, 20))));
      harbor.one(taker, "discoverObjectInstance");
      harbor.nothing(watcher);

      // A federate associates a region with an attribute it does not own: it takes effect when the
      // federate acquires the attribute (9.1.3.2 a), and the region of the former owner is no longer used.
      RegionHandle mine = t.lanes(35, 36);
      taker.rti.associateRegionsForUpdates(ship, t.pairs(t.attributes(t.name), t.regions(mine)));
      harbor.nothing(watcher);
      // A region that only associations waiting for an ownership use is not in use for updates (9.4, since
      // MicroRTI 0.7.2): it is deleted, and the waiting association loses it.
      RegionHandle spare = t.lanes(37, 38);
      taker.rti.associateRegionsForUpdates(ship, t.pairs(t.attributes(t.name), t.regions(spare)));
      taker.rti.deleteRegion(spare);
      taker.rti.attributeOwnershipAcquisition(ship, t.attributes(t.name), NO_TAG);
      harbor.one(owner, "requestAttributeOwnershipRelease");
      owner.rti.attributeOwnershipDivestitureIfWanted(ship, o.attributes(o.name), NO_TAG);
      harbor.one(taker, "attributeOwnershipAcquisitionNotification");
      assertEquals(ship, harbor.one(watcher, "discoverObjectInstance").argument(0));
      taker.rti.updateAttributeValues(ship, t.values(t.name, "taken"), NO_TAG);
      Recorder.Event reflected = harbor.one(watcher, "reflectAttributeValues");
      assertEquals(Map.of(w.name, "taken"), values(reflected));
      assertEquals(taker.handle, reflected.argument(4));
      assertEquals(Set.of(lane(w, 35, 36)), ranges(watcher, reflected.argument(5)));

      // A divestiture loses the association for good (9.1.3.2 a): owned again, the attribute uses the
      // default region, which overlaps the subscription.
      taker.rti.unconditionalAttributeOwnershipDivestiture(ship, t.attributes(t.name), NO_TAG);
      harbor.one(owner, "requestAttributeOwnershipAssumption");
      taker.rti.deleteRegion(mine);
      taker.rti.attributeOwnershipAcquisition(ship, t.attributes(t.name), NO_TAG);
      harbor.one(taker, "attributeOwnershipAcquisitionNotification");
      taker.rti.updateAttributeValues(ship, t.values(t.name, "again"), NO_TAG);
      reflected = harbor.one(watcher, "reflectAttributeValues");
      assertEquals(Map.of(w.name, "again"), values(reflected));
      assertEquals(Set.of(), reflected.argument(5), "the default region is conveyed as an empty set");
      harbor.nothing(owner);
   }

   @Test
   void registrationAndAssociationsWithRegionsCheckTheirArguments() throws Exception {
      Federate owner = harbor.join("owner");
      Federate stranger = harbor.join("stranger");
      Harbor o = new Harbor(owner.rti);
      Harbor x = new Harbor(stranger.rti);
      owner.rti.publishObjectClassAttributes(o.ship, o.attributes(o.name));
      owner.rti.publishObjectClassAttributes(o.buoy, o.attributes(o.light));
      RegionHandle lanes = o.lanes(10, 20);
      RegionHandle depths = o.region(o.depth, 0, 5);
      RegionHandle template = owner.rti.createRegion(o.dimensions(o.lane));
      RegionHandle theirs = x.lanes(10, 20);
      AttributeSetRegionSetPairList names = o.pairs(o.attributes(o.name), o.regions(lanes));

      // 9.5 with a name the federate has reserved.
      owner.rti.reserveObjectInstanceName("pier");
      harbor.one(owner, "objectInstanceNameReservationSucceeded");
      ObjectInstanceHandle pier = owner.rti.registerObjectInstanceWithRegions(o.ship, names, "pier");
      assertEquals("pier", owner.rti.getObjectInstanceName(pier));
      assertThrows(ObjectInstanceNameInUse.class,
         () -> owner.rti.registerObjectInstanceWithRegions(o.ship, names, "pier"));
      assertThrows(ObjectInstanceNameNotReserved.class,
         () -> owner.rti.registerObjectInstanceWithRegions(o.ship, names, "dock"));
      // The exceptions of both alternatives, each alone in the arguments.
      for (String name : new String[] {null, "pier"}) {
         Map<Class<? extends Exception>, AttributeSetRegionSetPairList> refused = new LinkedHashMap<>();
         refused.put(AttributeNotDefined.class, o.pairs(o.attributes(o.name, o.light), o.regions(lanes)));
         refused.put(AttributeNotPublished.class, o.pairs(o.attributes(o.position), o.regions(lanes)));
         refused.put(InvalidRegion.class, o.pairs(o.attributes(o.name), o.regions(template)));
         refused.put(RegionNotCreatedByThisFederate.class, o.pairs(o.attributes(o.name), o.regions(theirs)));
         refused.put(InvalidRegionContext.class, o.pairs(o.attributes(o.name), o.regions(depths)));
         for (Map.Entry<Class<? extends Exception>, AttributeSetRegionSetPairList> entry : refused.entrySet()) {
            assertThrows(entry.getKey(), () -> register(owner, o.ship, entry.getValue(), name), entry::toString);
         }
         assertThrows(ObjectClassNotDefined.class, () -> register(owner, o.noObjectClass(), names, name));
         assertThrows(ObjectClassNotPublished.class, () -> register(owner, o.tanker,
            o.pairs(o.attributes(o.name), o.regions(lanes)), name));
         // Buoy has no dimension: no region fits it (9.1.2 c).
         assertThrows(InvalidRegionContext.class,
            () -> register(owner, o.buoy, o.pairs(o.attributes(o.light), o.regions(lanes)), name));
      }

      // 9.6 and 9.7.
      ObjectInstanceHandle unknown = o.noObjectInstance(pier);
      List<Map.Entry<Class<? extends Exception>, AttributeSetRegionSetPairList>> refused = List.of(
         Map.entry(AttributeNotDefined.class, o.pairs(o.attributes(o.cargo), o.regions(lanes))),
         Map.entry(InvalidRegion.class, o.pairs(o.attributes(o.name), o.regions(template))),
         Map.entry(RegionNotCreatedByThisFederate.class, o.pairs(o.attributes(o.name), o.regions(theirs))));
      for (Map.Entry<Class<? extends Exception>, AttributeSetRegionSetPairList> entry : refused) {
         assertThrows(entry.getKey(), () -> owner.rti.associateRegionsForUpdates(pier, entry.getValue()));
         assertThrows(entry.getKey(), () -> owner.rti.unassociateRegionsForUpdates(pier, entry.getValue()));
      }
      assertThrows(InvalidRegionContext.class,
         () -> owner.rti.associateRegionsForUpdates(pier, o.pairs(o.attributes(o.name), o.regions(depths))));
      assertThrows(ObjectInstanceNotKnown.class, () -> owner.rti.associateRegionsForUpdates(unknown, names));
      assertThrows(ObjectInstanceNotKnown.class, () -> owner.rti.unassociateRegionsForUpdates(unknown, names));
      AttributeSetRegionSetPairList strangers = x.pairs(x.attributes(x.name), x.regions(theirs));
      assertThrows(ObjectInstanceNotKnown.class, () -> stranger.rti.associateRegionsForUpdates(pier, strangers));
      assertThrows(ObjectInstanceNotKnown.class, () -> stranger.rti.unassociateRegionsForUpdates(pier, strangers));
      // None of them took effect: the regions are free, except the one Pier was registered with.
      for (RegionHandle region : List.of(depths, template)) {
         owner.rti.deleteRegion(region);
      }
      stranger.rti.deleteRegion(theirs);
      assertThrows(RegionInUseForUpdateOrSubscription.class, () -> owner.rti.deleteRegion(lanes));
      harbor.nothing(owner);
      harbor.nothing(stranger);
   }

   /** Register Object Instance With Regions (9.5), without a name when {@code name} is null. */
   private static ObjectInstanceHandle register(Federate federate, ObjectClassHandle objectClass,
      AttributeSetRegionSetPairList pairs, String name) throws Exception {
      return name == null ? federate.rti.registerObjectInstanceWithRegions(objectClass, pairs)
         : federate.rti.registerObjectInstanceWithRegions(objectClass, pairs, name);
   }

   // ---- The four alternatives of Subscribe Object Class Attributes With Regions (9.8), and 9.9 ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void subscriptionsWithRegionsAreActiveOrPassiveWithTheirRate(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate slow = harbor.join("slow", model);
      Federate passive = harbor.join("passive", model);
      Federate fast = harbor.join("fast", model);
      Federate empty = harbor.join("empty", model);
      Harbor o = new Harbor(owner.rti);
      Harbor s = new Harbor(slow.rti);
      Harbor p = new Harbor(passive.rti);
      Harbor f = new Harbor(fast.rti);
      Harbor e = new Harbor(empty.rti);
      owner.rti.setAttributeRelevanceAdvisorySwitch(true);
      owner.rti.publishObjectClassAttributes(o.ship, o.attributes(o.name));
      ObjectInstanceHandle ship = owner.rti.registerObjectInstanceWithRegions(o.ship,
         o.pairs(o.attributes(o.name), o.regions(o.lanes(10, 20))));

      // An active subscription whose regions do not overlap turns nothing on; once they do, the instance
      // is discovered and the owner is told the rate.
      RegionHandle slowly = s.lanes(50, 60);
      slow.rti.subscribeObjectClassAttributesWithRegions(s.ship, s.pairs(s.attributes(s.name), s.regions(slowly)),
         "Slow");
      harbor.nothing(slow);
      harbor.nothing(owner);
      s.move(slowly, s.lane, 15, 25);
      harbor.one(slow, "discoverObjectInstance");
      Recorder.Event on = harbor.one(owner, "turnUpdatesOnForObjectInstance");
      assertEquals(ship, on.argument(0));
      assertEquals(Set.of(o.name), on.argument(1));
      assertEquals("Slow", on.argument(2));
      assertEquals(0.5, slow.rti.getUpdateRateValueForAttribute(ship, s.name));

      // Passive subscriptions, with and without a rate, discover the instance and turn nothing on.
      AttributeSetRegionSetPairList everywhere = p.pairs(p.attributes(p.name), p.regions(p.lanes(0, 100)));
      passive.rti.subscribeObjectClassAttributesPassivelyWithRegions(p.ship, everywhere);
      harbor.one(passive, "discoverObjectInstance");
      passive.rti.subscribeObjectClassAttributesPassivelyWithRegions(p.ship, everywhere, "Fast");
      harbor.nothing(passive);
      assertEquals(20.0, passive.rti.getUpdateRateValueForAttribute(ship, p.name));
      harbor.nothing(owner);
      // An active subscription without a rate: the callback without a designator.
      AttributeSetRegionSetPairList quickly = f.pairs(f.attributes(f.name), f.regions(f.lanes(19, 20)));
      fast.rti.subscribeObjectClassAttributesWithRegions(f.ship, quickly);
      harbor.one(fast, "discoverObjectInstance");
      on = harbor.one(owner, "turnUpdatesOnForObjectInstance");
      assertEquals(2, on.arguments.length, "the callback without an update rate designator");
      assertEquals(Set.of(o.name), on.argument(1));
      // 9.9: without it the rate of the other active one counts again.
      fast.rti.unsubscribeObjectClassAttributesWithRegions(f.ship, quickly);
      assertEquals("Slow", harbor.one(owner, "turnUpdatesOnForObjectInstance").argument(2));
      // 9.8 b: subscribing the same region passively makes that subscription passive.
      slow.rti.subscribeObjectClassAttributesPassivelyWithRegions(s.ship,
         s.pairs(s.attributes(s.name), s.regions(slowly)), "Slow");
      Recorder.Event off = harbor.one(owner, "turnUpdatesOffForObjectInstance");
      assertEquals(ship, off.argument(0));
      assertEquals(Set.of(o.name), off.argument(1));

      // An empty region set subscribes nothing, not even with the default region (9.8).
      empty.rti.subscribeObjectClassAttributesWithRegions(e.ship, e.pairs(e.attributes(e.name), e.regions()));
      harbor.nothing(empty);
      harbor.nothing(owner);
      // A plain subscription uses the default region, which overlaps, with the default rate.
      empty.rti.subscribeObjectClassAttributes(e.ship, e.attributes(e.name));
      harbor.one(empty, "discoverObjectInstance");
      on = harbor.one(owner, "turnUpdatesOnForObjectInstance");
      assertEquals(2, on.arguments.length, "the callback without an update rate designator");

      // The exceptions of the four alternatives and of 9.9. Buoy has no dimension; Depth is not a
      // dimension of Ship.
      RegionHandle lanes = e.lanes(0, 10);
      RegionHandle depths = e.region(e.depth, 0, 5);
      RegionHandle template = empty.rti.createRegion(e.dimensions(e.lane));
      Map<String, HarborFederation.Service> alternatives = new LinkedHashMap<>();
      AttributeSetRegionSetPairList[] argument = new AttributeSetRegionSetPairList[1];
      ObjectClassHandle[] objectClass = {e.ship};
      alternatives.put("active", rti -> rti.subscribeObjectClassAttributesWithRegions(objectClass[0], argument[0]));
      alternatives.put("active rate",
         rti -> rti.subscribeObjectClassAttributesWithRegions(objectClass[0], argument[0], "Slow"));
      alternatives.put("passive",
         rti -> rti.subscribeObjectClassAttributesPassivelyWithRegions(objectClass[0], argument[0]));
      alternatives.put("passive rate",
         rti -> rti.subscribeObjectClassAttributesPassivelyWithRegions(objectClass[0], argument[0], "Fast"));
      alternatives.put("9.9", rti -> rti.unsubscribeObjectClassAttributesWithRegions(objectClass[0], argument[0]));
      Map<Class<? extends Exception>, AttributeSetRegionSetPairList> refused = new LinkedHashMap<>();
      refused.put(AttributeNotDefined.class, e.pairs(e.attributes(e.name, e.light), e.regions(lanes)));
      refused.put(InvalidRegion.class, e.pairs(e.attributes(e.name), e.regions(template)));
      refused.put(RegionNotCreatedByThisFederate.class, e.pairs(e.attributes(e.name), e.regions(slowly)));
      for (Map.Entry<Class<? extends Exception>, AttributeSetRegionSetPairList> entry : refused.entrySet()) {
         argument[0] = entry.getValue();
         for (Map.Entry<String, HarborFederation.Service> alternative : alternatives.entrySet()) {
            assertThrows(entry.getKey(), () -> alternative.getValue().invoke(empty.rti),
               entry.getKey().getSimpleName() + " " + alternative.getKey());
         }
      }
      argument[0] = e.pairs(e.attributes(e.name), e.regions(lanes));
      objectClass[0] = e.noObjectClass();
      for (Map.Entry<String, HarborFederation.Service> alternative : alternatives.entrySet()) {
         assertThrows(ObjectClassNotDefined.class, () -> alternative.getValue().invoke(empty.rti),
            alternative.getKey());
      }
      // A region fits a class whose available dimensions include its own; only the services that use
      // the regions check it, 9.9 does not.
      alternatives.remove("9.9");
      Map<ObjectClassHandle, AttributeSetRegionSetPairList> misfits = Map.of(
         e.ship, e.pairs(e.attributes(e.name), e.regions(depths)),
         e.buoy, e.pairs(e.attributes(e.light), e.regions(lanes)));
      for (Map.Entry<ObjectClassHandle, AttributeSetRegionSetPairList> misfit : misfits.entrySet()) {
         objectClass[0] = misfit.getKey();
         argument[0] = misfit.getValue();
         for (Map.Entry<String, HarborFederation.Service> alternative : alternatives.entrySet()) {
            assertThrows(InvalidRegionContext.class, () -> alternative.getValue().invoke(empty.rti),
               alternative.getKey());
         }
      }
      AttributeSetRegionSetPairList names = e.pairs(e.attributes(e.name), e.regions(lanes));
      assertThrows(InvalidUpdateRateDesignator.class,
         () -> empty.rti.subscribeObjectClassAttributesWithRegions(e.ship, names, "Never"));
      assertThrows(InvalidUpdateRateDesignator.class,
         () -> empty.rti.subscribeObjectClassAttributesPassivelyWithRegions(e.ship, names, "Never"));
      // Nothing was subscribed: the regions are free.
      for (RegionHandle region : List.of(lanes, depths, template)) {
         empty.rti.deleteRegion(region);
      }
      for (Federate federate : List.of(owner, slow, passive, fast, empty)) {
         harbor.nothing(federate);
      }
   }

   // ---- Subscribe (9.10) and Unsubscribe (9.11) Interaction Class With Regions, Send With Regions (9.12) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void interactionsReachTheSubscriptionsTheirRegionsOverlap(CallbackModel model) throws Exception {
      Federate sender = harbor.join("sender", model);
      Federate receiver = harbor.join("receiver", model);
      Federate passive = harbor.join("passive", model);
      Harbor s = new Harbor(sender.rti);
      Harbor r = new Harbor(receiver.rti);
      Harbor p = new Harbor(passive.rti);
      sender.rti.setInteractionRelevanceAdvisorySwitch(true);
      sender.rti.publishInteractionClass(s.signal);
      sender.rti.publishInteractionClass(s.distress);
      receiver.rti.setConveyRegionDesignatorSetsSwitch(true);

      // 9.10: a passive subscription turns nothing on, an active one does, for the subscribed class and
      // its subclass, which is received as the subscribed class (5.1.3).
      passive.rti.subscribeInteractionClassPassivelyWithRegions(p.signal, p.regions(p.lanes(40, 100)));
      harbor.nothing(sender);
      RegionHandle interest = r.lanes(10, 20);
      receiver.rti.subscribeInteractionClassWithRegions(r.signal, r.regions(interest));
      Set<InteractionClassHandle> turned = new HashSet<>();
      for (Recorder.Event on : harbor.exactly(sender, "turnInteractionsOn", "turnInteractionsOn")) {
         turned.add(on.argument(0));
      }
      assertEquals(Set.of(s.signal, s.distress), turned);

      // 9.12: each subscriber receives what was sent in a region its own overlaps.
      RegionHandle far = s.lanes(50, 60);
      RegionHandle near = s.lanes(15, 16);
      sender.rti.sendInteractionWithRegions(s.signal, s.parameters(s.text, "far"), s.regions(far), NO_TAG);
      sender.rti.sendInteractionWithRegions(s.signal, s.parameters(s.text, "near"), s.regions(near),
         Harbor.bytes("tag"));
      Recorder.Event received = harbor.one(receiver, "receiveInteraction");
      assertEquals(6, received.arguments.length, "the callback without a timestamp");
      assertEquals(r.signal, received.argument(0));
      assertEquals(Map.of(r.text, "near"), values(received));
      assertEquals("tag", Harbor.text(received.argument(2)));
      assertEquals(sender.handle, received.argument(4));
      assertEquals(Set.of(lane(r, 15, 16)), ranges(receiver, received.argument(5)));
      received = harbor.one(passive, "receiveInteraction");
      assertEquals(Map.of(p.text, "far"), values(received));
      assertNull(received.argument(5), "the switch of that federate is disabled");
      // Several regions: the interaction reaches a subscriber whose regions overlap one of them, once.
      sender.rti.sendInteractionWithRegions(s.signal, s.parameters(s.text, "both"), s.regions(far, near), NO_TAG);
      received = harbor.one(receiver, "receiveInteraction");
      assertEquals(Set.of(lane(r, 15, 16), lane(r, 50, 60)), ranges(receiver, received.argument(5)));
      assertEquals(Map.of(p.text, "both"), values(harbor.one(passive, "receiveInteraction")));
      // The subclass is received at the subscribed class; its region keeps the dimension Depth the
      // subscription has not, and overlaps on the dimension they share (9.1.4).
      RegionHandle shallow = sender.rti.createRegion(s.dimensions(s.lane, s.depth));
      sender.rti.setRangeBounds(shallow, s.lane, new RangeBounds(19, 20));
      sender.rti.setRangeBounds(shallow, s.depth, new RangeBounds(0, 5));
      sender.rti.commitRegionModifications(s.regions(shallow));
      sender.rti.sendInteractionWithRegions(s.distress, s.parameters(s.text, "help", s.severity, "high"),
         s.regions(shallow), NO_TAG);
      received = harbor.one(receiver, "receiveInteraction");
      assertEquals(r.signal, received.argument(0));
      assertEquals(Set.of(Map.of(r.lane, new RangeBounds(19, 20), r.depth, new RangeBounds(0, 5))),
         ranges(receiver, received.argument(5)));
      harbor.nothing(passive);

      // 9.12 with a timestamp while nobody regulates time: receive order, the callback with a timestamp.
      MessageRetractionReturn sent = sender.rti.sendInteractionWithRegions(s.signal, s.parameters(s.text, "timed"),
         s.regions(near), Harbor.bytes("timed"), Times.floatTime(3.0));
      assertFalse(sent.retractionHandleIsValid);
      received = harbor.one(receiver, "receiveInteraction");
      assertEquals(10, received.arguments.length, "the callback with a timestamp");
      assertEquals(Map.of(r.text, "timed"), values(received));
      assertEquals(Set.of(lane(r, 15, 16)), ranges(receiver, received.argument(5)));
      assertEquals(Times.floatTime(3.0), received.argument(6));
      assertSame(OrderType.RECEIVE, received.argument(7));
      assertSame(OrderType.RECEIVE, received.argument(8));
      assertNull(received.argument(9));
      // An empty region set sends nothing (9.12).
      sender.rti.sendInteractionWithRegions(s.signal, s.parameters(s.text, "none"), s.regions(), NO_TAG);
      sent = sender.rti.sendInteractionWithRegions(s.signal, s.parameters(s.text, "none"), s.regions(), NO_TAG,
         Times.floatTime(4.0));
      assertFalse(sent.retractionHandleIsValid);
      harbor.nothing(receiver);
      harbor.nothing(passive);
      // A plain interaction uses the default region (9.1.6): it overlaps everything, and the default
      // region is conveyed as an empty set (9.1.7).
      sender.rti.sendInteraction(s.signal, s.parameters(s.text, "plain"), NO_TAG);
      received = harbor.one(receiver, "receiveInteraction");
      assertEquals(Set.of(), received.argument(5));
      assertEquals(Map.of(p.text, "plain"), values(harbor.one(passive, "receiveInteraction")));

      // A commit moves the subscription region (9.3). 9.11 removes it: only the passive subscriber is
      // left, and the interactions are turned off.
      r.move(interest, r.lane, 50, 51);
      sender.rti.sendInteractionWithRegions(s.signal, s.parameters(s.text, "moved"), s.regions(near), NO_TAG);
      harbor.nothing(receiver);
      receiver.rti.unsubscribeInteractionClassWithRegions(r.signal, r.regions(interest));
      turned.clear();
      for (Recorder.Event off : harbor.exactly(sender, "turnInteractionsOff", "turnInteractionsOff")) {
         turned.add(off.argument(0));
      }
      assertEquals(Set.of(s.signal, s.distress), turned);
      receiver.rti.deleteRegion(interest);
      sender.rti.sendInteractionWithRegions(s.signal, s.parameters(s.text, "far"), s.regions(far), NO_TAG);
      harbor.nothing(receiver);
      assertEquals(Map.of(p.text, "far"), values(harbor.one(passive, "receiveInteraction")));
      harbor.nothing(sender);
   }

   @Test
   void interactionServicesWithRegionsCheckTheirArguments() throws Exception {
      Federate federate = harbor.join("federate");
      Federate other = harbor.join("other");
      Harbor h = new Harbor(federate.rti);
      Harbor x = new Harbor(other.rti);
      RegionHandle lanes = h.lanes(0, 10);
      RegionHandle depths = h.region(h.depth, 0, 5);
      RegionHandle none = h.region(h.lane, 0, 1);
      federate.rti.deleteRegion(none);
      RegionHandle template = federate.rti.createRegion(h.dimensions(h.lane));
      RegionHandle theirs = x.lanes(0, 10);
      // 9.10 and 9.11. Depth is not a dimension of Signal, Bell has none.
      for (boolean active : new boolean[] {true, false}) {
         HarborFederation.Service[] subscribe = new HarborFederation.Service[1];
         InteractionClassHandle[] interaction = {h.signal};
         RegionHandleSet[] regions = {h.regions(lanes)};
         subscribe[0] = active ? rti -> rti.subscribeInteractionClassWithRegions(interaction[0], regions[0])
            : rti -> rti.subscribeInteractionClassPassivelyWithRegions(interaction[0], regions[0]);
         interaction[0] = h.noInteractionClass();
         assertThrows(InteractionClassNotDefined.class, () -> subscribe[0].invoke(federate.rti));
         interaction[0] = h.signal;
         for (RegionHandle invalid : List.of(template, none)) {
            regions[0] = h.regions(lanes, invalid);
            assertThrows(InvalidRegion.class, () -> subscribe[0].invoke(federate.rti));
         }
         regions[0] = h.regions(theirs);
         assertThrows(RegionNotCreatedByThisFederate.class, () -> subscribe[0].invoke(federate.rti));
         regions[0] = h.regions(depths);
         assertThrows(InvalidRegionContext.class, () -> subscribe[0].invoke(federate.rti));
         interaction[0] = h.bell;
         regions[0] = h.regions(lanes);
         assertThrows(InvalidRegionContext.class, () -> subscribe[0].invoke(federate.rti));
      }
      assertThrows(InteractionClassNotDefined.class,
         () -> federate.rti.unsubscribeInteractionClassWithRegions(h.noInteractionClass(), h.regions(lanes)));
      assertThrows(InvalidRegion.class,
         () -> federate.rti.unsubscribeInteractionClassWithRegions(h.signal, h.regions(template)));
      assertThrows(RegionNotCreatedByThisFederate.class,
         () -> federate.rti.unsubscribeInteractionClassWithRegions(h.signal, h.regions(theirs)));
      // Service invocations reported through the Management Object Model (10.47): the federate cannot
      // subscribe to their reports, with or without regions. A region without dimensions fits any class.
      InteractionClassHandle reports =
         federate.rti.getInteractionClassHandle("HLAmanager.HLAfederate.HLAreport.HLAreportServiceInvocation");
      RegionHandle anywhere = federate.rti.createRegion(h.dimensions());
      federate.rti.commitRegionModifications(h.regions(anywhere));
      federate.rti.setServiceReportingSwitch(true);
      assertThrows(FederateServiceInvocationsAreBeingReportedViaMOM.class,
         () -> federate.rti.subscribeInteractionClassWithRegions(reports, h.regions(anywhere)));
      assertThrows(FederateServiceInvocationsAreBeingReportedViaMOM.class,
         () -> federate.rti.subscribeInteractionClassPassivelyWithRegions(reports, h.regions(anywhere)));
      federate.rti.setServiceReportingSwitch(false);
      federate.rti.subscribeInteractionClassWithRegions(reports, h.regions(anywhere));
      federate.rti.unsubscribeInteractionClassWithRegions(reports, h.regions(anywhere));

      // 9.12, both alternatives.
      federate.rti.publishInteractionClass(h.signal);
      federate.rti.publishInteractionClass(h.bell);
      for (boolean timed : new boolean[] {false, true}) {
         String suffix = timed ? " timed" : "";
         Sender send = (interaction, parameters, regions) -> {
            if (timed) {
               federate.rti.sendInteractionWithRegions(interaction, parameters, regions, NO_TAG,
                  Times.floatTime(1.0));
            } else {
               federate.rti.sendInteractionWithRegions(interaction, parameters, regions, NO_TAG);
            }
         };
         assertThrows(InteractionClassNotDefined.class,
            () -> send.send(h.noInteractionClass(), h.parameters(), h.regions(lanes)), suffix);
         assertThrows(InteractionParameterNotDefined.class,
            () -> send.send(h.signal, h.parameters(h.quay, "?"), h.regions(lanes)), suffix);
         assertThrows(InteractionClassNotPublished.class,
            () -> send.send(h.distress, h.parameters(), h.regions(lanes)), suffix);
         assertThrows(InvalidRegion.class, () -> send.send(h.signal, h.parameters(), h.regions(template)), suffix);
         assertThrows(RegionNotCreatedByThisFederate.class,
            () -> send.send(h.signal, h.parameters(), h.regions(theirs)), suffix);
         assertThrows(InvalidRegionContext.class,
            () -> send.send(h.signal, h.parameters(), h.regions(depths)), suffix);
         assertThrows(InvalidRegionContext.class,
            () -> send.send(h.bell, h.parameters(), h.regions(lanes)), suffix);
      }
      assertThrows(InvalidLogicalTime.class, () -> federate.rti.sendInteractionWithRegions(h.signal,
         h.parameters(), h.regions(lanes), NO_TAG, Times.integerTime(1)));
      assertThrows(InvalidLogicalTime.class,
         () -> federate.rti.sendInteractionWithRegions(h.signal, h.parameters(), h.regions(lanes), NO_TAG, null));
      // Nothing was subscribed: the regions are free.
      for (RegionHandle region : List.of(lanes, depths, template, anywhere)) {
         federate.rti.deleteRegion(region);
      }
      other.rti.deleteRegion(theirs);
      harbor.nothing(federate);
      harbor.nothing(other);
   }

   /** Send Interaction With Regions, with or without a timestamp. */
   @FunctionalInterface
   private interface Sender {
      void send(InteractionClassHandle interaction, ParameterHandleValueMap parameters, RegionHandleSet regions)
         throws Exception;
   }

   // ---- Request Attribute Value Update With Regions (9.13) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void aRequestWithRegionsAsksTheOwnersWhoseRegionsOverlap(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate asker = harbor.join("asker", model);
      Harbor o = new Harbor(owner.rti);
      Harbor a = new Harbor(asker.rti);
      owner.rti.publishObjectClassAttributes(o.ship, o.attributes(o.name, o.position));
      owner.rti.publishObjectClassAttributes(o.tanker, o.attributes(o.name, o.cargo));
      ObjectInstanceHandle near = owner.rti.registerObjectInstanceWithRegions(o.ship,
         o.pairs(o.attributes(o.name, o.position), o.regions(o.lanes(10, 20))));
      // Position of this one uses the default region.
      ObjectInstanceHandle far = owner.rti.registerObjectInstanceWithRegions(o.ship,
         o.pairs(o.attributes(o.name), o.regions(o.lanes(60, 70))));
      ObjectInstanceHandle tanker = owner.rti.registerObjectInstanceWithRegions(o.tanker,
         o.pairs(o.attributes(o.name), o.regions(o.lanes(12, 13))));

      // The asker needs to know no instance. Each owner is asked once per instance, for the attributes
      // whose update regions overlap, with the tag; the subclass is included.
      RegionHandle wanted = a.lanes(12, 16);
      asker.rti.requestAttributeValueUpdateWithRegions(a.ship,
         a.pairs(a.attributes(a.name, a.position), a.regions(wanted)), Harbor.bytes("why"));
      Map<ObjectInstanceHandle, Set<AttributeHandle>> asked = new HashMap<>();
      for (Recorder.Event provide : harbor.told(owner)) {
         assertEquals("provideAttributeValueUpdate", provide.name);
         assertEquals("why", Harbor.text(provide.argument(2)));
         assertEquals(null, asked.put(provide.argument(0), provide.argument(1)), "once per instance");
      }
      assertEquals(Map.of(near, Set.of(o.name, o.position), far, Set.of(o.position), tanker, Set.of(o.name)),
         asked);
      // The request is a moment: the region is not in use afterwards.
      asker.rti.deleteRegion(wanted);
      // Regions that overlap nothing, and an empty region set (9.13), ask nobody.
      RegionHandle nowhere = a.lanes(90, 100);
      asker.rti.requestAttributeValueUpdateWithRegions(a.ship, a.pairs(a.attributes(a.name), a.regions(nowhere)),
         NO_TAG);
      asker.rti.requestAttributeValueUpdateWithRegions(a.ship, a.pairs(a.attributes(a.name), a.regions()), NO_TAG);
      harbor.nothing(owner);
      // At the subclass, its instances only; a region with Depth fits it.
      RegionHandle deep = asker.rti.createRegion(a.dimensions(a.lane, a.depth));
      asker.rti.setRangeBounds(deep, a.lane, new RangeBounds(0, 100));
      asker.rti.setRangeBounds(deep, a.depth, new RangeBounds(40, 50));
      asker.rti.commitRegionModifications(a.regions(deep));
      asker.rti.requestAttributeValueUpdateWithRegions(a.tanker,
         a.pairs(a.attributes(a.name, a.cargo), a.regions(deep)), Harbor.bytes("deep"));
      Recorder.Event provide = harbor.one(owner, "provideAttributeValueUpdate");
      assertEquals(tanker, provide.argument(0));
      assertEquals(Set.of(o.name, o.cargo), provide.argument(1));
      assertEquals("deep", Harbor.text(provide.argument(2)));
      // The federate that asks is not asked for what it owns.
      owner.rti.requestAttributeValueUpdateWithRegions(o.ship,
         o.pairs(o.attributes(o.name), o.regions(o.lanes(0, 100))), NO_TAG);
      harbor.nothing(owner);

      // The exceptions. Light is no attribute of Ship, Depth no dimension of Ship, Buoy has none.
      RegionHandle template = asker.rti.createRegion(a.dimensions(a.lane));
      RegionHandle theirs = o.lanes(0, 10);
      AttributeHandleSet names = a.attributes(a.name);
      assertThrows(ObjectClassNotDefined.class, () -> asker.rti.requestAttributeValueUpdateWithRegions(
         a.noObjectClass(), a.pairs(names, a.regions(nowhere)), NO_TAG));
      assertThrows(AttributeNotDefined.class, () -> asker.rti.requestAttributeValueUpdateWithRegions(a.ship,
         a.pairs(a.attributes(a.name, a.light), a.regions(nowhere)), NO_TAG));
      assertThrows(InvalidRegion.class, () -> asker.rti.requestAttributeValueUpdateWithRegions(a.ship,
         a.pairs(names, a.regions(template)), NO_TAG));
      assertThrows(RegionNotCreatedByThisFederate.class, () -> asker.rti.requestAttributeValueUpdateWithRegions(
         a.ship, a.pairs(names, a.regions(theirs)), NO_TAG));
      assertThrows(InvalidRegionContext.class, () -> asker.rti.requestAttributeValueUpdateWithRegions(a.ship,
         a.pairs(names, a.regions(deep)), NO_TAG));
      assertThrows(InvalidRegionContext.class, () -> asker.rti.requestAttributeValueUpdateWithRegions(a.buoy,
         a.pairs(a.attributes(a.light), a.regions(nowhere)), NO_TAG));
      harbor.nothing(owner);
      harbor.nothing(asker);
   }

   // ---- Conveyed regions (9.1.7) ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void theConveyedRegionsAreTheRegionRealizationsOfTheSender(CallbackModel model) throws Exception {
      Federate owner = harbor.join("owner", model);
      Federate watcher = harbor.join("watcher", model);
      Harbor o = new Harbor(owner.rti);
      Harbor w = new Harbor(watcher.rti);
      owner.rti.publishObjectClassAttributes(o.tanker, o.attributes(o.cargo));
      owner.rti.publishObjectClassAttributes(o.buoy, o.attributes(o.light));
      owner.rti.publishInteractionClass(o.bell);
      watcher.rti.subscribeObjectClassAttributes(w.tanker, w.attributes(w.cargo));
      watcher.rti.subscribeObjectClassAttributes(w.buoy, w.attributes(w.light));
      watcher.rti.subscribeInteractionClass(w.bell);
      // The FOM has no switches table: the switch starts disabled.
      assertFalse(watcher.rti.getConveyRegionDesignatorSetsSwitch());
      watcher.rti.setConveyRegionDesignatorSetsSwitch(true);
      assertTrue(watcher.rti.getConveyRegionDesignatorSetsSwitch());

      // A region on Lane used for a Tanker: the realization gets the default range of Depth (9.1.3.1 f).
      ObjectInstanceHandle inRegion = owner.rti.registerObjectInstanceWithRegions(o.tanker,
         o.pairs(o.attributes(o.cargo), o.regions(o.lanes(5, 6))));
      ObjectInstanceHandle inDefault = owner.rti.registerObjectInstance(o.tanker);
      ObjectInstanceHandle buoy = owner.rti.registerObjectInstance(o.buoy);
      harbor.exactly(watcher, "discoverObjectInstance", "discoverObjectInstance", "discoverObjectInstance");
      owner.rti.updateAttributeValues(inRegion, o.values(o.cargo, "oil"), NO_TAG);
      Recorder.Event reflected = harbor.one(watcher, "reflectAttributeValues");
      assertEquals(Map.of(w.cargo, "oil"), values(reflected));
      assertEquals(Set.of(Map.of(w.lane, new RangeBounds(5, 6), w.depth, new RangeBounds(0, 50))),
         ranges(watcher, reflected.argument(5)));
      // The copy is not a region of the federate: the other services refuse it.
      RegionHandle copy = reflected.<RegionHandleSet>argument(5).iterator().next();
      assertThrows(InvalidRegion.class, () -> watcher.rti.deleteRegion(copy));
      assertThrows(InvalidRegion.class, () -> watcher.rti.commitRegionModifications(w.regions(copy)));
      // The default region is conveyed as an empty set; a class without dimensions conveys nothing.
      owner.rti.updateAttributeValues(inDefault, o.values(o.cargo, "gas"), NO_TAG);
      assertEquals(Set.of(), harbor.one(watcher, "reflectAttributeValues").argument(5));
      owner.rti.updateAttributeValues(buoy, o.values(o.light, "red"), NO_TAG);
      assertNull(harbor.one(watcher, "reflectAttributeValues").argument(5));
      owner.rti.sendInteraction(o.bell, o.parameters(), NO_TAG);
      assertNull(harbor.one(watcher, "receiveInteraction").argument(5));
      // With the switch disabled nothing is conveyed.
      watcher.rti.setConveyRegionDesignatorSetsSwitch(false);
      owner.rti.updateAttributeValues(inRegion, o.values(o.cargo, "oil"), NO_TAG);
      assertNull(harbor.one(watcher, "reflectAttributeValues").argument(5));
      harbor.nothing(owner);
   }

   // ---- The state of the federate ----

   @Test
   void everyServiceNeedsAJoinedFederateOutsideSaveAndRestore() throws Exception {
      Federate member = harbor.join("member");
      Harbor h = new Harbor(member.rti);
      member.rti.publishObjectClassAttributes(h.ship, h.attributes(h.name));
      member.rti.publishInteractionClass(h.signal);
      ObjectInstanceHandle ship = member.rti.registerObjectInstance(h.ship);
      member.rti.reserveObjectInstanceName("held");
      harbor.one(member, "objectInstanceNameReservationSucceeded");
      RegionHandle region = h.lanes(10, 20);
      RegionHandle spare = h.lanes(30, 40);
      AttributeSetRegionSetPairList pairs = h.pairs(h.attributes(h.name), h.regions(region));
      RegionHandleSet regions = h.regions(region);
      ParameterHandleValueMap parameters = h.parameters(h.text, "?");
      Map<String, HarborFederation.Service> services = new LinkedHashMap<>();
      services.put("9.2", rti -> rti.createRegion(h.dimensions(h.lane)));
      services.put("9.3", rti -> rti.commitRegionModifications(regions));
      services.put("9.4", rti -> rti.deleteRegion(spare));
      services.put("9.5", rti -> rti.registerObjectInstanceWithRegions(h.ship, pairs));
      services.put("9.5 name", rti -> rti.registerObjectInstanceWithRegions(h.ship, pairs, "held"));
      services.put("9.6", rti -> rti.associateRegionsForUpdates(ship, pairs));
      services.put("9.7", rti -> rti.unassociateRegionsForUpdates(ship, pairs));
      services.put("9.8", rti -> rti.subscribeObjectClassAttributesWithRegions(h.ship, pairs));
      services.put("9.8 rate", rti -> rti.subscribeObjectClassAttributesWithRegions(h.ship, pairs, "Slow"));
      services.put("9.8 passive", rti -> rti.subscribeObjectClassAttributesPassivelyWithRegions(h.ship, pairs));
      services.put("9.8 passive rate",
         rti -> rti.subscribeObjectClassAttributesPassivelyWithRegions(h.ship, pairs, "Slow"));
      services.put("9.9", rti -> rti.unsubscribeObjectClassAttributesWithRegions(h.ship, pairs));
      services.put("9.10", rti -> rti.subscribeInteractionClassWithRegions(h.signal, regions));
      services.put("9.10 passive", rti -> rti.subscribeInteractionClassPassivelyWithRegions(h.signal, regions));
      services.put("9.11", rti -> rti.unsubscribeInteractionClassWithRegions(h.signal, regions));
      services.put("9.12", rti -> rti.sendInteractionWithRegions(h.signal, parameters, regions, NO_TAG));
      services.put("9.12 time", rti -> rti.sendInteractionWithRegions(h.signal, parameters, regions, NO_TAG,
         Times.floatTime(1.0)));
      services.put("9.13", rti -> rti.requestAttributeValueUpdateWithRegions(h.ship, pairs, NO_TAG));
      harbor.assertNeedAJoinedFederate(services);
      harbor.assertRefusedDuringSaveAndRestore(member, services);
      harbor.told(member); // The callbacks of the save and of the restore.

      // None of the refused invocations had an effect: the spare region exists, the other is used by
      // nothing, the reserved name is free to use.
      assertEquals(new RangeBounds(30, 40), member.rti.getRangeBounds(spare, h.lane));
      member.rti.deleteRegion(region);
      member.rti.deleteRegion(spare);
      ObjectInstanceHandle held = member.rti.registerObjectInstance(h.ship, "held");
      assertNotEquals(ship, held);
      harbor.nothing(member);
   }
}
