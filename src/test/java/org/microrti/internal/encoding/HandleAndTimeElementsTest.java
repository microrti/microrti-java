package org.microrti.internal.encoding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.microrti.internal.encoding.Checks.assertOctets;
import static org.microrti.internal.encoding.Checks.check;
import static org.microrti.internal.encoding.Checks.decoded;
import static org.microrti.internal.encoding.Checks.octets;
import static org.microrti.internal.encoding.Checks.refusal;

import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DataElementFactory;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderException;
import hla.rti1516_2025.encoding.EncoderFactory;
import hla.rti1516_2025.encoding.HLAattributeHandle;
import hla.rti1516_2025.encoding.HLAdimensionHandle;
import hla.rti1516_2025.encoding.HLAfederateHandle;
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
import hla.rti1516_2025.exceptions.CouldNotDecode;
import hla.rti1516_2025.exceptions.CouldNotEncode;
import hla.rti1516_2025.exceptions.FederateNotExecutionMember;
import hla.rti1516_2025.exceptions.NotConnected;
import hla.rti1516_2025.exceptions.RTIinternalError;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.microrti.internal.encoding.FakeRti.Behaviour;
import org.microrti.internal.encoding.FakeRti.FakeHandle;
import org.microrti.internal.encoding.FakeRti.FakeInterval;
import org.microrti.internal.encoding.FakeRti.FakeTime;

/**
 * The handle elements and the logical time elements: in the standard MIM (IEEE 1516.1-2025, clause 11) each
 * is a variable array of HLAbyte holding the encoded form of the handle or of the time.
 *
 * <p>The RTI here is a stand-in that fails the test if an element asks it for anything but the factory of
 * its handle type or the time factory.
 */
class HandleAndTimeElementsTest {
   private final EncoderFactory factory = new Encoders();

   /**
    * One kind of handle element, through the methods of its interface.
    *
    * @param <E> the element interface
    */
   private static final class Kind<E extends DataElement> {
      final String name;
      final String getter;
      final Function<RTIambassador, E> create;
      final BiFunction<RTIambassador, FakeHandle, E> createWith;
      final Function<E, Object> getValue;
      final BiFunction<E, FakeHandle, Object> setValue;

      Kind(String name, String getter, Function<RTIambassador, E> create, BiFunction<RTIambassador, FakeHandle, E> createWith,
           Function<E, Object> getValue, BiFunction<E, FakeHandle, Object> setValue) {
         this.name = name;
         this.getter = getter;
         this.create = create;
         this.createWith = createWith;
         this.getValue = getValue;
         this.setValue = setValue;
      }
   }

   private List<Kind<?>> kinds() {
      return List.of(
         new Kind<HLAfederateHandle>("HLAfederateHandle", "getFederateHandleFactory", factory::createHLAfederateHandle,
            factory::createHLAfederateHandle, HLAfederateHandle::getValue, HLAfederateHandle::setValue),
         new Kind<HLAobjectClassHandle>("HLAobjectClassHandle", "getObjectClassHandleFactory", factory::createHLAobjectClassHandle,
            factory::createHLAobjectClassHandle, HLAobjectClassHandle::getValue, HLAobjectClassHandle::setValue),
         new Kind<HLAinteractionClassHandle>("HLAinteractionClassHandle", "getInteractionClassHandleFactory",
            factory::createHLAinteractionClassHandle, factory::createHLAinteractionClassHandle,
            HLAinteractionClassHandle::getValue, HLAinteractionClassHandle::setValue),
         new Kind<HLAobjectInstanceHandle>("HLAobjectInstanceHandle", "getObjectInstanceHandleFactory",
            factory::createHLAobjectInstanceHandle, factory::createHLAobjectInstanceHandle,
            HLAobjectInstanceHandle::getValue, HLAobjectInstanceHandle::setValue),
         new Kind<HLAattributeHandle>("HLAattributeHandle", "getAttributeHandleFactory", factory::createHLAattributeHandle,
            factory::createHLAattributeHandle, HLAattributeHandle::getValue, HLAattributeHandle::setValue),
         new Kind<HLAparameterHandle>("HLAparameterHandle", "getParameterHandleFactory", factory::createHLAparameterHandle,
            factory::createHLAparameterHandle, HLAparameterHandle::getValue, HLAparameterHandle::setValue),
         new Kind<HLAdimensionHandle>("HLAdimensionHandle", "getDimensionHandleFactory", factory::createHLAdimensionHandle,
            factory::createHLAdimensionHandle, HLAdimensionHandle::getValue, HLAdimensionHandle::setValue),
         new Kind<HLAmessageRetractionHandle>("HLAmessageRetractionHandle", "getMessageRetractionHandleFactory",
            factory::createHLAmessageRetractionHandle, factory::createHLAmessageRetractionHandle,
            HLAmessageRetractionHandle::getValue, HLAmessageRetractionHandle::setValue),
         new Kind<HLAregionHandle>("HLAregionHandle", "getRegionHandleFactory", factory::createHLAregionHandle,
            factory::createHLAregionHandle, HLAregionHandle::getValue, HLAregionHandle::setValue),
         new Kind<HLAtransportationTypeHandle>("HLAtransportationTypeHandle", "getTransportationTypeHandleFactory",
            factory::createHLAtransportationTypeHandle, factory::createHLAtransportationTypeHandle,
            HLAtransportationTypeHandle::getValue, HLAtransportationTypeHandle::setValue));
   }

