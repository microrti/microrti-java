package org.microrti;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.FederateHandleSaveStatusPair;
import hla.rti1516_2025.FederateHandleSet;
import hla.rti1516_2025.FederateRestoreStatus;
import hla.rti1516_2025.FederationExecutionInformation;
import hla.rti1516_2025.FederationExecutionMemberInformation;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.ParameterHandle;
import hla.rti1516_2025.ParameterHandleValueMap;
import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.RestoreFailureReason;
import hla.rti1516_2025.RestoreStatus;
import hla.rti1516_2025.RtiFactoryFactory;
import hla.rti1516_2025.SaveFailureReason;
import hla.rti1516_2025.SaveStatus;
import hla.rti1516_2025.SynchronizationPointFailureReason;
import hla.rti1516_2025.encoding.HLAunicodeString;
import hla.rti1516_2025.exceptions.CouldNotCreateLogicalTimeFactory;
import hla.rti1516_2025.exceptions.DesignatorIsHLAstandardMIM;
import hla.rti1516_2025.exceptions.ErrorReadingFOM;
import hla.rti1516_2025.exceptions.ErrorReadingMIM;
import hla.rti1516_2025.exceptions.FederateHasNotBegunSave;
import hla.rti1516_2025.exceptions.FederateNotExecutionMember;
import hla.rti1516_2025.exceptions.FederateOwnsAttributes;
import hla.rti1516_2025.exceptions.FederateUnableToUseTime;
import hla.rti1516_2025.exceptions.FederationExecutionDoesNotExist;
import hla.rti1516_2025.exceptions.InconsistentFOM;
import hla.rti1516_2025.exceptions.InvalidFOM;
import hla.rti1516_2025.exceptions.InvalidFederateHandle;
import hla.rti1516_2025.exceptions.InvalidLogicalTime;
import hla.rti1516_2025.exceptions.InvalidMIM;
import hla.rti1516_2025.exceptions.InvalidResignAction;
import hla.rti1516_2025.exceptions.LogicalTimeAlreadyPassed;
import hla.rti1516_2025.exceptions.NameNotFound;
import hla.rti1516_2025.exceptions.NotConnected;
import hla.rti1516_2025.exceptions.OwnershipAcquisitionPending;
import hla.rti1516_2025.exceptions.RTIexception;
import hla.rti1516_2025.exceptions.RestoreInProgress;
import hla.rti1516_2025.exceptions.RestoreNotInProgress;
import hla.rti1516_2025.exceptions.RestoreNotRequested;
import hla.rti1516_2025.exceptions.SaveInProgress;
import hla.rti1516_2025.exceptions.SaveNotInProgress;
import hla.rti1516_2025.exceptions.SaveNotInitiated;
import hla.rti1516_2025.exceptions.SynchronizationPointLabelNotAnnounced;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.microrti.testing.Federate;
import org.microrti.testing.Fleet;
import org.microrti.testing.Foms;
import org.microrti.testing.Inbox;
import org.microrti.testing.Recorder;
import org.microrti.testing.Stage;
import org.microrti.testing.TimeAxis;

/**
 * Federation management (clause 4 of IEEE Std 1516.1-2025) beyond what {@code FederationTest} drives:
 * synchronization points for a set of federates and the registrations that fail, federation saves with
 * and without a timestamp, their failures and their abortion, federation restores by the saved federates
 * and by others, the listings, a MIM of the federate, and FOM modules added by Join Federation Execution.
 * Everything through the standard API, between federates of one process on an embedded RTI.
 */
class SaveRestoreTest {
   private Stage stage;

   @BeforeEach
   void open() {
      stage = new Stage();
   }

   @AfterEach
   void close() {
      stage.close();
   }

   // ---- Helpers ----

   private static FederateHandleSet federates(RTIambassador rti, FederateHandle... handles) throws RTIexception {
      FederateHandleSet set = rti.getFederateHandleSetFactory().create();
      set.addAll(Arrays.asList(handles));
      return set;
   }

   /** The answer to Query Federation Save Status (4.25, 4.26): the status of each federate, by name. */
   private static Map<String, SaveStatus> saveStatus(Inbox asker) throws Exception {
      asker.federate.rti.queryFederationSaveStatus();
      FederateHandleSaveStatusPair[] pairs = asker.next("federationSaveStatusResponse").argument(0);
      Map<String, SaveStatus> byName = new TreeMap<>();
      for (FederateHandleSaveStatusPair pair : pairs) {
         byName.put(asker.federate.rti.getFederateName(pair.handle), pair.status);
      }
      return byName;
   }

   private static Map<String, SaveStatus> saveStatuses(Object... namesAndStatuses) {
      Map<String, SaveStatus> byName = new TreeMap<>();
      for (int i = 0; i < namesAndStatuses.length; i += 2) {
         byName.put((String) namesAndStatuses[i], (SaveStatus) namesAndStatuses[i + 1]);
      }
      return byName;
   }

   /** The answer to Query Federation Restore Status (4.34, 4.35), by handle before the restore. */
   private static Map<FederateHandle, FederateRestoreStatus> restoreStatus(Inbox asker) throws Exception {
      asker.federate.rti.queryFederationRestoreStatus();
      FederateRestoreStatus[] entries = asker.next("federationRestoreStatusResponse").argument(0);
      Map<FederateHandle, FederateRestoreStatus> byHandle = new LinkedHashMap<>();
      for (FederateRestoreStatus entry : entries) {
         byHandle.put(entry.preRestoreHandle, entry);
      }
      return byHandle;
   }

   /** A federation save in which every federate reports success. */
   private static void save(String label, Inbox... federates) throws Exception {
      federates[0].federate.rti.requestFederationSave(label);
      for (Inbox inbox : federates) {
         assertEquals(label, inbox.next("initiateFederateSave").argument(0));
         inbox.federate.rti.federateSaveBegun();
         inbox.federate.rti.federateSaveComplete();
      }
      for (Inbox inbox : federates) {
         assertEquals(0, inbox.next("federationSaved").arguments.length);
      }
   }

   /** Requests a restore that is accepted and reads what begins it at every federate. */
   private static void beginRestore(String label, Inbox... federates) throws Exception {
      federates[0].federate.rti.requestFederationRestore(label);
      assertEquals(label, federates[0].next("requestFederationRestoreSucceeded").argument(0));
      for (Inbox inbox : federates) {
         inbox.next("federationRestoreBegun");
         assertEquals(label, inbox.next("initiateFederateRestore").argument(0));
      }
   }

   private static Path write(Path directory, String name, String content) throws Exception {
      return Files.write(directory.resolve(name), content.getBytes(StandardCharsets.UTF_8));
   }

