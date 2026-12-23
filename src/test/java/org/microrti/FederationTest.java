package org.microrti;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.AttributeHandleValueMap;
import hla.rti1516_2025.AttributeRegionAssociation;
import hla.rti1516_2025.AttributeSetRegionSetPairList;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.DimensionHandle;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.FederateHandleSaveStatusPair;
import hla.rti1516_2025.FederateHandleSet;
import hla.rti1516_2025.FederateRestoreStatus;
import hla.rti1516_2025.FederationExecutionInformation;
import hla.rti1516_2025.FederationExecutionMemberInformation;
import hla.rti1516_2025.MessageRetractionReturn;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.OrderType;
import hla.rti1516_2025.ParameterHandleValueMap;
import hla.rti1516_2025.RangeBounds;
import hla.rti1516_2025.RegionHandle;
import hla.rti1516_2025.RegionHandleSet;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.SaveFailureReason;
import hla.rti1516_2025.SaveStatus;
import hla.rti1516_2025.ServiceGroup;
import hla.rti1516_2025.SynchronizationPointFailureReason;
import hla.rti1516_2025.TimeQueryReturn;
import hla.rti1516_2025.TransportationTypeHandle;
import hla.rti1516_2025.exceptions.AttributeNotDefined;
import hla.rti1516_2025.exceptions.AttributeNotOwned;
import hla.rti1516_2025.exceptions.CouldNotCreateLogicalTimeFactory;
import hla.rti1516_2025.exceptions.CouldNotDecode;
import hla.rti1516_2025.exceptions.FederateAlreadyExecutionMember;
import hla.rti1516_2025.exceptions.FederateHasNotBegunSave;
import hla.rti1516_2025.exceptions.FederateNameAlreadyInUse;
import hla.rti1516_2025.exceptions.FederateNotExecutionMember;
import hla.rti1516_2025.exceptions.FederateOwnsAttributes;
import hla.rti1516_2025.exceptions.FederatesCurrentlyJoined;
import hla.rti1516_2025.exceptions.FederationExecutionAlreadyExists;
import hla.rti1516_2025.exceptions.FederationExecutionDoesNotExist;
import hla.rti1516_2025.exceptions.InTimeAdvancingState;
import hla.rti1516_2025.exceptions.InvalidLogicalTime;
import hla.rti1516_2025.exceptions.InvalidLookahead;
import hla.rti1516_2025.exceptions.InvalidRangeBound;
import hla.rti1516_2025.exceptions.InvalidRegion;
import hla.rti1516_2025.exceptions.RegionDoesNotContainSpecifiedDimension;
import hla.rti1516_2025.exceptions.InvalidUpdateRateDesignator;
import hla.rti1516_2025.exceptions.LogicalTimeAlreadyPassed;
import hla.rti1516_2025.exceptions.NameNotFound;
import hla.rti1516_2025.exceptions.ObjectClassNotPublished;
import hla.rti1516_2025.exceptions.ObjectInstanceNameNotReserved;
import hla.rti1516_2025.exceptions.ObjectInstanceNotKnown;
import hla.rti1516_2025.exceptions.RegionInUseForUpdateOrSubscription;
import hla.rti1516_2025.exceptions.RegionNotCreatedByThisFederate;
import hla.rti1516_2025.exceptions.RestoreInProgress;
import hla.rti1516_2025.exceptions.RestoreNotRequested;
import hla.rti1516_2025.exceptions.SaveInProgress;
import hla.rti1516_2025.exceptions.SaveNotInProgress;
import hla.rti1516_2025.exceptions.SaveNotInitiated;
import hla.rti1516_2025.exceptions.SynchronizationPointLabelNotAnnounced;
import hla.rti1516_2025.exceptions.TimeConstrainedAlreadyEnabled;
import hla.rti1516_2025.exceptions.TimeRegulationAlreadyEnabled;
import hla.rti1516_2025.exceptions.TimeRegulationIsNotEnabled;
import hla.rti1516_2025.time.HLAfloat64Time;
import hla.rti1516_2025.time.HLAinteger64Time;
import hla.rti1516_2025.time.HLAinteger64TimeFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.microrti.testing.Federate;
import org.microrti.testing.Fleet;
import org.microrti.testing.Foms;
import org.microrti.testing.Recorder;
import org.microrti.testing.Times;

/**
 * The services of clauses 4 to 10 of IEEE Std 1516.1-2025 through the standard API, between federates of
 * one process on an embedded RTI: the normal course of each group of services and the exceptions a federate
 * meets most.
 */
class FederationTest {
   private static final AtomicInteger NAMES = new AtomicInteger();

   private EmbeddedRti embedded;
   private String federation;
   private final List<Federate> federates = new ArrayList<>();

   @BeforeEach
   void createFederation() throws Exception {
      embedded = EmbeddedRti.builder().tickPeriod(Duration.ofMillis(5)).build();
      federation = "Fleet-" + NAMES.incrementAndGet();
      try (MicroRtiAmbassador creator = embedded.ambassador()) {
         creator.connect(new Recorder().ambassador, CallbackModel.HLA_EVOKED);
         creator.createFederationExecution(federation, Foms.fleet());
      }
   }

   @AfterEach
   void leave() {
      for (Federate federate : federates) {
         federate.leave();
      }
      embedded.close();
   }

   private Federate join(String name, CallbackModel model) throws Exception {
      Federate federate = Federate.joined(embedded, model, name, federation);
      federates.add(federate);
      return federate;
   }