   @Test
   void thereAreTenKindsOfHandleElement() {
      assertEquals(10, kinds().size());
      assertEquals(10, kinds().stream().map(kind -> kind.getter).distinct().count());
   }

   /** A handle is a count and then the octets of its encoded form, whatever their number. */
   @Test
   void eachHandleElementIsACountAndTheEncodedHandle() {
      for (Kind<?> kind : kinds()) {
         eachHandleElementIsACountAndTheEncodedHandle(kind);
      }
   }

   private <E extends DataElement> void eachHandleElementIsACountAndTheEncodedHandle(Kind<E> kind) {
      RTIambassador rti = new FakeRti().ambassador();
      check(kind.createWith.apply(rti, new FakeHandle(octets(0, 0, 0, 7))), () -> kind.create.apply(rti), 4,
         octets(0, 0, 0, 4, 0, 0, 0, 7));
      check(kind.createWith.apply(rti, new FakeHandle(octets(1, 2, 3, 4, 5, 6, 7, 8))), () -> kind.create.apply(rti), 4,
         octets(0, 0, 0, 8, 1, 2, 3, 4, 5, 6, 7, 8));
      check(kind.createWith.apply(rti, new FakeHandle(octets(0xaa, 0xbb, 0xcc))),
         () -> kind.createWith.apply(rti, new FakeHandle(octets(9))), 4, octets(0, 0, 0, 3, 0xaa, 0xbb, 0xcc));
      assertEquals(kind.name + "(FakeHandle(00 00 00 07))",
         kind.createWith.apply(rti, new FakeHandle(octets(0, 0, 0, 7))).toString());
   }

   /** The element decodes with the factory of its own handle type, and asks the RTI for nothing else. */
   @Test
   void eachHandleElementDecodesWithTheFactoryOfItsHandleType() {
      for (Kind<?> kind : kinds()) {
         eachHandleElementDecodesWithTheFactoryOfItsHandleType(kind);
      }
   }

   private <E extends DataElement> void eachHandleElementDecodesWithTheFactoryOfItsHandleType(Kind<E> kind) {
      FakeRti rti = new FakeRti();
      E element = kind.create.apply(rti.ambassador());
      assertNull(kind.getValue.apply(element), kind.name);
      assertEquals(List.of(), rti.asked(), "creating " + kind.name + " asks the RTI for nothing");

      assertSame(element, decoded(element, octets(0, 0, 0, 2, 0xca, 0xfe)));
      assertEquals(new FakeHandle(octets(0xca, 0xfe)), kind.getValue.apply(element), kind.name);
      assertEquals(List.of(kind.getter), rti.asked(), kind.name);

      // Encoding uses the handle alone.
      FakeHandle handle = new FakeHandle(octets(1, 2, 3));
      assertSame(element, kind.setValue.apply(element, handle), kind.name + ".setValue returns the element");
      assertSame(handle, kind.getValue.apply(element));
      assertOctets(octets(0, 0, 0, 3, 1, 2, 3), element.toByteArray(), kind.name);
      assertEquals(7, element.getEncodedLength());
      assertEquals(List.of(kind.getter), rti.asked(), "encoding " + kind.name + " asks the RTI for nothing");
   }