   // ---- 4.14 to 4.18: synchronization points ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void aPointForASetOfFederatesIsAnnouncedToItsMembersWhoeverRegistersIt(CallbackModel model) throws Exception {
      String federation = stage.fleet();
      Federate first = stage.join(federation, "first", model);
      Federate second = stage.join(federation, "second", model);
      Federate third = stage.join(federation, "third", model);
      // The third federate registers a point for the two others: it is told of the registration only.
      third.rti.registerFederationSynchronizationPoint("Pair", Fleet.bytes("you two"),
         federates(third.rti, first.handle, second.handle));
      assertEquals("Pair", third.await("synchronizationPointRegistrationSucceeded").argument(0));
      for (Federate member : Arrays.asList(first, second)) {
         Recorder.Event announced = member.await("announceSynchronizationPoint");
         assertEquals("Pair", announced.argument(0));
         assertArrayEquals(Fleet.bytes("you two"), announced.<byte[]>argument(1));
      }
      assertThrows(SynchronizationPointLabelNotAnnounced.class, () -> third.rti.synchronizationPointAchieved("Pair"));
      // Labels are case sensitive.
      assertThrows(SynchronizationPointLabelNotAnnounced.class, () -> first.rti.synchronizationPointAchieved("pair"));
      first.rti.synchronizationPointAchieved("Pair");
      // A point is achieved once by a federate.
      assertThrows(SynchronizationPointLabelNotAnnounced.class, () -> first.rti.synchronizationPointAchieved("Pair"));
      assertThrows(SynchronizationPointLabelNotAnnounced.class,
         () -> first.rti.synchronizationPointAchieved("Pair", false));
      second.rti.synchronizationPointAchieved("Pair", true);
      for (Federate member : Arrays.asList(first, second)) {
         Recorder.Event synchronizedEvent = member.await("federationSynchronized");
         assertEquals("Pair", synchronizedEvent.argument(0));
         assertEquals(Collections.emptySet(), synchronizedEvent.<FederateHandleSet>argument(1));
      }
      // The label is free again: the witness that the federation synchronized, for the third federate too.
      third.rti.registerFederationSynchronizationPoint("Pair", new byte[0], federates(third.rti, third.handle));
      Recorder.Event again = third.await("announceSynchronizationPoint");
      assertEquals("Pair", again.argument(0));
      assertEquals(0, again.<byte[]>argument(1).length);
      assertEquals(1, first.named("announceSynchronizationPoint").size());
      assertTrue(third.named("federationSynchronized").isEmpty(), "the third federate was not in the first set");
   }

   @Test
   void aRegistrationThatCannotBeHonouredFails() throws Exception {
      String federation = stage.fleet();
      Federate first = stage.join(federation, "first");
      Federate second = stage.join(federation, "second");
      Federate leaving = stage.join(federation, "leaving");
      Inbox toFirst = new Inbox(first);
      Inbox toSecond = new Inbox(second);

      // A handle the federation execution never gave to a federate, and one that is no federate handle.
      byte[] encoded = new byte[leaving.handle.encodedLength()];
      leaving.handle.encode(encoded, 0);
      encoded[encoded.length - 1] += 40;
      FederateHandle never = first.rti.getFederateHandleFactory().decode(encoded, 0);
      assertNotEquals(leaving.handle, never);
      assertThrows(InvalidFederateHandle.class, () -> first.rti.registerFederationSynchronizationPoint("Nobody",
         new byte[0], federates(first.rti, first.handle, never)));
      FederateHandle malformed = first.rti.getFederateHandleFactory().decode(new byte[] {1, 2}, 0);
      assertThrows(InvalidFederateHandle.class, () -> first.rti.registerFederationSynchronizationPoint("Nobody",
         new byte[0], federates(first.rti, malformed)));
      assertEquals(Collections.emptyList(), toFirst.names(), "a refused registration leaves no trace");
      assertEquals(Collections.emptyList(), toSecond.names());

      // A member that has resigned: the registration fails through its confirmation (4.15).
      leaving.rti.resignFederationExecution(ResignAction.NO_ACTION);
      first.rti.registerFederationSynchronizationPoint("Gone", new byte[0],
         federates(first.rti, first.handle, leaving.handle));
      Recorder.Event failed = toFirst.next("synchronizationPointRegistrationFailed");
      assertEquals("Gone", failed.argument(0));
      assertSame(SynchronizationPointFailureReason.SYNCHRONIZATION_SET_MEMBER_NOT_JOINED, failed.argument(1));
      assertThrows(SynchronizationPointLabelNotAnnounced.class, () -> first.rti.synchronizationPointAchieved("Gone"));

      // A label in use fails the same way, for the whole federation and for a set.
      first.rti.registerFederationSynchronizationPoint("Taken", Fleet.bytes("tag"));
      assertEquals("Taken", toFirst.next("synchronizationPointRegistrationSucceeded").argument(0));
      assertEquals("Taken", toFirst.next("announceSynchronizationPoint").argument(0));
      assertEquals("Taken", toSecond.next("announceSynchronizationPoint").argument(0));
      second.rti.registerFederationSynchronizationPoint("Taken", new byte[0],
         federates(second.rti, second.handle));
      failed = toSecond.next("synchronizationPointRegistrationFailed");
      assertEquals("Taken", failed.argument(0));
      assertSame(SynchronizationPointFailureReason.SYNCHRONIZATION_POINT_LABEL_NOT_UNIQUE, failed.argument(1));
      assertEquals(Collections.emptyList(), toFirst.names());
      assertEquals(Collections.emptyList(), toSecond.names());
   }

   @Test
   void aFederateThatJoinsLateIsAnnouncedThePointsOfTheWholeFederation() throws Exception {
      String federation = stage.fleet();
      Federate first = stage.join(federation, "first");
      Federate second = stage.join(federation, "second");
      Inbox toFirst = new Inbox(first);
      Inbox toSecond = new Inbox(second);
      first.rti.registerFederationSynchronizationPoint("Everybody", Fleet.bytes("all"));
      // An empty set is the whole federation as well (4.14).
      second.rti.registerFederationSynchronizationPoint("EmptySet", Fleet.bytes("all too"),
         federates(second.rti));
      first.rti.registerFederationSynchronizationPoint("JustFirst", new byte[0], federates(first.rti, first.handle));
      assertEquals(Arrays.asList("synchronizationPointRegistrationSucceeded", "announceSynchronizationPoint",
         "announceSynchronizationPoint", "synchronizationPointRegistrationSucceeded",
         "announceSynchronizationPoint"), toFirst.names());
      assertEquals(Arrays.asList("announceSynchronizationPoint", "synchronizationPointRegistrationSucceeded",
         "announceSynchronizationPoint"), toSecond.names());

      // The standard does not say in which order a federate that joins is announced the pending points.
      Federate late = stage.join(federation, "late");
      Map<String, String> announced = new TreeMap<>();
      for (Recorder.Event event : new Inbox(late).rest()) {
         assertEquals("announceSynchronizationPoint", event.name);
         announced.put(event.argument(0), Fleet.text(event.argument(1)));
      }
      assertEquals("{EmptySet=all too, Everybody=all}", announced.toString());

      // The late federate is a member of the set: the federation synchronizes when it has achieved too.
      first.rti.synchronizationPointAchieved("Everybody");
      second.rti.synchronizationPointAchieved("Everybody", false);
      assertEquals(Collections.emptyList(), toFirst.names());
      late.rti.synchronizationPointAchieved("Everybody");
      for (Inbox inbox : Arrays.asList(toFirst, toSecond)) {
         Recorder.Event synchronizedEvent = inbox.next("federationSynchronized");
         assertEquals("Everybody", synchronizedEvent.argument(0));
         assertEquals(Collections.singleton(second.handle), synchronizedEvent.<FederateHandleSet>argument(1));
      }
      // A federate that resigns leaves the synchronization sets: the others synchronize without it.
      first.rti.synchronizationPointAchieved("EmptySet");
      second.rti.synchronizationPointAchieved("EmptySet");
      assertEquals(Collections.emptyList(), toFirst.names());
      late.rti.resignFederationExecution(ResignAction.NO_ACTION);
      Recorder.Event withoutLate = toFirst.next("federationSynchronized");
      assertEquals("EmptySet", withoutLate.argument(0));
      assertEquals(Collections.emptySet(), withoutLate.<FederateHandleSet>argument(1));
   }

   // ---- 4.19 to 4.26: federation save ----

   @Test
   void theSaveStatusFollowsEveryFederateThroughTheSave() throws Exception {
      String federation = stage.fleet();
      Inbox first = new Inbox(stage.join(federation, "first"));
      Inbox second = new Inbox(stage.join(federation, "second"));
      RTIambassador one = first.federate.rti;
      RTIambassador two = second.federate.rti;
      assertEquals(saveStatuses("first", SaveStatus.NO_SAVE_IN_PROGRESS, "second", SaveStatus.NO_SAVE_IN_PROGRESS),
         saveStatus(first));
      assertEquals(Collections.emptyList(), second.names(), "the answer goes to the federate that asked");

      two.requestFederationSave("status");
      assertEquals("status", first.next("initiateFederateSave").argument(0));
      Recorder.Event initiated = second.next("initiateFederateSave");
      assertEquals(1, initiated.arguments.length, "a save without a timestamp is initiated without one");
      assertThrows(SaveInProgress.class, () -> one.requestFederationSave("another"));
      assertThrows(SaveInProgress.class, () -> two.requestFederationSave("another"));
      assertEquals(saveStatuses("first", SaveStatus.FEDERATE_INSTRUCTED_TO_SAVE, "second",
         SaveStatus.FEDERATE_INSTRUCTED_TO_SAVE), saveStatus(second));

      one.federateSaveBegun();
      // Once per save.
      assertThrows(SaveNotInitiated.class, one::federateSaveBegun);
      assertEquals(saveStatuses("first", SaveStatus.FEDERATE_SAVING, "second",
         SaveStatus.FEDERATE_INSTRUCTED_TO_SAVE), saveStatus(second));
      one.federateSaveComplete();
      assertThrows(FederateHasNotBegunSave.class, one::federateSaveComplete);
      assertThrows(FederateHasNotBegunSave.class, one::federateSaveNotComplete);
      assertThrows(SaveNotInitiated.class, one::federateSaveBegun);
      assertEquals(saveStatuses("first", SaveStatus.FEDERATE_WAITING_FOR_FEDERATION_TO_SAVE, "second",
         SaveStatus.FEDERATE_INSTRUCTED_TO_SAVE), saveStatus(first));
      assertThrows(FederateHasNotBegunSave.class, two::federateSaveNotComplete);

      // Federation Saved comes when every federate has reported, not before.
      two.federateSaveBegun();
      assertEquals(Collections.emptyList(), first.names());
      two.federateSaveComplete();
      first.next("federationSaved");
      second.next("federationSaved");
      assertEquals(saveStatuses("first", SaveStatus.NO_SAVE_IN_PROGRESS, "second", SaveStatus.NO_SAVE_IN_PROGRESS),
         saveStatus(first));
      // A federate that resigned is not listed any more.
      two.resignFederationExecution(ResignAction.NO_ACTION);
      assertEquals(saveStatuses("first", SaveStatus.NO_SAVE_IN_PROGRESS), saveStatus(first));
   }

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void anAbortedSaveEndsForEveryFederateWhateverItWasDoing(CallbackModel model) throws Exception {
      String federation = stage.fleet();
      Federate done = stage.join(federation, "done", model);
      Federate saving = stage.join(federation, "saving", model);
      Federate instructed = stage.join(federation, "instructed", model);
      assertThrows(SaveNotInProgress.class, instructed.rti::abortFederationSave);
      done.rti.requestFederationSave("aborted");
      for (Federate federate : Arrays.asList(done, saving, instructed)) {
         assertEquals("aborted", federate.await("initiateFederateSave").argument(0));
      }
      done.rti.federateSaveBegun();
      done.rti.federateSaveComplete();
      saving.rti.federateSaveBegun();
      instructed.rti.abortFederationSave();
      for (Federate federate : Arrays.asList(done, saving, instructed)) {
         assertSame(SaveFailureReason.SAVE_ABORTED, federate.await("federationNotSaved").argument(0));
      }
      // The save is over: nothing to abort, nothing to report, and nothing was stored under the label.
      assertThrows(SaveNotInProgress.class, saving.rti::abortFederationSave);
      assertThrows(FederateHasNotBegunSave.class, saving.rti::federateSaveComplete);
      done.rti.requestFederationRestore("aborted");
      assertEquals("aborted", done.await("requestFederationRestoreFailed").argument(0));
      // The federates may give new information again: the witness is a synchronization point.
      saving.rti.registerFederationSynchronizationPoint("AfterTheAbort", new byte[0]);
      assertEquals("AfterTheAbort", instructed.await("announceSynchronizationPoint").argument(0));
   }

   @Test
   void oneFederateThatFailsToSaveFailsTheSaveOfTheFederation() throws Exception {
      String federation = stage.fleet();
      Inbox failing = new Inbox(stage.join(federation, "failing"));
      Inbox other = new Inbox(stage.join(federation, "other"));
      failing.federate.rti.requestFederationSave("failed");
      failing.next("initiateFederateSave");
      other.next("initiateFederateSave");
      failing.federate.rti.federateSaveBegun();
      failing.federate.rti.federateSaveNotComplete();
      assertThrows(FederateHasNotBegunSave.class, failing.federate.rti::federateSaveNotComplete);
      assertEquals(Collections.emptyList(), failing.names(), "the federation is told when everybody has reported");
      other.federate.rti.federateSaveBegun();
      other.federate.rti.federateSaveComplete();
      for (Inbox inbox : Arrays.asList(failing, other)) {
         Recorder.Event notSaved = inbox.next("federationNotSaved");
         assertSame(SaveFailureReason.FEDERATE_REPORTED_FAILURE_DURING_SAVE, notSaved.argument(0));
      }
      other.federate.rti.requestFederationRestore("failed");
      assertEquals("failed", other.next("requestFederationRestoreFailed").argument(0));
   }

   @Test
   void aFederateThatResignsOrIsLostDuringASaveFailsIt() throws Exception {
      for (boolean lost : new boolean[] {false, true}) {
         String federation = stage.fleet();
         Inbox first = new Inbox(stage.join(federation, "first"));
         Inbox second = new Inbox(stage.join(federation, "second"));
         Federate leaving = stage.join(federation, "leaving");
         first.federate.rti.requestFederationSave("left");
         first.next("initiateFederateSave");
         second.next("initiateFederateSave");
         assertEquals("left", leaving.await("initiateFederateSave").argument(0));
         if (lost) {
            // The RTI sees the connection end without a resignation, as it sees a federate that is lost.
            leaving.rti.close();
         } else {
            leaving.rti.resignFederationExecution(ResignAction.NO_ACTION);
         }
         assertEquals(saveStatuses("first", SaveStatus.FEDERATE_INSTRUCTED_TO_SAVE, "second",
            SaveStatus.FEDERATE_INSTRUCTED_TO_SAVE), saveStatus(first));
         for (Inbox inbox : Arrays.asList(first, second)) {
            inbox.federate.rti.federateSaveBegun();
            inbox.federate.rti.federateSaveComplete();
         }
         SaveFailureReason expected = lost
            ? SaveFailureReason.RTI_DETECTED_FAILURE_DURING_SAVE
            : SaveFailureReason.FEDERATE_RESIGNED_DURING_SAVE;
         for (Inbox inbox : Arrays.asList(first, second)) {
            assertSame(expected, inbox.next("federationNotSaved").argument(0), "lost: " + lost);
         }
      }
   }

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void aSaveWithATimestampIsInitiatedWithItAndRestoresTheLogicalTimes(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Inbox regulating = new Inbox(stage.join(federation, "regulating"));
      Inbox plain = new Inbox(stage.join(federation, "plain"));
      RTIambassador one = regulating.federate.rti;
      RTIambassador two = plain.federate.rti;
      // Nobody is time-regulating: no federate can use a timestamp.
      assertThrows(FederateUnableToUseTime.class, () -> one.requestFederationSave("timed", axis.time(5)));
      one.enableTimeRegulation(axis.interval(1));
      assertEquals(axis.time(0), regulating.next("timeRegulationEnabled").argument(0));

      // A logical time of the other representation is no logical time of this federation execution.
      assertThrows(InvalidLogicalTime.class, () -> one.requestFederationSave("timed", axis.other().time(5)));
      assertThrows(InvalidLogicalTime.class, () -> two.requestFederationSave("timed", null));
      // The time-regulating federate could not send a message with this timestamp; the other federate has
      // a GALT of 1, and the timestamp has to be beyond it (4.19).
      assertThrows(LogicalTimeAlreadyPassed.class, () -> one.requestFederationSave("timed", axis.time(0)));
      assertThrows(LogicalTimeAlreadyPassed.class, () -> two.requestFederationSave("timed", axis.time(1)));
      assertEquals(Collections.emptyList(), regulating.names());
      assertEquals(Collections.emptyList(), plain.names());

      // Nobody is time-constrained: every federate is instructed at once, with the timestamp (4.20).
      two.requestFederationSave("timed", axis.time(3));
      for (Inbox inbox : Arrays.asList(regulating, plain)) {
         Recorder.Event initiated = inbox.next("initiateFederateSave");
         assertEquals(2, initiated.arguments.length);
         assertEquals("timed", initiated.argument(0));
         assertEquals(axis.time(3), initiated.argument(1));
      }
      assertThrows(SaveInProgress.class, () -> one.requestFederationSave("another", axis.time(9)));
      for (Inbox inbox : Arrays.asList(regulating, plain)) {
         inbox.federate.rti.federateSaveBegun();
         inbox.federate.rti.federateSaveComplete();
      }
      regulating.next("federationSaved");
      plain.next("federationSaved");

      // The logical time and the lookahead of the save come back with its restore.
      one.timeAdvanceRequest(axis.time(8));
      assertEquals(axis.time(8), regulating.next("timeAdvanceGrant").argument(0));
      one.modifyLookahead(axis.interval(4));
      assertEquals(axis.time(8), one.queryLogicalTime());
      beginRestore("timed", plain, regulating);
      one.federateRestoreComplete();
      two.federateRestoreComplete();
      regulating.next("federationRestored");
      plain.next("federationRestored");
      assertEquals(axis.time(0), one.queryLogicalTime());
      assertEquals(axis.interval(1), one.queryLookahead());
      assertEquals(axis.time(1), two.queryGALT().time);
   }

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void aSaveWithATimestampWaitsForTheTimeConstrainedFederates(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Inbox regulating = new Inbox(stage.join(federation, "regulating"));
      Inbox constrained = new Inbox(stage.join(federation, "constrained"));
      RTIambassador one = regulating.federate.rti;
      RTIambassador two = constrained.federate.rti;
      one.enableTimeRegulation(axis.interval(1));
      regulating.next("timeRegulationEnabled");
      two.enableTimeConstrained();
      constrained.next("timeConstrainedEnabled");

      // A time-constrained federate is instructed when it reaches the timestamp: until then the request is
      // outstanding, and a new request replaces it (4.19).
      one.requestFederationSave("replaced", axis.time(3));
      two.requestFederationSave("scheduled", axis.time(4));
      assertEquals(Collections.emptyList(), regulating.names());
      assertEquals(Collections.emptyList(), constrained.names());
      assertEquals(saveStatuses("constrained", SaveStatus.NO_SAVE_IN_PROGRESS, "regulating",
         SaveStatus.NO_SAVE_IN_PROGRESS), saveStatus(regulating));
      two.timeAdvanceRequest(axis.time(4));
      assertEquals(Collections.emptyList(), constrained.names());
      one.timeAdvanceRequest(axis.time(4));
      assertEquals(axis.time(4), regulating.next("timeAdvanceGrant").argument(0));
      for (Inbox inbox : Arrays.asList(regulating, constrained)) {
         Recorder.Event initiated = inbox.next("initiateFederateSave");
         assertEquals("scheduled", initiated.argument(0));
         assertEquals(axis.time(4), initiated.argument(1));
         inbox.federate.rti.federateSaveBegun();
         inbox.federate.rti.federateSaveComplete();
      }
      regulating.next("federationSaved");
      constrained.next("federationSaved");
      // The advance of the time-constrained federate, which the save interrupted, is granted after it.
      assertEquals(axis.time(4), constrained.next("timeAdvanceGrant").argument(0));
      assertEquals(Collections.emptyList(), regulating.names());
   }

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void aSaveTimeBehindAFederateThatBecameTimeConstrainedCannotBeHonoured(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Inbox regulating = new Inbox(stage.join(federation, "regulating"));
      Inbox ahead = new Inbox(stage.join(federation, "ahead"));
      Inbox constrained = new Inbox(stage.join(federation, "constrained"));
      regulating.federate.rti.enableTimeRegulation(axis.interval(1));
      regulating.next("timeRegulationEnabled");
      constrained.federate.rti.enableTimeConstrained();
      constrained.next("timeConstrainedEnabled");
      // A federate that uses no time management is granted at once: it is at 50.
      ahead.federate.rti.timeAdvanceRequest(axis.time(50));
      assertEquals(axis.time(50), ahead.next("timeAdvanceGrant").argument(0));
      // The save at 10 waits for the only time-constrained federate to get there.
      regulating.federate.rti.requestFederationSave("late", axis.time(10));
      // The federate at 50 asks to be time-constrained; it is when the regulating one is beyond it.
      ahead.federate.rti.enableTimeConstrained();
      assertEquals(Collections.emptyList(), ahead.names());
      regulating.federate.rti.timeAdvanceRequest(axis.time(100));
      assertEquals(axis.time(50), ahead.next("timeConstrainedEnabled").argument(0));
      // It is time-constrained at 50 and can never save at 10: the federate that asked is told (4.23).
      assertEquals(axis.time(100), regulating.next("timeAdvanceGrant").argument(0));
      Recorder.Event notSaved = regulating.next("federationNotSaved");
      assertSame(SaveFailureReason.SAVE_TIME_CANNOT_BE_HONORED, notSaved.argument(0));
      assertEquals(Collections.emptyList(), constrained.names(), "nobody was instructed to save");
      assertEquals(Collections.emptyList(), ahead.names());
      // A save can be requested again.
      regulating.federate.rti.requestFederationSave("later", axis.time(200));
   }

   // ---- 4.27 to 4.35: federation restore ----

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void otherFederatesOfTheSavedTypesTakeOverTheSavedFederates(CallbackModel model) throws Exception {
      String federation = stage.fleet();
      Federate pilot = stage.join(federation, "pilot", "aircraft", model);
      Federate tower = stage.join(federation, "tower", "ground", model);
      Fleet fleet = new Fleet(pilot.rti);
      pilot.rti.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
      pilot.rti.reserveObjectInstanceName("kept");
      pilot.await("objectInstanceNameReservationSucceeded");
      ObjectInstanceHandle kept = pilot.rti.registerObjectInstance(fleet.vehicle, "kept");
      pilot.rti.requestFederationSave("crew");
      for (Federate federate : Arrays.asList(pilot, tower)) {
         federate.await("initiateFederateSave");
         federate.rti.federateSaveBegun();
         federate.rti.federateSaveComplete();
      }
      pilot.await("federationSaved");
      tower.await("federationSaved");
      pilot.rti.resignFederationExecution(ResignAction.DELETE_OBJECTS);
      tower.rti.resignFederationExecution(ResignAction.NO_ACTION);

      // The federates that are joined must be those of the save, in number and type (4.27): one is missing.
      Federate ground = stage.join(federation, "replacement", "ground", model);
      Inbox toGround = new Inbox(ground);
      ground.rti.requestFederationRestore("crew");
      assertEquals("crew", toGround.next("requestFederationRestoreFailed").argument(0));
      // Two federates of the same type are not the saved census either.
      Federate wrong = stage.join(federation, "wrong", "ground", model);
      ground.rti.requestFederationRestore("crew");
      assertEquals("crew", toGround.next("requestFederationRestoreFailed").argument(0));
      wrong.rti.resignFederationExecution(ResignAction.NO_ACTION);
      // Without a restore: every joined federate, without a handle for after the restore (4.35).
      Map<FederateHandle, FederateRestoreStatus> idle = restoreStatus(toGround);
      assertEquals(Collections.singleton(ground.handle), idle.keySet());
      assertSame(RestoreStatus.NO_RESTORE_IN_PROGRESS, idle.get(ground.handle).status);
      assertNull(idle.get(ground.handle).postRestoreHandle);

      Federate air = stage.join(federation, "newcomer", "aircraft", model);
      assertNotEquals(pilot.handle, air.handle);
      air.rti.requestFederationRestore("crew");
      assertEquals("crew", air.await("requestFederationRestoreSucceeded").argument(0));
      // Each federate takes over the saved federate of its type: its name and its handle (4.30).
      Recorder.Event asAir = air.await("initiateFederateRestore");
      assertEquals("crew", asAir.argument(0));
      assertEquals("pilot", asAir.argument(1));
      assertEquals(pilot.handle, asAir.argument(2));
      Recorder.Event asGround = ground.await("initiateFederateRestore");
      assertEquals("tower", asGround.argument(1));
      assertEquals(tower.handle, asGround.argument(2));
      assertEquals(1, air.named("federationRestoreBegun").size());
      assertEquals(1, ground.named("federationRestoreBegun").size());

      air.rti.queryFederationRestoreStatus();
      FederateRestoreStatus[] restoring = air.await("federationRestoreStatusResponse").argument(0);
      Map<FederateHandle, FederateRestoreStatus> byHandle = new LinkedHashMap<>();
      for (FederateRestoreStatus entry : restoring) {
         byHandle.put(entry.preRestoreHandle, entry);
      }
      assertEquals(new HashSet<>(Arrays.asList(air.handle, ground.handle)), byHandle.keySet());
      assertEquals(pilot.handle, byHandle.get(air.handle).postRestoreHandle);
      assertEquals(tower.handle, byHandle.get(ground.handle).postRestoreHandle);
      assertSame(RestoreStatus.FEDERATE_RESTORING, byHandle.get(air.handle).status);
      assertSame(RestoreStatus.FEDERATE_RESTORING, byHandle.get(ground.handle).status);

      air.rti.federateRestoreComplete();
      assertThrows(RestoreNotRequested.class, air.rti::federateRestoreComplete);
      assertThrows(RestoreNotRequested.class, air.rti::federateRestoreNotComplete);
      ground.rti.queryFederationRestoreStatus();
      FederateRestoreStatus[] waiting = toGround.skipTo("federationRestoreStatusResponse").argument(0);
      assertEquals(2, waiting.length);
      for (FederateRestoreStatus entry : waiting) {
         assertSame(entry.preRestoreHandle.equals(air.handle)
            ? RestoreStatus.FEDERATE_WAITING_FOR_FEDERATION_TO_RESTORE
            : RestoreStatus.FEDERATE_RESTORING, entry.status);
      }
      assertTrue(air.named("federationRestored").isEmpty(), "restored when every federate has reported");
      ground.rti.federateRestoreComplete();
      air.await("federationRestored");
      ground.await("federationRestored");

      // The newcomer is the saved pilot now: by name, by handle, and it owns what the pilot owned.
      assertEquals("pilot", ground.rti.getFederateName(pilot.handle));
      assertEquals(pilot.handle, air.rti.getFederateHandle("pilot"));
      assertEquals(tower.handle, air.rti.getFederateHandle("tower"));
      assertThrows(NameNotFound.class, () -> air.rti.getFederateHandle("newcomer"));
      assertEquals("kept", air.rti.getObjectInstanceName(kept));
      assertTrue(air.rti.isAttributeOwnedByFederate(kept, fleet.name));
   }

   @Test
   void oneFederateThatFailsToRestoreFailsTheRestoreOfTheFederation() throws Exception {
      String federation = stage.fleet();
      Inbox failing = new Inbox(stage.join(federation, "failing"));
      Inbox other = new Inbox(stage.join(federation, "other"));
      save("kept", failing, other);
      assertThrows(RestoreNotRequested.class, failing.federate.rti::federateRestoreNotComplete);
      beginRestore("kept", failing, other);
      failing.federate.rti.federateRestoreNotComplete();
      assertThrows(RestoreNotRequested.class, failing.federate.rti::federateRestoreNotComplete);
      assertThrows(RestoreNotRequested.class, failing.federate.rti::federateRestoreComplete);
      assertEquals(Collections.emptyList(), failing.names());
      other.federate.rti.federateRestoreComplete();
      for (Inbox inbox : Arrays.asList(failing, other)) {
         Recorder.Event notRestored = inbox.next("federationNotRestored");
         assertSame(RestoreFailureReason.FEDERATE_REPORTED_FAILURE_DURING_RESTORE, notRestored.argument(0));
      }
      // The restore is over and the save is still there: a new restore is accepted.
      beginRestore("kept", other, failing);
      failing.federate.rti.federateRestoreComplete();
      other.federate.rti.federateRestoreComplete();
      failing.next("federationRestored");
      other.next("federationRestored");
   }

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void anAbortedRestoreEndsForEveryFederate(CallbackModel model) throws Exception {
      String federation = stage.fleet();
      Federate first = stage.join(federation, "first", model);
      Federate second = stage.join(federation, "second", model);
      assertThrows(RestoreNotInProgress.class, first.rti::abortFederationRestore);
      first.rti.requestFederationSave("to abort");
      for (Federate federate : Arrays.asList(first, second)) {
         federate.await("initiateFederateSave");
         federate.rti.federateSaveBegun();
         federate.rti.federateSaveComplete();
      }
      first.await("federationSaved");
      second.await("federationSaved");
      assertThrows(RestoreNotInProgress.class, first.rti::abortFederationRestore);

      first.rti.requestFederationRestore("to abort");
      first.await("initiateFederateRestore");
      second.await("initiateFederateRestore");
      first.rti.federateRestoreComplete();
      second.rti.abortFederationRestore();
      for (Federate federate : Arrays.asList(first, second)) {
         assertSame(RestoreFailureReason.RESTORE_ABORTED, federate.await("federationNotRestored").argument(0));
      }
      assertThrows(RestoreNotInProgress.class, second.rti::abortFederationRestore);
      assertThrows(RestoreNotRequested.class, second.rti::federateRestoreComplete);
      second.rti.queryFederationRestoreStatus();
      FederateRestoreStatus[] idle = second.await("federationRestoreStatusResponse").argument(0);
      assertEquals(2, idle.length);
      for (FederateRestoreStatus entry : idle) {
         assertSame(RestoreStatus.NO_RESTORE_IN_PROGRESS, entry.status);
         assertNull(entry.postRestoreHandle);
      }
   }

   @Test
   void aFederateThatResignsOrIsLostDuringARestoreFailsIt() throws Exception {
      for (boolean lost : new boolean[] {false, true}) {
         String federation = stage.fleet();
         Inbox staying = new Inbox(stage.join(federation, "staying"));
         Inbox leaving = new Inbox(stage.join(federation, "leaving"));
         save("left", staying, leaving);
         beginRestore("left", staying, leaving);
         staying.federate.rti.federateRestoreComplete();
         assertEquals(Collections.emptyList(), staying.names());
         if (lost) {
            leaving.federate.rti.close();
         } else {
            leaving.federate.rti.resignFederationExecution(ResignAction.NO_ACTION);
         }
         RestoreFailureReason expected = lost
            ? RestoreFailureReason.RTI_DETECTED_FAILURE_DURING_RESTORE
            : RestoreFailureReason.FEDERATE_RESIGNED_DURING_RESTORE;
         assertSame(expected, staying.next("federationNotRestored").argument(0), "lost: " + lost);
      }
   }

   // ---- The services of the clause during a save and during a restore ----

   @Test
   void aSaveAndARestoreRefuseTheOtherServicesOfTheClause() throws Exception {
      String federation = stage.fleet();
      Inbox first = new Inbox(stage.join(federation, "first"));
      Inbox second = new Inbox(stage.join(federation, "second"));
      Federate outsider = stage.connect(CallbackModel.HLA_EVOKED);
      RTIambassador rti = first.federate.rti;
      FederateHandleSet both = federates(rti, first.federate.handle, second.federate.handle);
      rti.registerFederationSynchronizationPoint("Pending", new byte[0]);
      first.skipTo("announceSynchronizationPoint");
      second.next("announceSynchronizationPoint");
      save("refusals", first, second);
      String[] harbour = {Foms.path("Harbour.xml").toString()};
      List<Executable> joins = Arrays.asList(
         () -> outsider.rti.joinFederationExecution("test", federation),
         () -> outsider.rti.joinFederationExecution("outsider", "test", federation),
         () -> outsider.rti.joinFederationExecution("test", federation, harbour),
         () -> outsider.rti.joinFederationExecution("outsider", "test", federation, harbour));

      // From Initiate Federate Save to Federation Saved.
      rti.requestFederationSave("in progress");
      first.next("initiateFederateSave");
      second.next("initiateFederateSave");
      List<Executable> refusedBySave = new ArrayList<>(Arrays.asList(
         () -> rti.registerFederationSynchronizationPoint("During", new byte[0]),
         () -> rti.registerFederationSynchronizationPoint("During", new byte[0], both),
         () -> rti.synchronizationPointAchieved("Pending"),
         () -> rti.synchronizationPointAchieved("Pending", false),
         () -> rti.requestFederationSave("another"),
         () -> rti.requestFederationSave("another", TimeAxis.FLOAT64.time(5)),
         () -> rti.requestFederationRestore("refusals"),
         rti::federateRestoreComplete,
         rti::federateRestoreNotComplete,
         rti::queryFederationRestoreStatus));
      refusedBySave.addAll(joins);
      for (int i = 0; i < refusedBySave.size(); i++) {
         assertThrows(SaveInProgress.class, refusedBySave.get(i), "service " + i);
      }
      assertThrows(RestoreNotInProgress.class, rti::abortFederationRestore);
      rti.abortFederationSave();
      first.next("federationNotSaved");
      second.next("federationNotSaved");
      assertEquals(Collections.emptyList(), first.names(), "the refused services left no trace");

      // From the accepted request to Federation Restored.
      beginRestore("refusals", first, second);
      List<Executable> refusedByRestore = new ArrayList<>(Arrays.asList(
         () -> rti.registerFederationSynchronizationPoint("During", new byte[0]),
         () -> rti.registerFederationSynchronizationPoint("During", new byte[0], both),
         () -> rti.synchronizationPointAchieved("Pending"),
         () -> rti.synchronizationPointAchieved("Pending", false),
         () -> rti.requestFederationSave("another"),
         () -> rti.requestFederationSave("another", TimeAxis.FLOAT64.time(5)),
         () -> rti.requestFederationRestore("refusals"),
         rti::federateSaveBegun,
         rti::federateSaveComplete,
         rti::federateSaveNotComplete,
         rti::queryFederationSaveStatus));
      refusedByRestore.addAll(joins);
      for (int i = 0; i < refusedByRestore.size(); i++) {
         assertThrows(RestoreInProgress.class, refusedByRestore.get(i), "service " + i);
      }
      assertThrows(SaveNotInProgress.class, rti::abortFederationSave);
      rti.abortFederationRestore();
      first.next("federationNotRestored");
      second.next("federationNotRestored");

      // Afterwards everything is accepted again: the pending point is achieved, a federate joins.
      rti.synchronizationPointAchieved("Pending");
      second.federate.rti.synchronizationPointAchieved("Pending");
      assertEquals("Pending", first.next("federationSynchronized").argument(0));
      outsider.handle = outsider.rti.joinFederationExecution("outsider", "test", federation);
      assertEquals("outsider", rti.getFederateName(outsider.handle));
   }

   @Test
   void theServicesOfTheClauseNeedAJoinedFederate() throws Exception {
      String federation = stage.fleet();
      Federate joined = stage.join(federation, "joined");
      Federate outsider = stage.connect(CallbackModel.HLA_EVOKED);
      RTIambassador rti = outsider.rti;
      // The set is made by a joined federate: a federate that is not joined has no factory for it.
      FederateHandleSet set = federates(joined.rti, joined.handle);
      assertThrows(FederateNotExecutionMember.class, rti::getFederateHandleSetFactory);
      List<Executable> services = Arrays.asList(
         () -> rti.registerFederationSynchronizationPoint("Point", new byte[0]),
         () -> rti.registerFederationSynchronizationPoint("Point", new byte[0], set),
         () -> rti.synchronizationPointAchieved("Point"),
         () -> rti.synchronizationPointAchieved("Point", true),
         () -> rti.requestFederationSave("save"),
         () -> rti.requestFederationSave("save", TimeAxis.FLOAT64.time(1)),
         rti::federateSaveBegun,
         rti::federateSaveComplete,
         rti::federateSaveNotComplete,
         rti::abortFederationSave,
         rti::queryFederationSaveStatus,
         () -> rti.requestFederationRestore("save"),
         rti::federateRestoreComplete,
         rti::federateRestoreNotComplete,
         rti::abortFederationRestore,
         rti::queryFederationRestoreStatus);
      for (int i = 0; i < services.size(); i++) {
         assertThrows(FederateNotExecutionMember.class, services.get(i), "service " + i);
      }
      rti.disconnect();
      for (int i = 0; i < services.size(); i++) {
         assertThrows(NotConnected.class, services.get(i), "service " + i);
      }
      assertThrows(NotConnected.class, rti::listFederationExecutions);
      assertThrows(NotConnected.class, () -> rti.listFederationExecutionMembers(federation));
      assertThrows(NotConnected.class, () -> rti.destroyFederationExecution(federation));
   }

   // ---- 4.12: Resign Federation Execution ----

   @Test
   void aResignationNeedsADirectiveForWhatTheFederateOwnsAndAcquires() throws Exception {
      String federation = stage.fleet();
      Federate owner = stage.join(federation, "owner");
      Federate acquirer = stage.join(federation, "acquirer");
      Federate watcher = stage.join(federation, "watcher");
      Fleet fleet = new Fleet(owner.rti);
      Fleet watching = new Fleet(watcher.rti);
      watcher.rti.subscribeObjectClassAttributes(watching.vehicle, watching.attributes(watching.name));
      for (Federate federate : Arrays.asList(owner, acquirer)) {
         Fleet own = new Fleet(federate.rti);
         federate.rti.publishObjectClassAttributes(own.vehicle, own.attributes(own.name));
         federate.rti.subscribeObjectClassAttributes(own.vehicle, own.attributes(own.name));
      }
      ObjectInstanceHandle ofOwner = owner.rti.registerObjectInstance(fleet.vehicle);
      ObjectInstanceHandle ofAcquirer = acquirer.rti.registerObjectInstance(fleet.vehicle);
      assertEquals(ofOwner, acquirer.await("discoverObjectInstance").argument(0));
      acquirer.rti.attributeOwnershipAcquisition(ofOwner, new Fleet(acquirer.rti).attributes(fleet.name),
         Fleet.bytes("wanted"));
      assertEquals(ofOwner, owner.await("requestAttributeOwnershipRelease").argument(0));

      // The acquirer owns the attributes of its instance and has an acquisition pending.
      assertThrows(InvalidResignAction.class, () -> acquirer.rti.resignFederationExecution(null));
      for (ResignAction keepsAttributes : Arrays.asList(ResignAction.NO_ACTION,
         ResignAction.CANCEL_PENDING_OWNERSHIP_ACQUISITIONS)) {
         assertThrows(FederateOwnsAttributes.class, () -> acquirer.rti.resignFederationExecution(keepsAttributes),
            keepsAttributes.toString());
      }
      for (ResignAction keepsAcquisitions : Arrays.asList(ResignAction.UNCONDITIONALLY_DIVEST_ATTRIBUTES,
         ResignAction.DELETE_OBJECTS, ResignAction.DELETE_OBJECTS_THEN_DIVEST)) {
         assertThrows(OwnershipAcquisitionPending.class,
            () -> acquirer.rti.resignFederationExecution(keepsAcquisitions), keepsAcquisitions.toString());
      }
      assertThrows(FederateOwnsAttributes.class, () -> owner.rti.resignFederationExecution(ResignAction.NO_ACTION));
      // The refused resignations had no effect: the three federates are joined.
      watcher.rti.listFederationExecutionMembers(federation);
      assertEquals(3, watcher.await("reportFederationExecutionMembers")
         .<Set<FederationExecutionMemberInformation>>argument(1).size());

      // The owner divests what it owns: the attribute goes to the federate that is acquiring it.
      owner.rti.resignFederationExecution(ResignAction.UNCONDITIONALLY_DIVEST_ATTRIBUTES);
      Recorder.Event acquired = acquirer.await("attributeOwnershipAcquisitionNotification");
      assertEquals(ofOwner, acquired.argument(0));
      assertEquals(Collections.singleton(fleet.name), acquired.argument(1));
      assertTrue(acquirer.rti.isAttributeOwnedByFederate(ofOwner, fleet.name));
      assertTrue(watcher.named("removeObjectInstance").isEmpty(), "a divested instance stays");

      // The last directive has no precondition: the acquirer deletes the instance it may delete and divests
      // the attribute of the other one, whose privilege to delete it does not hold.
      acquirer.rti.resignFederationExecution(ResignAction.CANCEL_THEN_DELETE_THEN_DIVEST);
      assertEquals(ofAcquirer, watcher.await("removeObjectInstance").argument(0));
      assertEquals(1, watcher.named("removeObjectInstance").size());
      watcher.rti.queryAttributeOwnership(ofOwner, watching.attributes(watching.name));
      Recorder.Event unowned = watcher.await("attributeIsNotOwned");
      assertEquals(ofOwner, unowned.argument(0));
      assertEquals(Collections.singleton(watching.name), unowned.argument(1));
      assertThrows(FederateNotExecutionMember.class,
         () -> acquirer.rti.resignFederationExecution(ResignAction.NO_ACTION));
   }

   // ---- 4.7 to 4.10: the listings ----

   @Test
   void executionsAreListedWithTheirLogicalTimeAndMembersWithTheirType() throws Exception {
      String floating = stage.federation("HLAfloat64Time", Foms.fleet());
      String counting = stage.federation("HLAinteger64Time", Foms.fleet());
      Federate pilot = stage.join(floating, "pilot", "aircraft", CallbackModel.HLA_EVOKED);
      Federate tower = stage.join(floating, "tower", "ground", CallbackModel.HLA_IMMEDIATE);
      Federate clock = stage.join(counting, "clock", "ground", CallbackModel.HLA_EVOKED);
      Inbox toPilot = new Inbox(pilot);

      pilot.rti.listFederationExecutions();
      Recorder.Event listed = toPilot.next("reportFederationExecutions");
      Set<FederationExecutionInformation> executions = listed.argument(0);
      assertEquals(new HashSet<>(Arrays.asList(new FederationExecutionInformation(floating, "HLAfloat64Time"),
         new FederationExecutionInformation(counting, "HLAinteger64Time"))), executions);

      // A federate lists the members of a federation execution it is not joined to.
      clock.rti.listFederationExecutionMembers(floating);
      Recorder.Event members = clock.await("reportFederationExecutionMembers");
      assertEquals(floating, members.argument(0));
      assertEquals(new HashSet<>(Arrays.asList(new FederationExecutionMemberInformation("pilot", "aircraft"),
         new FederationExecutionMemberInformation("tower", "ground"))),
         members.<Set<FederationExecutionMemberInformation>>argument(1));
      pilot.rti.listFederationExecutionMembers(counting);
      members = toPilot.next("reportFederationExecutionMembers");
      assertEquals(counting, members.argument(0));
      assertEquals(Collections.singleton(new FederationExecutionMemberInformation("clock", "ground")),
         members.<Set<FederationExecutionMemberInformation>>argument(1));
      // Names are case sensitive: no federation execution has this one.
      pilot.rti.listFederationExecutionMembers(floating.toLowerCase(Locale.ROOT));
      assertEquals(floating.toLowerCase(Locale.ROOT),
         toPilot.next("reportFederationExecutionDoesNotExist").argument(0));
      // The reports went to the federates that asked, and to nobody else.
      assertEquals(Collections.emptyList(), toPilot.names());
      assertTrue(tower.named("reportFederationExecutions").isEmpty());
      assertTrue(clock.named("reportFederationExecutions").isEmpty());

      // A federation execution that was destroyed is not listed any more.
      clock.rti.resignFederationExecution(ResignAction.NO_ACTION);
      clock.rti.destroyFederationExecution(counting);
      clock.rti.listFederationExecutions();
      Set<FederationExecutionInformation> remaining = clock.await("reportFederationExecutions").argument(0);
      assertEquals(Collections.singleton(new FederationExecutionInformation(floating, "HLAfloat64Time")),
         remaining);
   }

   // ---- 4.5: a MIM of the federate ----

   /** The MIM of a federation execution, as the RTI reports it to a federate that asks through the MOM. */
   private String mimOf(String federation) throws Exception {
      Federate asker = stage.join(federation, "mim-reader-" + Stage.uniqueName());
      RTIambassador rti = asker.rti;
      InteractionClassHandle request =
         rti.getInteractionClassHandle("HLAmanager.HLAfederation.HLArequest.HLArequestMIMdata");
      InteractionClassHandle report =
         rti.getInteractionClassHandle("HLAmanager.HLAfederation.HLAreport.HLAreportMIMdata");
      ParameterHandle data = rti.getParameterHandle(report, "HLAMIMdata");
      rti.publishInteractionClass(request);
      rti.subscribeInteractionClass(report);
      rti.sendInteraction(request, rti.getParameterHandleValueMapFactory().create(0), new byte[0]);
      Recorder.Event received = asker.await("receiveInteraction");
      assertEquals(report, received.argument(0));
      HLAunicodeString text =
         RtiFactoryFactory.getRtiFactory("MicroRTI").getEncoderFactory().createHLAunicodeString();
      text.decode(received.<ParameterHandleValueMap>argument(1).get(data));
      rti.resignFederationExecution(ResignAction.NO_ACTION);
      return text.getValue();
   }

   @Test
   void aFederationExecutionIsCreatedWithAMimOfTheFederate(@TempDir Path directory) throws Exception {
      String standard = stage.fleet();
      String standardMim = mimOf(standard);
      assertTrue(standardMim.contains("<name>HLAmanager</name>"), "the MIM defines the MOM");
      // A MIM of our own: everything of the standard MIM and one object class more, next to the MOM's.
      int manager = standardMim.indexOf("<name>HLAmanager</name>");
      int at = standardMim.lastIndexOf("<objectClass>", manager);
      String extra = "<objectClass><name>OurMimOnly</name><sharing>Neither</sharing></objectClass>\n";
      Path ourMim = write(directory, "OurMIM.xml", standardMim.substring(0, at) + extra + standardMim.substring(at));
      String[] fleet = {Foms.fleet()};

      Federate creator = stage.connect(CallbackModel.HLA_EVOKED);
      RTIambassador rti = creator.rti;
      String withMim = Stage.uniqueName();
      rti.createFederationExecutionWithMIM(withMim, fleet, ourMim.toString());
      String withMimAndTime = Stage.uniqueName();
      rti.createFederationExecutionWithMIM(withMimAndTime, fleet, ourMim.toUri().toString(), "HLAinteger64Time");

      Federate member = stage.join(withMim, "member");
      // The class of the MIM, the MOM classes of the MIM and the classes of the FOM module are all there.
      assertEquals("HLAobjectRoot.OurMimOnly",
         member.rti.getObjectClassName(member.rti.getObjectClassHandle("OurMimOnly")));
      member.rti.getObjectClassHandle("HLAmanager.HLAfederate");
      member.rti.getObjectClassHandle("Vehicle.Truck");
      assertEquals("HLAfloat64Time", member.rti.getTimeFactory().getName());
      // The RTI reports the MIM it was given, and the standard MIM where none was given.
      assertTrue(mimOf(withMim).contains("OurMimOnly"));
      assertFalse(standardMim.contains("OurMimOnly"));
      Federate witness = stage.join(standard, "witness");
      assertThrows(NameNotFound.class, () -> witness.rti.getObjectClassHandle("OurMimOnly"));
      Federate counted = stage.join(withMimAndTime, "counted");
      counted.rti.getObjectClassHandle("OurMimOnly");
      assertEquals("HLAinteger64Time", counted.rti.getTimeFactory().getName());

      // The designator of the standard MIM is reserved (4.5): a MIM of the federate cannot have it.
      Path reserved = write(directory, "HLAstandardMIM", standardMim);
      assertThrows(DesignatorIsHLAstandardMIM.class,
         () -> rti.createFederationExecutionWithMIM("Reserved", fleet, reserved.toString()));
      assertThrows(DesignatorIsHLAstandardMIM.class,
         () -> rti.createFederationExecutionWithMIM("Reserved", fleet, reserved.toString(), "HLAinteger64Time"));
      // A FOM module is no MIM: it lacks what the standard MIM defines.
      assertThrows(InvalidMIM.class, () -> rti.createFederationExecutionWithMIM("NoMim", fleet, Foms.fleet()));
      assertThrows(InvalidMIM.class,
         () -> rti.createFederationExecutionWithMIM("NoMim", fleet, Foms.fleet(), "HLAfloat64Time"));
      Path broken = write(directory, "Broken.xml", "<objectModel");
      assertThrows(ErrorReadingMIM.class,
         () -> rti.createFederationExecutionWithMIM("Broken", fleet, broken.toString()));
      // The MIM is judged before the FOM modules.
      assertThrows(ErrorReadingMIM.class,
         () -> rti.createFederationExecutionWithMIM("Broken", new String[] {broken.toString()}, broken.toString()));
      assertThrows(ErrorReadingFOM.class,
         () -> rti.createFederationExecutionWithMIM("Broken", new String[] {broken.toString()}, ourMim.toString()));
      // A logical time implementation the RTI does not have, for the variants with a set of modules.
      assertThrows(CouldNotCreateLogicalTimeFactory.class,
         () -> rti.createFederationExecutionWithMIM("NoTime", fleet, ourMim.toString(), "NoSuchTime"));
      assertThrows(CouldNotCreateLogicalTimeFactory.class,
         () -> rti.createFederationExecution("NoTime", fleet, "NoSuchTime"));
      // None of the refused invocations created anything.
      rti.listFederationExecutions();
      Set<FederationExecutionInformation> executions = creator.await("reportFederationExecutions").argument(0);
      assertEquals(new HashSet<>(Arrays.asList(standard, withMim, withMimAndTime)),
         executions.stream().map(execution -> execution.federationExecutionName).collect(Collectors.toSet()));
   }

   // ---- 4.5, 4.11: FOM modules ----

   @Test
   void modulesGivenToJoinExtendTheFomOfEveryMember(@TempDir Path directory) throws Exception {
      String federation = stage.fleet();
      Federate first = stage.join(federation, "first");
      String harbour = Foms.path("Harbour.xml").toString();
      assertThrows(NameNotFound.class, () -> first.rti.getObjectClassHandle("Vessel"));

      // The attribute Name of Vehicle with another data type and another order type than in the test FOM.
      Path conflict = write(directory, "Conflict.xml",
         "<objectModel xmlns=\"http://standards.ieee.org/IEEE1516-2025\"><objects><objectClass>"
            + "<name>HLAobjectRoot</name><objectClass><name>Vehicle</name><sharing>PublishSubscribe</sharing>"
            + "<attribute><name>Name</name><dataType>HLAinteger32BE</dataType>"
            + "<transportation>HLAbestEffort</transportation><order>TimeStamp</order></attribute>"
            + "</objectClass></objectClass></objects></objectModel>");
      Path invalid = write(directory, "Invalid.xml", "<notAnObjectModel/>");
      Path unreadable = write(directory, "Unreadable.xml", "<objectModel");
      Federate refused = stage.connect(CallbackModel.HLA_EVOKED);
      assertThrows(InconsistentFOM.class,
         () -> refused.rti.joinFederationExecution("test", federation, new String[] {harbour, conflict.toString()}));
      assertThrows(InconsistentFOM.class, () -> refused.rti.joinFederationExecution("refused", "test", federation,
         new String[] {conflict.toString()}));
      assertThrows(InvalidFOM.class,
         () -> refused.rti.joinFederationExecution("test", federation, new String[] {harbour, invalid.toString()}));
      assertThrows(InvalidFOM.class, () -> refused.rti.joinFederationExecution("refused", "test", federation,
         new String[] {invalid.toString()}));
      assertThrows(ErrorReadingFOM.class,
         () -> refused.rti.joinFederationExecution("test", federation, new String[] {unreadable.toString()}));
      assertThrows(ErrorReadingFOM.class, () -> refused.rti.joinFederationExecution("refused", "test", federation,
         new String[] {harbour, unreadable.toString()}));
      // A refused join has no effect: nobody joined, and the valid module of the refused set was not added.
      assertThrows(FederateNotExecutionMember.class, () -> refused.rti.getObjectClassHandle("Vehicle"));
      assertThrows(NameNotFound.class, () -> first.rti.getObjectClassHandle("Vessel"));
      refused.rti.listFederationExecutionMembers(federation);
      assertEquals(Collections.singleton(new FederationExecutionMemberInformation("first", "test")),
         refused.await("reportFederationExecutionMembers").<Set<FederationExecutionMemberInformation>>argument(1));

      // The same modules are refused by Create Federation Execution.
      assertThrows(InconsistentFOM.class, () -> refused.rti.createFederationExecution("Refused",
         new String[] {Foms.fleet(), conflict.toString()}));
      assertThrows(InconsistentFOM.class, () -> refused.rti.createFederationExecution("Refused",
         new String[] {Foms.fleet(), conflict.toString()}, "HLAinteger64Time"));
      assertThrows(InvalidFOM.class, () -> refused.rti.createFederationExecution("Refused", invalid.toString()));
      assertThrows(InvalidFOM.class,
         () -> refused.rti.createFederationExecution("Refused", invalid.toString(), "HLAinteger64Time"));
      assertThrows(FederationExecutionDoesNotExist.class,
         () -> refused.rti.destroyFederationExecution("Refused"));

      // A federate joins with the module: its classes exist for it and for the federate that was there.
      Federate second = stage.connect(CallbackModel.HLA_EVOKED);
      second.handle = second.rti.joinFederationExecution("test", federation, new String[] {harbour});
      assertEquals("HLAobjectRoot.Vessel", second.rti.getObjectClassName(second.rti.getObjectClassHandle("Vessel")));
      assertEquals(second.rti.getObjectClassHandle("Vessel"), first.rti.getObjectClassHandle("Vessel"));
      InteractionClassHandle dock = first.rti.getInteractionClassHandle("Dock");
      assertEquals("Berth", first.rti.getParameterName(dock, first.rti.getParameterHandle(dock, "Berth")));
      first.rti.getObjectClassHandle("Vehicle.Truck");
      // The federate has a name the RTI gave it, and the federates use the new classes together.
      String given = first.rti.getFederateName(second.handle);
      assertFalse(given.isEmpty());
      assertNotEquals("first", given);
      second.rti.publishInteractionClass(dock);
      first.rti.subscribeInteractionClass(dock);
      ParameterHandleValueMap berth = second.rti.getParameterHandleValueMapFactory().create(1);
      berth.put(second.rti.getParameterHandle(dock, "Berth"), new byte[] {0, 0, 0, 7});
      second.rti.sendInteraction(dock, berth, Fleet.bytes("moored"));
      Recorder.Event received = first.await("receiveInteraction");
      assertEquals(dock, received.argument(0));
      assertEquals("moored", Fleet.text(received.argument(2)));

      // A module that is in the FOM already is accepted again, with a name for the federate.
      Federate third = stage.connect(CallbackModel.HLA_IMMEDIATE);
      third.handle = third.rti.joinFederationExecution("third", "test", federation,
         new String[] {harbour, Foms.fleet()});
      assertEquals(third.handle, first.rti.getFederateHandle("third"));
      third.rti.getObjectClassHandle("Vessel");
   }
}