   // ---- Clause 4: federation management ----

   @Test
   void federationExecutionsAreCreatedListedJoinedAndDestroyed() throws Exception {
      Federate first = join("first", CallbackModel.HLA_EVOKED);
      Federate second = join("second", CallbackModel.HLA_EVOKED);
      assertThrows(FederationExecutionAlreadyExists.class,
         () -> first.rti.createFederationExecution(federation, Foms.fleet()));
      assertThrows(CouldNotCreateLogicalTimeFactory.class,
         () -> first.rti.createFederationExecution("Other", Foms.fleet(), "NoSuchTime"));
      assertThrows(FederateAlreadyExecutionMember.class,
         () -> first.rti.joinFederationExecution("again", "test", federation));
      assertThrows(FederatesCurrentlyJoined.class, () -> first.rti.destroyFederationExecution(federation));
      assertThrows(FederationExecutionDoesNotExist.class, () -> first.rti.destroyFederationExecution("Nowhere"));
      Federate outsider = Federate.connected(embedded, CallbackModel.HLA_EVOKED);
      federates.add(outsider);
      assertThrows(FederateNameAlreadyInUse.class,
         () -> outsider.rti.joinFederationExecution("first", "test", federation));
      assertThrows(FederationExecutionDoesNotExist.class,
         () -> outsider.rti.joinFederationExecution("test", "Nowhere"));
      assertThrows(FederateNotExecutionMember.class, () -> outsider.rti.getObjectClassHandle("Vehicle"));
      assertThrows(FederateNotExecutionMember.class, outsider.rti::getTimeFactory);
      assertThrows(FederateNotExecutionMember.class, outsider.rti::getAttributeHandleSetFactory);

      outsider.rti.listFederationExecutions();
      Set<FederationExecutionInformation> executions = outsider.await("reportFederationExecutions").argument(0);
      assertTrue(executions.contains(new FederationExecutionInformation(federation, "HLAfloat64Time")),
         executions.stream().map(e -> e.federationExecutionName).collect(Collectors.toList()).toString());
      outsider.rti.listFederationExecutionMembers(federation);
      Recorder.Event members = outsider.await("reportFederationExecutionMembers");
      assertEquals(federation, members.argument(0));
      Set<FederationExecutionMemberInformation> information = members.argument(1);
      assertEquals(new HashSet<>(Arrays.asList("first/test", "second/test")),
         information.stream().map(m -> m.federateName + "/" + m.federateType).collect(Collectors.toSet()));
      outsider.rti.listFederationExecutionMembers("Nowhere");
      assertEquals("Nowhere", outsider.await("reportFederationExecutionDoesNotExist").argument(0));

      assertEquals("first", second.rti.getFederateName(first.handle));
      assertEquals(second.handle, first.rti.getFederateHandle("second"));
      assertEquals("HLAfloat64Time", first.rti.getTimeFactory().getName());
      first.rti.resignFederationExecution(ResignAction.NO_ACTION);
      assertThrows(FederateNotExecutionMember.class,
         () -> first.rti.resignFederationExecution(ResignAction.NO_ACTION));
      second.rti.resignFederationExecution(ResignAction.NO_ACTION);
      second.rti.destroyFederationExecution(federation);
   }

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void aSynchronizationPointIsRegisteredAnnouncedAndAchieved(CallbackModel model) throws Exception {
      Federate first = join("first", model);
      Federate second = join("second", model);
      assertThrows(SynchronizationPointLabelNotAnnounced.class,
         () -> first.rti.synchronizationPointAchieved("ReadyToRun"));
      first.rti.registerFederationSynchronizationPoint("ReadyToRun", Fleet.bytes("go?"));
      assertEquals("ReadyToRun", first.await("synchronizationPointRegistrationSucceeded").argument(0));
      for (Federate federate : Arrays.asList(first, second)) {
         Recorder.Event announced = federate.await("announceSynchronizationPoint");
         assertEquals("ReadyToRun", announced.argument(0));
         assertArrayEquals(Fleet.bytes("go?"), announced.<byte[]>argument(1));
      }
      second.rti.registerFederationSynchronizationPoint("ReadyToRun", new byte[0]);
      Recorder.Event failed = second.await("synchronizationPointRegistrationFailed");
      assertSame(SynchronizationPointFailureReason.SYNCHRONIZATION_POINT_LABEL_NOT_UNIQUE, failed.argument(1));
      first.rti.synchronizationPointAchieved("ReadyToRun");
      second.rti.synchronizationPointAchieved("ReadyToRun", false);
      for (Federate federate : Arrays.asList(first, second)) {
         Recorder.Event synchronizedEvent = federate.await("federationSynchronized");
         assertEquals("ReadyToRun", synchronizedEvent.argument(0));
         assertEquals(Collections.singleton(second.handle), synchronizedEvent.<FederateHandleSet>argument(1));
      }
      // A point for a set of federates is announced to that set only.
      FederateHandleSet only = first.rti.getFederateHandleSetFactory().create();
      only.add(first.handle);
      first.rti.registerFederationSynchronizationPoint("OnlyFirst", new byte[0], only);
      first.await("announceSynchronizationPoint", event -> event.argument(0).equals("OnlyFirst"));
      first.rti.synchronizationPointAchieved("OnlyFirst");
      first.await("federationSynchronized", event -> event.argument(0).equals("OnlyFirst"));
      second.pump();
      assertEquals(1, second.named("announceSynchronizationPoint").size());
   }

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void aFederationIsSavedAndRestored(CallbackModel model) throws Exception {
      Federate first = join("first", model);
      Federate second = join("second", model);
      Fleet fleet = new Fleet(first.rti);
      first.rti.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
      ObjectInstanceHandle kept = first.rti.registerObjectInstance(fleet.vehicle);
      String keptName = first.rti.getObjectInstanceName(kept);
      assertThrows(SaveNotInitiated.class, first.rti::federateSaveBegun);
      assertThrows(SaveNotInProgress.class, first.rti::abortFederationSave);
      first.rti.requestFederationSave("snapshot");
      for (Federate federate : Arrays.asList(first, second)) {
         assertEquals("snapshot", federate.await("initiateFederateSave").argument(0));
      }
      assertThrows(SaveInProgress.class, () -> first.rti.registerObjectInstance(fleet.vehicle));
      assertThrows(SaveInProgress.class, first.rti::enableCallbacks);
      assertThrows(FederateHasNotBegunSave.class, first.rti::federateSaveComplete);
      first.rti.federateSaveBegun();
      first.rti.queryFederationSaveStatus();
      FederateHandleSaveStatusPair[] status = first.await("federationSaveStatusResponse").argument(0);
      Set<String> pairs = new HashSet<>();
      for (FederateHandleSaveStatusPair pair : status) {
         pairs.add(first.rti.getFederateName(pair.handle) + "=" + pair.status);
      }
      assertEquals(new HashSet<>(Arrays.asList("first=" + SaveStatus.FEDERATE_SAVING,
         "second=" + SaveStatus.FEDERATE_INSTRUCTED_TO_SAVE)), pairs);
      first.rti.federateSaveComplete();
      second.rti.federateSaveBegun();
      second.rti.federateSaveComplete();
      for (Federate federate : Arrays.asList(first, second)) {
         federate.await("federationSaved");
      }
      // Change the state after the save, then go back.
      first.rti.deleteObjectInstance(kept, new byte[0]);
      assertThrows(ObjectInstanceNotKnown.class, () -> first.rti.getObjectInstanceName(kept));
      second.rti.requestFederationRestore("no such save");
      assertEquals("no such save", second.await("requestFederationRestoreFailed").argument(0));
      assertThrows(RestoreNotRequested.class, first.rti::federateRestoreComplete);
      second.rti.requestFederationRestore("snapshot");
      assertEquals("snapshot", second.await("requestFederationRestoreSucceeded").argument(0));
      for (Federate federate : Arrays.asList(first, second)) {
         federate.await("federationRestoreBegun");
         Recorder.Event initiate = federate.await("initiateFederateRestore");
         assertEquals("snapshot", initiate.argument(0));
         assertEquals(federate == first ? "first" : "second", initiate.argument(1));
         assertEquals(federate.handle, initiate.argument(2));
      }
      assertThrows(RestoreInProgress.class, () -> first.rti.registerObjectInstance(fleet.vehicle));
      second.rti.queryFederationRestoreStatus();
      FederateRestoreStatus[] restore = second.await("federationRestoreStatusResponse").argument(0);
      Set<FederateHandle> before = new HashSet<>();
      for (FederateRestoreStatus entry : restore) {
         before.add(entry.preRestoreHandle);
      }
      assertEquals(new HashSet<>(Arrays.asList(first.handle, second.handle)), before);
      first.rti.federateRestoreComplete();
      second.rti.federateRestoreComplete();
      for (Federate federate : Arrays.asList(first, second)) {
         federate.await("federationRestored");
      }
      assertEquals(keptName, first.rti.getObjectInstanceName(kept));
      first.rti.enableCallbacks();
   }