   /**
    * An element without a value is the empty array, both ways (clause 11: an array value that is not defined
    * is encoded as an empty array). The RTI is not asked to decode nothing.
    */
   @Test
   void anElementWithoutValueIsTheEmptyArray() {
      for (Kind<?> kind : kinds()) {
         anElementWithoutValueIsTheEmptyArray(kind);
      }
   }

   private <E extends DataElement> void anElementWithoutValueIsTheEmptyArray(Kind<E> kind) {
      FakeRti rti = new FakeRti();
      check(kind.create.apply(rti.ambassador()), () -> kind.createWith.apply(rti.ambassador(), new FakeHandle(octets(9))), 4,
         octets(0, 0, 0, 0));
      check(kind.createWith.apply(rti.ambassador(), null), () -> kind.create.apply(rti.ambassador()), 4, octets(0, 0, 0, 0));

      E element = kind.createWith.apply(rti.ambassador(), new FakeHandle(octets(9)));
      decoded(element, octets(0, 0, 0, 0));
      assertNull(kind.getValue.apply(element), kind.name);
      kind.setValue.apply(element, new FakeHandle(octets(9)));
      kind.setValue.apply(element, null);
      assertNull(kind.getValue.apply(element), kind.name);
      assertOctets(octets(0, 0, 0, 0), element.toByteArray(), kind.name + " without a value");
      assertEquals(kind.name + "(null)", element.toString());
      assertEquals(List.of(), rti.asked(), kind.name + " without a value asks the RTI for nothing");
   }

   /** Encoding needs no RTI; decoding a handle does. */
   @Test
   void anElementMadeWithoutAnAmbassadorEncodesButDoesNotDecode() {
      for (Kind<?> kind : kinds()) {
         DataElement element = kind.createWith.apply(null, new FakeHandle(octets(1, 2)));
         assertOctets(octets(0, 0, 0, 2, 1, 2), element.toByteArray(), kind.name);
         assertEquals(kind.name + ": the element was made without an RTIambassador to decode with",
            refusal(element, octets(0, 0, 0, 1, 7)));
         assertOctets(octets(0, 0, 0, 2, 1, 2), element.toByteArray(), kind.name + " keeps its value");
         decoded(element, octets(0, 0, 0, 0));
         assertOctets(octets(0, 0, 0, 0), element.toByteArray(), kind.name + " decoded from the empty array");
      }
   }

   /** Whatever the ambassador or the factory throws is a DecoderException that carries it. */
   @Test
   void aHandleTheRtiCannotDecodeIsRefused() {
      for (Kind<?> kind : kinds()) {
         aHandleTheRtiCannotDecodeIsRefused(kind);
      }
   }

   private <E extends DataElement> void aHandleTheRtiCannotDecodeIsRefused(Kind<E> kind) {
      byte[] encoded = octets(0, 0, 0, 4, 1, 2, 3, 4);
      assertCause(NotConnected.class, kind, Behaviour.NOT_CONNECTED, encoded);
      assertCause(FederateNotExecutionMember.class, kind, Behaviour.NOT_JOINED, encoded);
      assertCause(CouldNotDecode.class, kind, Behaviour.COULD_NOT_DECODE, encoded);
      assertCause(RTIinternalError.class, kind, Behaviour.INTERNAL_ERROR, encoded);
      assertCause(IllegalStateException.class, kind, Behaviour.UNCHECKED, encoded);
      // A factory that runs off the three octets it was given.
      assertCause(ArrayIndexOutOfBoundsException.class, kind, Behaviour.DECODES_FOUR_OCTETS, octets(0, 0, 0, 3, 1, 2, 3));

      E element = kind.createWith.apply(new FakeRti(Behaviour.RETURNS_NULL).ambassador(), new FakeHandle(octets(9)));
      assertEquals(kind.name + ": the factory decoded no value", refusal(element, encoded));
      assertEquals(new FakeHandle(octets(9)), kind.getValue.apply(element), kind.name + " keeps its value");
   }

