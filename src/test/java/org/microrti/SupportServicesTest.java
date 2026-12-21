package org.microrti;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.AttributeHandle;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.DimensionHandle;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.MessageRetractionHandle;
import hla.rti1516_2025.ObjectClassHandle;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.OrderType;
import hla.rti1516_2025.ParameterHandle;
import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.RangeBounds;
import hla.rti1516_2025.RegionHandle;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.ServiceGroup;
import hla.rti1516_2025.TransportationTypeHandle;
import hla.rti1516_2025.TransportationTypeHandleFactory;
import hla.rti1516_2025.exceptions.AttributeNotDefined;
import hla.rti1516_2025.exceptions.CallNotAllowedFromWithinCallback;
import hla.rti1516_2025.exceptions.CouldNotDecode;
import hla.rti1516_2025.exceptions.FederateHandleNotKnown;
import hla.rti1516_2025.exceptions.FederateNotExecutionMember;
import hla.rti1516_2025.exceptions.InteractionParameterNotDefined;
import hla.rti1516_2025.exceptions.InvalidAttributeHandle;
import hla.rti1516_2025.exceptions.InvalidDimensionHandle;
import hla.rti1516_2025.exceptions.InvalidFederateHandle;
import hla.rti1516_2025.exceptions.InvalidInteractionClassHandle;
import hla.rti1516_2025.exceptions.InvalidObjectClassHandle;
import hla.rti1516_2025.exceptions.InvalidObjectInstanceHandle;
import hla.rti1516_2025.exceptions.InvalidOrderName;
import hla.rti1516_2025.exceptions.InvalidParameterHandle;
import hla.rti1516_2025.exceptions.InvalidRangeBound;
import hla.rti1516_2025.exceptions.InvalidRegion;
import hla.rti1516_2025.exceptions.InvalidTransportationName;
import hla.rti1516_2025.exceptions.InvalidTransportationTypeHandle;
import hla.rti1516_2025.exceptions.InvalidUpdateRateDesignator;
import hla.rti1516_2025.exceptions.NameNotFound;
import hla.rti1516_2025.exceptions.NotConnected;
import hla.rti1516_2025.exceptions.ObjectInstanceNotKnown;
import hla.rti1516_2025.exceptions.RTIexception;
import hla.rti1516_2025.exceptions.RegionDoesNotContainSpecifiedDimension;
import hla.rti1516_2025.exceptions.RegionNotCreatedByThisFederate;
import hla.rti1516_2025.exceptions.ReportServiceInvocationsAreSubscribed;
import hla.rti1516_2025.exceptions.RestoreInProgress;
import hla.rti1516_2025.exceptions.SaveInProgress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.IntSupplier;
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
 * Support services (clause 10 of IEEE Std 1516.1-2025) between federates of one process on an embedded RTI,
 * through the standard API: names and handles in both directions with every refusal, update rates,
 * dimensions and regions, normalization, the switches read from the FOM and set by the federate, the handle
 * factories, Evoke Callback and Evoke Multiple Callbacks with their durations, Enable and Disable Callbacks,
 * and every service of the clause in a save, in a restore and outside a federation execution.
 */
class SupportServicesTest {
   /** Too short for a handle of any kind of the RTI. */
   private static final byte[] MALFORMED = {1, 2};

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

   /** The encoded form of a handle, by its two methods of the standard API. */
   private static byte[] encoded(IntSupplier length, BiConsumer<byte[], Integer> encode) {
      byte[] bytes = new byte[length.getAsInt()];
      encode.accept(bytes, 0);
      return bytes;
   }

   /** The bytes of a handle of the same kind, with a value far beyond those the RTI gave. */
   private static byte[] never(byte[] encoded) {
      byte[] changed = encoded.clone();
      changed[0] = 0x7f;
      return changed;
   }

   /** A FOM module that has only a switches table, written to a file. */
   private static String switchesModule(Path directory, String name, String table) throws Exception {
      String module = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
         + "<objectModel xmlns=\"http://standards.ieee.org/IEEE1516-2025\">\n"
         + "  <modelIdentification><name>" + name + "</name><type>FOM</type><version>1.0</version>"
         + "<description>Switches of a test</description></modelIdentification>\n"
         + "  <switches>" + table + "</switches>\n</objectModel>\n";
      return Files.write(directory.resolve(name + ".xml"), module.getBytes(StandardCharsets.UTF_8)).toString();
   }

   /** The thirteen on/off switches of the switches table, in the order of the OMT schema. */
   private static final List<String> SWITCHES = Arrays.asList("autoProvide", "conveyRegionDesignatorSets",
      "attributeScopeAdvisory", "attributeRelevanceAdvisory", "objectClassRelevanceAdvisory",
      "interactionRelevanceAdvisory", "serviceReporting", "exceptionReporting", "delaySubscriptionEvaluation",
      "nonRegulatedGrant", "allowRelaxedDDM", "advisoriesUseKnownClass", "sendServiceReportsToFile");

   /** What the thirteen getters of 10.34 to 10.56 read, by the name of the switch in the switches table. */
   private static Map<String, Boolean> switches(RTIambassador rti) throws RTIexception {
      Map<String, Boolean> values = new LinkedHashMap<>();
      values.put("autoProvide", rti.getAutoProvideSwitch());
      values.put("conveyRegionDesignatorSets", rti.getConveyRegionDesignatorSetsSwitch());
      values.put("attributeScopeAdvisory", rti.getAttributeScopeAdvisorySwitch());
      values.put("attributeRelevanceAdvisory", rti.getAttributeRelevanceAdvisorySwitch());
      values.put("objectClassRelevanceAdvisory", rti.getObjectClassRelevanceAdvisorySwitch());
      values.put("interactionRelevanceAdvisory", rti.getInteractionRelevanceAdvisorySwitch());
      values.put("serviceReporting", rti.getServiceReportingSwitch());
      values.put("exceptionReporting", rti.getExceptionReportingSwitch());
      values.put("delaySubscriptionEvaluation", rti.getDelaySubscriptionEvaluationSwitch());
      values.put("nonRegulatedGrant", rti.getNonRegulatedGrantSwitch());
      values.put("allowRelaxedDDM", rti.getAllowRelaxedDDMSwitch());
      values.put("advisoriesUseKnownClass", rti.getAdvisoriesUseKnownClassSwitch());
      values.put("sendServiceReportsToFile", rti.getSendServiceReportsToFileSwitch());
      return values;
   }

   private interface Setter {
      void set(RTIambassador rti, boolean value) throws RTIexception;
   }

   /** The eight switches a federate sets for itself (10.35 to 10.51), by their name in the switches table. */
   private static Map<String, Setter> setters() {
      Map<String, Setter> setters = new LinkedHashMap<>();
      setters.put("objectClassRelevanceAdvisory", RTIambassador::setObjectClassRelevanceAdvisorySwitch);
      setters.put("attributeRelevanceAdvisory", RTIambassador::setAttributeRelevanceAdvisorySwitch);
      setters.put("attributeScopeAdvisory", RTIambassador::setAttributeScopeAdvisorySwitch);
      setters.put("interactionRelevanceAdvisory", RTIambassador::setInteractionRelevanceAdvisorySwitch);
      setters.put("conveyRegionDesignatorSets", RTIambassador::setConveyRegionDesignatorSetsSwitch);
      setters.put("serviceReporting", RTIambassador::setServiceReportingSwitch);
      setters.put("exceptionReporting", RTIambassador::setExceptionReportingSwitch);
      setters.put("sendServiceReportsToFile", RTIambassador::setSendServiceReportsToFileSwitch);
      return setters;
   }