   @Test
   void aFailedSaveReportsItsReason() throws Exception {
      Federate first = join("first", CallbackModel.HLA_EVOKED);
      first.rti.requestFederationSave("doomed");
      first.await("initiateFederateSave");
      first.rti.federateSaveBegun();
      first.rti.federateSaveNotComplete();
      assertSame(SaveFailureReason.FEDERATE_REPORTED_FAILURE_DURING_SAVE,
         first.await("federationNotSaved").argument(0));
   }

   // ---- Clauses 5 and 6: declaration and object management ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void anObjectIsRegisteredDiscoveredUpdatedAndDeleted(CallbackModel model) throws Exception {
      Federate owner = join("owner", model);
      Federate watcher = join("watcher", model);
      Fleet fleet = new Fleet(owner.rti);
      assertThrows(ObjectClassNotPublished.class, () -> owner.rti.registerObjectInstance(fleet.vehicle));
      assertThrows(NameNotFound.class, () -> owner.rti.getObjectClassHandle("Spaceship"));
      owner.rti.publishObjectClassAttributes(fleet.truck, fleet.attributes(fleet.name, fleet.position));
      watcher.rti.subscribeObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
      assertThrows(ObjectInstanceNameNotReserved.class,
         () -> owner.rti.registerObjectInstance(fleet.truck, "truck-1"));
      owner.rti.reserveObjectInstanceName("truck-1");
      assertEquals("truck-1", owner.await("objectInstanceNameReservationSucceeded").argument(0));
      ObjectInstanceHandle truck = owner.rti.registerObjectInstance(fleet.truck, "truck-1");
      assertEquals("truck-1", owner.rti.getObjectInstanceName(truck));