   private <E extends DataElement> void assertCause(Class<? extends Throwable> cause, Kind<E> kind, Behaviour behaviour,
                                                    byte[] encoded) {
      FakeRti rti = new FakeRti(behaviour);
      E element = kind.createWith.apply(rti.ambassador(), new FakeHandle(octets(9)));
      DecoderException refused = assertThrows(DecoderException.class, () -> element.decode(encoded), kind.name + " " + behaviour);
      assertTrue(refused.getMessage().startsWith(kind.name + ": the value could not be decoded: "), refused.getMessage());
      assertSame(cause, refused.getCause().getClass(), kind.name + " " + behaviour);
      assertEquals(new FakeHandle(octets(9)), kind.getValue.apply(element), kind.name + " keeps its value");
      assertEquals(List.of(kind.getter), rti.asked());
   }

   /**
    * The factory is given exactly the announced octets. A handle that does not take them all would not
    * encode back to what was received: it is refused.
    */
   @Test
   void aHandleThatDoesNotTakeTheAnnouncedOctetsIsRefused() {
      for (Kind<?> kind : kinds()) {
         DataElement element = kind.create.apply(new FakeRti(Behaviour.DECODES_FOUR_OCTETS).ambassador());
         decoded(element, octets(0, 0, 0, 4, 1, 2, 3, 4));
         assertEquals(
            kind.name + ": 6 octet(s) announced, but the encoded form of the decoded value takes 4",
            refusal(element, octets(0, 0, 0, 6, 9, 9, 9, 9, 9, 9)));
         assertOctets(octets(0, 0, 0, 4, 1, 2, 3, 4), element.toByteArray(), kind.name + " keeps its value");
      }
   }

   /** The octets after the announced ones are not shown to the factory. */
   @Test
   void theFactorySeesOnlyTheAnnouncedOctets() {
      for (Kind<?> kind : kinds()) {
         DataElement element = kind.create.apply(new FakeRti().ambassador());
         decoded(element, octets(0, 0, 0, 2, 1, 2, 0xee, 0xee, 0xee));
         assertOctets(octets(0, 0, 0, 2, 1, 2), element.toByteArray(), kind.name);
      }
   }

   @Test
   void handleElementsRefuseCountsThatCannotBeHonest() {
      for (Kind<?> kind : kinds()) {
         FakeRti rti = new FakeRti();
         DataElement element = kind.create.apply(rti.ambassador());
         assertEquals("element count 2147483647 exceeds the 8 remaining octet(s)",
            refusal(element, octets(0x7f, 0xff, 0xff, 0xff, 0, 0, 0, 0, 0, 0, 0, 0)));
         assertEquals("element count 5 exceeds the 4 remaining octet(s)", refusal(element, octets(0, 0, 0, 5, 1, 2, 3, 4)));
         assertEquals("invalid element count -1", refusal(element, octets(0xff, 0xff, 0xff, 0xff, 1, 2)));
         assertEquals(List.of(), rti.asked(), kind.name + " asks the RTI for nothing it cannot read");
      }
   }

   /** A handle that cannot give its encoded form makes the element one that cannot be encoded. */
   @Test
   void aHandleThatCannotBeEncodedIsRefused() {
      for (Kind<?> kind : kinds()) {
         DataElement negative = kind.createWith.apply(null, FakeHandle.announcing(-1));
         assertEquals(kind.name + ": the value announces an encoded length of -1",
            assertThrows(EncoderException.class, negative::toByteArray).getMessage());
         assertThrows(EncoderException.class, negative::getEncodedLength);

         DataElement failing = kind.createWith.apply(null, FakeHandle.failingToEncode());
         EncoderException refused = assertThrows(EncoderException.class, failing::toByteArray);
         assertTrue(refused.getMessage().startsWith(kind.name + ": the value could not be encoded: "), refused.getMessage());
         assertSame(IllegalStateException.class, refused.getCause().getClass());
      }
   }

