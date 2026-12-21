package org.microrti;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.AttributeHandle;
import hla.rti1516_2025.AttributeHandleValueMap;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.DimensionHandle;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.MessageRetractionHandle;
import hla.rti1516_2025.MessageRetractionReturn;
import hla.rti1516_2025.ObjectClassHandle;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.ParameterHandle;
import hla.rti1516_2025.ParameterHandleValueMap;
import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.RegionHandle;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.RtiFactoryFactory;
import hla.rti1516_2025.TimeQueryReturn;
import hla.rti1516_2025.TransportationTypeHandle;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DataElementFactory;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderFactory;
import hla.rti1516_2025.encoding.HLAattributeHandle;
import hla.rti1516_2025.encoding.HLAdimensionHandle;
import hla.rti1516_2025.encoding.HLAfederateHandle;
import hla.rti1516_2025.encoding.HLAfixedArray;
import hla.rti1516_2025.encoding.HLAfixedRecord;
import hla.rti1516_2025.encoding.HLAinteractionClassHandle;
import hla.rti1516_2025.encoding.HLAlogicalTime;
import hla.rti1516_2025.encoding.HLAlogicalTimeInterval;
import hla.rti1516_2025.encoding.HLAmessageRetractionHandle;
import hla.rti1516_2025.encoding.HLAobjectClassHandle;
import hla.rti1516_2025.encoding.HLAobjectInstanceHandle;
import hla.rti1516_2025.encoding.HLAparameterHandle;
import hla.rti1516_2025.encoding.HLAregionHandle;
import hla.rti1516_2025.encoding.HLAtransportationTypeHandle;
import hla.rti1516_2025.encoding.HLAvariableArray;
import hla.rti1516_2025.exceptions.FederateNotExecutionMember;
import hla.rti1516_2025.exceptions.InvalidRegion;
import hla.rti1516_2025.exceptions.MessageCanNoLongerBeRetracted;
import hla.rti1516_2025.exceptions.NotConnected;
import hla.rti1516_2025.exceptions.RegionNotCreatedByThisFederate;
import hla.rti1516_2025.time.HLAfloat64Interval;
import hla.rti1516_2025.time.HLAfloat64Time;
import hla.rti1516_2025.time.HLAinteger64Interval;
import hla.rti1516_2025.time.HLAinteger64Time;
import hla.rti1516_2025.time.LogicalTime;
import hla.rti1516_2025.time.LogicalTimeInterval;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.microrti.testing.Federate;
import org.microrti.testing.Fleet;
import org.microrti.testing.Foms;
import org.microrti.testing.Recorder;
import org.microrti.testing.Times;

/**
 * The handle elements and the logical time elements of the encoding helpers, with the handles and the
 * logical times of RTI ambassadors joined to a federation execution on an embedded RTI.
 *
 * <p>In the standard MIM (clause 11 of IEEE Std 1516.1-2025) each of these datatypes is an array of octets
 * that holds the encoded form of the value: an element writes the octets its value gives of itself and
 * hands the factory of its RTI ambassador exactly the octets it reads. The tests check that the handles,
 * the handle factories and the logical time factories of the library agree with that: a value keeps the
 * length it announces through encoding and decoding, alone, in a record and in an array; a federate decodes
 * what another one encoded and sent, and what the RTI itself encodes in the management object model.
 */
class EncodingIntegrationTest {
   private static final AtomicInteger NAMES = new AtomicInteger();

   private EmbeddedRti embedded;
   private EncoderFactory encoders;
   private final List<Federate> federates = new ArrayList<>();

   @BeforeEach
   void start() throws Exception {
      embedded = EmbeddedRti.builder().tickPeriod(Duration.ofMillis(5)).build();
      encoders = RtiFactoryFactory.getRtiFactory("MicroRTI").getEncoderFactory();
   }

   @AfterEach
   void leave() {
      for (Federate federate : federates) {
         federate.leave();
      }
      embedded.close();
   }

   // ---- What the tests share ----

   private interface Form {
      void encode(byte[] buffer, int offset) throws Exception;
   }

   /** The encoded form a value gives of itself. */
   private static byte[] form(int encodedLength, Form value) throws Exception {
      byte[] octets = new byte[encodedLength];
      value.encode(octets, 0);
      return octets;
   }

   private static String hex(byte[] octets) {
      StringBuilder text = new StringBuilder();
      for (byte octet : octets) {
         text.append(String.format("%02x", octet & 0xFF));
      }
      return text.toString();
   }

   private static List<String> hex(List<byte[]> forms) {
      List<String> texts = new ArrayList<>();
      for (byte[] form : forms) {
         texts.add(hex(form));
      }
      return texts;
   }