      // The watcher subscribed to the superclass: it discovers the instance as a Vehicle.
      Recorder.Event discovered = watcher.await("discoverObjectInstance");
      assertEquals(truck, discovered.argument(0));
      assertEquals(fleet.vehicle, discovered.argument(1));
      assertEquals("truck-1", discovered.argument(2));
      assertEquals(owner.handle, discovered.argument(3));
      assertEquals(truck, watcher.rti.getObjectInstanceHandle("truck-1"));
      assertEquals(fleet.vehicle, watcher.rti.getKnownObjectClassHandle(truck));
      assertEquals(fleet.truck, owner.rti.getKnownObjectClassHandle(truck));

      owner.rti.updateAttributeValues(truck, fleet.values(fleet.name, "Big Red"), Fleet.bytes("first"));
      Recorder.Event reflected = watcher.await("reflectAttributeValues");
      assertEquals(6, reflected.arguments.length);
      assertEquals(truck, reflected.argument(0));
      AttributeHandleValueMap values = reflected.argument(1);
      assertEquals(Collections.singleton(fleet.name), values.keySet());
      assertEquals("Big Red", Fleet.text(values.get(fleet.name)));
      assertEquals("first", Fleet.text(reflected.argument(2)));
      TransportationTypeHandle reliable = watcher.rti.getTransportationTypeHandleFactory().getHLAdefaultReliable();
      assertEquals(reliable, reflected.argument(3));
      assertEquals(owner.handle, reflected.argument(4));
      assertNull(reflected.argument(5), "no regions are conveyed by default");

      assertThrows(AttributeNotOwned.class,
         () -> watcher.rti.updateAttributeValues(truck, fleet.values(fleet.name, "Mine"), new byte[0]));
      // A handle made from bytes the RTI never gave is not an attribute of the class.
      byte[] unknown = {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 1};
      assertThrows(AttributeNotDefined.class, () -> owner.rti.updateAttributeValues(truck,
         fleet.values(owner.rti.getAttributeHandleFactory().decode(unknown, 0), "?"), new byte[0]));

      watcher.rti.requestAttributeValueUpdate(truck, fleet.attributes(fleet.name), Fleet.bytes("please"));
      Recorder.Event provide = owner.await("provideAttributeValueUpdate");
      assertEquals(truck, provide.argument(0));
      assertEquals(fleet.attributes(fleet.name), provide.argument(1));
      assertEquals("please", Fleet.text(provide.argument(2)));