   /** The handles that make every service of the clause succeed for the federate that owns them. */
   private static final class Catalogue {
      final Fleet fleet;
      final FederateHandle federate;
      final ObjectInstanceHandle instance;
      final TransportationTypeHandle reliable;
      final RegionHandle region;

      Catalogue(Federate owner, Inbox inbox) throws Exception {
         RTIambassador rti = owner.rti;
         fleet = new Fleet(rti);
         federate = owner.handle;
         rti.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
         rti.reserveObjectInstanceName("T1");
         inbox.next("objectInstanceNameReservationSucceeded");
         instance = rti.registerObjectInstance(fleet.vehicle, "T1");
         reliable = rti.getTransportationTypeHandle("HLAreliable");
         region = fleet.region(0, 2);
      }

      /** The fifty-five services 10.2 to 10.56, invoked by this RTI ambassador, by clause number. */
      Map<String, Executable> services(RTIambassador rti) {
         Map<String, Executable> services = new LinkedHashMap<>();
         services.put("10.2", () -> rti.getFederateHandle("owner"));
         services.put("10.3", () -> rti.getFederateName(federate));
         services.put("10.4", () -> rti.getObjectClassHandle("Vehicle"));
         services.put("10.5", () -> rti.getObjectClassName(fleet.vehicle));
         services.put("10.6", () -> rti.getKnownObjectClassHandle(instance));
         services.put("10.7", () -> rti.getObjectInstanceHandle("T1"));
         services.put("10.8", () -> rti.getObjectInstanceName(instance));
         services.put("10.9", () -> rti.getAttributeHandle(fleet.vehicle, "Name"));
         services.put("10.10", () -> rti.getAttributeName(fleet.vehicle, fleet.name));
         services.put("10.11", () -> rti.getUpdateRateValue("Fast"));
         services.put("10.12", () -> rti.getUpdateRateValueForAttribute(instance, fleet.name));
         services.put("10.13", () -> rti.getInteractionClassHandle("Hail"));
         services.put("10.14", () -> rti.getInteractionClassName(fleet.hail));
         services.put("10.15", () -> rti.getParameterHandle(fleet.hail, "Text"));
         services.put("10.16", () -> rti.getParameterName(fleet.hail, fleet.text));
         services.put("10.17", () -> rti.getOrderType("Receive"));
         services.put("10.18", () -> rti.getOrderName(OrderType.RECEIVE));
         services.put("10.19", () -> rti.getTransportationTypeHandle("HLAreliable"));
         services.put("10.20", () -> rti.getTransportationTypeName(reliable));
         services.put("10.21", () -> rti.getAvailableDimensionsForObjectClass(fleet.vehicle));
         services.put("10.22", () -> rti.getAvailableDimensionsForInteractionClass(fleet.hail));
         services.put("10.23", () -> rti.getDimensionHandle("Sector"));
         services.put("10.24", () -> rti.getDimensionName(fleet.sector));
         services.put("10.25", () -> rti.getDimensionUpperBound(fleet.sector));
         services.put("10.26", () -> rti.getDimensionHandleSet(region));
         services.put("10.27", () -> rti.getRangeBounds(region, fleet.sector));
         services.put("10.28", () -> rti.setRangeBounds(region, fleet.sector, new RangeBounds(0, 2)));
         services.put("10.29", () -> rti.normalizeServiceGroup(ServiceGroup.SUPPORT_SERVICES));
         services.put("10.30", () -> rti.normalizeFederateHandle(federate));
         services.put("10.31", () -> rti.normalizeObjectClassHandle(fleet.vehicle));
         services.put("10.32", () -> rti.normalizeInteractionClassHandle(fleet.hail));
         services.put("10.33", () -> rti.normalizeObjectInstanceHandle(instance));
         services.put("10.34", rti::getObjectClassRelevanceAdvisorySwitch);
         services.put("10.35", () -> rti.setObjectClassRelevanceAdvisorySwitch(false));
         services.put("10.36", rti::getAttributeRelevanceAdvisorySwitch);
         services.put("10.37", () -> rti.setAttributeRelevanceAdvisorySwitch(false));
         services.put("10.38", rti::getAttributeScopeAdvisorySwitch);
         services.put("10.39", () -> rti.setAttributeScopeAdvisorySwitch(false));
         services.put("10.40", rti::getInteractionRelevanceAdvisorySwitch);
         services.put("10.41", () -> rti.setInteractionRelevanceAdvisorySwitch(false));
         services.put("10.42", rti::getConveyRegionDesignatorSetsSwitch);
         services.put("10.43", () -> rti.setConveyRegionDesignatorSetsSwitch(false));
         services.put("10.44", rti::getAutomaticResignDirective);
         services.put("10.45", () -> rti.setAutomaticResignDirective(ResignAction.CANCEL_THEN_DELETE_THEN_DIVEST));
         services.put("10.46", rti::getServiceReportingSwitch);
         services.put("10.47", () -> rti.setServiceReportingSwitch(false));
         services.put("10.48", rti::getExceptionReportingSwitch);
         services.put("10.49", () -> rti.setExceptionReportingSwitch(false));
         services.put("10.50", rti::getSendServiceReportsToFileSwitch);
         services.put("10.51", () -> rti.setSendServiceReportsToFileSwitch(false));
         services.put("10.52", rti::getAutoProvideSwitch);
         services.put("10.53", rti::getDelaySubscriptionEvaluationSwitch);
         services.put("10.54", rti::getAdvisoriesUseKnownClassSwitch);
         services.put("10.55", rti::getAllowRelaxedDDMSwitch);
         services.put("10.56", rti::getNonRegulatedGrantSwitch);
         return services;
      }
   }

   /** Every service of the map raises this exception, or none when it is null and the service not listed. */
   private static void expect(Map<String, Executable> services, Class<? extends Throwable> expected,
      Set<String> concerned, String state) throws Throwable {
      for (Map.Entry<String, Executable> service : services.entrySet()) {
         String what = service.getKey() + " " + state;
         if (concerned.contains(service.getKey())) {
            assertThrows(expected, service.getValue(), what);
         } else {
            try {
               service.getValue().execute();
            } catch (RTIexception e) {
               throw new AssertionError(what + ": " + e, e);
            }
         }
      }
   }

   // ---- 10.2, 10.3, 10.30: federates ----

   @Test
   void federatesAreFoundByNameAndByHandle() throws Exception {
      String federation = stage.fleet();
      Federate a = stage.join(federation, "a");
      Federate b = stage.join(federation, "b");
      Federate leaving = stage.join(federation, "leaving");
      for (Federate asker : Arrays.asList(a, b)) {
         assertEquals(b.handle, asker.rti.getFederateHandle("b"));
         assertEquals("a", asker.rti.getFederateName(a.handle));
      }
      for (String name : Arrays.asList("B", "", "c", "a ")) {
         assertThrows(NameNotFound.class, () -> a.rti.getFederateHandle(name), name);
      }
      // A handle never given by this federation execution, and one too short.
      FederateHandle never = a.rti.getFederateHandleFactory().decode(never(encoded(a.handle::encodedLength,
         a.handle::encode)), 0);
      FederateHandle malformed = a.rti.getFederateHandleFactory().decode(MALFORMED, 0);
      for (FederateHandle invalid : Arrays.asList(never, malformed)) {
         assertThrows(InvalidFederateHandle.class, () -> a.rti.getFederateName(invalid));
         assertThrows(InvalidFederateHandle.class, () -> a.rti.normalizeFederateHandle(invalid));
      }
      // 10.30: one point per federate, the same whoever asks.
      long pointOfA = a.rti.normalizeFederateHandle(a.handle);
      assertNotEquals(pointOfA, a.rti.normalizeFederateHandle(b.handle));
      assertEquals(pointOfA, b.rti.normalizeFederateHandle(a.handle));
      long pointOfLeaving = a.rti.normalizeFederateHandle(leaving.handle);
      // A federate that has left: its name is free, its handle is not known any more, but it is still a
      // handle of the federation execution (10.3, 10.30).
      leaving.rti.resignFederationExecution(ResignAction.NO_ACTION);
      assertThrows(NameNotFound.class, () -> a.rti.getFederateHandle("leaving"));
      assertThrows(FederateHandleNotKnown.class, () -> a.rti.getFederateName(leaving.handle));
      assertEquals(pointOfLeaving, a.rti.normalizeFederateHandle(leaving.handle));
   }