   /**
    * A MOM datatype: HLAinteractionSubList, a variable array of records of an interaction class handle and
    * an HLAboolean.
    */
   @Test
   void handlesInsideConstructedElements() throws DecoderException {
      FakeRti rti = new FakeRti();
      DataElementFactory<HLAfixedRecord> subscriptions = index -> subscription(rti.ambassador(), null, false);
      HLAvariableArray<HLAfixedRecord> list = factory.createHLAvariableArray(subscriptions,
         subscription(rti.ambassador(), new FakeHandle(octets(0, 0, 0, 9)), true),
         subscription(rti.ambassador(), new FakeHandle(octets(0, 0, 0, 0x0a, 0x0b)), false));
      byte[] expected = octets(0, 0, 0, 2, // two subscriptions
         0, 0, 0, 4, 0, 0, 0, 9, 0, 0, 0, 1, // a handle of four octets, true
         0, 0, 0, 5, 0, 0, 0, 0x0a, 0x0b, 0, 0, 0, 0, 0, 0, 0); // a handle of five octets, padding, false
      check(list, () -> factory.createHLAvariableArray(subscriptions), 4, expected);

      HLAvariableArray<HLAfixedRecord> decoded = factory.createHLAvariableArray(subscriptions).decode(expected);
      HLAinteractionClassHandle second = (HLAinteractionClassHandle) decoded.get(1).get(0);
      assertEquals(new FakeHandle(octets(0, 0, 0, 0x0a, 0x0b)), second.getValue());
   }

   private HLAfixedRecord subscription(RTIambassador rti, FakeHandle interactionClass, boolean active) {
      HLAfixedRecord record = factory.createHLAfixedRecord();
      record.add(factory.createHLAinteractionClassHandle(rti, interactionClass));
      record.add(factory.createHLAboolean(active));
      return record;
   }

   // --- Logical times -------------------------------------------------------------------------------------

   private HLAlogicalTime<FakeTime, FakeInterval> time(RTIambassador rti) {
      return factory.createHLAlogicalTime(rti);
   }

   private HLAlogicalTime<FakeTime, FakeInterval> time(RTIambassador rti, FakeTime value) {
      return factory.createHLAlogicalTime(rti, value);
   }

   private HLAlogicalTimeInterval<FakeTime, FakeInterval> interval(RTIambassador rti) {
      return factory.createHLAlogicalTimeInterval(rti);
   }

   private HLAlogicalTimeInterval<FakeTime, FakeInterval> interval(RTIambassador rti, FakeInterval value) {
      return factory.createHLAlogicalTimeInterval(rti, value);
   }

   @Test
   void aLogicalTimeIsACountAndTheEncodedTime() throws DecoderException {
      FakeRti rti = new FakeRti();
      check(time(rti.ambassador(), new FakeTime(5)), () -> time(rti.ambassador()), 4,
         octets(0, 0, 0, 8, 0, 0, 0, 0, 0, 0, 0, 5));
      check(time(rti.ambassador(), new FakeTime(Double.doubleToRawLongBits(1.0))),
         () -> time(rti.ambassador(), new FakeTime(9)), 4,
         octets(0, 0, 0, 8, 0x3f, 0xf0, 0, 0, 0, 0, 0, 0));

      FakeRti fresh = new FakeRti();
      HLAlogicalTime<FakeTime, FakeInterval> element = time(fresh.ambassador());
      assertNull(element.getValue());
      assertEquals(List.of(), fresh.asked());
      assertSame(element, element.decode(octets(0, 0, 0, 8, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xfe)));
      assertEquals(new FakeTime(-2), element.getValue());
      assertEquals(List.of("getTimeFactory"), fresh.asked());

      FakeTime later = new FakeTime(7);
      assertSame(element, element.setValue(later));
      assertSame(later, element.getValue());
      assertOctets(octets(0, 0, 0, 8, 0, 0, 0, 0, 0, 0, 0, 7), element.toByteArray(), "a time set");
      assertEquals("HLAlogicalTime(FakeTime(7))", element.toString());
      assertEquals(List.of("getTimeFactory"), fresh.asked(), "encoding asks the RTI for nothing");
   }

