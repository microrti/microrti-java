package org.microrti;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.AttributeHandle;
import hla.rti1516_2025.AttributeHandleSet;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.MessageRetractionHandle;
import hla.rti1516_2025.MessageRetractionReturn;
import hla.rti1516_2025.ObjectClassHandle;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.OrderType;
import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.RegionHandleSet;
import hla.rti1516_2025.TimeQueryReturn;
import hla.rti1516_2025.exceptions.AsynchronousDeliveryAlreadyDisabled;
import hla.rti1516_2025.exceptions.AsynchronousDeliveryAlreadyEnabled;
import hla.rti1516_2025.exceptions.AttributeNotDefined;
import hla.rti1516_2025.exceptions.AttributeNotOwned;
import hla.rti1516_2025.exceptions.FederateNotExecutionMember;
import hla.rti1516_2025.exceptions.FederateUnableToUseTime;
import hla.rti1516_2025.exceptions.InTimeAdvancingState;
import hla.rti1516_2025.exceptions.InteractionClassNotDefined;
import hla.rti1516_2025.exceptions.InteractionClassNotPublished;
import hla.rti1516_2025.exceptions.InvalidLogicalTime;
import hla.rti1516_2025.exceptions.InvalidLookahead;
import hla.rti1516_2025.exceptions.InvalidMessageRetractionHandle;
import hla.rti1516_2025.exceptions.LogicalTimeAlreadyPassed;
import hla.rti1516_2025.exceptions.MessageCanNoLongerBeRetracted;
import hla.rti1516_2025.exceptions.NotConnected;
import hla.rti1516_2025.exceptions.ObjectClassNotDefined;
import hla.rti1516_2025.exceptions.ObjectInstanceNotKnown;
import hla.rti1516_2025.exceptions.RTIexception;
import hla.rti1516_2025.exceptions.RequestForTimeConstrainedPending;
import hla.rti1516_2025.exceptions.RequestForTimeRegulationPending;
import hla.rti1516_2025.exceptions.RestoreInProgress;
import hla.rti1516_2025.exceptions.SaveInProgress;
import hla.rti1516_2025.exceptions.TimeConstrainedAlreadyEnabled;
import hla.rti1516_2025.exceptions.TimeConstrainedIsNotEnabled;
import hla.rti1516_2025.exceptions.TimeRegulationAlreadyEnabled;
import hla.rti1516_2025.exceptions.TimeRegulationIsNotEnabled;
import hla.rti1516_2025.time.LogicalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.microrti.testing.Federate;
import org.microrti.testing.Fleet;
import org.microrti.testing.Foms;
import org.microrti.testing.Inbox;
import org.microrti.testing.Recorder;
import org.microrti.testing.Stage;
import org.microrti.testing.TimeAxis;
import org.microrti.testing.Times;

/**
 * Time management (clause 8 of IEEE Std 1516.1-2025) between federates of one process on an embedded RTI,
 * through the standard API, every scenario with both logical time representations of the standard: time
 * regulation and time constraint, the five requests to advance logical time and their grants, asynchronous
 * delivery, GALT, LITS and the logical time, the lookahead, timestamp-order messages and their retraction,
 * the order types, and the exceptions of these services that a federate can cause.
 *
 * <p>Callbacks are compared as short lines. {@code receive t5 @5 TSO>RO} is an interaction with the tag
 * {@code t5} and the timestamp 5, sent in timestamp order and received in receive order; {@code reflect}
 * and {@code remove} are an update and a deletion, a line without a timestamp is a message sent without
 * one. {@code regulating @0}, {@code constrained @0}, {@code grant @5}, {@code flush @1 olt 3} (logical time
 * and optimistic logical time) and {@code retract} are the callbacks of the clause.
 */
class TimeManagementTest {
   private static final List<String> NOTHING = Collections.emptyList();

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

   /** The five services that request an advance of logical time (8.8 to 8.12). */
   enum Advance {
      TIME_ADVANCE_REQUEST {
         @Override
         void request(RTIambassador rti, LogicalTime<?, ?> time) throws RTIexception {
            rti.timeAdvanceRequest(time);
         }
      },
      TIME_ADVANCE_REQUEST_AVAILABLE {
         @Override
         void request(RTIambassador rti, LogicalTime<?, ?> time) throws RTIexception {
            rti.timeAdvanceRequestAvailable(time);
         }
      },
      NEXT_MESSAGE_REQUEST {
         @Override
         void request(RTIambassador rti, LogicalTime<?, ?> time) throws RTIexception {
            rti.nextMessageRequest(time);
         }
      },
      NEXT_MESSAGE_REQUEST_AVAILABLE {
         @Override
         void request(RTIambassador rti, LogicalTime<?, ?> time) throws RTIexception {
            rti.nextMessageRequestAvailable(time);
         }
      },
      FLUSH_QUEUE_REQUEST {
         @Override
         void request(RTIambassador rti, LogicalTime<?, ?> time) throws RTIexception {
            rti.flushQueueRequest(time);
         }
      };

      abstract void request(RTIambassador rti, LogicalTime<?, ?> time) throws RTIexception;
   }

   static Stream<Arguments> axesAndAdvances() {
      List<Arguments> cases = new ArrayList<>();
      for (TimeAxis axis : TimeAxis.values()) {
         for (Advance advance : Advance.values()) {
            cases.add(Arguments.of(axis, advance));
         }
      }
      return cases.stream();
   }

   static Stream<Arguments> axesAndModels() {
      List<Arguments> cases = new ArrayList<>();
      for (TimeAxis axis : TimeAxis.values()) {
         for (CallbackModel model : CallbackModel.values()) {
            cases.add(Arguments.of(axis, model));
         }
      }
      return cases.stream();
   }

   /** One joined federate of a scenario: its RTI ambassador, the handles of the test FOM, its callbacks. */
   private static final class Member {
      final TimeAxis axis;
      final Federate federate;
      final RTIambassador rti;
      final Fleet fleet;
      final Inbox inbox;

      Member(TimeAxis axis, Federate federate) throws RTIexception {
         this.axis = axis;
         this.federate = federate;
         this.rti = federate.rti;
         this.fleet = new Fleet(federate.rti);
         this.inbox = new Inbox(federate);
      }

      void regulate(long lookahead) throws RTIexception {
         rti.enableTimeRegulation(axis.interval(lookahead));
      }

      void constrain() throws RTIexception {
         rti.enableTimeConstrained();
      }

      void tar(long time) throws RTIexception {
         rti.timeAdvanceRequest(axis.time(time));
      }

      void tara(long time) throws RTIexception {
         rti.timeAdvanceRequestAvailable(axis.time(time));
      }

      void nmr(long time) throws RTIexception {
         rti.nextMessageRequest(axis.time(time));
      }

      void nmra(long time) throws RTIexception {
         rti.nextMessageRequestAvailable(axis.time(time));
      }

      void fqr(long time) throws RTIexception {
         rti.flushQueueRequest(axis.time(time));
      }

      long now() throws RTIexception {
         return TimeAxis.value(rti.queryLogicalTime());
      }

      Long galt() throws RTIexception {
         return defined(rti.queryGALT());
      }

      Long lits() throws RTIexception {
         return defined(rti.queryLITS());
      }

      long lookahead() throws RTIexception {
         return TimeAxis.value(rti.queryLookahead());
      }

