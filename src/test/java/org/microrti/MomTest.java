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
import hla.rti1516_2025.AttributeHandleValueMap;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.ObjectClassHandle;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.ParameterHandle;
import hla.rti1516_2025.ParameterHandleValueMap;
import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.RtiFactoryFactory;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderFactory;
import hla.rti1516_2025.encoding.HLAattributeHandle;
import hla.rti1516_2025.encoding.HLAboolean;
import hla.rti1516_2025.encoding.HLAfederateHandle;
import hla.rti1516_2025.encoding.HLAfixedRecord;
import hla.rti1516_2025.encoding.HLAinteger32BE;
import hla.rti1516_2025.encoding.HLAinteractionClassHandle;
import hla.rti1516_2025.encoding.HLAlogicalTime;
import hla.rti1516_2025.encoding.HLAlogicalTimeInterval;
import hla.rti1516_2025.encoding.HLAobjectClassHandle;
import hla.rti1516_2025.encoding.HLAunicodeString;
import hla.rti1516_2025.encoding.HLAvariableArray;
import hla.rti1516_2025.exceptions.InteractionClassNotDefined;
import hla.rti1516_2025.exceptions.RTIexception;
import hla.rti1516_2025.time.HLAfloat64Interval;
import hla.rti1516_2025.time.HLAfloat64Time;
import hla.rti1516_2025.time.HLAinteger64Interval;
import hla.rti1516_2025.time.HLAinteger64Time;
import hla.rti1516_2025.time.LogicalTime;
import hla.rti1516_2025.time.LogicalTimeInterval;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
 * The Management Object Model (clause 11 of IEEE Std 1516.1-2025) as a managing federate sees it through
 * the standard API, on an embedded RTI: the objects HLAmanager.HLAfederation and HLAmanager.HLAfederate with
 * their attributes, requests and their reports, adjustments, the report of a MOM exception, the reports of
 * service invocations and exceptions, and the report of a lost federate. Every value is decoded with the
 * EncoderFactory of the library, in the data types of the MIM.
 */
class MomTest {
   private static final String FEDERATION = "HLAmanager.HLAfederation";
   private static final String FEDERATE = "HLAmanager.HLAfederate";
   private static final String REQUEST = "HLAmanager.HLAfederate.HLArequest.";
   private static final String REPORT = "HLAmanager.HLAfederate.HLAreport.";
   private static final String ADJUST = "HLAmanager.HLAfederate.HLAadjust.";

   private static final EncoderFactory ENCODERS = encoders();

   private Stage stage;

   private static EncoderFactory encoders() {
      try {
         return RtiFactoryFactory.getRtiFactory("MicroRTI").getEncoderFactory();
      } catch (RTIexception e) {
         throw new IllegalStateException(e);
      }
   }

   @BeforeEach
   void open() {
      stage = new Stage();
   }

   @AfterEach
   void close() {
      stage.close();
   }

   // ---- The data types of the MIM, decoded and encoded by the library ----

   private static String text(byte[] value) throws DecoderException {
      return ENCODERS.createHLAunicodeString().decode(value).getValue();
   }

   private static int integer(byte[] value) throws DecoderException {
      HLAinteger32BE element = ENCODERS.createHLAinteger32BE();
      element.decode(value);
      return element.getValue();
   }

   private static boolean bool(byte[] value) throws DecoderException {
      return ENCODERS.createHLAboolean().decode(value).getValue();
   }

   private static byte[] encoded(String text) {
      return ENCODERS.createHLAunicodeString(text).toByteArray();
   }

   private static byte[] encoded(int value) {
      return ENCODERS.createHLAinteger32BE(value).toByteArray();
   }

   /** An HLAfederateHandle parameter (HLAfederateReference of the MIM). */
   private static byte[] encoded(RTIambassador rti, FederateHandle federate) {
      return ENCODERS.createHLAfederateHandle(rti, federate).toByteArray();
   }

   private static FederateHandle federate(RTIambassador rti, byte[] value) throws DecoderException {
      HLAfederateHandle element = ENCODERS.createHLAfederateHandle(rti);
      element.decode(value);
      return element.getValue();
   }