   /**
    * The encoding of a sequence of these elements, as in a fixed record or in an array: each one starts at
    * a multiple of four octets, with the number of octets of its value and then those octets.
    */
   private static byte[] sequence(List<byte[]> forms) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      for (byte[] form : forms) {
         while (out.size() % 4 != 0) {
            out.write(0);
         }
         out.write(ByteBuffer.allocate(4).putInt(form.length).array(), 0, 4);
         out.write(form, 0, form.length);
      }
      return out.toByteArray();
   }

   private static byte[] counted(int count, byte[] sequence) {
      return ByteBuffer.allocate(4 + sequence.length).putInt(count).put(sequence).array();
   }

   /**
    * One value of each kind an element carries: the ten kinds of handles and the two logical time values.
    *
    * @param <T> the logical time of the federation execution
    * @param <U> its interval
    */
   private static final class Values<T extends LogicalTime<T, U>, U extends LogicalTimeInterval<U>> {
      FederateHandle federate;
      ObjectClassHandle objectClass;
      InteractionClassHandle interactionClass;
      ObjectInstanceHandle objectInstance;
      AttributeHandle attribute;
      ParameterHandle parameter;
      DimensionHandle dimension;
      MessageRetractionHandle retraction;
      RegionHandle region;
      TransportationTypeHandle transportation;
      T time;
      U interval;

      List<Object> all() {
         return Arrays.asList(federate, objectClass, interactionClass, objectInstance, attribute, parameter,
            dimension, retraction, region, transportation, time, interval);
      }

      /** The encoded form each value gives of itself, in the order of {@link #all}. */
      List<byte[]> forms() throws Exception {
         return Arrays.asList(
            form(federate.encodedLength(), federate::encode),
            form(objectClass.encodedLength(), objectClass::encode),
            form(interactionClass.encodedLength(), interactionClass::encode),
            form(objectInstance.encodedLength(), objectInstance::encode),
            form(attribute.encodedLength(), attribute::encode),
            form(parameter.encodedLength(), parameter::encode),
            form(dimension.encodedLength(), dimension::encode),
            form(retraction.encodedLength(), retraction::encode),
            form(region.encodedLength(), region::encode),
            form(transportation.encodedLength(), transportation::encode),
            form(time.encodedLength(), time::encode),
            form(interval.encodedLength(), interval::encode));
      }
   }

   /** The twelve elements, made by the encoder factory of the library with one RTI ambassador. */
   private final class Elements<T extends LogicalTime<T, U>, U extends LogicalTimeInterval<U>> {
      final HLAfederateHandle federate;
      final HLAobjectClassHandle objectClass;
      final HLAinteractionClassHandle interactionClass;
      final HLAobjectInstanceHandle objectInstance;
      final HLAattributeHandle attribute;
      final HLAparameterHandle parameter;
      final HLAdimensionHandle dimension;
      final HLAmessageRetractionHandle retraction;
      final HLAregionHandle region;
      final HLAtransportationTypeHandle transportation;
      final HLAlogicalTime<T, U> time;
      final HLAlogicalTimeInterval<T, U> interval;

      /** Elements without a value, to decode into. */
      Elements(RTIambassador rti) {
         federate = encoders.createHLAfederateHandle(rti);
         objectClass = encoders.createHLAobjectClassHandle(rti);
         interactionClass = encoders.createHLAinteractionClassHandle(rti);
         objectInstance = encoders.createHLAobjectInstanceHandle(rti);
         attribute = encoders.createHLAattributeHandle(rti);
         parameter = encoders.createHLAparameterHandle(rti);
         dimension = encoders.createHLAdimensionHandle(rti);
         retraction = encoders.createHLAmessageRetractionHandle(rti);
         region = encoders.createHLAregionHandle(rti);
         transportation = encoders.createHLAtransportationTypeHandle(rti);
         time = encoders.createHLAlogicalTime(rti);
         interval = encoders.createHLAlogicalTimeInterval(rti);
      }

      Elements(RTIambassador rti, Values<T, U> values) {
         federate = encoders.createHLAfederateHandle(rti, values.federate);
         objectClass = encoders.createHLAobjectClassHandle(rti, values.objectClass);
         interactionClass = encoders.createHLAinteractionClassHandle(rti, values.interactionClass);
         objectInstance = encoders.createHLAobjectInstanceHandle(rti, values.objectInstance);
         attribute = encoders.createHLAattributeHandle(rti, values.attribute);
         parameter = encoders.createHLAparameterHandle(rti, values.parameter);
         dimension = encoders.createHLAdimensionHandle(rti, values.dimension);
         retraction = encoders.createHLAmessageRetractionHandle(rti, values.retraction);
         region = encoders.createHLAregionHandle(rti, values.region);
         transportation = encoders.createHLAtransportationTypeHandle(rti, values.transportation);
         time = encoders.createHLAlogicalTime(rti, values.time);
         interval = encoders.createHLAlogicalTimeInterval(rti, values.interval);
      }

      List<DataElement> all() {
         return Arrays.asList(federate, objectClass, interactionClass, objectInstance, attribute, parameter,
            dimension, retraction, region, transportation, time, interval);
      }

      Values<T, U> values() {
         Values<T, U> values = new Values<>();
         values.federate = federate.getValue();
         values.objectClass = objectClass.getValue();
         values.interactionClass = interactionClass.getValue();
         values.objectInstance = objectInstance.getValue();
         values.attribute = attribute.getValue();
         values.parameter = parameter.getValue();
         values.dimension = dimension.getValue();
         values.retraction = retraction.getValue();
         values.region = region.getValue();
         values.transportation = transportation.getValue();
         values.time = time.getValue();
         values.interval = interval.getValue();
         return values;
      }

      /** A fixed record whose fields are these elements. */
      HLAfixedRecord record() {
         HLAfixedRecord record = encoders.createHLAfixedRecord();
         for (DataElement element : all()) {
            record.add(element);
         }
         return record;
      }
   }

   /**
    * A sender and a receiver joined to a new federation execution, and one value of each kind as the RTI
    * gave it to the sender.
    */
   private final class Scene<T extends LogicalTime<T, U>, U extends LogicalTimeInterval<U>> {
      final Federate sender;
      final Federate receiver;
      /** The handles of the FOM, as the sender and as the receiver got them. */
      final Fleet sent;
      final Fleet received;
      final Values<T, U> values = new Values<>();
      final String instanceName;

      @SuppressWarnings("unchecked")
      Scene(String logicalTimeName, T time, U lookahead) throws Exception {
         String federation = "Encoding-" + NAMES.incrementAndGet();
         sender = Federate.connected(embedded, CallbackModel.HLA_EVOKED);
         federates.add(sender);
         sender.rti.createFederationExecution(federation, Foms.fleet(), logicalTimeName);
         sender.handle = sender.rti.joinFederationExecution("sender", "test", federation);
         receiver = Federate.joined(embedded, CallbackModel.HLA_EVOKED, "receiver", federation);
         federates.add(receiver);
         assertEquals(logicalTimeName, sender.rti.getTimeFactory().getName());
         sent = new Fleet(sender.rti);
         received = new Fleet(receiver.rti);

         values.federate = sender.handle;
         values.objectClass = sent.vehicle;
         values.interactionClass = sent.hail;
         values.attribute = sent.name;
         values.parameter = sent.sender;
         values.dimension = sent.sector;
         values.transportation = sender.rti.getTransportationTypeHandle("HLAreliable");
         values.region = sent.region(10, 20);
         sender.rti.publishObjectClassAttributes(sent.vehicle, sent.attributes(sent.name));
         values.objectInstance = sender.rti.registerObjectInstance(sent.vehicle);
         instanceName = sender.rti.getObjectInstanceName(values.objectInstance);
         // A time-regulating federate gets a message retraction handle for a message with a timestamp (8.1).
         sender.rti.enableTimeRegulation(lookahead);
         sender.await("timeRegulationEnabled");
         sender.rti.publishInteractionClass(sent.tick);
         MessageRetractionReturn retraction =
            sender.rti.sendInteraction(sent.tick, sent.parameters(sent.count, "1"), new byte[0], time);
         assertTrue(retraction.retractionHandleIsValid);
         values.retraction = retraction.handle;
         values.time = time;
         // The lookahead as the library decodes it from what the RTI answers.
         values.interval = (U) sender.rti.queryLookahead();
         assertEquals(lookahead, values.interval);
      }
   }

   private Scene<HLAinteger64Time, HLAinteger64Interval> integerScene() throws Exception {
      return new Scene<>("HLAinteger64Time", Times.integerTime(7), Times.integerInterval(2));
   }

   private Scene<HLAfloat64Time, HLAfloat64Interval> floatScene() throws Exception {
      return new Scene<>("HLAfloat64Time", Times.floatTime(7.5), Times.floatInterval(0.25));
   }

   // ---- Each element alone ----

   @Test
   void everyElementCarriesTheEncodedFormOfItsValueWithIntegerTimes() throws Exception {
      everyElementCarriesTheEncodedFormOfItsValue(integerScene());
   }

   @Test
   void everyElementCarriesTheEncodedFormOfItsValueWithFloatTimes() throws Exception {
      everyElementCarriesTheEncodedFormOfItsValue(floatScene());
   }

   private <T extends LogicalTime<T, U>, U extends LogicalTimeInterval<U>> void everyElementCarriesTheEncodedFormOfItsValue(
      Scene<T, U> scene) throws Exception {
      List<DataElement> holding = new Elements<>(scene.sender.rti, scene.values).all();
      List<byte[]> forms = scene.values.forms();
      Elements<T, U> own = new Elements<>(scene.sender.rti);
      Elements<T, U> other = new Elements<>(scene.receiver.rti);
      for (int i = 0; i < holding.size(); i++) {
         DataElement element = holding.get(i);
         byte[] form = forms.get(i);
         assertTrue(form.length > 0, element + " has an encoded form");
         // The number of octets of the value, then the octets the value gives of itself.
         byte[] expected = counted(form.length, form);
         assertEquals(hex(expected), hex(element.toByteArray()), element.toString());
         assertEquals(expected.length, element.getEncodedLength(), element.toString());
         assertEquals(4, element.getOctetBoundary(), element.toString());
         // The ambassador that produced the value decodes it, and so does the one of another federate.
         own.all().get(i).decode(expected);
         other.all().get(i).decode(expected);
      }
      assertEquals(scene.values.all(), own.values().all());
      assertEquals(scene.values.all(), other.values().all());
      // A decoded value announces the length it was decoded from and encodes back to the same octets.
      assertEquals(hex(forms), hex(own.values().forms()));
      assertEquals(hex(forms), hex(other.values().forms()));
      for (int i = 0; i < holding.size(); i++) {
         assertEquals(hex(holding.get(i).toByteArray()), hex(other.all().get(i).toByteArray()));
      }
   }

   // ---- In a record and in arrays ----

   @Test
   void aRecordAndArraysOfRealValuesMakeTheRoundTripWithIntegerTimes() throws Exception {
      aRecordAndArraysOfRealValuesMakeTheRoundTrip(integerScene());
   }

   @Test
   void aRecordAndArraysOfRealValuesMakeTheRoundTripWithFloatTimes() throws Exception {
      aRecordAndArraysOfRealValuesMakeTheRoundTrip(floatScene());
   }

   private <T extends LogicalTime<T, U>, U extends LogicalTimeInterval<U>> void aRecordAndArraysOfRealValuesMakeTheRoundTrip(
      Scene<T, U> scene) throws Exception {
      RTIambassador sender = scene.sender.rti;
      RTIambassador receiver = scene.receiver.rti;

      // A fixed record of the twelve elements: a handle factory takes every octet it is handed as the handle,
      // so each field must be handed its own octets and not the fields that follow.
      byte[] record = new Elements<>(sender, scene.values).record().toByteArray();
      assertEquals(hex(sequence(scene.values.forms())), hex(record));
      Elements<T, U> fields = new Elements<>(receiver);
      HLAfixedRecord decodedRecord = fields.record();
      decodedRecord.decode(record);
      assertEquals(scene.values.all(), fields.values().all());
      assertEquals(hex(record), hex(decodedRecord.toByteArray()));

      // A variable array of handles of one kind.
      List<AttributeHandle> attributes = Arrays.asList(scene.sent.name, scene.sent.position, scene.sent.load);
      assertEquals(3, attributes.stream().distinct().count());
      DataElementFactory<HLAattributeHandle> senderHandles = index -> encoders.createHLAattributeHandle(sender);
      HLAvariableArray<HLAattributeHandle> handles = encoders.createHLAvariableArray(senderHandles);
      List<byte[]> handleForms = new ArrayList<>();
      for (AttributeHandle attribute : attributes) {
         handles.addElement(encoders.createHLAattributeHandle(sender, attribute));
         handleForms.add(form(attribute.encodedLength(), attribute::encode));
      }
      byte[] array = handles.toByteArray();
      assertEquals(hex(counted(3, sequence(handleForms))), hex(array));
      DataElementFactory<HLAattributeHandle> receiverHandles = index -> encoders.createHLAattributeHandle(receiver);
      HLAvariableArray<HLAattributeHandle> decodedHandles = encoders.createHLAvariableArray(receiverHandles);
      decodedHandles.decode(array);
      assertEquals(3, decodedHandles.size());
      // The receiver got the same attributes from the RTI by their names.
      assertEquals(scene.received.name, decodedHandles.get(0).getValue());
      assertEquals(scene.received.position, decodedHandles.get(1).getValue());
      assertEquals(scene.received.load, decodedHandles.get(2).getValue());
      assertEquals(hex(array), hex(decodedHandles.toByteArray()));

      // A fixed array of logical times.
      T later = scene.values.time.add(scene.values.interval);
      assertNotEquals(scene.values.time, later);
      HLAfixedArray<HLAlogicalTime<T, U>> times = encoders.createHLAfixedArray(
         encoders.createHLAlogicalTime(sender, scene.values.time), encoders.createHLAlogicalTime(sender, later));
      byte[] timeArray = times.toByteArray();
      assertEquals(hex(sequence(Arrays.asList(form(scene.values.time.encodedLength(), scene.values.time::encode),
         form(later.encodedLength(), later::encode)))), hex(timeArray));
      DataElementFactory<HLAlogicalTime<T, U>> receiverTimes = index -> encoders.createHLAlogicalTime(receiver);
      HLAfixedArray<HLAlogicalTime<T, U>> decodedTimes = encoders.createHLAfixedArray(receiverTimes, 2);
      decodedTimes.decode(timeArray);
      assertEquals(scene.values.time, decodedTimes.get(0).getValue());
      assertEquals(later, decodedTimes.get(1).getValue());

      // A variable array of records, the way the management object model lists things.
      DataElementFactory<HLAfixedRecord> senderRecords = index -> new Elements<T, U>(sender).record();
      HLAvariableArray<HLAfixedRecord> records = encoders.createHLAvariableArray(senderRecords);
      records.addElement(new Elements<>(sender, scene.values).record());
      records.addElement(new Elements<>(sender, scene.values).record());
      List<Elements<T, U>> decodedFields = new ArrayList<>();
      DataElementFactory<HLAfixedRecord> receiverRecords = index -> {
         Elements<T, U> elements = new Elements<>(receiver);
         decodedFields.add(elements);
         return elements.record();
      };
      HLAvariableArray<HLAfixedRecord> decodedRecords = encoders.createHLAvariableArray(receiverRecords);
      decodedRecords.decode(records.toByteArray());
      assertEquals(2, decodedRecords.size());
      assertEquals(hex(records.toByteArray()), hex(decodedRecords.toByteArray()));
      int checked = 0;
      for (Elements<T, U> elements : decodedFields) {
         // The array may have made elements it did not keep: those hold no value.
         if (elements.federate.getValue() != null) {
            assertEquals(scene.values.all(), elements.values().all());
            checked++;
         }
      }
      assertEquals(2, checked);
   }

   // ---- From one federate to another ----

   @Test
   void aFederateDecodesWhatAnotherEncodedAndSentWithIntegerTimes() throws Exception {
      aFederateDecodesWhatAnotherEncodedAndSent(integerScene());
   }

   @Test
   void aFederateDecodesWhatAnotherEncodedAndSentWithFloatTimes() throws Exception {
      aFederateDecodesWhatAnotherEncodedAndSent(floatScene());
   }

   private <T extends LogicalTime<T, U>, U extends LogicalTimeInterval<U>> void aFederateDecodesWhatAnotherEncodedAndSent(
      Scene<T, U> scene) throws Exception {
      Federate sender = scene.sender;
      Federate receiver = scene.receiver;
      Fleet sent = scene.sent;
      Fleet received = scene.received;
      receiver.rti.subscribeObjectClassAttributes(received.vehicle, received.attributes(received.name));
      ObjectInstanceHandle discovered = receiver.awaitArgument("discoverObjectInstance", 0);
      receiver.rti.subscribeInteractionClass(received.hail);
      sender.rti.publishInteractionClass(sent.hail);

      // The RTI does not look inside values: the record travels as one parameter, an array as the other.
      DataElementFactory<HLAobjectInstanceHandle> senderInstances =
         index -> encoders.createHLAobjectInstanceHandle(sender.rti);
      HLAvariableArray<HLAobjectInstanceHandle> instances = encoders.createHLAvariableArray(senderInstances,
         encoders.createHLAobjectInstanceHandle(sender.rti, scene.values.objectInstance),
         encoders.createHLAobjectInstanceHandle(sender.rti, scene.values.objectInstance));
      ParameterHandleValueMap parameters = sender.rti.getParameterHandleValueMapFactory().create(2);
      parameters.put(sent.sender, new Elements<>(sender.rti, scene.values).record().toByteArray());
      parameters.put(sent.text, instances.toByteArray());
      sender.rti.sendInteraction(sent.hail, parameters, new byte[0]);

      Recorder.Event interaction = receiver.await("receiveInteraction");
      ParameterHandleValueMap values = interaction.argument(1);
      Elements<T, U> elements = new Elements<>(receiver.rti);
      elements.record().decode(values.get(received.sender));
      Values<T, U> decoded = elements.values();

      // The RTI knows what each decoded handle designates.
      assertEquals(interaction.<FederateHandle>argument(4), decoded.federate, "the producing federate");
      assertEquals("sender", receiver.rti.getFederateName(decoded.federate));
      assertEquals(receiver.rti.getObjectClassName(received.vehicle), receiver.rti.getObjectClassName(decoded.objectClass));
      assertTrue(receiver.rti.getObjectClassName(decoded.objectClass).endsWith("Vehicle"));
      assertEquals(receiver.rti.getInteractionClassName(received.hail),
         receiver.rti.getInteractionClassName(decoded.interactionClass));
      assertTrue(receiver.rti.getInteractionClassName(decoded.interactionClass).endsWith("Hail"));
      assertEquals(discovered, decoded.objectInstance);
      assertEquals(scene.instanceName, receiver.rti.getObjectInstanceName(decoded.objectInstance));
      assertEquals("Name", receiver.rti.getAttributeName(received.vehicle, decoded.attribute));
      assertEquals("Sender", receiver.rti.getParameterName(received.hail, decoded.parameter));
      assertEquals("Sector", receiver.rti.getDimensionName(decoded.dimension));
      assertEquals("HLAreliable", receiver.rti.getTransportationTypeName(decoded.transportation));
      // A region and a message retraction handle are the sender's own: the RTI tells the receiver so.
      assertEquals(scene.values.region, decoded.region);
      assertThrows(RegionNotCreatedByThisFederate.class, () -> receiver.rti.deleteRegion(decoded.region));
      assertEquals(scene.values.retraction, decoded.retraction);
      assertEquals(scene.values.time, decoded.time);
      assertEquals(scene.values.interval, decoded.interval);
      assertEquals(scene.values.all(), decoded.all());

      DataElementFactory<HLAobjectInstanceHandle> receiverInstances =
         index -> encoders.createHLAobjectInstanceHandle(receiver.rti);
      HLAvariableArray<HLAobjectInstanceHandle> decodedInstances = encoders.createHLAvariableArray(receiverInstances);
      decodedInstances.decode(values.get(received.text));
      assertEquals(2, decodedInstances.size());
      assertEquals(discovered, decodedInstances.get(0).getValue());
      assertEquals(discovered, decodedInstances.get(1).getValue());

      // The sender uses the handles it decodes from its own octets: the message is retracted once (8.22),
      // the region deleted once (9.4).
      Elements<T, U> own = new Elements<>(sender.rti);
      own.record().decode(parameters.get(sent.sender));
      sender.rti.retract(own.retraction.getValue());
      assertThrows(MessageCanNoLongerBeRetracted.class, () -> sender.rti.retract(scene.values.retraction));
      sender.rti.deleteRegion(own.region.getValue());
      assertThrows(InvalidRegion.class, () -> sender.rti.deleteRegion(scene.values.region));
   }

   // ---- What the RTI itself encodes ----

   @Test
   void theElementsDecodeWhatTheRtiEncodesWithIntegerTimes() throws Exception {
      theElementsDecodeWhatTheRtiEncodes(integerScene());
   }

   @Test
   void theElementsDecodeWhatTheRtiEncodesWithFloatTimes() throws Exception {
      theElementsDecodeWhatTheRtiEncodes(floatScene());
   }

   /**
    * The management object model (clause 11): the RTI encodes the handle of a federate, its logical time,
    * its lookahead and its GALT in the attributes of the object instance that describes the federate.
    */
   private <T extends LogicalTime<T, U>, U extends LogicalTimeInterval<U>> void theElementsDecodeWhatTheRtiEncodes(
      Scene<T, U> scene) throws Exception {
      Federate sender = scene.sender;
      Federate receiver = scene.receiver;
      ObjectClassHandle federateClass = receiver.rti.getObjectClassHandle("HLAobjectRoot.HLAmanager.HLAfederate");
      AttributeHandle handle = receiver.rti.getAttributeHandle(federateClass, "HLAfederateHandle");
      AttributeHandle logicalTime = receiver.rti.getAttributeHandle(federateClass, "HLAlogicalTime");
      AttributeHandle lookahead = receiver.rti.getAttributeHandle(federateClass, "HLAlookahead");
      AttributeHandle galt = receiver.rti.getAttributeHandle(federateClass, "HLAGALT");
      receiver.rti.subscribeObjectClassAttributes(federateClass,
         scene.received.attributes(handle, logicalTime, lookahead, galt));
      receiver.rti.requestAttributeValueUpdate(federateClass,
         scene.received.attributes(handle, logicalTime, lookahead, galt), new byte[0]);

      ObjectInstanceHandle aboutSender = describing(receiver, handle, sender.handle);
      ObjectInstanceHandle aboutReceiver = describing(receiver, handle, receiver.handle);
      assertNotEquals(aboutSender, aboutReceiver);

      // The sender regulates: it has a lookahead, and nobody bounds its advance. The receiver is bounded by
      // the sender (8.16), and has no lookahead.
      HLAlogicalTime<T, U> time = encoders.createHLAlogicalTime(receiver.rti);
      time.decode(reflected(receiver, aboutSender, logicalTime));
      assertEquals(sender.rti.queryLogicalTime(), time.getValue());
      HLAlogicalTimeInterval<T, U> interval = encoders.createHLAlogicalTimeInterval(receiver.rti);
      interval.decode(reflected(receiver, aboutSender, lookahead));
      assertEquals(scene.values.interval, interval.getValue());
      assertFalse(sender.rti.queryGALT().timeIsValid);
      time.decode(reflected(receiver, aboutSender, galt));
      assertNull(time.getValue(), "a GALT that is not defined is an empty array (11.4.1)");

      TimeQueryReturn bound = receiver.rti.queryGALT();
      assertTrue(bound.timeIsValid);
      time.decode(reflected(receiver, aboutReceiver, galt));
      assertEquals(bound.time, time.getValue());
      interval.decode(reflected(receiver, aboutReceiver, lookahead));
      assertNull(interval.getValue(), "a federate that does not regulate has no lookahead");
      time.decode(reflected(receiver, aboutReceiver, logicalTime));
      assertEquals(receiver.rti.queryLogicalTime(), time.getValue());
   }

   /** The object instance whose attribute HLAfederateHandle decodes to this federate. */
   private ObjectInstanceHandle describing(Federate observer, AttributeHandle handle, FederateHandle federate)
      throws Exception {
      Recorder.Event reflection = observer.await("reflectAttributeValues", event -> {
         byte[] value = event.<AttributeHandleValueMap>argument(1).get(handle);
         if (value == null) {
            return false;
         }
         HLAfederateHandle element = encoders.createHLAfederateHandle(observer.rti);
         try {
            element.decode(value);
         } catch (DecoderException e) {
            throw new AssertionError("the RTI encoded a federate handle the element refuses", e);
         }
         return federate.equals(element.getValue());
      });
      return reflection.argument(0);
   }

   /** The value of an attribute of an object instance, from the reflection that carries it. */
   private static byte[] reflected(Federate observer, ObjectInstanceHandle instance, AttributeHandle attribute)
      throws Exception {
      Recorder.Event reflection = observer.await("reflectAttributeValues", event -> instance.equals(event.argument(0))
         && event.<AttributeHandleValueMap>argument(1).containsKey(attribute));
      return reflection.<AttributeHandleValueMap>argument(1).get(attribute);
   }

   // ---- What an element refuses ----

   @Test
   void anElementDecodesOnlyWithAnAmbassadorThatHasJoined() throws Exception {
      Scene<HLAinteger64Time, HLAinteger64Interval> scene = integerScene();
      byte[] handleOctets = encoders.createHLAobjectClassHandle(scene.sender.rti, scene.values.objectClass).toByteArray();
      byte[] timeOctets = encoders.createHLAlogicalTime(scene.sender.rti, scene.values.time).toByteArray();

      Federate outsider = Federate.connected(embedded, CallbackModel.HLA_EVOKED);
      federates.add(outsider);
      refuses(outsider.rti, scene, handleOctets, timeOctets, FederateNotExecutionMember.class);
      try (MicroRtiAmbassador unconnected = embedded.ambassador()) {
         refuses(unconnected, scene, handleOctets, timeOctets, NotConnected.class);
      }
      // The elements of a federate that has left decode no more.
      HLAobjectClassHandle before = encoders.createHLAobjectClassHandle(scene.receiver.rti);
      before.decode(handleOctets);
      assertEquals(scene.values.objectClass, before.getValue());
      scene.receiver.rti.resignFederationExecution(ResignAction.NO_ACTION);
      refuses(scene.receiver.rti, scene, handleOctets, timeOctets, FederateNotExecutionMember.class);
   }

   private void refuses(RTIambassador rti, Scene<HLAinteger64Time, HLAinteger64Interval> scene, byte[] handleOctets,
      byte[] timeOctets, Class<? extends Exception> reason) {
      // Encoding needs no RTI: the value encodes itself.
      HLAobjectClassHandle handle = encoders.createHLAobjectClassHandle(rti, scene.values.objectClass);
      assertEquals(hex(handleOctets), hex(handle.toByteArray()));
      DecoderException refusedHandle = assertThrows(DecoderException.class, () -> handle.decode(handleOctets));
      assertTrue(reason.isInstance(refusedHandle.getCause()), String.valueOf(refusedHandle.getCause()));
      assertEquals(scene.values.objectClass, handle.getValue(), "the value is kept when decoding fails");

      HLAlogicalTime<HLAinteger64Time, HLAinteger64Interval> time =
         encoders.createHLAlogicalTime(rti, scene.values.time);
      assertEquals(hex(timeOctets), hex(time.toByteArray()));
      DecoderException refusedTime = assertThrows(DecoderException.class, () -> time.decode(timeOctets));
      assertTrue(reason.isInstance(refusedTime.getCause()), String.valueOf(refusedTime.getCause()));
      assertEquals(scene.values.time, time.getValue(), "the value is kept when decoding fails");
   }

   @Test
   void aTimeElementRefusesOctetsThatAreNotOneLogicalTime() throws Exception {
      Scene<HLAinteger64Time, HLAinteger64Interval> integers = integerScene();
      HLAlogicalTime<HLAinteger64Time, HLAinteger64Interval> time =
         encoders.createHLAlogicalTime(integers.receiver.rti, Times.integerTime(1));
      HLAlogicalTimeInterval<HLAinteger64Time, HLAinteger64Interval> interval =
         encoders.createHLAlogicalTimeInterval(integers.receiver.rti, Times.integerInterval(1));
      byte[] seven = {0, 0, 0, 8, 0, 0, 0, 0, 0, 0, 0, 7};
      time.decode(seven);
      assertEquals(Times.integerTime(7), time.getValue());
      interval.decode(seven);
      assertEquals(Times.integerInterval(7), interval.getValue());
      // Twelve octets announced: the time factory reads a time in the first eight, and that time does not
      // encode back to what was received.
      byte[] longer = {0, 0, 0, 12, 0, 0, 0, 0, 0, 0, 0, 9, 1, 2, 3, 4};
      assertThrows(DecoderException.class, () -> time.decode(longer));
      assertThrows(DecoderException.class, () -> interval.decode(longer));
      // Four octets announced: not a time.
      byte[] shorter = {0, 0, 0, 4, 0, 0, 0, 9};
      assertThrows(DecoderException.class, () -> time.decode(shorter));
      assertThrows(DecoderException.class, () -> interval.decode(shorter));
      // Fewer octets than announced.
      byte[] truncated = {0, 0, 0, 8, 0, 0, 0, 9};
      assertThrows(DecoderException.class, () -> time.decode(truncated));
      assertEquals(Times.integerTime(7), time.getValue(), "the value is kept when decoding fails");
      assertEquals(Times.integerInterval(7), interval.getValue(), "the value is kept when decoding fails");
      // No octets: no value (11.4.1).
      time.decode(new byte[4]);
      assertNull(time.getValue());
      assertEquals(hex(new byte[4]), hex(time.toByteArray()));

      Scene<HLAfloat64Time, HLAfloat64Interval> floats = floatScene();
      HLAlogicalTime<HLAfloat64Time, HLAfloat64Interval> floatTime =
         encoders.createHLAlogicalTime(floats.receiver.rti);
      floatTime.decode(ByteBuffer.allocate(12).putInt(8).putDouble(2.5).array());
      assertEquals(Times.floatTime(2.5), floatTime.getValue());
      // Not a number is not a logical time.
      assertThrows(DecoderException.class,
         () -> floatTime.decode(ByteBuffer.allocate(12).putInt(8).putDouble(Double.NaN).array()));
      assertEquals(Times.floatTime(2.5), floatTime.getValue());
   }

   @Test
   void aHandleElementTakesItsAnnouncedOctetsAndNoMore() throws Exception {
      Scene<HLAinteger64Time, HLAinteger64Interval> scene = integerScene();
      byte[] form = form(scene.values.attribute.encodedLength(), scene.values.attribute::encode);
      // The element is followed by other octets in the buffer: they are not part of the handle.
      byte[] followed = ByteBuffer.allocate(4 + form.length + 6).putInt(form.length).put(form)
         .put(new byte[] {1, 2, 3, 4, 5, 6}).array();
      HLAattributeHandle element = encoders.createHLAattributeHandle(scene.receiver.rti);
      element.decode(followed);
      assertEquals(scene.received.name, element.getValue());
      assertEquals(form.length, element.getValue().encodedLength());
      // Fewer octets than announced.
      byte[] truncated = Arrays.copyOf(counted(form.length, form), 4 + form.length - 1);
      assertThrows(DecoderException.class, () -> element.decode(truncated));
      assertEquals(scene.received.name, element.getValue(), "the value is kept when decoding fails");
      // No octets: no handle (11.4.1).
      element.decode(new byte[4]);
      assertNull(element.getValue());
      assertEquals(hex(new byte[4]), hex(element.toByteArray()));
   }
}