   @Test
   void aLogicalTimeIntervalIsACountAndTheEncodedInterval() throws DecoderException {
      FakeRti rti = new FakeRti();
      check(interval(rti.ambassador(), new FakeInterval(-3)), () -> interval(rti.ambassador()), 4,
         octets(0, 0, 0, 8, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xfd));
      check(interval(rti.ambassador(), new FakeInterval(Double.doubleToRawLongBits(0.5))),
         () -> interval(rti.ambassador(), new FakeInterval(9)), 4,
         octets(0, 0, 0, 8, 0x3f, 0xe0, 0, 0, 0, 0, 0, 0));

      FakeRti fresh = new FakeRti();
      HLAlogicalTimeInterval<FakeTime, FakeInterval> element = interval(fresh.ambassador());
      assertNull(element.getValue());
      assertSame(element, element.decode(octets(0, 0, 0, 8, 0, 0, 0, 0, 0, 0, 1, 0)));
      assertEquals(new FakeInterval(256), element.getValue());
      assertEquals(List.of("getTimeFactory"), fresh.asked());

      FakeInterval other = new FakeInterval(1);
      assertSame(element, element.setValue(other));
      assertSame(other, element.getValue());
      assertOctets(octets(0, 0, 0, 8, 0, 0, 0, 0, 0, 0, 0, 1), element.toByteArray(), "an interval set");
      assertEquals("HLAlogicalTimeInterval(FakeInterval(1))", element.toString());
   }

   /** The standard MIM: an empty array is a time, or an interval, that is not defined. */
   @Test
   void aTimeThatIsNotDefinedIsTheEmptyArray() throws DecoderException {
      FakeRti rti = new FakeRti();
      check(time(rti.ambassador()), () -> time(rti.ambassador(), new FakeTime(9)), 4, octets(0, 0, 0, 0));
      check(interval(rti.ambassador()), () -> interval(rti.ambassador(), new FakeInterval(9)), 4,
         octets(0, 0, 0, 0));
      check(time(rti.ambassador(), null), () -> time(rti.ambassador()), 4,
         octets(0, 0, 0, 0));
      check(interval(rti.ambassador(), null), () -> interval(rti.ambassador()),
         4, octets(0, 0, 0, 0));

      HLAlogicalTime<FakeTime, FakeInterval> element = time(rti.ambassador(), new FakeTime(9));
      assertNull(element.decode(octets(0, 0, 0, 0)).getValue());
      assertEquals("HLAlogicalTime(null)", element.toString());
      assertEquals(List.of(), rti.asked(), "the RTI is not asked to decode nothing");

      // Without an ambassador a time is encoded all the same, and only the empty array is decoded.
      HLAlogicalTime<FakeTime, FakeInterval> alone = time(null, new FakeTime(1));
      assertOctets(octets(0, 0, 0, 8, 0, 0, 0, 0, 0, 0, 0, 1), alone.toByteArray(), "a time without an ambassador");
      assertEquals("HLAlogicalTime: the element was made without an RTIambassador to decode with",
         refusal(alone, octets(0, 0, 0, 8, 0, 0, 0, 0, 0, 0, 0, 2)));
      assertNull(alone.decode(octets(0, 0, 0, 0)).getValue());
   }

   @Test
   void aTimeTheRtiCannotDecodeIsRefused() {
      byte[] encoded = octets(0, 0, 0, 8, 0, 0, 0, 0, 0, 0, 0, 5);
      assertTimeCause(NotConnected.class, Behaviour.NOT_CONNECTED, encoded);
      assertTimeCause(FederateNotExecutionMember.class, Behaviour.NOT_JOINED, encoded);
      assertTimeCause(CouldNotDecode.class, Behaviour.COULD_NOT_DECODE, encoded);
      assertTimeCause(IllegalStateException.class, Behaviour.UNCHECKED, encoded);
      // Three octets are no time of this federation execution.
      assertTimeCause(CouldNotDecode.class, Behaviour.DECODES, octets(0, 0, 0, 3, 1, 2, 3));

      RTIambassador nothing = new FakeRti(Behaviour.RETURNS_NULL).ambassador();
      assertEquals("HLAlogicalTime: the factory decoded no value", refusal(time(nothing), encoded));
      assertEquals("HLAlogicalTimeInterval: the factory decoded no value", refusal(interval(nothing), encoded));

      // Nine octets: the factory reads a time in the first eight, which would not encode back to nine.
      RTIambassador rti = new FakeRti().ambassador();
      byte[] nine = octets(0, 0, 0, 9, 0, 0, 0, 0, 0, 0, 0, 5, 0);
      assertEquals("HLAlogicalTime: 9 octet(s) announced, but the encoded form of the decoded value takes 8",
         refusal(time(rti), nine));
      assertEquals("HLAlogicalTimeInterval: 9 octet(s) announced, but the encoded form of the decoded value takes 8",
         refusal(interval(rti), nine));

      assertEquals("element count 2147483647 exceeds the 8 remaining octet(s)",
         refusal(time(rti), octets(0x7f, 0xff, 0xff, 0xff, 0, 0, 0, 0, 0, 0, 0, 0)));
      assertEquals("invalid element count -1", refusal(interval(rti), octets(0xff, 0xff, 0xff, 0xff)));
   }