   private static List<FederateHandle> federates(RTIambassador rti, byte[] value) throws DecoderException {
      HLAvariableArray<HLAfederateHandle> array =
         ENCODERS.createHLAvariableArray(index -> ENCODERS.createHLAfederateHandle(rti));
      array.decode(value);
      List<FederateHandle> handles = new ArrayList<>();
      for (HLAfederateHandle element : array) {
         handles.add(element.getValue());
      }
      return handles;
   }

   private static List<String> texts(byte[] value) throws DecoderException {
      HLAvariableArray<HLAunicodeString> array =
         ENCODERS.createHLAvariableArray(index -> ENCODERS.createHLAunicodeString());
      array.decode(value);
      List<String> texts = new ArrayList<>();
      for (HLAunicodeString element : array) {
         texts.add(element.getValue());
      }
      return texts;
   }

   /** An HLAlogicalTime of the MIM: null when it is not defined (an empty array, 11.4.1). */
   private static LogicalTime<?, ?> time(RTIambassador rti, TimeAxis axis, byte[] value) throws DecoderException {
      if (axis == TimeAxis.FLOAT64) {
         HLAlogicalTime<HLAfloat64Time, HLAfloat64Interval> element = ENCODERS.createHLAlogicalTime(rti);
         element.decode(value);
         return element.getValue();
      }
      HLAlogicalTime<HLAinteger64Time, HLAinteger64Interval> element = ENCODERS.createHLAlogicalTime(rti);
      element.decode(value);
      return element.getValue();
   }

   /** An HLAtimeInterval of the MIM: null when it is not defined. */
   private static LogicalTimeInterval<?> interval(RTIambassador rti, TimeAxis axis, byte[] value)
      throws DecoderException {
      if (axis == TimeAxis.FLOAT64) {
         HLAlogicalTimeInterval<HLAfloat64Time, HLAfloat64Interval> element = ENCODERS.createHLAlogicalTimeInterval(rti);
         element.decode(value);
         return element.getValue();
      }
      HLAlogicalTimeInterval<HLAinteger64Time, HLAinteger64Interval> element =
         ENCODERS.createHLAlogicalTimeInterval(rti);
      element.decode(value);
      return element.getValue();
   }

   /** The attribute values of a reflection, by attribute name. */
   private static Map<String, byte[]> attributes(RTIambassador rti, ObjectClassHandle objectClass,
      AttributeHandleValueMap values) throws RTIexception {
      Map<String, byte[]> named = new TreeMap<>();
      for (Map.Entry<AttributeHandle, byte[]> value : values.entrySet()) {
         named.put(rti.getAttributeName(objectClass, value.getKey()), value.getValue());
      }
      return named;
   }

   private static AttributeHandleSet attributeSet(RTIambassador rti, ObjectClassHandle objectClass, List<String> names)
      throws RTIexception {
      AttributeHandleSet set = rti.getAttributeHandleSetFactory().create();
      for (String name : names) {
         set.add(rti.getAttributeHandle(objectClass, name));
      }
      return set;
   }

   /** A received interaction: its class and its parameter values by name. */
   private static final class Received {
      final InteractionClassHandle interactionClass;
      final Map<String, byte[]> values = new TreeMap<>();
      final byte[] tag;
      final FederateHandle producer;

      Received(RTIambassador rti, Recorder.Event event) throws RTIexception {
         assertEquals("receiveInteraction", event.name, event.toString());
         interactionClass = event.argument(0);
         for (Map.Entry<ParameterHandle, byte[]> value : event.<ParameterHandleValueMap>argument(1).entrySet()) {
            values.put(rti.getParameterName(interactionClass, value.getKey()), value.getValue());
         }
         tag = event.argument(2);
         producer = event.argument(4);
      }
   }

   /** A federate that manages the federation execution: it sends requests and adjustments and reads reports. */
   private static final class Manager {
      final Federate federate;
      final RTIambassador rti;
      final Inbox inbox;

      Manager(Federate federate) {
         this.federate = federate;
         this.rti = federate.rti;
         this.inbox = new Inbox(federate);
      }

      InteractionClassHandle sends(String name) throws RTIexception {
         InteractionClassHandle handle = rti.getInteractionClassHandle(name);
         rti.publishInteractionClass(handle);
         return handle;
      }

      InteractionClassHandle reads(String name) throws RTIexception {
         InteractionClassHandle handle = rti.getInteractionClassHandle(name);
         rti.subscribeInteractionClass(handle);
         return handle;
      }