   // ---- 10.4, 10.5, 10.9, 10.10, 10.31: object classes and attributes ----

   @Test
   void objectClassesAndAttributesAreFoundByNameAndByHandle() throws Exception {
      String federation = stage.fleet();
      Federate a = stage.join(federation, "a");
      Federate b = stage.join(federation, "b");
      RTIambassador rti = a.rti;
      Fleet fleet = new Fleet(rti);
      // The root is optional in a name; every federate gets the same handle.
      assertEquals(fleet.truck, rti.getObjectClassHandle("HLAobjectRoot.Vehicle.Truck"));
      assertEquals(fleet.truck, b.rti.getObjectClassHandle("Vehicle.Truck"));
      assertEquals("HLAobjectRoot.Vehicle.Truck", rti.getObjectClassName(fleet.truck));
      ObjectClassHandle root = rti.getObjectClassHandle("HLAobjectRoot");
      assertEquals("HLAobjectRoot", rti.getObjectClassName(root));
      for (String name : Arrays.asList("Truck", "vehicle", "", "Hail", "Vehicle.", "HLAobjectRoot.Truck")) {
         assertThrows(NameNotFound.class, () -> rti.getObjectClassHandle(name), name);
      }
      // An inherited attribute has one handle at every class.
      assertEquals(fleet.name, rti.getAttributeHandle(fleet.truck, "Name"));
      AttributeHandle privilege = rti.getAttributeHandle(root, "HLAprivilegeToDeleteObject");
      assertEquals(privilege, rti.getAttributeHandle(fleet.truck, "HLAprivilegeToDeleteObject"));
      assertEquals("Load", rti.getAttributeName(fleet.truck, fleet.load));
      assertEquals("Position", rti.getAttributeName(fleet.truck, fleet.position));
      assertEquals("HLAprivilegeToDeleteObject", rti.getAttributeName(fleet.vehicle, privilege));
      // An attribute of a subclass, the wrong case, no name.
      for (String name : Arrays.asList("Load", "name", "")) {
         assertThrows(NameNotFound.class, () -> rti.getAttributeHandle(fleet.vehicle, name), name);
      }
      assertThrows(AttributeNotDefined.class, () -> rti.getAttributeName(fleet.vehicle, fleet.load));
      AttributeHandle noAttribute = rti.getAttributeHandleFactory()
         .decode(never(encoded(fleet.load::encodedLength, fleet.load::encode)), 0);
      assertThrows(InvalidAttributeHandle.class, () -> rti.getAttributeName(fleet.vehicle, noAttribute));
      ObjectClassHandle noClass = rti.getObjectClassHandleFactory()
         .decode(never(encoded(fleet.vehicle::encodedLength, fleet.vehicle::encode)), 0);
      ObjectClassHandle malformed = rti.getObjectClassHandleFactory().decode(MALFORMED, 0);
      for (ObjectClassHandle invalid : Arrays.asList(noClass, malformed)) {
         assertThrows(InvalidObjectClassHandle.class, () -> rti.getObjectClassName(invalid));
         assertThrows(InvalidObjectClassHandle.class, () -> rti.getAttributeHandle(invalid, "Name"));
         // The class is listed after the attribute (1.6).
         assertThrows(InvalidObjectClassHandle.class, () -> rti.getAttributeName(invalid, noAttribute));
         assertThrows(InvalidObjectClassHandle.class, () -> rti.getAttributeName(invalid, fleet.load));
         assertThrows(InvalidObjectClassHandle.class, () -> rti.getAvailableDimensionsForObjectClass(invalid));
         assertThrows(InvalidObjectClassHandle.class, () -> rti.normalizeObjectClassHandle(invalid));
      }
      // 10.31: one point per class, the same whoever asks.
      long vehicle = rti.normalizeObjectClassHandle(fleet.vehicle);
      assertNotEquals(vehicle, rti.normalizeObjectClassHandle(fleet.truck));
      assertEquals(vehicle, b.rti.normalizeObjectClassHandle(fleet.vehicle));
   }

   // ---- 10.6 to 10.8, 10.33: object instances ----

   @Test
   void objectInstancesAreFoundThroughWhatTheFederateKnows() throws Exception {
      String federation = stage.fleet();
      Inbox owner = new Inbox(stage.join(federation, "owner"));
      Inbox watcher = new Inbox(stage.join(federation, "watcher"));
      Federate stranger = stage.join(federation, "stranger");
      RTIambassador a = owner.federate.rti;
      RTIambassador b = watcher.federate.rti;
      Fleet fleet = new Fleet(a);
      a.publishObjectClassAttributes(fleet.truck, fleet.attributes(fleet.name));
      b.subscribeObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
      a.reserveObjectInstanceName("T1");
      owner.next("objectInstanceNameReservationSucceeded");
      ObjectInstanceHandle truck = a.registerObjectInstance(fleet.truck, "T1");
      assertEquals(truck, watcher.next("discoverObjectInstance").argument(0));
      // The known class is the federate's own: the class registered, the superclass subscribed (10.6).
      assertEquals(fleet.truck, a.getKnownObjectClassHandle(truck));
      assertEquals(fleet.vehicle, b.getKnownObjectClassHandle(truck));
      for (RTIambassador rti : Arrays.asList(a, b)) {
         assertEquals(truck, rti.getObjectInstanceHandle("T1"));
         assertEquals("T1", rti.getObjectInstanceName(truck));
      }
      // A federate that has not discovered it, a name only reserved, a handle never given.
      a.reserveObjectInstanceName("T2");
      owner.next("objectInstanceNameReservationSucceeded");
      ObjectInstanceHandle never = a.getObjectInstanceHandleFactory()
         .decode(never(encoded(truck::encodedLength, truck::encode)), 0);
      assertThrows(ObjectInstanceNotKnown.class, () -> stranger.rti.getObjectInstanceHandle("T1"));
      assertThrows(ObjectInstanceNotKnown.class, () -> stranger.rti.getObjectInstanceName(truck));
      assertThrows(ObjectInstanceNotKnown.class, () -> stranger.rti.getKnownObjectClassHandle(truck));
      for (String name : Arrays.asList("T2", "t1", "")) {
         assertThrows(ObjectInstanceNotKnown.class, () -> a.getObjectInstanceHandle(name), name);
      }
      assertThrows(ObjectInstanceNotKnown.class, () -> a.getObjectInstanceName(never));
      assertThrows(ObjectInstanceNotKnown.class, () -> a.getKnownObjectClassHandle(never));
      // 10.33: an instance need not be known to be normalized, only to exist or to have existed.
      long point = a.normalizeObjectInstanceHandle(truck);
      assertEquals(point, stranger.rti.normalizeObjectInstanceHandle(truck));
      assertNotEquals(point, a.normalizeObjectInstanceHandle(a.registerObjectInstance(fleet.truck)));
      assertThrows(InvalidObjectInstanceHandle.class, () -> a.normalizeObjectInstanceHandle(never));

      // Without its subscription the watcher still knows the instance; after a Local Delete (6.18) it does
      // not, and the owner still does.
      b.unsubscribeObjectClass(fleet.vehicle);
      assertEquals("T1", b.getObjectInstanceName(truck));
      b.localDeleteObjectInstance(truck);
      assertThrows(ObjectInstanceNotKnown.class, () -> b.getObjectInstanceHandle("T1"));
      assertThrows(ObjectInstanceNotKnown.class, () -> b.getObjectInstanceName(truck));
      assertThrows(ObjectInstanceNotKnown.class, () -> b.getKnownObjectClassHandle(truck));
      assertEquals(truck, a.getObjectInstanceHandle("T1"));
      assertEquals(point, b.normalizeObjectInstanceHandle(truck));
      // Deleted (6.16): nobody knows it; it normalizes to the same point.
      a.deleteObjectInstance(truck, new byte[0]);
      assertThrows(ObjectInstanceNotKnown.class, () -> a.getObjectInstanceHandle("T1"));
      assertThrows(ObjectInstanceNotKnown.class, () -> a.getObjectInstanceName(truck));
      assertThrows(ObjectInstanceNotKnown.class, () -> a.getKnownObjectClassHandle(truck));
      assertEquals(point, a.normalizeObjectInstanceHandle(truck));
   }