      void sendsTicks() throws RTIexception {
         rti.publishInteractionClass(fleet.tick);
      }

      void receivesTicks() throws RTIexception {
         rti.subscribeInteractionClass(fleet.tick);
      }

      /** Sends a Tick, a timestamp-order interaction class of the FOM, with this tag and timestamp. */
      MessageRetractionReturn tick(String tag, long time) throws RTIexception {
         return rti.sendInteraction(fleet.tick, fleet.parameters(fleet.count, "1"), Fleet.bytes(tag), axis.time(time));
      }

      /** Sends a Tick that has to leave in timestamp order, and returns its retraction designator. */
      MessageRetractionHandle stamped(String tag, long time) throws RTIexception {
         return designator(tag, tick(tag, time));
      }

      /** Updates one attribute of an instance with this tag and timestamp. */
      MessageRetractionReturn update(ObjectInstanceHandle instance, AttributeHandle attribute, String tag, long time)
         throws RTIexception {
         return rti.updateAttributeValues(instance, fleet.values(attribute, "value"), Fleet.bytes(tag), axis.time(time));
      }

      /** The callbacks that have arrived and were not read yet, as lines. */
      List<String> lines() throws RTIexception {
         List<String> lines = new ArrayList<>();
         for (Recorder.Event event : inbox.rest()) {
            lines.add(line(event));
         }
         return lines;
      }

      /** Waits for the next callbacks and returns them as lines: in both callback models. */
      List<String> take(int count) throws Exception {
         List<String> lines = new ArrayList<>();
         for (int i = 0; i < count; i++) {
            lines.add(line(inbox.next()));
         }
         return lines;
      }

      /** The retraction designators of the messages received so far, by tag. */
      Map<String, MessageRetractionHandle> designators() {
         Map<String, MessageRetractionHandle> byTag = new TreeMap<>();
         for (Recorder.Event event : federate.recorder.events()) {
            int tag = TAGS.getOrDefault(event.name, -1);
            if (tag >= 0 && event.arguments.length > tag + 4 && event.arguments[event.arguments.length - 1] != null) {
               byTag.put(Fleet.text(event.argument(tag)), event.argument(event.arguments.length - 1));
            }
         }
         return byTag;
      }
   }

   /** The position of the tag among the arguments of the callbacks that carry messages. */
   private static final Map<String, Integer> TAGS = new LinkedHashMap<>();

   static {
      TAGS.put("receiveInteraction", 2);
      TAGS.put("reflectAttributeValues", 2);
      TAGS.put("removeObjectInstance", 1);
   }

   private Member member(String federation, String name, TimeAxis axis) throws RTIexception {
      return new Member(axis, stage.join(federation, name));
   }

   private Member member(String federation, String name, TimeAxis axis, CallbackModel model) throws RTIexception {
      return new Member(axis, stage.join(federation, name, model));
   }

   private static List<String> lines(String... lines) {
      return Arrays.asList(lines);
   }

   /** A queried time: there is one exactly when it is said to be valid (8.17, 8.19). */
   private static Long defined(TimeQueryReturn query) {
      assertEquals(query.timeIsValid, query.time != null, "a time comes with a valid indicator only");
      return query.timeIsValid ? TimeAxis.value(query.time) : null;
   }

   private static MessageRetractionHandle designator(String tag, MessageRetractionReturn sent) {
      assertTrue(sent.retractionHandleIsValid, tag + " is sent in timestamp order");
      assertNotNull(sent.handle);
      return sent.handle;
   }

   private static String order(OrderType order) {
      return order == OrderType.TIMESTAMP ? "TSO" : "RO";
   }

   /** One callback as a line (see the head of the class). */
   private static String line(Recorder.Event event) {
      switch (event.name) {
         case "timeRegulationEnabled":
            return "regulating @" + TimeAxis.value(event.<LogicalTime<?, ?>>argument(0));
         case "timeConstrainedEnabled":
            return "constrained @" + TimeAxis.value(event.<LogicalTime<?, ?>>argument(0));
         case "timeAdvanceGrant":
            return "grant @" + TimeAxis.value(event.<LogicalTime<?, ?>>argument(0));
         case "flushQueueGrant":
            return "flush @" + TimeAxis.value(event.<LogicalTime<?, ?>>argument(0)) + " olt "
               + TimeAxis.value(event.<LogicalTime<?, ?>>argument(1));
         case "requestRetraction":
            return "retract";
         case "discoverObjectInstance":
            return "discover";
         case "receiveInteraction":
            return message("receive", event, 6);
         case "reflectAttributeValues":
            return message("reflect", event, 6);
         case "removeObjectInstance":
            return message("remove", event, 3);
         default:
            return event.toString();
      }
   }

   /**
    * A message as a line. The callback with a timestamp has the order types and the retraction designator
    * after it: a designator comes with a message sent in timestamp order and only with it (12.10, 8.23).
    */
   private static String message(String what, Recorder.Event event, int timeAt) {
      String text = what + " " + Fleet.text(event.argument(TAGS.get(event.name)));
      if (event.arguments.length <= timeAt) {
         return text;
      }
      OrderType sent = event.argument(timeAt + 1);
      OrderType received = event.argument(timeAt + 2);
      MessageRetractionHandle retraction = event.argument(timeAt + 3);
      assertEquals(sent == OrderType.TIMESTAMP, retraction != null, text + ": retraction designator");
      return text + " @" + TimeAxis.value(event.<LogicalTime<?, ?>>argument(timeAt)) + " " + order(sent) + ">"
         + order(received);
   }

   /** A handle of the same kind with a value far beyond those the RTI gave: the bytes, first one changed. */
   private static byte[] never(byte[] encoded) {
      byte[] changed = encoded.clone();
      changed[0] = 0x7f;
      return changed;
   }

   private static byte[] bytes(MessageRetractionHandle handle) {
      byte[] encoded = new byte[handle.encodedLength()];
      handle.encode(encoded, 0);
      return encoded;
   }