      void send(InteractionClassHandle interactionClass, Map<String, byte[]> values) throws RTIexception {
         ParameterHandleValueMap map = rti.getParameterHandleValueMapFactory().create(values.size());
         for (Map.Entry<String, byte[]> value : values.entrySet()) {
            map.put(rti.getParameterHandle(interactionClass, value.getKey()), value.getValue());
         }
         rti.sendInteraction(interactionClass, map, Fleet.bytes("from the manager"));
      }

      /** The next callback, which has to be a report of the RTI of this class. */
      Received report(InteractionClassHandle expected) throws Exception {
         Received report = new Received(rti, inbox.next());
         assertEquals(rti.getInteractionClassName(expected), rti.getInteractionClassName(report.interactionClass));
         // The RTI sends the reports, without a tag (11.4.1).
         assertEquals(0, report.tag.length);
         assertNotEquals(federate.handle, report.producer);
         return report;
      }

      /** Every report of this class received so far, in order. */
      List<Received> reports(InteractionClassHandle wanted) throws Exception {
         List<Received> found = new ArrayList<>();
         for (Recorder.Event event : inbox.rest()) {
            if (event.name.equals("receiveInteraction") && wanted.equals(event.argument(0))) {
               found.add(new Received(rti, event));
            }
         }
         return found;
      }
   }

   private static Map<String, byte[]> values(Object... namesAndValues) {
      Map<String, byte[]> values = new LinkedHashMap<>();
      for (int i = 0; i < namesAndValues.length; i += 2) {
         values.put((String) namesAndValues[i], (byte[]) namesAndValues[i + 1]);
      }
      return values;
   }

   // ---- 11.2: the object HLAmanager.HLAfederation ----

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void theFederationObjectDescribesTheFederationExecution(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet(), Foms.path("NonRegulatedGrant.xml").toString());
      Manager manager = new Manager(stage.join(federation, "manager"));
      Federate worker = stage.join(federation, "worker");
      RTIambassador rti = manager.rti;
      ObjectClassHandle federationClass = rti.getObjectClassHandle(FEDERATION);
      List<String> names = Arrays.asList("HLAfederationName", "HLAfederatesInFederation", "HLARTIversion",
         "HLAMIMdesignator", "HLAFOMmoduleDesignatorList", "HLAtimeImplementationName", "HLAautoProvide",
         "HLAadvisoriesUseKnownClass", "HLAdelaySubscriptionEvaluation", "HLAnonRegulatedGrant", "HLAallowRelaxedDDM");
      AttributeHandleSet all = attributeSet(rti, federationClass, names);
      rti.subscribeObjectClassAttributes(federationClass, all);
      // One instance, registered by the RTI, which owns its attributes (11.2).
      Recorder.Event discovered = manager.inbox.next("discoverObjectInstance");
      ObjectInstanceHandle instance = discovered.argument(0);
      assertEquals(federationClass, discovered.argument(1));
      FederateHandle producer = discovered.argument(3);
      assertNotEquals(manager.federate.handle, producer);
      assertNotEquals(worker.handle, producer);
      assertEquals(Collections.emptyList(), manager.inbox.names(), "a single federation object");
      rti.queryAttributeOwnership(instance, attributeSet(rti, federationClass, Collections.singletonList("HLAfederationName")));
      assertEquals(instance, manager.inbox.next("attributeIsOwnedByRTI").argument(0));

      rti.requestAttributeValueUpdate(instance, all, Fleet.bytes("asked"));
      Recorder.Event reflected = manager.inbox.next("reflectAttributeValues");
      assertEquals(instance, reflected.argument(0));
      assertEquals(0, reflected.<byte[]>argument(2).length, "the RTI supplies no tag (11.4.1)");
      Map<String, byte[]> values = attributes(rti, federationClass, reflected.argument(1));
      assertEquals(new TreeSet<>(names), values.keySet());
      assertEquals(federation, text(values.get("HLAfederationName")));
      assertEquals(axis.implementation, text(values.get("HLAtimeImplementationName")));
      assertEquals(new HashSet<>(Arrays.asList(manager.federate.handle, worker.handle)),
         new HashSet<>(federates(rti, values.get("HLAfederatesInFederation"))));
      // The switches of the federation execution, from the FOM modules (HLAswitch: 1 is Enabled).
      assertEquals(1, integer(values.get("HLAnonRegulatedGrant")));
      for (String disabled : Arrays.asList("HLAautoProvide", "HLAadvisoriesUseKnownClass",
         "HLAdelaySubscriptionEvaluation", "HLAallowRelaxedDDM")) {
         assertEquals(0, integer(values.get(disabled)), disabled);
      }
      List<String> modules = texts(values.get("HLAFOMmoduleDesignatorList"));
      assertTrue(modules.stream().anyMatch(module -> module.endsWith("Fleet.xml")), modules.toString());
      assertTrue(modules.stream().anyMatch(module -> module.endsWith("NonRegulatedGrant.xml")), modules.toString());
      assertFalse(text(values.get("HLARTIversion")).isEmpty());
      assertFalse(text(values.get("HLAMIMdesignator")).isEmpty());