   private void assertTimeCause(Class<? extends Throwable> cause, Behaviour behaviour, byte[] encoded) {
      FakeRti rti = new FakeRti(behaviour);
      HLAlogicalTime<FakeTime, FakeInterval> time = time(rti.ambassador(), new FakeTime(9));
      DecoderException refused = assertThrows(DecoderException.class, () -> time.decode(encoded), "time, " + behaviour);
      assertTrue(refused.getMessage().startsWith("HLAlogicalTime: the value could not be decoded: "), refused.getMessage());
      assertSame(cause, refused.getCause().getClass(), "time, " + behaviour);
      assertEquals(new FakeTime(9), time.getValue(), "the element keeps its value");

      HLAlogicalTimeInterval<FakeTime, FakeInterval> interval =
         interval(rti.ambassador(), new FakeInterval(9));
      refused = assertThrows(DecoderException.class, () -> interval.decode(encoded), "interval, " + behaviour);
      assertTrue(refused.getMessage().startsWith("HLAlogicalTimeInterval: the value could not be decoded: "),
         refused.getMessage());
      assertSame(cause, refused.getCause().getClass(), "interval, " + behaviour);
      assertEquals(new FakeInterval(9), interval.getValue(), "the element keeps its value");
      assertEquals(List.of("getTimeFactory", "getTimeFactory"), rti.asked());
   }

   /** The interface of a time lets its encoding fail: the element then cannot be encoded. */
   @Test
   void aTimeThatCannotBeEncodedIsRefused() {
      HLAlogicalTime<FakeTime, FakeInterval> element = time(null, FakeTime.failingToEncode());
      EncoderException refused = assertThrows(EncoderException.class, element::toByteArray);
      assertTrue(refused.getMessage().startsWith("HLAlogicalTime: the value could not be encoded: "), refused.getMessage());
      assertSame(CouldNotEncode.class, refused.getCause().getClass());
   }

   /** A MOM-like record: a time, an interval and a federate handle, each a variable array of bytes. */
   @Test
   void timesInsideConstructedElements() {
      FakeRti rti = new FakeRti();
      HLAfixedRecord record = factory.createHLAfixedRecord();
      record.add(factory.createHLAoctet((byte) 1));
      record.add(time(rti.ambassador(), new FakeTime(2)));
      record.add(time(rti.ambassador()));
      record.add(interval(rti.ambassador(), new FakeInterval(3)));
      record.add(factory.createHLAfederateHandle(rti.ambassador(), new FakeHandle(octets(0xaa))));
      record.add(factory.createHLAoctet((byte) 4));
      check(record, () -> {
         HLAfixedRecord blank = factory.createHLAfixedRecord();
         blank.add(factory.createHLAoctet());
         blank.add(time(rti.ambassador()));
         blank.add(time(rti.ambassador(), new FakeTime(9)));
         blank.add(interval(rti.ambassador()));
         blank.add(factory.createHLAfederateHandle(rti.ambassador()));
         blank.add(factory.createHLAoctet());
         return blank;
      }, 4, octets(1, 0, 0, 0, // an octet, padding to the boundary 4 of the time
         0, 0, 0, 8, 0, 0, 0, 0, 0, 0, 0, 2, // a time
         0, 0, 0, 0, // a time that is not defined
         0, 0, 0, 8, 0, 0, 0, 0, 0, 0, 0, 3, // an interval
         0, 0, 0, 1, 0xaa, // a handle of one octet
         4)); // an octet right after it
   }
}