   // ---- 8.2 to 8.7: time regulation and time constraint ----

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void timeRegulationStartsWhereItCannotOvertakeAConstrainedFederate(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Member regulating = member(federation, "regulating", axis);
      Member constrained = member(federation, "constrained", axis);
      constrained.receivesTicks();
      // A lookahead that is negative, of the other representation or missing is refused (8.2).
      assertThrows(InvalidLookahead.class, () -> regulating.regulate(-1));
      assertThrows(InvalidLookahead.class, () -> regulating.rti.enableTimeRegulation(axis.other().interval(1)));
      assertThrows(InvalidLookahead.class, () -> regulating.rti.enableTimeRegulation(null));
      assertThrows(TimeRegulationIsNotEnabled.class, regulating.rti::queryLookahead);
      assertEquals(NOTHING, regulating.lines());
      assertNull(constrained.galt(), "nobody regulates");

      regulating.regulate(1);
      assertEquals(lines("regulating @0"), regulating.lines());
      assertThrows(TimeRegulationAlreadyEnabled.class, () -> regulating.regulate(2));
      assertEquals(axis.interval(1), regulating.rti.queryLookahead());
      assertEquals(1L, constrained.galt());
      constrained.constrain();
      assertEquals(lines("constrained @0"), constrained.lines());
      assertThrows(TimeConstrainedAlreadyEnabled.class, constrained::constrain);
      regulating.tar(20);
      assertEquals(lines("grant @20"), regulating.lines());
      constrained.tara(10);
      assertEquals(lines("grant @10"), constrained.lines());

      // A federate that becomes time-regulating now starts at the smallest time from which its first
      // message cannot reach the constrained federate before 10, where it was granted: with a lookahead of
      // 1, at 9 (8.2, 8.3). In HLAfloat64Time that time is computed in floating point: with a lookahead of
      // 3 it would be the double just below 7, whose sum with 3 rounds to 10. Here 9 and 10 have the same
      // binary exponent, and the time is whole in both representations.
      Member late = member(federation, "late", axis);
      late.sendsTicks();
      late.regulate(1);
      assertEquals(lines("regulating @9"), late.lines());
      assertEquals(axis.time(9), late.rti.queryLogicalTime());
      assertEquals(axis.interval(1), late.rti.queryLookahead());
      assertThrows(InvalidLogicalTime.class, () -> late.tick("early", 9));
      late.stamped("first", 10);
      // GALT is the least of what the time-regulating federates can still send (8.1.6).
      assertEquals(10L, constrained.galt());

      // A federate that stops regulating bounds nobody any more, and its timestamps make receive-order
      // messages (8.4).
      late.rti.disableTimeRegulation();
      assertThrows(TimeRegulationIsNotEnabled.class, late.rti::disableTimeRegulation);
      assertThrows(TimeRegulationIsNotEnabled.class, late.rti::queryLookahead);
      assertEquals(21L, constrained.galt());
      assertFalse(late.tick("plain", 0).retractionHandleIsValid);
      regulating.rti.disableTimeRegulation();
      assertNull(constrained.galt());
      // The message sent at 10 is still queued: it alone defines LITS now (8.19).
      assertEquals(10L, constrained.lits());
      // Time Granted, time-constrained, without asynchronous delivery: the receive-order message waits too.
      assertEquals(NOTHING, constrained.lines());
   }

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void pendingRequestsRefuseTheRequestsThatWouldInterfere(TimeAxis axis) throws Exception {
      // A request to become time-regulating waits while the logical time it needs is out of reach: here
      // GALT is undefined, and the Non-Regulated Grant switch is disabled (8.1.6, 8.2).
      String first = stage.federation(axis.implementation, Foms.fleet());
      Member regulating = member(first, "regulating", axis);
      Member constrained = member(first, "constrained", axis);
      Member pending = member(first, "pending", axis);
      regulating.regulate(1);
      constrained.constrain();
      regulating.tar(20);
      constrained.tara(10);
      assertEquals(lines("regulating @0", "grant @20"), regulating.lines());
      assertEquals(lines("constrained @0", "grant @10"), constrained.lines());
      regulating.rti.disableTimeRegulation();
      pending.constrain();
      assertEquals(lines("constrained @0"), pending.lines());
      pending.regulate(1);
      assertEquals(NOTHING, pending.lines(), "it would have to start at 9");
      assertThrows(RequestForTimeRegulationPending.class, () -> pending.regulate(1));
      for (Advance advance : Advance.values()) {
         assertThrows(RequestForTimeRegulationPending.class, () -> advance.request(pending.rti, axis.time(5)),
            advance.name());
      }
      assertThrows(TimeConstrainedAlreadyEnabled.class, pending::constrain);
      assertEquals(NOTHING, pending.lines());
      // A new time-regulating federate defines GALT again: both start at 9 (8.3).
      Member arriving = member(first, "arriving", axis);
      arriving.regulate(1);
      assertEquals(lines("regulating @9"), arriving.lines());
      assertEquals(lines("regulating @9"), pending.lines());
      assertThrows(TimeRegulationAlreadyEnabled.class, () -> pending.regulate(1));
      assertEquals(axis.time(9), pending.rti.queryLogicalTime());

      // A request to become time-constrained waits while the logical time is beyond GALT (8.5, 8.6).
      String second = stage.federation(axis.implementation, Foms.fleet());
      Member bound = member(second, "regulating", axis);
      Member ahead = member(second, "ahead", axis);
      bound.regulate(1);
      ahead.tar(10);
      assertEquals(lines("grant @10"), ahead.lines());
      ahead.constrain();
      assertEquals(NOTHING, ahead.lines());
      assertThrows(RequestForTimeConstrainedPending.class, ahead::constrain);
      for (Advance advance : Advance.values()) {
         assertThrows(RequestForTimeConstrainedPending.class, () -> advance.request(ahead.rti, axis.time(11)),
            advance.name());
         // With a time that has passed as well: the pending request is listed after it (1.6).
         assertThrows(RequestForTimeConstrainedPending.class, () -> advance.request(ahead.rti, axis.time(9)),
            advance.name());
      }
      bound.tar(9);
      assertEquals(lines("regulating @0", "grant @9"), bound.lines());
      assertEquals(lines("constrained @10"), ahead.lines());
      assertThrows(TimeConstrainedAlreadyEnabled.class, ahead::constrain);
      // Time-constrained and in the Time Advancing state: it cannot become time-regulating (8.2). Asking
      // to become time-constrained again is refused for what is listed last (1.6): it already is.
      ahead.tar(30);
      assertEquals(NOTHING, ahead.lines());
      assertThrows(InTimeAdvancingState.class, () -> ahead.regulate(1));
      assertThrows(TimeConstrainedAlreadyEnabled.class, ahead::constrain);
      bound.tar(40);
      assertEquals(lines("grant @30"), ahead.lines());
      assertThrows(TimeRegulationIsNotEnabled.class, ahead.rti::queryLookahead, "the refused request left no trace");
   }

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void disablingTimeConstraintDeliversTheQueueInReceiveOrder(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Member regulating = member(federation, "regulating", axis);
      Member constrained = member(federation, "constrained", axis);
      regulating.sendsTicks();
      constrained.receivesTicks();
      assertThrows(TimeConstrainedIsNotEnabled.class, constrained.rti::disableTimeConstrained);
      regulating.regulate(1);
      constrained.constrain();
      assertEquals(lines("constrained @0"), constrained.lines());
      regulating.stamped("m30", 30);
      regulating.stamped("m7", 7);
      constrained.tar(20);
      assertEquals(NOTHING, constrained.lines());
      // In the Time Advancing state too: the queue arrives in receive order and the request is granted,
      // since nothing can hold it back any more (8.7).
      constrained.rti.disableTimeConstrained();
      assertEquals(lines("receive m7 @7 TSO>RO", "receive m30 @30 TSO>RO", "grant @20"), constrained.lines());
      assertEquals(axis.time(20), constrained.rti.queryLogicalTime());
      assertThrows(TimeConstrainedIsNotEnabled.class, constrained.rti::disableTimeConstrained);
      // Timestamp-order messages arrive at once from now on, whatever their timestamp.
      regulating.stamped("m2", 2);
      assertEquals(lines("receive m2 @2 TSO>RO"), constrained.lines());
   }

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void withoutATimeRegulatingFederateTheNonRegulatedGrantSwitchDecides(TimeAxis axis) throws Exception {
      // Disabled, the default: a time-constrained federate is not granted beyond its logical time (8.1.6).
      String held = stage.federation(axis.implementation, Foms.fleet());
      Member waiting = member(held, "constrained", axis);
      assertFalse(waiting.rti.getNonRegulatedGrantSwitch());
      waiting.constrain();
      waiting.tar(5);
      assertEquals(lines("constrained @0"), waiting.lines());
      Member regulating = member(held, "regulating", axis);
      regulating.regulate(1);
      assertEquals(lines("regulating @0"), regulating.lines());
      assertEquals(NOTHING, waiting.lines());
      regulating.tar(10);
      assertEquals(lines("grant @5"), waiting.lines());

      // Enabled by a FOM module: it advances alone, as far as it asks.
      String free = stage.federation(axis.implementation, Foms.fleet(), Foms.path("NonRegulatedGrant.xml").toString());
      Member runaway = member(free, "constrained", axis);
      assertTrue(runaway.rti.getNonRegulatedGrantSwitch());
      runaway.constrain();
      runaway.tar(5);
      assertEquals(lines("constrained @0", "grant @5"), runaway.lines());
      runaway.nmr(1000);
      assertEquals(lines("grant @1000"), runaway.lines());
      assertNull(runaway.galt());
   }