      owner.rti.deleteObjectInstance(truck, Fleet.bytes("bye"));
      Recorder.Event removed = watcher.await("removeObjectInstance");
      assertEquals(3, removed.arguments.length);
      assertEquals(truck, removed.argument(0));
      assertEquals("bye", Fleet.text(removed.argument(1)));
      assertEquals(owner.handle, removed.argument(2));
      assertThrows(ObjectInstanceNotKnown.class,
         () -> owner.rti.updateAttributeValues(truck, fleet.values(fleet.name, "?"), new byte[0]));
   }

   @Test
   void resigningWithDeleteObjectsRemovesThem() throws Exception {
      Federate owner = join("owner", CallbackModel.HLA_EVOKED);
      Federate watcher = join("watcher", CallbackModel.HLA_IMMEDIATE);
      Fleet fleet = new Fleet(owner.rti);
      owner.rti.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
      watcher.rti.subscribeObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
      ObjectInstanceHandle car = owner.rti.registerObjectInstance(fleet.vehicle);
      assertEquals(car, watcher.await("discoverObjectInstance").argument(0));
      owner.rti.resignFederationExecution(ResignAction.DELETE_OBJECTS);
      assertEquals(car, watcher.await("removeObjectInstance").argument(0));
   }

   /** A null user-supplied tag is the empty tag (12.11.6.6 says nothing of null); a delivered tag is never null. */
   @Test
   void aNullTagIsTheEmptyTag() throws Exception {
      Federate owner = join("owner", CallbackModel.HLA_EVOKED);
      Federate watcher = join("watcher", CallbackModel.HLA_EVOKED);
      Fleet fleet = new Fleet(owner.rti);
      owner.rti.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
      owner.rti.publishInteractionClass(fleet.hail);
      watcher.rti.subscribeObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
      watcher.rti.subscribeInteractionClass(fleet.hail);
      ObjectInstanceHandle car = owner.rti.registerObjectInstance(fleet.vehicle);
      assertEquals(car, watcher.await("discoverObjectInstance").argument(0));

      owner.rti.updateAttributeValues(car, fleet.values(fleet.name, "untagged"), null);
      assertArrayEquals(new byte[0], watcher.await("reflectAttributeValues").<byte[]>argument(2));
      owner.rti.sendInteraction(fleet.hail, fleet.parameters(fleet.text, "untagged"), null);
      assertArrayEquals(new byte[0], watcher.await("receiveInteraction").<byte[]>argument(2));
      owner.rti.deleteObjectInstance(car, null);
      assertArrayEquals(new byte[0], watcher.await("removeObjectInstance").<byte[]>argument(1));
   }

   // ---- Clause 7: ownership management ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void ownershipOfAnAttributeIsTransferred(CallbackModel model) throws Exception {
      Federate owner = join("owner", model);
      Federate taker = join("taker", model);
      Fleet fleet = new Fleet(owner.rti);
      for (Federate federate : Arrays.asList(owner, taker)) {
         federate.rti.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name, fleet.position));
         federate.rti.subscribeObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name, fleet.position));
      }
      ObjectInstanceHandle car = owner.rti.registerObjectInstance(fleet.vehicle);
      taker.await("discoverObjectInstance");
      assertTrue(owner.rti.isAttributeOwnedByFederate(car, fleet.name));
      assertFalse(taker.rti.isAttributeOwnedByFederate(car, fleet.name));
      assertThrows(FederateOwnsAttributes.class,
         () -> owner.rti.attributeOwnershipAcquisition(car, fleet.attributes(fleet.name), new byte[0]));
      assertThrows(AttributeNotOwned.class,
         () -> taker.rti.unconditionalAttributeOwnershipDivestiture(car, fleet.attributes(fleet.name), new byte[0]));

      taker.rti.attributeOwnershipAcquisition(car, fleet.attributes(fleet.name), Fleet.bytes("mine now"));
      Recorder.Event asked = owner.await("requestAttributeOwnershipRelease");
      assertEquals(car, asked.argument(0));
      assertEquals(fleet.attributes(fleet.name), asked.argument(1));
      assertEquals("mine now", Fleet.text(asked.argument(2)));
      assertEquals(fleet.attributes(fleet.name),
         owner.rti.attributeOwnershipDivestitureIfWanted(car, fleet.attributes(fleet.name), new byte[0]));
      Recorder.Event notified = taker.await("attributeOwnershipAcquisitionNotification");
      assertEquals(car, notified.argument(0));
      assertEquals(fleet.attributes(fleet.name), notified.argument(1));
      assertTrue(taker.rti.isAttributeOwnedByFederate(car, fleet.name));
      assertFalse(owner.rti.isAttributeOwnedByFederate(car, fleet.name));

      // The new owner updates, the old owner reflects.
      taker.rti.updateAttributeValues(car, fleet.values(fleet.name, "Taken"), new byte[0]);
      Recorder.Event reflected = owner.await("reflectAttributeValues");
      assertEquals("Taken", Fleet.text(reflected.<AttributeHandleValueMap>argument(1).get(fleet.name)));
      assertEquals(taker.handle, reflected.argument(4));

      owner.rti.queryAttributeOwnership(car, fleet.attributes(fleet.name, fleet.position));
      Recorder.Event taken = owner.await("informAttributeOwnership",
         event -> event.argument(1).equals(Collections.singleton(fleet.name)));
      assertEquals(taker.handle, taken.argument(2));
      Recorder.Event kept = owner.await("informAttributeOwnership",
         event -> event.argument(1).equals(Collections.singleton(fleet.position)));
      assertEquals(owner.handle, kept.argument(2));
   }

   // ---- Clause 8: time management ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void aConstrainedFederateFollowsARegulatingOne(CallbackModel model) throws Exception {
      Federate regulating = join("regulating", model);
      Federate constrained = join("constrained", model);
      Fleet fleet = new Fleet(regulating.rti);
      assertEquals(0.0, ((HLAfloat64Time) regulating.rti.queryLogicalTime()).getValue());
      assertThrows(InvalidLookahead.class,
         () -> regulating.rti.enableTimeRegulation(Times.floatInterval(-1.0)));
      // An interval of the other time implementation, or none, is sent as no bytes and refused by the RTI.
      assertThrows(InvalidLookahead.class,
         () -> regulating.rti.enableTimeRegulation(Times.integerInterval(1)));
      assertThrows(InvalidLookahead.class, () -> regulating.rti.enableTimeRegulation(null));
      assertThrows(TimeRegulationIsNotEnabled.class, regulating.rti::queryLookahead);
      regulating.rti.enableTimeRegulation(Times.floatInterval(1.0));
      assertEquals(Times.floatTime(0.0), regulating.await("timeRegulationEnabled").argument(0));
      assertThrows(TimeRegulationAlreadyEnabled.class,
         () -> regulating.rti.enableTimeRegulation(Times.floatInterval(1.0)));
      assertEquals(Times.floatInterval(1.0), regulating.rti.queryLookahead());
      constrained.rti.enableTimeConstrained();
      assertEquals(Times.floatTime(0.0), constrained.await("timeConstrainedEnabled").argument(0));
      assertThrows(TimeConstrainedAlreadyEnabled.class, constrained.rti::enableTimeConstrained);
      assertEquals(new TimeQueryReturn(true, Times.floatTime(1.0)), constrained.rti.queryGALT());
      TimeQueryReturn none = regulating.rti.queryGALT();
      assertFalse(none.timeIsValid);
      assertNull(none.time);

      regulating.rti.publishInteractionClass(fleet.tick);
      constrained.rti.subscribeInteractionClass(fleet.tick);
      ParameterHandleValueMap five = fleet.parameters(fleet.count, "5");
      assertThrows(InvalidLogicalTime.class,
         () -> regulating.rti.sendInteraction(fleet.tick, five, new byte[0], Times.floatTime(0.5)));
      assertThrows(InvalidLogicalTime.class,
         () -> regulating.rti.sendInteraction(fleet.tick, five, new byte[0], Times.integerTime(5)));
      MessageRetractionReturn retraction =
         regulating.rti.sendInteraction(fleet.tick, five, Fleet.bytes("t5"), Times.floatTime(5.0));
      assertTrue(retraction.retractionHandleIsValid);
      regulating.rti.sendInteraction(fleet.tick, fleet.parameters(fleet.count, "3"), Fleet.bytes("t3"),
         Times.floatTime(3.0));
      assertEquals(new TimeQueryReturn(true, Times.floatTime(1.0)), constrained.rti.queryLITS());

      // The constrained federate cannot pass the regulating one: no grant yet, and no interaction.
      constrained.rti.timeAdvanceRequest(Times.floatTime(10.0));
      assertThrows(InTimeAdvancingState.class,
         () -> constrained.rti.timeAdvanceRequest(Times.floatTime(11.0)));
      regulating.rti.timeAdvanceRequest(Times.floatTime(20.0));
      assertEquals(Times.floatTime(20.0), regulating.await("timeAdvanceGrant").argument(0));
      assertEquals(Times.floatTime(10.0), constrained.await("timeAdvanceGrant").argument(0));
      assertEquals(Times.floatTime(10.0), constrained.rti.queryLogicalTime());
      // Both interactions were delivered before the grant, in timestamp order whatever the sending order.
      List<Recorder.Event> all = constrained.recorder.events();
      List<Recorder.Event> received = constrained.named("receiveInteraction");
      assertEquals(2, received.size());
      assertEquals(10, received.get(0).arguments.length, "the callback with a timestamp");
      assertEquals(Times.floatTime(3.0), received.get(0).argument(6));
      assertEquals("t3", Fleet.text(received.get(0).argument(2)));
      assertEquals(Times.floatTime(5.0), received.get(1).argument(6));
      assertEquals("5", Fleet.text(received.get(1).<ParameterHandleValueMap>argument(1).get(fleet.count)));
      for (Recorder.Event event : received) {
         assertSame(OrderType.TIMESTAMP, event.argument(7));
         assertSame(OrderType.TIMESTAMP, event.argument(8));
         assertTrue(all.indexOf(event) < all.indexOf(constrained.named("timeAdvanceGrant").get(0)));
      }
      assertEquals(retraction.handle, received.get(1).argument(9));

      assertThrows(LogicalTimeAlreadyPassed.class,
         () -> constrained.rti.timeAdvanceRequest(Times.floatTime(1.0)));
      regulating.rti.modifyLookahead(Times.floatInterval(2.0));
      assertEquals(Times.floatInterval(2.0), regulating.rti.queryLookahead());
      regulating.rti.disableTimeRegulation();
      assertThrows(TimeRegulationIsNotEnabled.class, regulating.rti::disableTimeRegulation);
      constrained.rti.disableTimeConstrained();
   }

   @Test
   void aFederationExecutionWithIntegerTimes() throws Exception {
      Federate creator = Federate.connected(embedded, CallbackModel.HLA_EVOKED);
      federates.add(creator);
      creator.rti.createFederationExecution("Counted-" + federation, new String[] {Foms.fleet()}, "HLAinteger64Time");
      creator.handle = creator.rti.joinFederationExecution("test", "Counted-" + federation);
      assertTrue(creator.rti.getTimeFactory() instanceof HLAinteger64TimeFactory);
      assertThrows(InvalidLookahead.class,
         () -> creator.rti.enableTimeRegulation(Times.floatInterval(1.0)));
      creator.rti.enableTimeRegulation(Times.integerInterval(2));
      assertEquals(0, creator.<HLAinteger64Time>awaitArgument("timeRegulationEnabled", 0).getValue());
      creator.rti.timeAdvanceRequest(Times.integerTime(7));
      assertEquals(Times.integerTime(7), creator.await("timeAdvanceGrant").argument(0));
      assertEquals(Times.integerTime(7), creator.rti.queryLogicalTime());
      assertEquals(Times.integerInterval(2), creator.rti.queryLookahead());
   }

   // ---- Clause 9: data distribution management ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void regionsFilterInteractionsAndAreConveyed(CallbackModel model) throws Exception {
      Federate sender = join("sender", model);
      Federate receiver = join("receiver", model);
      Fleet sending = new Fleet(sender.rti);
      Fleet receiving = new Fleet(receiver.rti);
      RegionHandle near = receiving.region(10, 20);
      assertEquals(new RangeBounds(10, 20), receiver.rti.getRangeBounds(near, receiving.sector));
      assertEquals(Collections.singleton(receiving.sector), receiver.rti.getDimensionHandleSet(near));
      assertEquals(100, receiver.rti.getDimensionUpperBound(receiving.sector));
      receiver.rti.setConveyRegionDesignatorSetsSwitch(true);
      assertTrue(receiver.rti.getConveyRegionDesignatorSetsSwitch());
      receiver.rti.subscribeInteractionClassWithRegions(receiving.hail, receiving.regions(near));
      sender.rti.publishInteractionClass(sending.hail);
      RegionHandle far = sending.region(50, 60);
      RegionHandle inside = sending.region(15, 16);
      sender.rti.sendInteractionWithRegions(sending.hail, sending.parameters(sending.text, "far"),
         sending.regions(far), new byte[0]);
      sender.rti.sendInteractionWithRegions(sending.hail, sending.parameters(sending.text, "inside"),
         sending.regions(inside), new byte[0]);
      Recorder.Event received = receiver.await("receiveInteraction");
      // Only the interaction sent in an overlapping region arrived, although the other was sent first.
      assertEquals("inside", Fleet.text(received.<ParameterHandleValueMap>argument(1).get(receiving.text)));
      // The region it was sent in is conveyed: a handle of its own, whose ranges the receiver reads.
      RegionHandleSet conveyed = received.argument(5);
      assertEquals(1, conveyed.size());
      RegionHandle copy = conveyed.iterator().next();
      assertNotEquals(inside, copy);
      assertEquals(Collections.singleton(receiving.sector), receiver.rti.getDimensionHandleSet(copy));
      assertEquals(new RangeBounds(15, 16), receiver.rti.getRangeBounds(copy, receiving.sector));
      assertThrows(InvalidRegion.class, () -> receiver.rti.deleteRegion(copy));

      // The receiver moves its region: now the far interactions arrive.
      receiver.rti.setRangeBounds(near, receiving.sector, new RangeBounds(55, 56));
      receiver.rti.commitRegionModifications(receiving.regions(near));
      sender.rti.sendInteractionWithRegions(sending.hail, sending.parameters(sending.text, "far again"),
         sending.regions(far), new byte[0]);
      receiver.await("receiveInteraction",
         event -> "far again".equals(Fleet.text(event.<ParameterHandleValueMap>argument(1).get(receiving.text))));
      assertEquals(2, receiver.named("receiveInteraction").size());

      assertThrows(InvalidRangeBound.class,
         () -> receiver.rti.setRangeBounds(near, receiving.sector, new RangeBounds(0, 1000)));
      assertThrows(InvalidRangeBound.class,
         () -> receiver.rti.setRangeBounds(near, receiving.sector, new RangeBounds(-1, 5)));
      // Bounds the protocol cannot carry come last too (10.28.5, 1.6), and change nothing.
      assertThrows(RegionNotCreatedByThisFederate.class,
         () -> sender.rti.setRangeBounds(near, sending.sector, new RangeBounds(-1, 5)));
      assertThrows(InvalidRegion.class,
         () -> receiver.rti.setRangeBounds(copy, receiving.sector, new RangeBounds(0, 1L << 32)));
      receiver.rti.commitRegionModifications(receiving.regions(near));
      assertEquals(new RangeBounds(55, 56), receiver.rti.getRangeBounds(near, receiving.sector));
      assertThrows(RegionNotCreatedByThisFederate.class,
         () -> sender.rti.setRangeBounds(near, sending.sector, new RangeBounds(1, 2)));
      assertThrows(RegionInUseForUpdateOrSubscription.class, () -> receiver.rti.deleteRegion(near));
      sender.rti.deleteRegion(inside);
      assertThrows(InvalidRegion.class, () -> sender.rti.deleteRegion(inside));
   }

   /**
    * The library answers Get Range Bounds and Get Dimension Handle Set of a conveyed region itself, but refuses
    * them during a save and a restore as the RTI does for a region of the federate (10.26, 10.27), before
    * anything the arguments would be refused for (1.6), and answers again afterwards.
    */
   @Test
   void aConveyedRegionIsNotReadDuringASaveNorARestore() throws Exception {
      Federate sender = join("sender", CallbackModel.HLA_EVOKED);
      Federate receiver = join("receiver", CallbackModel.HLA_EVOKED);
      Fleet sending = new Fleet(sender.rti);
      Fleet receiving = new Fleet(receiver.rti);
      RegionHandle near = receiving.region(10, 20);
      receiver.rti.setConveyRegionDesignatorSetsSwitch(true);
      receiver.rti.subscribeInteractionClassWithRegions(receiving.hail, receiving.regions(near));
      sender.rti.publishInteractionClass(sending.hail);
      sender.rti.sendInteractionWithRegions(sending.hail, sending.parameters(sending.text, "inside"),
         sending.regions(sending.region(15, 16)), new byte[0]);
      RegionHandle copy = receiver.await("receiveInteraction").<RegionHandleSet>argument(5).iterator().next();
      byte[] otherBytes = new byte[receiving.sector.encodedLength()];
      receiving.sector.encode(otherBytes, 0);
      otherBytes[otherBytes.length - 1] ^= 0x55;
      DimensionHandle other = receiver.rti.getDimensionHandleFactory().decode(otherBytes, 0);

      sender.rti.requestFederationSave("during");
      for (Federate federate : Arrays.asList(sender, receiver)) {
         federate.await("initiateFederateSave");
      }
      assertThrows(SaveInProgress.class, () -> receiver.rti.getRangeBounds(near, receiving.sector));
      assertThrows(SaveInProgress.class, () -> receiver.rti.getDimensionHandleSet(near));
      assertThrows(SaveInProgress.class, () -> receiver.rti.getRangeBounds(copy, receiving.sector));
      assertThrows(SaveInProgress.class, () -> receiver.rti.getRangeBounds(copy, other));
      assertThrows(SaveInProgress.class, () -> receiver.rti.getDimensionHandleSet(copy));
      for (Federate federate : Arrays.asList(sender, receiver)) {
         federate.rti.federateSaveBegun();
         federate.rti.federateSaveComplete();
      }
      for (Federate federate : Arrays.asList(sender, receiver)) {
         federate.await("federationSaved");
      }
      assertEquals(new RangeBounds(15, 16), receiver.rti.getRangeBounds(copy, receiving.sector));
      assertEquals(Collections.singleton(receiving.sector), receiver.rti.getDimensionHandleSet(copy));
      assertThrows(RegionDoesNotContainSpecifiedDimension.class, () -> receiver.rti.getRangeBounds(copy, other));

      sender.rti.requestFederationRestore("during");
      for (Federate federate : Arrays.asList(sender, receiver)) {
         federate.await("initiateFederateRestore");
      }
      assertThrows(RestoreInProgress.class, () -> receiver.rti.getRangeBounds(near, receiving.sector));
      assertThrows(RestoreInProgress.class, () -> receiver.rti.getRangeBounds(copy, receiving.sector));
      assertThrows(RestoreInProgress.class, () -> receiver.rti.getDimensionHandleSet(copy));
      for (Federate federate : Arrays.asList(sender, receiver)) {
         federate.rti.federateRestoreComplete();
      }
      for (Federate federate : Arrays.asList(sender, receiver)) {
         federate.await("federationRestored");
      }
      assertEquals(new RangeBounds(15, 16), receiver.rti.getRangeBounds(copy, receiving.sector));
      assertEquals(Collections.singleton(receiving.sector), receiver.rti.getDimensionHandleSet(copy));
   }

   @Test
   void regionsOnObjectAttributes() throws Exception {
      Federate owner = join("owner", CallbackModel.HLA_EVOKED);
      Federate watcher = join("watcher", CallbackModel.HLA_EVOKED);
      Fleet owning = new Fleet(owner.rti);
      Fleet watching = new Fleet(watcher.rti);
      RegionHandle here = owning.region(10, 20);
      RegionHandle there = watching.region(15, 30);
      owner.rti.publishObjectClassAttributes(owning.vehicle, owning.attributes(owning.name));
      AttributeSetRegionSetPairList subscribed = watcher.rti.getAttributeSetRegionSetPairListFactory().create(1);
      subscribed.add(new AttributeRegionAssociation(watching.attributes(watching.name), watching.regions(there)));
      watcher.rti.subscribeObjectClassAttributesWithRegions(watching.vehicle, subscribed);
      AttributeSetRegionSetPairList registered = owner.rti.getAttributeSetRegionSetPairListFactory().create(1);
      registered.add(new AttributeRegionAssociation(owning.attributes(owning.name), owning.regions(here)));
      ObjectInstanceHandle car = owner.rti.registerObjectInstanceWithRegions(owning.vehicle, registered);
      assertEquals(car, watcher.await("discoverObjectInstance").argument(0));
      owner.rti.updateAttributeValues(car, owning.values(owning.name, "in range"), new byte[0]);
      Recorder.Event reflected = watcher.await("reflectAttributeValues");
      assertEquals("in range", Fleet.text(reflected.<AttributeHandleValueMap>argument(1).get(watching.name)));
      assertEquals(Collections.singleton(owning.sector),
         owner.rti.getAvailableDimensionsForObjectClass(owning.vehicle));
      assertEquals(Collections.emptySet(), owner.rti.getAvailableDimensionsForInteractionClass(owning.tick));
   }

   // ---- Clause 10: support services ----

   @Test
   void supportServicesTranslateNamesAndHandles() throws Exception {
      Federate federate = join("only", CallbackModel.HLA_EVOKED);
      MicroRtiAmbassador rti = federate.rti;
      Fleet fleet = new Fleet(rti);
      assertEquals("HLAobjectRoot.Vehicle.Truck", rti.getObjectClassName(fleet.truck));
      assertEquals("Load", rti.getAttributeName(fleet.truck, fleet.load));
      assertEquals(fleet.name, rti.getAttributeHandle(fleet.truck, "Name"));
      assertEquals("HLAinteractionRoot.Hail", rti.getInteractionClassName(fleet.hail));
      assertEquals("Text", rti.getParameterName(fleet.hail, fleet.text));
      assertEquals("Sector", rti.getDimensionName(fleet.sector));
      assertEquals(fleet.sector, rti.getDimensionHandle("Sector"));
      assertEquals("only", rti.getFederateName(federate.handle));
      assertEquals(OrderType.TIMESTAMP, rti.getOrderType("TimeStamp"));
      assertEquals("Receive", rti.getOrderName(OrderType.RECEIVE));
      TransportationTypeHandle bestEffort = rti.getTransportationTypeHandle("HLAbestEffort");
      assertEquals("HLAbestEffort", rti.getTransportationTypeName(bestEffort));
      assertEquals(bestEffort, rti.getTransportationTypeHandleFactory().getHLAdefaultBestEffort());
      assertThrows(NameNotFound.class, () -> rti.getAttributeHandle(fleet.vehicle, "Load"));
      assertThrows(InvalidUpdateRateDesignator.class, () -> rti.getUpdateRateValue("NoSuchRate"));
      assertEquals("IEEE 1516-2025", rti.getHLAversion());

      // A handle travels as bytes and comes back equal, of its own kind only.
      byte[] encoded = new byte[fleet.vehicle.encodedLength()];
      fleet.vehicle.encode(encoded, 0);
      assertEquals(fleet.vehicle, rti.getObjectClassHandleFactory().decode(encoded, 0));
      assertNotEquals(fleet.vehicle, rti.getInteractionClassHandleFactory().decode(encoded, 0));
      assertThrows(CouldNotDecode.class, () -> rti.getObjectClassHandleFactory().decode(encoded, encoded.length));
      assertThrows(CouldNotDecode.class, () -> rti.getObjectClassHandleFactory().decode(null, 0));

      // The switches of the federate.
      assertFalse(rti.getAttributeScopeAdvisorySwitch());
      rti.setAttributeScopeAdvisorySwitch(true);
      assertTrue(rti.getAttributeScopeAdvisorySwitch());
      rti.setAutomaticResignDirective(ResignAction.DELETE_OBJECTS);
      assertSame(ResignAction.DELETE_OBJECTS, rti.getAutomaticResignDirective());
      assertEquals(rti.normalizeFederateHandle(federate.handle), rti.normalizeFederateHandle(federate.handle));
      assertNotEquals(rti.normalizeServiceGroup(ServiceGroup.OBJECT_MANAGEMENT),
         rti.normalizeServiceGroup(ServiceGroup.TIME_MANAGEMENT));
   }
}