      // HLAfederatesInFederation is a conditional attribute: reflected, unasked, when a federate joins or
      // leaves (Table 8).
      Federate late = stage.join(federation, "late");
      Recorder.Event joined = manager.inbox.next("reflectAttributeValues");
      assertEquals(instance, joined.argument(0));
      assertEquals(new HashSet<>(Arrays.asList(manager.federate.handle, worker.handle, late.handle)), new HashSet<>(
         federates(rti, attributes(rti, federationClass, joined.argument(1)).get("HLAfederatesInFederation"))));
      worker.rti.resignFederationExecution(ResignAction.NO_ACTION);
      Recorder.Event left = manager.inbox.next("reflectAttributeValues");
      assertEquals(new HashSet<>(Arrays.asList(manager.federate.handle, late.handle)), new HashSet<>(
         federates(rti, attributes(rti, federationClass, left.argument(1)).get("HLAfederatesInFederation"))));
   }

   // ---- 11.2: the objects HLAmanager.HLAfederate ----

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void everyJoinedFederateHasAFederateObject(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Manager manager = new Manager(stage.join(federation, "manager"));
      Federate worker = stage.join(federation, "worker", "worker type", CallbackModel.HLA_EVOKED);
      Inbox working = new Inbox(worker);
      worker.rti.enableTimeRegulation(axis.interval(2));
      working.next("timeRegulationEnabled");
      worker.rti.timeAdvanceRequest(axis.time(5));
      assertEquals(axis.time(5), working.next("timeAdvanceGrant").argument(0));
      RTIambassador rti = manager.rti;
      ObjectClassHandle federateClass = rti.getObjectClassHandle(FEDERATE);
      List<String> names = Arrays.asList("HLAfederateHandle", "HLAfederateName", "HLAfederateType",
         "HLAtimeConstrained", "HLAtimeRegulating", "HLAfederateState", "HLAtimeManagerState", "HLAlogicalTime",
         "HLAlookahead", "HLAGALT", "HLAautomaticResignAction");
      AttributeHandleSet all = attributeSet(rti, federateClass, names);
      rti.subscribeObjectClassAttributes(federateClass, all);
      // One object per joined federate, the manager's own included.
      List<ObjectInstanceHandle> objects = new ArrayList<>();
      for (int i = 0; i < 2; i++) {
         Recorder.Event discovered = manager.inbox.next("discoverObjectInstance");
         assertEquals(federateClass, discovered.argument(1));
         objects.add(discovered.argument(0));
      }
      assertEquals(Collections.emptyList(), manager.inbox.names());
      Map<FederateHandle, Map<String, byte[]>> byFederate = new HashMap<>();
      Map<FederateHandle, ObjectInstanceHandle> objectOf = new HashMap<>();
      for (ObjectInstanceHandle object : objects) {
         rti.requestAttributeValueUpdate(object, all, new byte[0]);
         Recorder.Event reflected = manager.inbox.next("reflectAttributeValues");
         assertEquals(object, reflected.argument(0));
         Map<String, byte[]> values = attributes(rti, federateClass, reflected.argument(1));
         assertEquals(new TreeSet<>(names), values.keySet());
         FederateHandle handle = federate(rti, values.get("HLAfederateHandle"));
         byFederate.put(handle, values);
         objectOf.put(handle, object);
      }
      assertEquals(new HashSet<>(Arrays.asList(manager.federate.handle, worker.handle)), byFederate.keySet());

      Map<String, byte[]> ofWorker = byFederate.get(worker.handle);
      assertEquals("worker", text(ofWorker.get("HLAfederateName")));
      assertEquals("worker type", text(ofWorker.get("HLAfederateType")));
      assertTrue(bool(ofWorker.get("HLAtimeRegulating")));
      assertFalse(bool(ofWorker.get("HLAtimeConstrained")));
      assertEquals(1, integer(ofWorker.get("HLAfederateState")), "ActiveFederate");
      assertEquals(0, integer(ofWorker.get("HLAtimeManagerState")), "TimeGranted");
      assertEquals(axis.time(5), time(rti, axis, ofWorker.get("HLAlogicalTime")));
      assertEquals(axis.interval(2), interval(rti, axis, ofWorker.get("HLAlookahead")));
      // No other federate regulates: its GALT is undefined, an empty array (11.4.1).
      assertNull(time(rti, axis, ofWorker.get("HLAGALT")));
      // The default automatic resign directive (1516.2): CancelPendingAcquisitionsThenDeleteObjectInstances
      // ThenDivestOwnership, enumerator 4 of HLAresignAction.
      assertEquals(4, integer(ofWorker.get("HLAautomaticResignAction")));
      Map<String, byte[]> ofManager = byFederate.get(manager.federate.handle);
      assertEquals("manager", text(ofManager.get("HLAfederateName")));
      assertFalse(bool(ofManager.get("HLAtimeRegulating")));
      assertEquals(axis.time(0), time(rti, axis, ofManager.get("HLAlogicalTime")));
      assertNull(interval(rti, axis, ofManager.get("HLAlookahead")), "it does not regulate");
      assertEquals(axis.time(7), time(rti, axis, ofManager.get("HLAGALT")), "the worker at 5, lookahead 2");

      // A conditional attribute is reflected, unasked, when it changes (Table 8).
      worker.rti.enableTimeConstrained();
      working.next("timeConstrainedEnabled");
      Recorder.Event changed = manager.inbox.next("reflectAttributeValues");
      assertEquals(objectOf.get(worker.handle), changed.argument(0));
      Map<String, byte[]> update = attributes(rti, federateClass, changed.argument(1));
      assertEquals(Collections.singleton("HLAtimeConstrained"), update.keySet());
      assertTrue(bool(update.get("HLAtimeConstrained")));
      // A federate that resigns: its object is removed.
      worker.rti.resignFederationExecution(ResignAction.NO_ACTION);
      assertEquals(objectOf.get(worker.handle), manager.inbox.next("removeObjectInstance").argument(0));
      assertEquals(Collections.emptyList(), manager.inbox.names());
   }

   // ---- 11.3: requests and their reports ----

   @Test
   void requestsAreAnsweredByTheirReports() throws Exception {
      String federation = stage.fleet();
      Manager manager = new Manager(stage.join(federation, "manager"));
      Inbox worker = new Inbox(stage.join(federation, "worker"));
      RTIambassador rti = manager.rti;
      Fleet fleet = new Fleet(rti);

      // Of the federation: its synchronization points, and the status of one by federate.
      InteractionClassHandle points = manager.sends("HLAmanager.HLAfederation.HLArequest.HLArequestSynchronizationPoints");
      InteractionClassHandle pointsReport =
         manager.reads("HLAmanager.HLAfederation.HLAreport.HLAreportSynchronizationPoints");
      manager.send(points, values());
      assertEquals(Collections.emptyList(), texts(manager.report(pointsReport).values.get("HLAsyncPoints")));
      worker.federate.rti.registerFederationSynchronizationPoint("Ready", new byte[0]);
      worker.next("synchronizationPointRegistrationSucceeded");
      rti.registerFederationSynchronizationPoint("水", new byte[0]);
      manager.inbox.next("announceSynchronizationPoint");
      manager.inbox.next("synchronizationPointRegistrationSucceeded");
      manager.inbox.next("announceSynchronizationPoint");
      rti.synchronizationPointAchieved("Ready");
      manager.send(points, values());
      assertEquals(new HashSet<>(Arrays.asList("Ready", "水")),
         new HashSet<>(texts(manager.report(pointsReport).values.get("HLAsyncPoints"))));

      InteractionClassHandle status =
         manager.sends("HLAmanager.HLAfederation.HLArequest.HLArequestSynchronizationPointStatus");
      InteractionClassHandle statusReport =
         manager.reads("HLAmanager.HLAfederation.HLAreport.HLAreportSynchronizationPointStatus");
      manager.send(status, values("HLAsyncPointName", encoded("Ready")));
      Received answer = manager.report(statusReport);
      assertEquals("Ready", text(answer.values.get("HLAsyncPointName")));
      // HLAsyncPointFederate records: the federate, then its HLAsyncPointStatus.
      HLAvariableArray<HLAfixedRecord> records = ENCODERS.createHLAvariableArray(index -> {
         HLAfixedRecord record = ENCODERS.createHLAfixedRecord();
         record.add(ENCODERS.createHLAfederateHandle(rti));
         record.add(ENCODERS.createHLAinteger32BE());
         return record;
      });
      records.decode(answer.values.get("HLAsyncPointFederates"));
      Map<FederateHandle, Integer> statuses = new HashMap<>();
      for (HLAfixedRecord record : records) {
         statuses.put(((HLAfederateHandle) record.get(0)).getValue(), ((HLAinteger32BE) record.get(1)).getValue());
      }
      Map<FederateHandle, Integer> expected = new HashMap<>();
      expected.put(manager.federate.handle, 3); // WaitingForRestOfFederation: achieved
      expected.put(worker.federate.handle, 2); // MovingToSyncPoint: announced
      assertEquals(expected, statuses);
      worker.rest();

      // Of a federate: what it publishes, in three reports (Table 20).
      worker.federate.rti.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
      worker.federate.rti.publishInteractionClass(fleet.hail);
      InteractionClassHandle publications = manager.sends(REQUEST + "HLArequestPublications");
      InteractionClassHandle objectClasses = manager.reads(REPORT + "HLAreportObjectClassPublication");
      InteractionClassHandle interactions = manager.reads(REPORT + "HLAreportInteractionPublication");
      InteractionClassHandle directed = manager.reads(REPORT + "HLAreportDirectedInteractionPublication");
      manager.send(publications, values("HLAfederate", encoded(rti, worker.federate.handle)));
      Received ofClasses = manager.report(objectClasses);
      assertEquals(worker.federate.handle, federate(rti, ofClasses.values.get("HLAfederate")));
      assertEquals(1, integer(ofClasses.values.get("HLAnumberOfClasses")));
      HLAobjectClassHandle objectClass = ENCODERS.createHLAobjectClassHandle(rti);
      objectClass.decode(ofClasses.values.get("HLAobjectClass"));
      assertEquals(fleet.vehicle, objectClass.getValue());
      HLAvariableArray<HLAattributeHandle> attributeList =
         ENCODERS.createHLAvariableArray(index -> ENCODERS.createHLAattributeHandle(rti));
      attributeList.decode(ofClasses.values.get("HLAattributeList"));
      Set<AttributeHandle> published = new HashSet<>();
      for (HLAattributeHandle element : attributeList) {
         published.add(element.getValue());
      }
      // HLAprivilegeToDeleteObject is published implicitly with any attribute of the class (5.1.2).
      AttributeHandle privilege = rti.getAttributeHandle(fleet.vehicle, "HLAprivilegeToDeleteObject");
      assertEquals(new HashSet<>(Arrays.asList(fleet.name, privilege)), published);
      Received ofInteractions = manager.report(interactions);
      HLAvariableArray<HLAinteractionClassHandle> interactionList =
         ENCODERS.createHLAvariableArray(index -> ENCODERS.createHLAinteractionClassHandle(rti));
      interactionList.decode(ofInteractions.values.get("HLAinteractionClassList"));
      assertEquals(1, interactionList.size());
      assertEquals(fleet.hail, interactionList.get(0).getValue());
      Received ofDirected = manager.report(directed);
      assertEquals(0, integer(ofDirected.values.get("HLAnumberOfClasses")));
      assertEquals(Collections.emptyList(), manager.inbox.names());
      assertEquals(Collections.emptyList(), worker.names(), "the federate asked about is not told");
   }

   // ---- 11.3: adjustments ----

   @Test
   void adjustmentsSetTheSwitchesOfAFederateAndOfTheFederation() throws Exception {
      String federation = stage.fleet();
      Manager manager = new Manager(stage.join(federation, "manager"));
      Federate worker = stage.join(federation, "worker");
      RTIambassador rti = manager.rti;
      InteractionClassHandle exceptions = manager.reads(REPORT + "HLAreportMOMexception");
      InteractionClassHandle switches = manager.sends(ADJUST + "HLAsetSwitches");
      // Only the switches supplied, of the federate designated (HLAswitch: 1 is Enabled; HLAresignAction:
      // 1 is DeleteObjectInstances).
      manager.send(switches, values("HLAfederate", encoded(rti, worker.handle), "HLAattributeScopeAdvisory", encoded(1),
         "HLAautomaticResignAction", encoded(1)));
      assertTrue(worker.rti.getAttributeScopeAdvisorySwitch());
      assertSame(ResignAction.DELETE_OBJECTS, worker.rti.getAutomaticResignDirective());
      assertFalse(worker.rti.getExceptionReportingSwitch());
      assertFalse(rti.getAttributeScopeAdvisorySwitch());
      assertSame(ResignAction.CANCEL_THEN_DELETE_THEN_DIVEST, rti.getAutomaticResignDirective());
      // The switch of the federation execution that the MOM sets, for every federate (11.3).
      assertFalse(worker.rti.getAutoProvideSwitch());
      manager.send(manager.sends("HLAmanager.HLAfederation.HLAadjust.HLAsetSwitches"), values("HLAautoProvide", encoded(1)));
      assertTrue(worker.rti.getAutoProvideSwitch());
      assertTrue(rti.getAutoProvideSwitch());
      assertEquals(Collections.emptyList(), manager.reports(exceptions), "both were accepted");
   }

   @Test
   void aRequestTheRtiCannotAnswerIsReportedAsAMomException() throws Exception {
      String federation = stage.fleet();
      Manager manager = new Manager(stage.join(federation, "manager"));
      Federate worker = stage.join(federation, "worker");
      Federate gone = stage.join(federation, "gone");
      RTIambassador rti = manager.rti;
      InteractionClassHandle exceptions = manager.reads(REPORT + "HLAreportMOMexception");
      InteractionClassHandle publications = manager.sends(REQUEST + "HLArequestPublications");
      InteractionClassHandle switches = manager.sends(ADJUST + "HLAsetSwitches");
      // Without the federate it is about: a parameter error, reported about the sender (11.4.1, Table 20).
      manager.send(publications, values());
      Received missing = manager.report(exceptions);
      assertEquals(manager.federate.handle, federate(rti, missing.values.get("HLAfederate")));
      assertEquals("HLAinteractionRoot." + REQUEST + "HLArequestPublications", text(missing.values.get("HLAservice")));
      assertTrue(text(missing.values.get("HLAexception")).contains("HLAfederate"), text(missing.values.get("HLAexception")));
      assertTrue(bool(missing.values.get("HLAparameterError")));
      // A federate that is no member any more: well-formed, so no parameter error.
      gone.rti.resignFederationExecution(ResignAction.NO_ACTION);
      manager.send(publications, values("HLAfederate", encoded(rti, gone.handle)));
      Received notJoined = manager.report(exceptions);
      assertFalse(text(notJoined.values.get("HLAexception")).isEmpty());
      assertFalse(bool(notJoined.values.get("HLAparameterError")));
      // An adjustment with a value that is no enumerator of HLAswitch changes nothing.
      manager.send(switches, values("HLAfederate", encoded(rti, worker.handle), "HLAattributeScopeAdvisory", encoded(2)));
      Received refused = manager.report(exceptions);
      assertEquals("HLAinteractionRoot." + ADJUST + "HLAsetSwitches", text(refused.values.get("HLAservice")));
      assertTrue(bool(refused.values.get("HLAparameterError")));
      assertFalse(worker.rti.getAttributeScopeAdvisorySwitch());
      assertEquals(Collections.emptyList(), manager.inbox.names());
   }

   // ---- 11.4, 11.5: reports the RTI sends of its own ----

   @Test
   void serviceInvocationsAndExceptionsOfAFederateAreReported() throws Exception {
      String federation = stage.fleet();
      Manager manager = new Manager(stage.join(federation, "manager"));
      Federate worker = stage.join(federation, "worker");
      RTIambassador rti = manager.rti;
      InteractionClassHandle invocations = manager.reads(REPORT + "HLAreportServiceInvocation");
      InteractionClassHandle exceptions = manager.reads(REPORT + "HLAreportException");
      worker.rti.getFederateHandle("manager");
      assertEquals(Collections.emptyList(), manager.reports(invocations), "the switch is disabled");

      worker.rti.setServiceReportingSwitch(true);
      manager.inbox.rest();
      assertEquals(manager.federate.handle, worker.rti.getFederateHandle("manager"));
      List<Received> reported = manager.reports(invocations);
      assertEquals(1, reported.size(), "one report per invocation");
      Received invocation = reported.get(0);
      assertEquals(worker.handle, federate(rti, invocation.values.get("HLAfederate")));
      assertEquals("GetFederateHandle", text(invocation.values.get("HLAservice")));
      assertTrue(bool(invocation.values.get("HLAsuccessIndicator")));
      // The service of another federate is not reported.
      rti.getFederateHandle("worker");
      assertEquals(Collections.emptyList(), manager.reports(invocations));

      // An exception is reported when its switch is enabled (11.5).
      InteractionClassHandle known = new Fleet(worker.rti).hail;
      byte[] hail = new byte[known.encodedLength()];
      known.encode(hail, 0);
      hail[0] = 0x7f;
      InteractionClassHandle never = worker.rti.getInteractionClassHandleFactory().decode(hail, 0);
      worker.rti.setServiceReportingSwitch(false);
      worker.rti.setExceptionReportingSwitch(true);
      manager.inbox.rest();
      assertThrows(InteractionClassNotDefined.class, () -> worker.rti.publishInteractionClass(never));
      List<Received> failures = manager.reports(exceptions);
      assertEquals(1, failures.size());
      assertEquals(worker.handle, federate(rti, failures.get(0).values.get("HLAfederate")));
      assertEquals("PublishInteractionClass", text(failures.get(0).values.get("HLAservice")));
      assertTrue(text(failures.get(0).values.get("HLAexception")).startsWith("InteractionClassNotDefined"),
         text(failures.get(0).values.get("HLAexception")));
   }

   @ParameterizedTest
   @EnumSource(TimeAxis.class)
   void aLostFederateIsReportedThenRemoved(TimeAxis axis) throws Exception {
      String federation = stage.federation(axis.implementation, Foms.fleet());
      Manager manager = new Manager(stage.join(federation, "manager"));
      Federate worker = stage.join(federation, "worker");
      worker.rti.timeAdvanceRequest(axis.time(3));
      new Inbox(worker).next("timeAdvanceGrant");
      RTIambassador rti = manager.rti;
      InteractionClassHandle lost = manager.reads(REPORT + "HLAreportFederateLost");
      ObjectClassHandle federateClass = rti.getObjectClassHandle(FEDERATE);
      AttributeHandleSet handleOnly = attributeSet(rti, federateClass, Collections.singletonList("HLAfederateHandle"));
      rti.subscribeObjectClassAttributes(federateClass, handleOnly);
      List<ObjectInstanceHandle> objects = Arrays.asList(manager.inbox.next("discoverObjectInstance").argument(0),
         manager.inbox.next("discoverObjectInstance").argument(0));
      Map<FederateHandle, ObjectInstanceHandle> objectOf = new HashMap<>();
      for (ObjectInstanceHandle object : objects) {
         rti.requestAttributeValueUpdate(object, handleOnly, new byte[0]);
         Recorder.Event reflected = manager.inbox.next("reflectAttributeValues");
         objectOf.put(federate(rti, attributes(rti, federateClass, reflected.argument(1)).get("HLAfederateHandle")), object);
      }

      // The connection ends without Resign Federation Execution: the RTI reports the federate lost, with its
      // logical time, then resigns it (4.1.6, 11.4.1).
      worker.rti.close();
      Received report = manager.report(lost);
      assertEquals(worker.handle, federate(rti, report.values.get("HLAfederate")));
      assertEquals("worker", text(report.values.get("HLAfederateName")));
      assertEquals(axis.time(3), time(rti, axis, report.values.get("HLAtimeStamp")));
      assertFalse(text(report.values.get("HLAfaultDescription")).isEmpty());
      assertEquals(objectOf.get(worker.handle), manager.inbox.next("removeObjectInstance").argument(0));
      assertEquals(Collections.emptyList(), manager.inbox.names());
   }
}