   // ---- 8.8 to 8.14: the requests to advance logical time and their grants ----

   @ParameterizedTest
   @MethodSource("axesAndAdvances")
   void everyRequestToAdvanceRefusesATimeItCannotGrant(TimeAxis axis, Advance advance) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Member regulating = member(federation, "regulating", axis);
      Member granted = member(federation, "granted", axis);
      Member flushed = member(federation, "flushed", axis);
      Member advancing = member(federation, "advancing", axis);
      regulating.sendsTicks();
      flushed.receivesTicks();
      regulating.regulate(1);
      granted.tar(12);
      flushed.constrain();
      regulating.stamped("m3", 3);
      flushed.fqr(10);
      advancing.constrain();
      advancing.tar(7);
      assertEquals(lines("regulating @0"), regulating.lines());
      assertEquals(lines("grant @12"), granted.lines());
      assertEquals(lines("constrained @0", "receive m3 @3 TSO>TSO", "flush @1 olt 3"), flushed.lines());
      assertEquals(lines("constrained @0"), advancing.lines());

      // A time behind the logical time has passed.
      assertThrows(LogicalTimeAlreadyPassed.class, () -> advance.request(granted.rti, axis.time(11)));
      assertThrows(LogicalTimeAlreadyPassed.class, () -> advance.request(flushed.rti, axis.time(0)));
      // No logical time of the federation execution: missing, of the other representation, short of the
      // optimistic logical time of a Flush Queue Grant (8.13), beyond the final time (12.4, Table 21).
      assertThrows(InvalidLogicalTime.class, () -> advance.request(granted.rti, null));
      assertThrows(InvalidLogicalTime.class, () -> advance.request(granted.rti, axis.other().time(13)));
      assertThrows(InvalidLogicalTime.class, () -> advance.request(flushed.rti, axis.time(2)));
      if (axis == TimeAxis.FLOAT64) {
         assertThrows(InvalidLogicalTime.class,
            () -> advance.request(granted.rti, Times.floatTime(Double.POSITIVE_INFINITY)));
      }
      assertThrows(InTimeAdvancingState.class, () -> advance.request(advancing.rti, axis.time(9)));