   // ---- 10.11, 10.12: update rates ----

   @Test
   void updateRatesComeFromTheFomAndFromTheSubscription() throws Exception {
      String federation = stage.federation("HLAfloat64Time", Foms.fleet(), Foms.path("UpdateRates.xml").toString());
      Inbox owner = new Inbox(stage.join(federation, "owner"));
      Inbox watcher = new Inbox(stage.join(federation, "watcher"));
      Federate stranger = stage.join(federation, "stranger");
      RTIambassador a = owner.federate.rti;
      RTIambassador b = watcher.federate.rti;
      Fleet fleet = new Fleet(a);
      assertEquals(50.0, a.getUpdateRateValue("Fast"));
      assertEquals(0.5, b.getUpdateRateValue("Slow"));
      for (String name : Arrays.asList("fast", "", "Medium")) {
         assertThrows(InvalidUpdateRateDesignator.class, () -> a.getUpdateRateValue(name), name);
      }
      Federate other = stage.join(stage.fleet(), "other");
      assertThrows(InvalidUpdateRateDesignator.class, () -> other.rti.getUpdateRateValue("Fast"),
         "a federation execution without the module has no such rate");

      a.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name, fleet.position));
      b.subscribeObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.position), "Slow");
      ObjectInstanceHandle car = a.registerObjectInstance(fleet.vehicle);
      assertEquals(car, watcher.next("discoverObjectInstance").argument(0));
      assertEquals(0.5, b.getUpdateRateValueForAttribute(car, fleet.position));
      // The owner is not subscribed: no reduction, which is the value 0.
      assertEquals(0.0, a.getUpdateRateValueForAttribute(car, fleet.position));
      // The watcher knows a Vehicle, which has no Load; nobody knows an instance never given.
      assertThrows(AttributeNotDefined.class, () -> b.getUpdateRateValueForAttribute(car, fleet.load));
      ObjectInstanceHandle never = a.getObjectInstanceHandleFactory()
         .decode(never(encoded(car::encodedLength, car::encode)), 0);
      assertThrows(ObjectInstanceNotKnown.class, () -> b.getUpdateRateValueForAttribute(never, fleet.position));
      assertThrows(ObjectInstanceNotKnown.class,
         () -> stranger.rti.getUpdateRateValueForAttribute(car, fleet.position));
      // An attribute that is in no class is listed after the instance (1.6).
      AttributeHandle noAttribute = a.getAttributeHandleFactory()
         .decode(never(encoded(fleet.load::encodedLength, fleet.load::encode)), 0);
      assertThrows(AttributeNotDefined.class, () -> b.getUpdateRateValueForAttribute(never, noAttribute));
   }

   // ---- 10.13 to 10.16, 10.32: interaction classes and parameters ----

   @Test
   void interactionClassesAndParametersAreFoundByNameAndByHandle() throws Exception {
      String federation = stage.fleet();
      Federate a = stage.join(federation, "a");
      Federate b = stage.join(federation, "b");
      RTIambassador rti = a.rti;
      Fleet fleet = new Fleet(rti);
      assertEquals(fleet.hail, rti.getInteractionClassHandle("HLAinteractionRoot.Hail"));
      assertEquals(fleet.hail, b.rti.getInteractionClassHandle("Hail"));
      assertEquals("HLAinteractionRoot.Hail", rti.getInteractionClassName(fleet.hail));
      for (String name : Arrays.asList("hail", "", "Vehicle", "Hail.", "HLAinteractionRoot.Hail.Text")) {
         assertThrows(NameNotFound.class, () -> rti.getInteractionClassHandle(name), name);
      }
      assertEquals(fleet.text, b.rti.getParameterHandle(fleet.hail, "Text"));
      assertEquals("Text", rti.getParameterName(fleet.hail, fleet.text));
      assertEquals("Count", rti.getParameterName(fleet.tick, fleet.count));
      // A parameter of another class, the wrong case, no name.
      for (String name : Arrays.asList("Count", "text", "")) {
         assertThrows(NameNotFound.class, () -> rti.getParameterHandle(fleet.hail, name), name);
      }
      assertThrows(InteractionParameterNotDefined.class, () -> rti.getParameterName(fleet.hail, fleet.count));
      ParameterHandle noParameter = rti.getParameterHandleFactory()
         .decode(never(encoded(fleet.text::encodedLength, fleet.text::encode)), 0);
      assertThrows(InvalidParameterHandle.class, () -> rti.getParameterName(fleet.hail, noParameter));
      InteractionClassHandle noClass = rti.getInteractionClassHandleFactory()
         .decode(never(encoded(fleet.hail::encodedLength, fleet.hail::encode)), 0);
      InteractionClassHandle malformed = rti.getInteractionClassHandleFactory().decode(MALFORMED, 0);
      for (InteractionClassHandle invalid : Arrays.asList(noClass, malformed)) {
         assertThrows(InvalidInteractionClassHandle.class, () -> rti.getInteractionClassName(invalid));
         assertThrows(InvalidInteractionClassHandle.class, () -> rti.getParameterHandle(invalid, "Text"));
         // The class is listed after the parameter (1.6).
         assertThrows(InvalidInteractionClassHandle.class, () -> rti.getParameterName(invalid, noParameter));
         assertThrows(InvalidInteractionClassHandle.class, () -> rti.getParameterName(invalid, fleet.text));
         assertThrows(InvalidInteractionClassHandle.class,
            () -> rti.getAvailableDimensionsForInteractionClass(invalid));
         assertThrows(InvalidInteractionClassHandle.class, () -> rti.normalizeInteractionClassHandle(invalid));
      }
      long hail = rti.normalizeInteractionClassHandle(fleet.hail);
      assertNotEquals(hail, rti.normalizeInteractionClassHandle(fleet.tick));
      assertEquals(hail, b.rti.normalizeInteractionClassHandle(fleet.hail));
   }

   // ---- 10.17 to 10.20: order types and transportation types ----

   @Test
   void orderAndTransportationTypesAreFoundByNameAndByHandle() throws Exception {
      String federation = stage.fleet();
      Federate a = stage.join(federation, "a");
      Federate b = stage.join(federation, "b");
      RTIambassador rti = a.rti;
      assertSame(OrderType.RECEIVE, rti.getOrderType("Receive"));
      assertSame(OrderType.TIMESTAMP, rti.getOrderType("TimeStamp"));
      for (OrderType order : OrderType.values()) {
         assertSame(order, b.rti.getOrderType(rti.getOrderName(order)));
      }
      for (String name : Arrays.asList("receive", "Timestamp", "RECEIVE", "")) {
         assertThrows(InvalidOrderName.class, () -> rti.getOrderType(name), name);
      }
      TransportationTypeHandleFactory factory = rti.getTransportationTypeHandleFactory();
      TransportationTypeHandle reliable = rti.getTransportationTypeHandle("HLAreliable");
      TransportationTypeHandle bestEffort = rti.getTransportationTypeHandle("HLAbestEffort");
      assertNotEquals(reliable, bestEffort);
      assertEquals(factory.getHLAdefaultReliable(), reliable);
      assertEquals(factory.getHLAdefaultBestEffort(), bestEffort);
      assertEquals(reliable, b.rti.getTransportationTypeHandle("HLAreliable"));
      assertEquals("HLAreliable", rti.getTransportationTypeName(reliable));
      assertEquals("HLAbestEffort", b.rti.getTransportationTypeName(bestEffort));
      for (String name : Arrays.asList("hlareliable", "Reliable", "")) {
         assertThrows(InvalidTransportationName.class, () -> rti.getTransportationTypeHandle(name), name);
      }
      TransportationTypeHandle never = factory.decode(never(encoded(reliable::encodedLength, reliable::encode)), 0);
      for (TransportationTypeHandle invalid : Arrays.asList(never, factory.decode(MALFORMED, 0))) {
         assertThrows(InvalidTransportationTypeHandle.class, () -> rti.getTransportationTypeName(invalid));
      }
   }

   // ---- 10.21 to 10.29: dimensions, regions, service groups ----

   @Test
   void dimensionsAndRegionsAreDescribed() throws Exception {
      String federation = stage.fleet();
      Federate a = stage.join(federation, "a");
      Federate b = stage.join(federation, "b");
      RTIambassador rti = a.rti;
      Fleet fleet = new Fleet(rti);
      assertEquals(fleet.sector, b.rti.getDimensionHandle("Sector"));
      assertEquals("Sector", rti.getDimensionName(fleet.sector));
      assertEquals(100, rti.getDimensionUpperBound(fleet.sector));
      for (String name : Arrays.asList("sector", "", "Vehicle")) {
         assertThrows(NameNotFound.class, () -> rti.getDimensionHandle(name), name);
      }
      DimensionHandle never = rti.getDimensionHandleFactory()
         .decode(never(encoded(fleet.sector::encodedLength, fleet.sector::encode)), 0);
      for (DimensionHandle invalid : Arrays.asList(never, rti.getDimensionHandleFactory().decode(MALFORMED, 0))) {
         assertThrows(InvalidDimensionHandle.class, () -> rti.getDimensionName(invalid));
         assertThrows(InvalidDimensionHandle.class, () -> rti.getDimensionUpperBound(invalid));
      }
      // A class has the dimensions it declares and those of its superclasses (10.21, 10.22).
      Set<DimensionHandle> sector = Collections.singleton(fleet.sector);
      assertEquals(sector, rti.getAvailableDimensionsForObjectClass(fleet.vehicle));
      assertEquals(sector, rti.getAvailableDimensionsForObjectClass(fleet.truck));
      assertEquals(Collections.emptySet(), rti.getAvailableDimensionsForObjectClass(rti.getObjectClassHandle("HLAobjectRoot")));
      assertEquals(sector, rti.getAvailableDimensionsForInteractionClass(fleet.hail));
      assertEquals(Collections.emptySet(), rti.getAvailableDimensionsForInteractionClass(fleet.tick));

      // 10.26 to 10.28 on a region of the federate.
      DimensionHandle serviceGroup = rti.getDimensionHandle("HLAserviceGroup");
      RegionHandle region = fleet.region(10, 20);
      assertEquals(sector, rti.getDimensionHandleSet(region));
      assertEquals(new RangeBounds(10, 20), rti.getRangeBounds(region, fleet.sector));
      rti.setRangeBounds(region, fleet.sector, new RangeBounds(30, 40));
      rti.commitRegionModifications(fleet.regions(region));
      assertEquals(new RangeBounds(30, 40), rti.getRangeBounds(region, fleet.sector));
      assertThrows(RegionDoesNotContainSpecifiedDimension.class, () -> rti.getRangeBounds(region, serviceGroup));
      assertThrows(RegionDoesNotContainSpecifiedDimension.class,
         () -> rti.setRangeBounds(region, serviceGroup, new RangeBounds(0, 1)));
      assertThrows(InvalidRangeBound.class, () -> rti.setRangeBounds(region, fleet.sector, new RangeBounds(0, 101)));
      assertThrows(RegionNotCreatedByThisFederate.class,
         () -> b.rti.setRangeBounds(region, fleet.sector, new RangeBounds(1, 2)));
      // Of several faults, the one listed last (1.6): the dimension before the creator before the region.
      assertThrows(RegionDoesNotContainSpecifiedDimension.class,
         () -> rti.setRangeBounds(region, serviceGroup, new RangeBounds(0, 1000)));
      assertThrows(RegionNotCreatedByThisFederate.class,
         () -> b.rti.setRangeBounds(region, serviceGroup, new RangeBounds(0, 1000)));
      RegionHandle noRegion = rti.getRegionHandleFactory()
         .decode(never(encoded(region::encodedLength, region::encode)), 0);
      RegionHandle deleted = fleet.region(1, 2);
      rti.deleteRegion(deleted);
      for (RegionHandle invalid : Arrays.asList(noRegion, deleted)) {
         assertThrows(InvalidRegion.class, () -> rti.getDimensionHandleSet(invalid));
         assertThrows(InvalidRegion.class, () -> rti.getRangeBounds(invalid, fleet.sector));
         assertThrows(InvalidRegion.class, () -> rti.setRangeBounds(invalid, serviceGroup, new RangeBounds(0, 1000)));
      }
      assertEquals(new RangeBounds(30, 40), rti.getRangeBounds(region, fleet.sector), "the refusals changed nothing");

      // 10.29: the seven service groups are seven points of the dimension HLAserviceGroup.
      long bound = rti.getDimensionUpperBound(serviceGroup);
      Set<Long> points = new HashSet<>();
      for (ServiceGroup group : ServiceGroup.values()) {
         long point = rti.normalizeServiceGroup(group);
         assertTrue(point >= 0 && point < bound, group + " at " + point);
         assertEquals(point, b.rti.normalizeServiceGroup(group));
         points.add(point);
      }
      assertEquals(7, points.size());
   }

   // ---- 10.34 to 10.56: switches ----

   @Test
   void everySwitchGetterReadsItsOwnEntryOfTheFom(@TempDir Path directory) throws Exception {
      // A FOM without a switches table: every switch is disabled, and the automatic resign directive is
      // Cancel Then Delete Then Divest (1516.2, 4.13).
      Federate plain = stage.join(stage.fleet(), "plain");
      Map<String, Boolean> none = new LinkedHashMap<>();
      for (String name : SWITCHES) {
         none.put(name, false);
      }
      assertEquals(none, switches(plain.rti));
      assertSame(ResignAction.CANCEL_THEN_DELETE_THEN_DIVEST, plain.rti.getAutomaticResignDirective());
      // One switch enabled, every other disabled explicitly: exactly its getter says so.
      for (String name : SWITCHES) {
         StringBuilder table = new StringBuilder();
         for (String other : SWITCHES) {
            table.append('<').append(other).append(" isEnabled=\"").append(other.equals(name)).append("\"/>");
         }
         String federation = stage.federation("HLAfloat64Time", Foms.fleet(),
            switchesModule(directory, "One-" + name, table.toString()));
         Map<String, Boolean> expected = new LinkedHashMap<>(none);
         expected.put(name, true);
         assertEquals(expected, switches(stage.join(federation, "reader").rti), name);
      }
      // The automatic resign directive, value by value.
      Map<String, ResignAction> directives = new LinkedHashMap<>();
      directives.put("UnconditionallyDivestAttributes", ResignAction.UNCONDITIONALLY_DIVEST_ATTRIBUTES);
      directives.put("DeleteObjects", ResignAction.DELETE_OBJECTS);
      directives.put("CancelPendingOwnershipAcquisitions", ResignAction.CANCEL_PENDING_OWNERSHIP_ACQUISITIONS);
      directives.put("DeleteObjectsThenDivest", ResignAction.DELETE_OBJECTS_THEN_DIVEST);
      directives.put("CancelThenDeleteThenDivest", ResignAction.CANCEL_THEN_DELETE_THEN_DIVEST);
      directives.put("NoAction", ResignAction.NO_ACTION);
      for (Map.Entry<String, ResignAction> directive : directives.entrySet()) {
         String federation = stage.federation("HLAfloat64Time", Foms.fleet(), switchesModule(directory,
            "Directive-" + directive.getKey(), "<automaticResignAction resignAction=\"" + directive.getKey() + "\"/>"));
         Federate reader = stage.join(federation, "reader");
         assertSame(directive.getValue(), reader.rti.getAutomaticResignDirective(), directive.getKey());
         assertEquals(none, switches(reader.rti), "a directive is no on/off switch");
      }
   }

   @Test
   void aFederateSetsItsOwnSwitchesAndNotTheOthers() throws Exception {
      String federation = stage.fleet();
      Federate a = stage.join(federation, "a");
      Federate b = stage.join(federation, "b");
      Map<String, Boolean> initial = switches(a.rti);
      Map<String, Boolean> expected = new LinkedHashMap<>(initial);
      // Invert the eight switches of the federate one after the other, reading all after each change.
      for (Map.Entry<String, Setter> setter : setters().entrySet()) {
         boolean value = !expected.get(setter.getKey());
         setter.getValue().set(a.rti, value);
         expected.put(setter.getKey(), value);
         assertEquals(expected, switches(a.rti), setter.getKey());
      }
      // The five switches of the federation execution have no setter: they did not change (10.52 to 10.56).
      for (String name : Arrays.asList("autoProvide", "delaySubscriptionEvaluation", "advisoriesUseKnownClass",
         "allowRelaxedDDM", "nonRegulatedGrant")) {
         assertEquals(initial.get(name), expected.get(name), name);
      }
      for (ResignAction action : ResignAction.values()) {
         a.rti.setAutomaticResignDirective(action);
         assertSame(action, a.rti.getAutomaticResignDirective());
         assertSame(ResignAction.CANCEL_THEN_DELETE_THEN_DIVEST, b.rti.getAutomaticResignDirective());
      }
      // Neither the other federate nor one that joins later sees them; the same value again is fine.
      assertEquals(initial, switches(b.rti));
      assertEquals(initial, switches(stage.join(federation, "late").rti));
      a.rti.setAttributeScopeAdvisorySwitch(expected.get("attributeScopeAdvisory"));
      assertEquals(expected, switches(a.rti));
      // Joining again starts from the values of the FOM.
      a.rti.resignFederationExecution(ResignAction.NO_ACTION);
      a.handle = a.rti.joinFederationExecution("a", "test", federation);
      assertEquals(initial, switches(a.rti));
      assertSame(ResignAction.CANCEL_THEN_DELETE_THEN_DIVEST, a.rti.getAutomaticResignDirective());
   }

   @Test
   void serviceReportingCannotBeEnabledWhileTheReportsAreSubscribed() throws Exception {
      String federation = stage.fleet();
      Federate a = stage.join(federation, "a");
      Federate b = stage.join(federation, "b");
      InteractionClassHandle reports =
         a.rti.getInteractionClassHandle("HLAmanager.HLAfederate.HLAreport.HLAreportServiceInvocation");
      a.rti.subscribeInteractionClass(reports);
      assertThrows(ReportServiceInvocationsAreSubscribed.class, () -> a.rti.setServiceReportingSwitch(true));
      assertFalse(a.rti.getServiceReportingSwitch());
      // Disabling is always possible, and another federate is not concerned (10.47).
      a.rti.setServiceReportingSwitch(false);
      b.rti.setServiceReportingSwitch(true);
      assertTrue(b.rti.getServiceReportingSwitch());
      a.rti.unsubscribeInteractionClass(reports);
      a.rti.setServiceReportingSwitch(true);
      assertTrue(a.rti.getServiceReportingSwitch());
   }

   // ---- Every service of the clause: a save, a restore, outside a federation execution ----

   @Test
   void everyServiceOfTheClauseInASaveARestoreAndOutsideAFederation() throws Throwable {
      String federation = stage.federation("HLAfloat64Time", Foms.fleet(), Foms.path("UpdateRates.xml").toString());
      Federate owner = stage.join(federation, "owner");
      Inbox inbox = new Inbox(owner);
      Catalogue catalogue = new Catalogue(owner, inbox);
      Map<String, Executable> services = catalogue.services(owner.rti);
      assertEquals(55, services.size());
      Set<String> none = Collections.emptySet();
      expect(services, null, none, "in normal operation");

      // A save refuses the region services and the setters; the getters of the switches answer: 10.34.3
      // and the like require only that no restore is in progress, although the Java API declares
      // SaveInProgress for them too.
      Set<String> refusedBySave = new HashSet<>(Arrays.asList("10.26", "10.27", "10.28", "10.35", "10.37", "10.39",
         "10.41", "10.43", "10.45", "10.47", "10.49", "10.51"));
      Set<String> refusedByRestore = new HashSet<>(refusedBySave);
      refusedByRestore.addAll(Arrays.asList("10.34", "10.36", "10.38", "10.40", "10.42", "10.44", "10.46", "10.48",
         "10.50", "10.52", "10.53", "10.54", "10.55", "10.56"));
      owner.rti.requestFederationSave("save");
      inbox.next("initiateFederateSave");
      expect(services, SaveInProgress.class, refusedBySave, "after Initiate Federate Save");
      owner.rti.federateSaveBegun();
      expect(services, SaveInProgress.class, refusedBySave, "after Federate Save Begun");
      owner.rti.federateSaveComplete();
      inbox.next("federationSaved");
      expect(services, null, none, "after the save");

      owner.rti.requestFederationRestore("save");
      inbox.next("requestFederationRestoreSucceeded");
      inbox.next("federationRestoreBegun");
      inbox.next("initiateFederateRestore");
      expect(services, RestoreInProgress.class, refusedByRestore, "during the restore");
      owner.rti.federateRestoreComplete();
      inbox.next("federationRestored");
      expect(services, null, none, "after the restore");

      // Not joined, then not connected: every service, every factory of the API.
      Federate outsider = stage.connect(CallbackModel.HLA_EVOKED);
      Map<String, Executable> outside = catalogue.services(outsider.rti);
      RTIambassador rti = outsider.rti;
      List<Executable> factories = Arrays.asList(rti::getAttributeHandleFactory, rti::getAttributeHandleSetFactory,
         rti::getAttributeHandleValueMapFactory, rti::getAttributeSetRegionSetPairListFactory,
         rti::getDimensionHandleFactory, rti::getDimensionHandleSetFactory, rti::getFederateHandleFactory,
         rti::getFederateHandleSetFactory, rti::getInteractionClassHandleFactory,
         rti::getInteractionClassHandleSetFactory, rti::getObjectClassHandleFactory,
         rti::getObjectInstanceHandleFactory, rti::getParameterHandleFactory, rti::getParameterHandleValueMapFactory,
         rti::getRegionHandleSetFactory, rti::getTransportationTypeHandleFactory, rti::getRegionHandleFactory,
         rti::getMessageRetractionHandleFactory, rti::getTimeFactory);
      expect(outside, FederateNotExecutionMember.class, outside.keySet(), "without a join");
      for (int i = 0; i < factories.size(); i++) {
         assertThrows(FederateNotExecutionMember.class, factories.get(i), "factory " + i);
      }
      String version = owner.rti.getHLAversion();
      assertEquals(version, rti.getHLAversion());
      rti.disconnect();
      expect(outside, NotConnected.class, outside.keySet(), "without a connection");
      for (int i = 0; i < factories.size(); i++) {
         assertThrows(NotConnected.class, factories.get(i), "factory " + i);
      }
      // The version needs nothing (12.11).
      assertEquals(version, rti.getHLAversion());
      assertTrue(version.contains("1516"), version);
   }

   // ---- Handle factories (12.11) ----

   private interface Decoder<H> {
      H decode(byte[] buffer, int offset) throws RTIexception;
   }

   /** A handle comes back equal from its bytes, at any offset, and bytes that are not there are refused. */
   private static <H> void decodes(String kind, H handle, byte[] encoded, Decoder<H> decoder) throws Exception {
      H decoded = decoder.decode(encoded, 0);
      assertEquals(handle, decoded, kind);
      assertEquals(handle.hashCode(), decoded.hashCode(), kind);
      assertEquals(handle.toString(), decoded.toString(), kind);
      byte[] behind = new byte[encoded.length + 3];
      System.arraycopy(encoded, 0, behind, 3, encoded.length);
      assertEquals(handle, decoder.decode(behind, 3), kind);
      assertThrows(CouldNotDecode.class, () -> decoder.decode(encoded, encoded.length), kind);
      assertThrows(CouldNotDecode.class, () -> decoder.decode(encoded, -1), kind);
      assertThrows(CouldNotDecode.class, () -> decoder.decode(null, 0), kind);
   }

   @Test
   void everyHandleFactoryDecodesTheHandlesOfItsKind() throws Exception {
      String federation = stage.fleet();
      Federate a = stage.join(federation, "a");
      Federate b = stage.join(federation, "b");
      RTIambassador rti = a.rti;
      Fleet fleet = new Fleet(rti);
      rti.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.position));
      rti.publishInteractionClass(fleet.tick);
      ObjectInstanceHandle car = rti.registerObjectInstance(fleet.vehicle);
      RegionHandle region = fleet.region(10, 20);
      TransportationTypeHandle reliable = rti.getTransportationTypeHandle("HLAreliable");
      rti.enableTimeRegulation(TimeAxis.FLOAT64.interval(1));
      new Inbox(a).next("timeRegulationEnabled");
      MessageRetractionHandle retraction = rti.sendInteraction(fleet.tick, fleet.parameters(fleet.count, "1"),
         new byte[0], TimeAxis.FLOAT64.time(5)).handle;

      decodes("attribute", fleet.name, encoded(fleet.name::encodedLength, fleet.name::encode),
         rti.getAttributeHandleFactory()::decode);
      decodes("dimension", fleet.sector, encoded(fleet.sector::encodedLength, fleet.sector::encode),
         rti.getDimensionHandleFactory()::decode);
      decodes("federate", b.handle, encoded(b.handle::encodedLength, b.handle::encode),
         rti.getFederateHandleFactory()::decode);
      decodes("interaction class", fleet.hail, encoded(fleet.hail::encodedLength, fleet.hail::encode),
         rti.getInteractionClassHandleFactory()::decode);
      decodes("message retraction", retraction, encoded(retraction::encodedLength, retraction::encode),
         rti.getMessageRetractionHandleFactory()::decode);
      decodes("object class", fleet.vehicle, encoded(fleet.vehicle::encodedLength, fleet.vehicle::encode),
         rti.getObjectClassHandleFactory()::decode);
      decodes("object instance", car, encoded(car::encodedLength, car::encode),
         rti.getObjectInstanceHandleFactory()::decode);
      decodes("parameter", fleet.text, encoded(fleet.text::encodedLength, fleet.text::encode),
         rti.getParameterHandleFactory()::decode);
      decodes("region", region, encoded(region::encodedLength, region::encode), rti.getRegionHandleFactory()::decode);
      decodes("transportation type", reliable, encoded(reliable::encodedLength, reliable::encode),
         rti.getTransportationTypeHandleFactory()::decode);

      // A handle sent to another federate as a value designates the same thing there (12.11).
      byte[] sent = encoded(fleet.vehicle::encodedLength, fleet.vehicle::encode);
      ObjectClassHandle received = b.rti.getObjectClassHandleFactory().decode(sent, 0);
      assertEquals("HLAobjectRoot.Vehicle", b.rti.getObjectClassName(received));
      ObjectInstanceHandle instance = b.rti.getObjectInstanceHandleFactory()
         .decode(encoded(car::encodedLength, car::encode), 0);
      assertEquals(rti.normalizeObjectInstanceHandle(car), b.rti.normalizeObjectInstanceHandle(instance));
      // The same bytes in another kind are another handle.
      assertNotEquals(fleet.vehicle, rti.getInteractionClassHandleFactory().decode(sent, 0));
      // The collections of the API start empty.
      assertTrue(rti.getAttributeHandleSetFactory().create().isEmpty());
      assertTrue(rti.getAttributeHandleValueMapFactory().create(4).isEmpty());
      assertTrue(rti.getAttributeSetRegionSetPairListFactory().create(4).isEmpty());
      assertTrue(rti.getDimensionHandleSetFactory().create().isEmpty());
      assertTrue(rti.getFederateHandleSetFactory().create().isEmpty());
      assertTrue(rti.getInteractionClassHandleSetFactory().create().isEmpty());
      assertTrue(rti.getParameterHandleValueMapFactory().create(4).isEmpty());
      assertTrue(rti.getRegionHandleSetFactory().create().isEmpty());
   }

   // ---- 10.57 to 10.60: callbacks ----

   @Test
   void evokeCallbackDeliversOneCallbackAndEvokeMultipleCallbacksAllThatArePending() throws Exception {
      String federation = stage.fleet();
      Federate sender = stage.join(federation, "sender");
      Federate receiver = stage.join(federation, "receiver");
      Fleet fleet = new Fleet(sender.rti);
      sender.rti.publishInteractionClass(fleet.hail);
      receiver.rti.subscribeInteractionClass(fleet.hail);
      for (String tag : Arrays.asList("h1", "h2", "h3")) {
         sender.rti.sendInteraction(fleet.hail, fleet.parameters(fleet.text, tag), Fleet.bytes(tag));
      }
      // One callback per Evoke Callback; the indicator says whether more are pending (10.57).
      assertTrue(receiver.rti.evokeCallback(0.0));
      assertEquals(1, receiver.recorder.count());
      assertTrue(receiver.rti.evokeCallback(0.0));
      assertEquals(2, receiver.recorder.count());
      assertFalse(receiver.rti.evokeCallback(0.0));
      assertEquals(3, receiver.recorder.count());
      // Nothing pending: it waits at least the minimum time.
      long start = System.nanoTime();
      assertFalse(receiver.rti.evokeCallback(0.2));
      assertTrue(System.nanoTime() - start >= 190_000_000L, "waited " + (System.nanoTime() - start) + " ns");
      assertEquals(3, receiver.recorder.count());

      // Evoke Multiple Callbacks delivers all that are there and more as they come, up to the minimum time,
      // then only what is there, until the maximum (10.58).
      for (String tag : Arrays.asList("h4", "h5", "h6")) {
         sender.rti.sendInteraction(fleet.hail, fleet.parameters(fleet.text, tag), Fleet.bytes(tag));
      }
      assertFalse(receiver.rti.evokeMultipleCallbacks(0.0, Federate.WAIT_MILLIS / 1000.0));
      assertEquals(6, receiver.recorder.count());
      start = System.nanoTime();
      assertFalse(receiver.rti.evokeMultipleCallbacks(0.2, 0.3));
      assertTrue(System.nanoTime() - start >= 190_000_000L, "waited " + (System.nanoTime() - start) + " ns");
      List<String> tags = new ArrayList<>();
      for (Recorder.Event event : receiver.named("receiveInteraction")) {
         tags.add(Fleet.text(event.argument(2)));
      }
      assertEquals(Arrays.asList("h1", "h2", "h3", "h4", "h5", "h6"), tags, "in the order they were sent");

      // A callback that comes during the wait ends it: the evoking thread is not held for the minimum.
      AtomicReference<Object> outcome = new AtomicReference<>();
      Thread waiting = new Thread(() -> {
         try {
            outcome.set(receiver.rti.evokeCallback(Federate.WAIT_MILLIS / 1000.0));
         } catch (RTIexception | RuntimeException e) {
            outcome.set(e);
         }
      });
      long began = System.nanoTime();
      waiting.start();
      sender.rti.sendInteraction(fleet.hail, fleet.parameters(fleet.text, "h7"), Fleet.bytes("h7"));
      waiting.join(Federate.WAIT_MILLIS);
      assertFalse(waiting.isAlive(), "Evoke Callback did not return with the callback");
      assertEquals(Boolean.FALSE, outcome.get());
      assertEquals(7, receiver.recorder.count());
      assertTrue(System.nanoTime() - began < Federate.WAIT_MILLIS * 1_000_000L);
   }

   @Test
   void evokeHasNoEffectInTheImmediateModelAndIsRefusedInACallback() throws Exception {
      String federation = stage.fleet();
      Federate sender = stage.join(federation, "sender");
      Federate immediate = stage.join(federation, "immediate", CallbackModel.HLA_IMMEDIATE);
      Federate evoked = stage.join(federation, "evoked");
      Fleet fleet = new Fleet(sender.rti);
      sender.rti.publishInteractionClass(fleet.hail);
      immediate.rti.subscribeInteractionClass(fleet.hail);
      evoked.rti.subscribeInteractionClass(fleet.hail);
      // What Evoke Callback and Evoke Multiple Callbacks do when invoked within a callback.
      List<Object> inside = Collections.synchronizedList(new ArrayList<>());
      List<Executable> evokes = Arrays.asList(() -> evoked.rti.evokeCallback(0.0),
         () -> evoked.rti.evokeMultipleCallbacks(0.0, 0.1));
      evoked.recorder.hook(event -> {
         for (Executable evoke : evokes) {
            try {
               evoke.execute();
               inside.add("allowed");
            } catch (Throwable e) {
               inside.add(e.getClass());
            }
         }
      });
      sender.rti.sendInteraction(fleet.hail, fleet.parameters(fleet.text, "one"), Fleet.bytes("one"));
      // In the model HLA_IMMEDIATE the thread of the connection delivers; Evoke changes nothing (10.57).
      assertFalse(immediate.rti.evokeCallback(0.0));
      assertFalse(immediate.rti.evokeMultipleCallbacks(0.0, 0.1));
      assertEquals("one", Fleet.text(immediate.await("receiveInteraction").argument(2)));
      // Evoke within a callback is one of the services 12.8 forbids there.
      evoked.await("receiveInteraction");
      assertEquals(Arrays.asList(CallNotAllowedFromWithinCallback.class, CallNotAllowedFromWithinCallback.class),
         inside);
   }

   @ParameterizedTest
   @EnumSource(CallbackModel.class)
   void disabledCallbacksWaitForEnableCallbacks(CallbackModel model) throws Exception {
      String federation = stage.fleet();
      Federate sender = stage.join(federation, "sender");
      Federate receiver = stage.join(federation, "receiver", model);
      Fleet fleet = new Fleet(sender.rti);
      sender.rti.publishInteractionClass(fleet.hail);
      receiver.rti.subscribeInteractionClass(fleet.hail);
      receiver.rti.disableCallbacks();
      receiver.rti.disableCallbacks();
      sender.rti.sendInteraction(fleet.hail, fleet.parameters(fleet.text, "held"), Fleet.bytes("held"));
      if (model == CallbackModel.HLA_EVOKED) {
         // Evoked, the callback stays pending, and the indicator says so (10.60).
         assertTrue(receiver.rti.evokeCallback(0.05));
         assertTrue(receiver.rti.evokeMultipleCallbacks(0.0, 0.05));
      } else {
         // A machine that is slow makes this wait pass, never fail.
         receiver.recorder.awaitMore(0, 200);
      }
      assertEquals(0, receiver.recorder.count());
      receiver.rti.enableCallbacks();
      assertEquals("held", Fleet.text(receiver.await("receiveInteraction").argument(2)));
      receiver.rti.enableCallbacks();

      // Neither can be invoked during a save or a restore (10.59, 10.60).
      receiver.rti.requestFederationSave("save");
      receiver.await("initiateFederateSave");
      sender.await("initiateFederateSave");
      assertThrows(SaveInProgress.class, receiver.rti::disableCallbacks);
      assertThrows(SaveInProgress.class, receiver.rti::enableCallbacks);
      for (Federate federate : Arrays.asList(sender, receiver)) {
         federate.rti.federateSaveBegun();
         federate.rti.federateSaveComplete();
      }
      receiver.await("federationSaved");
      sender.await("federationSaved");
      receiver.rti.requestFederationRestore("save");
      receiver.await("initiateFederateRestore");
      sender.await("initiateFederateRestore");
      assertThrows(RestoreInProgress.class, receiver.rti::disableCallbacks);
      assertThrows(RestoreInProgress.class, receiver.rti::enableCallbacks);
      sender.rti.federateRestoreComplete();
      receiver.rti.federateRestoreComplete();
      receiver.await("federationRestored");
      receiver.rti.disableCallbacks();
      receiver.rti.enableCallbacks();
   }
}