      // The refused requests had no effect: no callback, no logical time moved, the request still stands.
      for (Member member : Arrays.asList(regulating, granted, flushed, advancing)) {
         assertEquals(NOTHING, member.lines(), member.federate.handle.toString());
      }
      assertEquals(12, granted.now());
      assertEquals(1, flushed.now());
      assertEquals(0, advancing.now());
      regulating.tar(8);
      assertEquals(lines("grant @8"), regulating.lines());
      assertEquals(lines("grant @7"), advancing.lines());
   }

   @ParameterizedTest
   @MethodSource("axesAndModels")
   void aTimeAdvanceRequestDeliversTheMessagesUpToItsTimeThenGrantsIt(TimeAxis axis, CallbackModel model)
      throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Member sender = member(federation, "sender", axis);
      Member receiver = member(federation, "receiver", axis, model);
      Member free = member(federation, "free", axis, model);
      Fleet fleet = sender.fleet;
      sender.rti.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name, fleet.position));
      sender.rti.publishInteractionClass(fleet.hail);
      sender.sendsTicks();
      Fleet receiving = receiver.fleet;
      receiver.rti.subscribeObjectClassAttributes(receiving.vehicle,
         receiving.attributes(receiving.name, receiving.position));
      receiver.rti.subscribeInteractionClass(receiving.hail);
      receiver.receivesTicks();
      free.receivesTicks();
      ObjectInstanceHandle car = sender.rti.registerObjectInstance(fleet.vehicle);
      assertEquals(lines("discover"), receiver.take(1));
      sender.regulate(1);
      receiver.constrain();
      assertEquals(lines("regulating @0"), sender.lines());
      assertEquals(lines("constrained @0"), receiver.take(1));

      Map<String, MessageRetractionHandle> sent = new TreeMap<>();
      sent.put("u7", designator("u7", sender.update(car, fleet.position, "u7", 7)));
      sent.put("t5", sender.stamped("t5", 5));
      sender.rti.sendInteraction(fleet.hail, fleet.parameters(fleet.text, "hello"), Fleet.bytes("hail"));
      // Name is a receive-order attribute: with a timestamp it is still a receive-order message (8.1.4).
      assertFalse(sender.update(car, fleet.name, "name", 4).retractionHandleIsValid);
      sent.put("t2", sender.stamped("t2", 2));
      sent.put("gone", designator("gone", sender.rti.deleteObjectInstance(car, Fleet.bytes("gone"), axis.time(9))));

      // A federate that is not time-constrained receives timestamp-order messages at once, in receive
      // order (8.1.4).
      assertEquals(lines("receive t5 @5 TSO>RO", "receive t2 @2 TSO>RO"), free.take(2));
      // The time-constrained federate gets nothing in the Time Granted state. In the Time Advancing state
      // the receive-order messages come at once, the timestamp-order ones when GALT has passed them.
      assertEquals(NOTHING, receiver.lines());
      receiver.tar(8);
      assertEquals(lines("receive hail", "reflect name @4 RO>RO"), receiver.take(2));
      sender.tar(10);
      assertEquals(lines("grant @10"), sender.lines());
      assertEquals(lines("receive t2 @2 TSO>TSO", "receive t5 @5 TSO>TSO", "reflect u7 @7 TSO>TSO", "grant @8"),
         receiver.take(4));
      // The deletion at 9 lies beyond: still queued, it is LITS (8.19).
      assertEquals(11L, receiver.galt());
      assertEquals(9L, receiver.lits());
      receiver.tar(9);
      assertEquals(lines("remove gone @9 TSO>TSO", "grant @9"), receiver.take(2));
      assertEquals(axis.time(9), receiver.rti.queryLogicalTime());
      assertEquals(NOTHING, receiver.lines());
      assertEquals(11L, receiver.lits());
      // Every timestamp-order message came with the designator its sender was given.
      assertEquals(sent, receiver.designators());
      Map<String, MessageRetractionHandle> ticks = new TreeMap<>(sent);
      ticks.keySet().retainAll(Arrays.asList("t2", "t5"));
      assertEquals(ticks, free.designators());
   }

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void aTimeAdvanceRequestAvailableLeavesTheGrantedTimeOpen(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Member a = member(federation, "a", axis);
      Member b = member(federation, "b", axis);
      a.sendsTicks();
      b.sendsTicks();
      b.receivesTicks();
      a.regulate(0);
      b.regulate(0);
      b.constrain();
      assertEquals(lines("regulating @0"), a.lines());
      assertEquals(lines("regulating @0", "constrained @0"), b.lines());
      a.stamped("x5", 5);
      b.tara(5);
      assertEquals(NOTHING, b.lines());
      assertEquals(0L, b.galt());
      a.tara(5);
      assertEquals(lines("grant @5"), a.lines());
      assertEquals(lines("receive x5 @5 TSO>TSO", "grant @5"), b.lines());
      // Granted to 5 with a zero lookahead, both may still send at 5, and b receives at its next request
      // what a sends at 5 (8.9).
      assertEquals(5L, b.galt());
      b.stamped("own", 5);
      a.stamped("y5", 5);
      b.tara(5);
      assertEquals(lines("receive y5 @5 TSO>TSO", "grant @5"), b.lines());
      // A Time Advance Request to the same time closes it: granted when a has closed it too (8.8, 8.14).
      b.tar(5);
      assertEquals(NOTHING, b.lines());
      a.tar(5);
      assertEquals(lines("grant @5"), a.lines());
      assertEquals(lines("grant @5"), b.lines());
      assertEquals(axis.next(5), b.rti.queryGALT().time);
      assertThrows(InvalidLogicalTime.class, () -> a.tick("late", 5));
      assertThrows(InvalidLogicalTime.class, () -> b.tick("late", 5));
   }

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void aNextMessageRequestIsGrantedAtTheNextMessageOrAtItsTime(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Member a = member(federation, "a", axis);
      Member b = member(federation, "b", axis);
      a.sendsTicks();
      b.sendsTicks();
      b.receivesTicks();
      a.regulate(1);
      b.regulate(0);
      b.constrain();
      assertEquals(lines("regulating @0", "constrained @0"), b.lines());
      a.stamped("m6", 6);
      a.stamped("m4a", 4);
      a.stamped("m4b", 4);
      b.nmr(10);
      a.tar(3);
      assertEquals(NOTHING, b.lines());
      assertEquals(4L, b.galt());
      assertEquals(4L, b.lits());
      // GALT beyond 4: granted at the first timestamp, with every message that has it (8.10).
      a.tar(4);
      assertEquals(lines("receive m4a @4 TSO>TSO", "receive m4b @4 TSO>TSO", "grant @4"), b.lines());
      // With a zero lookahead nothing can be sent at the granted time any more (8.14).
      assertThrows(InvalidLogicalTime.class, () -> b.tick("no", 4));
      b.stamped("next", 5);
      // No message up to 5: granted at the requested time, once GALT is beyond it.
      b.nmr(5);
      assertEquals(NOTHING, b.lines());
      a.tar(5);
      assertEquals(lines("grant @5"), b.lines());
      assertEquals(6L, b.lits());
   }

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void aNextMessageRequestAvailableLeavesTheGrantedTimeOpen(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Member a = member(federation, "a", axis);
      Member b = member(federation, "b", axis);
      a.sendsTicks();
      b.sendsTicks();
      b.receivesTicks();
      a.regulate(0);
      b.regulate(0);
      b.constrain();
      assertEquals(lines("regulating @0", "constrained @0"), b.lines());
      a.stamped("m4", 4);
      b.nmra(10);
      assertEquals(NOTHING, b.lines());
      // GALT at 4 is enough (8.11), and more messages at 4 can come.
      a.tara(4);
      assertEquals(lines("receive m4 @4 TSO>TSO", "grant @4"), b.lines());
      b.stamped("own", 4);
      a.stamped("n4", 4);
      b.nmra(10);
      assertEquals(lines("receive n4 @4 TSO>TSO", "grant @4"), b.lines());
      // No message up to 6: granted at the requested time once GALT has reached it.
      b.nmra(6);
      assertEquals(NOTHING, b.lines());
      a.tara(6);
      assertEquals(lines("grant @6"), b.lines());
      assertEquals(axis.time(6), b.rti.queryLogicalTime());
   }

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void aFlushQueueRequestDeliversEverythingWithoutWaiting(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Member a = member(federation, "a", axis);
      Member b = member(federation, "b", axis);
      Member c = member(federation, "c", axis);
      a.sendsTicks();
      b.receivesTicks();
      a.regulate(1);
      b.constrain();
      c.constrain();
      // Nothing queued and GALT below the requested time: the logical time is GALT, the optimistic logical
      // time the requested time (8.12, 8.13).
      c.fqr(10);
      assertEquals(lines("constrained @0", "flush @1 olt 10"), c.lines());
      assertThrows(InvalidLogicalTime.class, () -> c.fqr(9));

      a.stamped("m3", 3);
      a.stamped("m8", 8);
      b.fqr(10);
      assertEquals(lines("constrained @0", "receive m3 @3 TSO>TSO", "receive m8 @8 TSO>TSO", "flush @1 olt 3"),
         b.lines());
      // A message below the optimistic logical time arrives: the next flush lowers it.
      a.stamped("m2", 2);
      b.fqr(3);
      assertEquals(lines("receive m2 @2 TSO>TSO", "flush @1 olt 2"), b.lines());
      // GALT beyond the requested time: logical time and optimistic logical time are the requested time.
      a.tar(9);
      b.fqr(5);
      assertEquals(lines("flush @5 olt 5"), b.lines());
      assertEquals(5, b.now());
   }

   // ---- 8.15 and 8.16: asynchronous delivery ----

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void asynchronousDeliveryReleasesTheReceiveOrderMessages(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Member sender = member(federation, "sender", axis);
      Member receiver = member(federation, "receiver", axis);
      Fleet fleet = sender.fleet;
      sender.sendsTicks();
      sender.rti.publishInteractionClass(fleet.hail);
      receiver.receivesTicks();
      receiver.rti.subscribeInteractionClass(receiver.fleet.hail);
      assertThrows(AsynchronousDeliveryAlreadyDisabled.class, receiver.rti::disableAsynchronousDelivery);
      sender.regulate(1);
      receiver.constrain();
      assertEquals(lines("constrained @0"), receiver.lines());
      sender.stamped("m5", 5);
      sender.rti.sendInteraction(fleet.hail, fleet.parameters(fleet.text, "1"), Fleet.bytes("note"));
      assertEquals(NOTHING, receiver.lines());
      // Receive-order messages reach a time-constrained federate in the Time Granted state too (8.15);
      // timestamp-order ones still wait for a request.
      receiver.rti.enableAsynchronousDelivery();
      assertEquals(lines("receive note"), receiver.lines());
      assertThrows(AsynchronousDeliveryAlreadyEnabled.class, receiver.rti::enableAsynchronousDelivery);
      sender.rti.sendInteraction(fleet.hail, fleet.parameters(fleet.text, "2"), Fleet.bytes("again"));
      assertEquals(lines("receive again"), receiver.lines());
      sender.tar(9);
      assertEquals(NOTHING, receiver.lines());
      receiver.tar(5);
      assertEquals(lines("receive m5 @5 TSO>TSO", "grant @5"), receiver.lines());
      // Back to the default (8.16): held until the next request.
      receiver.rti.disableAsynchronousDelivery();
      assertThrows(AsynchronousDeliveryAlreadyDisabled.class, receiver.rti::disableAsynchronousDelivery);
      sender.rti.sendInteraction(fleet.hail, fleet.parameters(fleet.text, "3"), Fleet.bytes("held"));
      assertEquals(NOTHING, receiver.lines());
      receiver.tar(6);
      assertEquals(lines("receive held", "grant @6"), receiver.lines());
   }

   // ---- 8.17 to 8.21: GALT, logical time, LITS, lookahead ----

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void galtLitsAndTheLogicalTimeFollowTheFederation(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Member regulating = member(federation, "regulating", axis);
      Member constrained = member(federation, "constrained", axis);
      Member free = member(federation, "free", axis);
      regulating.sendsTicks();
      constrained.receivesTicks();
      free.receivesTicks();
      // Undefined without another time-regulating federate: no time, and the indicator says so (8.17).
      TimeQueryReturn undefined = constrained.rti.queryGALT();
      assertFalse(undefined.timeIsValid);
      assertNull(undefined.time);
      assertNull(constrained.lits());
      assertEquals(axis.time(0), constrained.rti.queryLogicalTime());
      regulating.regulate(2);
      assertNull(regulating.galt(), "its own regulation does not bound a federate");
      assertEquals(2L, constrained.galt());
      constrained.constrain();
      assertEquals(lines("constrained @0"), constrained.lines());
      regulating.stamped("m7", 7);
      assertEquals(2L, constrained.galt());
      assertEquals(2L, constrained.lits());
      regulating.tar(10);
      // LITS: the smaller of GALT and the first queued timestamp-order message (8.19).
      assertEquals(12L, constrained.galt());
      assertEquals(7L, constrained.lits());
      // A federate that is not time-constrained has a GALT too, and nothing queued.
      assertEquals(lines("receive m7 @7 TSO>RO"), free.lines());
      assertEquals(12L, free.galt());
      assertEquals(12L, free.lits());

      // The logical time is that of the last grant; a request alone does not move it (8.18).
      constrained.tar(5);
      assertEquals(lines("grant @5"), constrained.lines());
      assertEquals(5, constrained.now());
      constrained.tar(15);
      assertEquals(lines("receive m7 @7 TSO>TSO"), constrained.lines());
      assertEquals(5, constrained.now());
      assertEquals(12L, constrained.lits());
      // Without a time-regulating federate both are undefined again, and the request waits (8.1.6).
      regulating.rti.disableTimeRegulation();
      assertNull(constrained.galt());
      assertNull(constrained.lits());
      assertNull(free.lits());
      assertEquals(NOTHING, constrained.lines());
   }

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void aLookaheadRisesAtOnceAndFallsAsTheLogicalTimeAdvances(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Member regulating = member(federation, "regulating", axis);
      Member other = member(federation, "other", axis);
      regulating.sendsTicks();
      regulating.regulate(2);
      assertEquals(lines("regulating @0"), regulating.lines());
      regulating.rti.modifyLookahead(axis.interval(6));
      assertEquals(6, regulating.lookahead());
      assertEquals(6L, other.galt());
      assertThrows(InvalidLogicalTime.class, () -> regulating.tick("no", 5));
      regulating.stamped("ok", 6);
      // A reduction is reached as the logical time advances: the sum of both never decreases (8.20).
      regulating.rti.modifyLookahead(axis.interval(0));
      assertEquals(6, regulating.lookahead());
      assertEquals(6L, other.galt());
      regulating.tara(4);
      assertEquals(lines("grant @4"), regulating.lines());
      assertEquals(2, regulating.lookahead());
      assertEquals(6L, other.galt());
      assertThrows(InvalidLogicalTime.class, () -> regulating.tick("no", 5));
      // A value between the requested and the actual lookahead replaces the request.
      regulating.rti.modifyLookahead(axis.interval(1));
      regulating.tara(9);
      assertEquals(lines("grant @9"), regulating.lines());
      assertEquals(1, regulating.lookahead());
      assertEquals(10L, other.galt());
      regulating.stamped("next", 10);
      // The same value again changes nothing.
      regulating.rti.modifyLookahead(axis.interval(1));
      assertEquals(axis.interval(1), regulating.rti.queryLookahead());
   }

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void aLookaheadIsModifiedByATimeRegulatingFederateInTheTimeGrantedStateOnly(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Member a = member(federation, "a", axis);
      Member b = member(federation, "b", axis);
      Member plain = member(federation, "plain", axis);
      for (Member member : Arrays.asList(a, b)) {
         member.regulate(2);
         member.constrain();
         assertEquals(lines("regulating @0", "constrained @0"), member.lines());
      }
      a.tar(5);
      assertEquals(NOTHING, a.lines());
      // Of the exceptions that apply, the one listed last is raised (1.6, 8.20.5).
      assertThrows(InTimeAdvancingState.class, () -> a.rti.modifyLookahead(axis.interval(1)));
      assertThrows(InTimeAdvancingState.class, () -> a.rti.modifyLookahead(axis.interval(-1)));
      assertThrows(TimeRegulationIsNotEnabled.class, () -> plain.rti.modifyLookahead(axis.interval(1)));
      assertThrows(TimeRegulationIsNotEnabled.class, () -> plain.rti.modifyLookahead(axis.interval(-1)));
      assertThrows(TimeRegulationIsNotEnabled.class, plain.rti::queryLookahead);
      assertThrows(InvalidLookahead.class, () -> b.rti.modifyLookahead(axis.interval(-1)));
      assertThrows(InvalidLookahead.class, () -> b.rti.modifyLookahead(axis.other().interval(1)));
      assertThrows(InvalidLookahead.class, () -> b.rti.modifyLookahead(null));
      // Nothing changed.
      assertEquals(2, a.lookahead());
      assertEquals(2, b.lookahead());
      assertEquals(2L, a.galt());
      b.tar(5);
      assertEquals(lines("grant @5"), a.lines());
      assertEquals(lines("grant @5"), b.lines());
      a.rti.modifyLookahead(axis.interval(1));
   }

   // ---- 8.22 and 8.23: retraction ----

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void aRetractedMessageIsTakenBackWhereverItIs(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Member sender = member(federation, "sender", axis);
      Member free = member(federation, "free", axis);
      Member queued = member(federation, "queued", axis);
      Member flushed = member(federation, "flushed", axis);
      sender.sendsTicks();
      for (Member receiver : Arrays.asList(free, queued, flushed)) {
         receiver.receivesTicks();
      }
      sender.regulate(1);
      queued.constrain();
      flushed.constrain();
      MessageRetractionHandle m8 = sender.stamped("m8", 8);
      assertEquals(lines("receive m8 @8 TSO>RO"), free.lines());
      flushed.fqr(10);
      assertEquals(lines("constrained @0", "receive m8 @8 TSO>TSO", "flush @1 olt 8"), flushed.lines());
      assertEquals(lines("constrained @0"), queued.lines());

      // A federate that does not regulate retracts nothing; a designator it was not given is invalid.
      assertThrows(TimeRegulationIsNotEnabled.class, () -> free.rti.retract(m8));
      MessageRetractionHandle forged = sender.rti.getMessageRetractionHandleFactory().decode(never(bytes(m8)), 0);
      assertNotEquals(m8, forged);
      assertThrows(InvalidMessageRetractionHandle.class, () -> sender.rti.retract(forged));
      for (Member receiver : Arrays.asList(free, queued, flushed)) {
         assertEquals(NOTHING, receiver.lines());
      }

      // The federates that received it are asked to retract it, with the designator they got; the copy
      // that is still queued is taken out without a callback (8.22, 8.23).
      sender.rti.retract(m8);
      for (Member receiver : Arrays.asList(free, flushed)) {
         assertEquals(lines("retract"), receiver.lines());
         assertEquals(m8, receiver.federate.named("requestRetraction").get(0).argument(0));
      }
      assertEquals(NOTHING, queued.lines());
      assertEquals(1L, queued.lits(), "nothing is queued any more");
      assertThrows(MessageCanNoLongerBeRetracted.class, () -> sender.rti.retract(m8));

      // In the Time Granted state a timestamp up to the logical time plus the lookahead stays (8.22).
      sender.tar(20);
      assertEquals(lines("regulating @0", "grant @20"), sender.lines());
      MessageRetractionHandle edge = sender.stamped("edge", 21);
      MessageRetractionHandle later = sender.stamped("later", 22);
      assertThrows(MessageCanNoLongerBeRetracted.class, () -> sender.rti.retract(edge));
      sender.rti.retract(later);
      sender.tar(30);
      queued.tar(25);
      assertEquals(lines("receive edge @21 TSO>TSO", "grant @25"), queued.lines());
      // Not time-regulating any more: refused whatever the designator (listed last, 1.6).
      sender.rti.disableTimeRegulation();
      assertThrows(TimeRegulationIsNotEnabled.class, () -> sender.rti.retract(edge));
      assertThrows(TimeRegulationIsNotEnabled.class, () -> sender.rti.retract(forged));
   }

   // ---- 8.24 to 8.26: order types ----

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void orderTypesChangeForTheMessagesSentAfterwards(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Member a = member(federation, "a", axis);
      Member b = member(federation, "b", axis);
      Member queue = member(federation, "queue", axis);
      Member stranger = member(federation, "stranger", axis);
      Fleet fleet = a.fleet;
      AttributeHandleSet position = fleet.attributes(fleet.position);
      a.rti.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name, fleet.position));
      a.sendsTicks();
      b.sendsTicks();
      queue.rti.subscribeObjectClassAttributes(queue.fleet.vehicle, queue.fleet.attributes(queue.fleet.position));
      queue.receivesTicks();
      ObjectInstanceHandle car = a.rti.registerObjectInstance(fleet.vehicle);
      ObjectInstanceHandle keeper = a.rti.registerObjectInstance(fleet.vehicle);
      assertEquals(lines("discover", "discover"), queue.lines());

      // 8.24: an instance the federate does not know, attributes it does not own, attributes the class of
      // the instance does not have (listed last of the three, 1.6).
      AttributeHandleSet load = fleet.attributes(fleet.load);
      assertThrows(ObjectInstanceNotKnown.class,
         () -> stranger.rti.changeAttributeOrderType(car, position, OrderType.RECEIVE));
      assertThrows(AttributeNotOwned.class, () -> queue.rti.changeAttributeOrderType(car, position, OrderType.RECEIVE));
      assertThrows(AttributeNotDefined.class,
         () -> queue.rti.changeAttributeOrderType(car, fleet.attributes(fleet.position, fleet.load), OrderType.RECEIVE));
      assertThrows(AttributeNotDefined.class, () -> a.rti.changeAttributeOrderType(car, load, OrderType.RECEIVE));
      // 8.25: an attribute of a subclass, a class handle never given.
      byte[] vehicle = new byte[fleet.vehicle.encodedLength()];
      fleet.vehicle.encode(vehicle, 0);
      ObjectClassHandle noClass = a.rti.getObjectClassHandleFactory().decode(never(vehicle), 0);
      assertThrows(AttributeNotDefined.class,
         () -> a.rti.changeDefaultAttributeOrderType(fleet.vehicle, load, OrderType.RECEIVE));
      assertThrows(ObjectClassNotDefined.class,
         () -> a.rti.changeDefaultAttributeOrderType(noClass, position, OrderType.RECEIVE));
      // 8.26: an interaction class not published, an interaction class handle never given.
      byte[] tick = new byte[fleet.tick.encodedLength()];
      fleet.tick.encode(tick, 0);
      InteractionClassHandle noInteraction = a.rti.getInteractionClassHandleFactory().decode(never(tick), 0);
      assertThrows(InteractionClassNotPublished.class,
         () -> queue.rti.changeInteractionOrderType(queue.fleet.tick, OrderType.RECEIVE));
      assertThrows(InteractionClassNotDefined.class,
         () -> queue.rti.changeInteractionOrderType(noInteraction, OrderType.RECEIVE));
      assertThrows(InteractionClassNotDefined.class,
         () -> a.rti.changeInteractionOrderType(noInteraction, OrderType.RECEIVE));

      a.regulate(1);
      b.regulate(1);
      queue.constrain();
      assertEquals(lines("constrained @0"), queue.lines());
      // The refused requests changed nothing: Position is still a timestamp-order attribute.
      designator("before", a.update(car, fleet.position, "before", 5));
      // 8.24: the instance attribute only.
      a.rti.changeAttributeOrderType(car, position, OrderType.RECEIVE);
      assertFalse(a.update(car, fleet.position, "car", 5).retractionHandleIsValid);
      // 8.25: the instance attributes the federate comes to own from now on, not those it owns.
      a.rti.changeDefaultAttributeOrderType(fleet.vehicle, position, OrderType.RECEIVE);
      ObjectInstanceHandle fresh = a.rti.registerObjectInstance(fleet.vehicle);
      assertEquals(lines("discover"), queue.lines());
      assertFalse(a.update(fresh, fleet.position, "fresh", 5).retractionHandleIsValid);
      designator("keeper", a.update(keeper, fleet.position, "keeper", 5));
      // 8.26: for this federate, not for the others.
      a.rti.changeInteractionOrderType(fleet.tick, OrderType.RECEIVE);
      assertFalse(a.tick("a", 5).retractionHandleIsValid);
      b.stamped("b", 5);
      // And back: timestamp order again, with its constraint on the timestamp.
      a.rti.changeInteractionOrderType(fleet.tick, OrderType.TIMESTAMP);
      a.rti.changeAttributeOrderType(car, position, OrderType.TIMESTAMP);
      assertThrows(InvalidLogicalTime.class, () -> a.tick("early", 0));
      assertThrows(InvalidLogicalTime.class, () -> a.update(car, fleet.position, "early", 0));

      // What was sent keeps the order type it was sent with.
      a.tar(9);
      b.tar(9);
      queue.tar(8);
      assertEquals(lines("reflect car @5 RO>RO", "reflect fresh @5 RO>RO", "receive a @5 RO>RO",
         "reflect before @5 TSO>TSO", "reflect keeper @5 TSO>TSO", "receive b @5 TSO>TSO", "grant @8"), queue.lines());
   }

   // ---- Exception precedence with a time the library cannot send ----

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void aMissingOrForeignTimeDoesNotHideAnExceptionListedAfterIt(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Member regulating = member(federation, "regulating", axis);
      Member advancing = member(federation, "advancing", axis);
      Member plain = member(federation, "plain", axis);
      regulating.regulate(1);
      advancing.constrain();
      advancing.tar(5);
      assertEquals(lines("constrained @0"), advancing.lines());
      // 1.6: of the exceptions that apply, the one listed last is raised. InvalidLogicalTime and
      // InvalidLookahead come before the state of the federate in every signature of the clause.
      assertThrows(InTimeAdvancingState.class, () -> advancing.rti.timeAdvanceRequest(null));
      assertThrows(InTimeAdvancingState.class, () -> advancing.rti.nextMessageRequest(axis.other().time(9)));
      assertThrows(TimeRegulationAlreadyEnabled.class, () -> regulating.rti.enableTimeRegulation(null));
      assertThrows(TimeRegulationIsNotEnabled.class, () -> plain.rti.modifyLookahead(axis.other().interval(1)));

      // The services of clause 6 that take a timestamp, and 4.19: InvalidLogicalTime when nothing listed
      // after it applies, that exception otherwise.
      Fleet fleet = regulating.fleet;
      regulating.rti.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.position));
      regulating.rti.publishInteractionClass(fleet.hail);
      regulating.sendsTicks();
      ObjectInstanceHandle car = regulating.rti.registerObjectInstance(fleet.vehicle);
      RegionHandleSet near = fleet.regions(fleet.region(10, 20));
      byte[] tag = new byte[0];
      for (LogicalTime<?, ?> wrong : Arrays.asList(null, axis.other().time(5))) {
         assertThrows(InvalidLogicalTime.class,
            () -> regulating.rti.updateAttributeValues(car, fleet.values(fleet.position, "p"), tag, wrong));
         assertThrows(InvalidLogicalTime.class,
            () -> regulating.rti.sendInteraction(fleet.tick, fleet.parameters(fleet.count, "1"), tag, wrong));
         assertThrows(InvalidLogicalTime.class, () -> regulating.rti.sendInteractionWithRegions(fleet.hail,
            fleet.parameters(fleet.text, "t"), near, tag, wrong));
         assertThrows(InvalidLogicalTime.class, () -> regulating.rti.deleteObjectInstance(car, tag, wrong));
         assertThrows(InvalidLogicalTime.class, () -> regulating.rti.requestFederationSave("save", wrong));
         assertThrows(ObjectInstanceNotKnown.class,
            () -> plain.rti.updateAttributeValues(car, fleet.values(fleet.position, "p"), tag, wrong));
         assertThrows(ObjectInstanceNotKnown.class, () -> plain.rti.deleteObjectInstance(car, tag, wrong));
         assertThrows(InteractionClassNotPublished.class,
            () -> plain.rti.sendInteraction(fleet.tick, fleet.parameters(fleet.count, "1"), tag, wrong));
      }
      // Nothing was sent: the instance is still there, and a timestamp of this federation is taken.
      designator("p", regulating.update(car, fleet.position, "p", 5));
      Member alone = member(stage.federation(axis.implementation, Foms.fleet()), "alone", axis);
      assertThrows(FederateUnableToUseTime.class, () -> alone.rti.requestFederationSave("save", null));

      Federate outsider = stage.connect(CallbackModel.HLA_EVOKED);
      assertThrows(FederateNotExecutionMember.class, () -> outsider.rti.timeAdvanceRequest(null));
      assertThrows(FederateNotExecutionMember.class, () -> outsider.rti.enableTimeRegulation(null));
      outsider.rti.disconnect();
      assertThrows(NotConnected.class, () -> outsider.rti.timeAdvanceRequest(null));
   }

   // ---- Every service of the clause: during a save, during a restore, outside a federation execution ----

   /** The twenty services of the clause that a federate invokes, with arguments they would accept. */
   private static Map<String, Executable> services(RTIambassador rti, TimeAxis axis, Fleet fleet,
      ObjectInstanceHandle instance, MessageRetractionHandle retraction) {
      Map<String, Executable> services = new LinkedHashMap<>();
      services.put("8.2", () -> rti.enableTimeRegulation(axis.interval(1)));
      services.put("8.4", rti::disableTimeRegulation);
      services.put("8.5", rti::enableTimeConstrained);
      services.put("8.7", rti::disableTimeConstrained);
      services.put("8.8", () -> rti.timeAdvanceRequest(axis.time(50)));
      services.put("8.9", () -> rti.timeAdvanceRequestAvailable(axis.time(50)));
      services.put("8.10", () -> rti.nextMessageRequest(axis.time(50)));
      services.put("8.11", () -> rti.nextMessageRequestAvailable(axis.time(50)));
      services.put("8.12", () -> rti.flushQueueRequest(axis.time(50)));
      services.put("8.15", rti::enableAsynchronousDelivery);
      services.put("8.16", rti::disableAsynchronousDelivery);
      services.put("8.17", rti::queryGALT);
      services.put("8.18", rti::queryLogicalTime);
      services.put("8.19", rti::queryLITS);
      services.put("8.20", () -> rti.modifyLookahead(axis.interval(3)));
      services.put("8.21", rti::queryLookahead);
      services.put("8.22", () -> rti.retract(retraction));
      services.put("8.24",
         () -> rti.changeAttributeOrderType(instance, fleet.attributes(fleet.position), OrderType.RECEIVE));
      services.put("8.25",
         () -> rti.changeDefaultAttributeOrderType(fleet.vehicle, fleet.attributes(fleet.position), OrderType.RECEIVE));
      services.put("8.26", () -> rti.changeInteractionOrderType(fleet.tick, OrderType.RECEIVE));
      return services;
   }

   private static void refused(Class<? extends Throwable> expected, Map<String, Executable> services) {
      for (Map.Entry<String, Executable> service : services.entrySet()) {
         assertThrows(expected, service.getValue(), service.getKey());
      }
   }

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void everyServiceOfTheClauseIsRefusedDuringASaveARestoreAndOutsideAFederation(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Member member = member(federation, "member", axis);
      Federate outsider = stage.connect(CallbackModel.HLA_EVOKED);
      Fleet fleet = member.fleet;
      RTIambassador rti = member.rti;
      rti.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.position));
      member.sendsTicks();
      ObjectInstanceHandle car = rti.registerObjectInstance(fleet.vehicle);
      member.regulate(1);
      assertEquals(lines("regulating @0"), member.lines());
      MessageRetractionHandle sent = member.stamped("m40", 40);
      Map<String, Executable> services = services(rti, axis, fleet, car, sent);

      rti.requestFederationSave("save");
      member.inbox.next("initiateFederateSave");
      refused(SaveInProgress.class, services);
      rti.federateSaveBegun();
      rti.federateSaveComplete();
      member.inbox.next("federationSaved");

      rti.requestFederationRestore("save");
      member.inbox.next("requestFederationRestoreSucceeded");
      member.inbox.next("federationRestoreBegun");
      member.inbox.next("initiateFederateRestore");
      refused(RestoreInProgress.class, services);
      rti.federateRestoreComplete();
      member.inbox.next("federationRestored");
      // Nothing of the refused services is left: the federate is where the save had it.
      assertEquals(0, member.now());
      assertEquals(1, member.lookahead());
      assertNull(member.galt());
      assertEquals(NOTHING, member.lines());

      Map<String, Executable> outside = services(outsider.rti, axis, fleet, car, sent);
      refused(FederateNotExecutionMember.class, outside);
      outsider.rti.disconnect();
      refused(NotConnected.class, outside);
   }
}
