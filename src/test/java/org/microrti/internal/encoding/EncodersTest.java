package org.microrti.internal.encoding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.microrti.internal.encoding.Checks.assertOctets;
import static org.microrti.internal.encoding.Checks.octets;

import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DataElementFactory;
import hla.rti1516_2025.encoding.EncoderFactory;
import hla.rti1516_2025.encoding.HLAextendableVariantRecord;
import hla.rti1516_2025.encoding.HLAfixedRecord;
import hla.rti1516_2025.encoding.HLAinteger16BE;
import hla.rti1516_2025.encoding.HLAlogicalTime;
import hla.rti1516_2025.encoding.HLAlogicalTimeInterval;
import hla.rti1516_2025.encoding.HLAoctet;
import hla.rti1516_2025.encoding.HLAvariantRecord;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.microrti.internal.encoding.FakeRti.FakeHandle;
import org.microrti.internal.encoding.FakeRti.FakeInterval;
import org.microrti.internal.encoding.FakeRti.FakeTime;

/**
 * The factory itself (IEEE 1516.1-2025, 12.11.4.2): every method of {@link EncoderFactory} is called, and
 * the element it returns is the one its name and its arguments say.
 */
class EncodersTest {
   private final EncoderFactory factory = new Encoders();
   private final RTIambassador rti = new FakeRti().ambassador();
   private final FakeHandle handle = new FakeHandle(octets(0, 0, 0, 7));
   private final byte[] noHandle = octets(0, 0, 0, 0);
   private final byte[] aHandle = octets(0, 0, 0, 4, 0, 0, 0, 7);

   /** A call of one method of the factory: the element it must return, by its type and its octets. */
   private static final class Call {
      final Supplier<? extends DataElement> call;
      final byte[] expected;

      Call(Supplier<? extends DataElement> call, byte[] expected) {
         this.call = call;
         this.expected = expected;
      }
   }

   /** Every method of the interface, by its name and the types of its parameters. */
   private Map<String, Call> calls() {
      Map<String, Call> calls = new LinkedHashMap<>();
      DataElementFactory<HLAinteger16BE> numbers = index -> factory.createHLAinteger16BE((short) (index + 1));

      calls.put("createHLAASCIIchar()", new Call(() -> factory.createHLAASCIIchar(), octets(0)));
      calls.put("createHLAASCIIchar(byte)", new Call(() -> factory.createHLAASCIIchar((byte) 'A'), octets(0x41)));
      calls.put("createHLAASCIIstring()", new Call(() -> factory.createHLAASCIIstring(), octets(0, 0, 0, 0)));
      calls.put("createHLAASCIIstring(String)", new Call(() -> factory.createHLAASCIIstring("ab"), octets(0, 0, 0, 2, 'a', 'b')));
      calls.put("createHLAboolean()", new Call(() -> factory.createHLAboolean(), octets(0, 0, 0, 0)));
      calls.put("createHLAboolean(boolean)", new Call(() -> factory.createHLAboolean(true), octets(0, 0, 0, 1)));
      calls.put("createHLAbyte()", new Call(() -> factory.createHLAbyte(), octets(0)));
      calls.put("createHLAbyte(byte)", new Call(() -> factory.createHLAbyte((byte) 7), octets(7)));
      calls.put("createHLAvariantRecord(DataElement)", new Call(() -> {
         HLAvariantRecord<HLAoctet> record = factory.createHLAvariantRecord(factory.createHLAoctet((byte) 1));
         return record.setVariant(factory.createHLAoctet((byte) 1), factory.createHLAinteger32BE(5));
      }, octets(1, 0, 0, 0, 0, 0, 0, 5)));
      calls.put("createHLAextendableVariantRecord(DataElement)", new Call(() -> {
         HLAextendableVariantRecord<HLAoctet> record = factory.createHLAextendableVariantRecord(factory.createHLAoctet((byte) 1));
         return record.setVariant(factory.createHLAoctet((byte) 1), factory.createHLAinteger32BE(5));
      }, octets(1, 0, 0, 0, 0, 0, 0, 4, 0, 0, 0, 5)));
      calls.put("createHLAfixedRecord()", new Call(() -> {
         HLAfixedRecord record = factory.createHLAfixedRecord();
         record.add(factory.createHLAoctet((byte) 1));
         record.add(factory.createHLAinteger16BE((short) 2));
         return record;
      }, octets(1, 0, 0, 2)));
      calls.put("createHLAfixedArray(DataElementFactory, int)",
         new Call(() -> factory.createHLAfixedArray(numbers, 3), octets(0, 1, 0, 2, 0, 3)));
      calls.put("createHLAfixedArray(DataElement[])",
         new Call(() -> factory.createHLAfixedArray(factory.createHLAinteger16BE((short) 4), factory.createHLAinteger16BE((short) 5)),
            octets(0, 4, 0, 5)));
      calls.put("createHLAfloat32BE()", new Call(() -> factory.createHLAfloat32BE(), octets(0, 0, 0, 0)));
      calls.put("createHLAfloat32BE(float)", new Call(() -> factory.createHLAfloat32BE(1.0f), octets(0x3f, 0x80, 0, 0)));
      calls.put("createHLAfloat32LE()", new Call(() -> factory.createHLAfloat32LE(), octets(0, 0, 0, 0)));
      calls.put("createHLAfloat32LE(float)", new Call(() -> factory.createHLAfloat32LE(1.0f), octets(0, 0, 0x80, 0x3f)));
      calls.put("createHLAfloat64BE()", new Call(() -> factory.createHLAfloat64BE(), new byte[8]));
      calls.put("createHLAfloat64BE(double)",
         new Call(() -> factory.createHLAfloat64BE(1.0), octets(0x3f, 0xf0, 0, 0, 0, 0, 0, 0)));
      calls.put("createHLAfloat64LE()", new Call(() -> factory.createHLAfloat64LE(), new byte[8]));
      calls.put("createHLAfloat64LE(double)",
         new Call(() -> factory.createHLAfloat64LE(1.0), octets(0, 0, 0, 0, 0, 0, 0xf0, 0x3f)));
      calls.put("createHLAinteger16BE()", new Call(() -> factory.createHLAinteger16BE(), octets(0, 0)));
      calls.put("createHLAinteger16BE(short)", new Call(() -> factory.createHLAinteger16BE((short) 0x0102), octets(1, 2)));
      calls.put("createHLAinteger16LE()", new Call(() -> factory.createHLAinteger16LE(), octets(0, 0)));
      calls.put("createHLAinteger16LE(short)", new Call(() -> factory.createHLAinteger16LE((short) 0x0102), octets(2, 1)));
      calls.put("createHLAinteger32BE()", new Call(() -> factory.createHLAinteger32BE(), octets(0, 0, 0, 0)));
      calls.put("createHLAinteger32BE(int)", new Call(() -> factory.createHLAinteger32BE(0x01020304), octets(1, 2, 3, 4)));
      calls.put("createHLAinteger32LE()", new Call(() -> factory.createHLAinteger32LE(), octets(0, 0, 0, 0)));
      calls.put("createHLAinteger32LE(int)", new Call(() -> factory.createHLAinteger32LE(0x01020304), octets(4, 3, 2, 1)));
      calls.put("createHLAinteger64BE()", new Call(() -> factory.createHLAinteger64BE(), new byte[8]));
      calls.put("createHLAinteger64BE(long)",
         new Call(() -> factory.createHLAinteger64BE(0x0102030405060708L), octets(1, 2, 3, 4, 5, 6, 7, 8)));
      calls.put("createHLAinteger64LE()", new Call(() -> factory.createHLAinteger64LE(), new byte[8]));
      calls.put("createHLAinteger64LE(long)",
         new Call(() -> factory.createHLAinteger64LE(0x0102030405060708L), octets(8, 7, 6, 5, 4, 3, 2, 1)));
      calls.put("createHLAunsignedInteger16BE()", new Call(() -> factory.createHLAunsignedInteger16BE(), octets(0, 0)));
      calls.put("createHLAunsignedInteger16BE(short)",
         new Call(() -> factory.createHLAunsignedInteger16BE((short) 0xfffe), octets(0xff, 0xfe)));
      calls.put("createHLAunsignedInteger16LE()", new Call(() -> factory.createHLAunsignedInteger16LE(), octets(0, 0)));
      calls.put("createHLAunsignedInteger16LE(short)",
         new Call(() -> factory.createHLAunsignedInteger16LE((short) 0xfffe), octets(0xfe, 0xff)));
      calls.put("createHLAunsignedInteger32BE()", new Call(() -> factory.createHLAunsignedInteger32BE(), octets(0, 0, 0, 0)));
      calls.put("createHLAunsignedInteger32BE(int)",
         new Call(() -> factory.createHLAunsignedInteger32BE(0xdeadbeef), octets(0xde, 0xad, 0xbe, 0xef)));
      calls.put("createHLAunsignedInteger32LE()", new Call(() -> factory.createHLAunsignedInteger32LE(), octets(0, 0, 0, 0)));
      calls.put("createHLAunsignedInteger32LE(int)",
         new Call(() -> factory.createHLAunsignedInteger32LE(0xdeadbeef), octets(0xef, 0xbe, 0xad, 0xde)));
      calls.put("createHLAunsignedInteger64BE()", new Call(() -> factory.createHLAunsignedInteger64BE(), new byte[8]));
      calls.put("createHLAunsignedInteger64BE(long)", new Call(() -> factory.createHLAunsignedInteger64BE(0xfedcba9876543210L),
         octets(0xfe, 0xdc, 0xba, 0x98, 0x76, 0x54, 0x32, 0x10)));
      calls.put("createHLAunsignedInteger64LE()", new Call(() -> factory.createHLAunsignedInteger64LE(), new byte[8]));
      calls.put("createHLAunsignedInteger64LE(long)", new Call(() -> factory.createHLAunsignedInteger64LE(0xfedcba9876543210L),
         octets(0x10, 0x32, 0x54, 0x76, 0x98, 0xba, 0xdc, 0xfe)));
      calls.put("createHLAoctet()", new Call(() -> factory.createHLAoctet(), octets(0)));
      calls.put("createHLAoctet(byte)", new Call(() -> factory.createHLAoctet((byte) 0xab), octets(0xab)));
      calls.put("createHLAoctetPairBE()", new Call(() -> factory.createHLAoctetPairBE(), octets(0, 0)));
      calls.put("createHLAoctetPairBE(short)", new Call(() -> factory.createHLAoctetPairBE((short) 0x1234), octets(0x12, 0x34)));
      calls.put("createHLAoctetPairLE()", new Call(() -> factory.createHLAoctetPairLE(), octets(0, 0)));
      calls.put("createHLAoctetPairLE(short)", new Call(() -> factory.createHLAoctetPairLE((short) 0x1234), octets(0x34, 0x12)));
      calls.put("createHLAopaqueData()", new Call(() -> factory.createHLAopaqueData(), octets(0, 0, 0, 0)));
      calls.put("createHLAopaqueData(byte[])", new Call(() -> factory.createHLAopaqueData(octets(1, 2)), octets(0, 0, 0, 2, 1, 2)));
      calls.put("createHLAunicodeChar()", new Call(() -> factory.createHLAunicodeChar(), octets(0, 0)));
      calls.put("createHLAunicodeChar(short)", new Call(() -> factory.createHLAunicodeChar((short) 0x20ac), octets(0x20, 0xac)));
      calls.put("createHLAunicodeString()", new Call(() -> factory.createHLAunicodeString(), octets(0, 0, 0, 0)));
      calls.put("createHLAunicodeString(String)",
         new Call(() -> factory.createHLAunicodeString("ab"), octets(0, 0, 0, 2, 0, 'a', 0, 'b')));
      calls.put("createHLAvariableArray(DataElementFactory, DataElement[])",
         new Call(() -> factory.createHLAvariableArray(numbers, factory.createHLAinteger16BE((short) 9)).resize(3),
            octets(0, 0, 0, 3, 0, 9, 0, 2, 0, 3)));
      calls.put("createHLAfederateHandle(RTIambassador)", new Call(() -> factory.createHLAfederateHandle(rti), noHandle));
      calls.put("createHLAfederateHandle(RTIambassador, FederateHandle)",
         new Call(() -> factory.createHLAfederateHandle(rti, handle), aHandle));
      calls.put("createHLAobjectClassHandle(RTIambassador)", new Call(() -> factory.createHLAobjectClassHandle(rti), noHandle));
      calls.put("createHLAobjectClassHandle(RTIambassador, ObjectClassHandle)",
         new Call(() -> factory.createHLAobjectClassHandle(rti, handle), aHandle));
      calls.put("createHLAinteractionClassHandle(RTIambassador)",
         new Call(() -> factory.createHLAinteractionClassHandle(rti), noHandle));
      calls.put("createHLAinteractionClassHandle(RTIambassador, InteractionClassHandle)",
         new Call(() -> factory.createHLAinteractionClassHandle(rti, handle), aHandle));
      calls.put("createHLAobjectInstanceHandle(RTIambassador)", new Call(() -> factory.createHLAobjectInstanceHandle(rti), noHandle));
      calls.put("createHLAobjectInstanceHandle(RTIambassador, ObjectInstanceHandle)",
         new Call(() -> factory.createHLAobjectInstanceHandle(rti, handle), aHandle));
      calls.put("createHLAattributeHandle(RTIambassador)", new Call(() -> factory.createHLAattributeHandle(rti), noHandle));
      calls.put("createHLAattributeHandle(RTIambassador, AttributeHandle)",
         new Call(() -> factory.createHLAattributeHandle(rti, handle), aHandle));
      calls.put("createHLAparameterHandle(RTIambassador)", new Call(() -> factory.createHLAparameterHandle(rti), noHandle));
      calls.put("createHLAparameterHandle(RTIambassador, ParameterHandle)",
         new Call(() -> factory.createHLAparameterHandle(rti, handle), aHandle));
      calls.put("createHLAdimensionHandle(RTIambassador)", new Call(() -> factory.createHLAdimensionHandle(rti), noHandle));
      calls.put("createHLAdimensionHandle(RTIambassador, DimensionHandle)",
         new Call(() -> factory.createHLAdimensionHandle(rti, handle), aHandle));
      calls.put("createHLAmessageRetractionHandle(RTIambassador)",
         new Call(() -> factory.createHLAmessageRetractionHandle(rti), noHandle));
      calls.put("createHLAmessageRetractionHandle(RTIambassador, MessageRetractionHandle)",
         new Call(() -> factory.createHLAmessageRetractionHandle(rti, handle), aHandle));
      calls.put("createHLAregionHandle(RTIambassador)", new Call(() -> factory.createHLAregionHandle(rti), noHandle));
      calls.put("createHLAregionHandle(RTIambassador, RegionHandle)",
         new Call(() -> factory.createHLAregionHandle(rti, handle), aHandle));
      calls.put("createHLAtransportationTypeHandle(RTIambassador)",
         new Call(() -> factory.createHLAtransportationTypeHandle(rti), noHandle));
      calls.put("createHLAtransportationTypeHandle(RTIambassador, TransportationTypeHandle)",
         new Call(() -> factory.createHLAtransportationTypeHandle(rti, handle), aHandle));
      calls.put("createHLAlogicalTime(RTIambassador)", new Call(() -> {
         HLAlogicalTime<FakeTime, FakeInterval> time = factory.createHLAlogicalTime(rti);
         return time;
      }, noHandle));
      calls.put("createHLAlogicalTime(RTIambassador, LogicalTime)", new Call(() -> {
         HLAlogicalTime<FakeTime, FakeInterval> time = factory.createHLAlogicalTime(rti, new FakeTime(5));
         return time;
      }, octets(0, 0, 0, 8, 0, 0, 0, 0, 0, 0, 0, 5)));
      calls.put("createHLAlogicalTimeInterval(RTIambassador)", new Call(() -> {
         HLAlogicalTimeInterval<FakeTime, FakeInterval> interval = factory.createHLAlogicalTimeInterval(rti);
         return interval;
      }, noHandle));
      calls.put("createHLAlogicalTimeInterval(RTIambassador, LogicalTimeInterval)", new Call(() -> {
         HLAlogicalTimeInterval<FakeTime, FakeInterval> interval = factory.createHLAlogicalTimeInterval(rti, new FakeInterval(6));
         return interval;
      }, octets(0, 0, 0, 8, 0, 0, 0, 0, 0, 0, 0, 6)));
      return calls;
   }

   private static String signature(Method method) {
      List<String> parameters = new ArrayList<>();
      for (Class<?> parameter : method.getParameterTypes()) {
         parameters.add(parameter.getSimpleName());
      }
      return method.getName() + "(" + String.join(", ", parameters) + ")";
   }

   /** Fails when the interface has a method this test does not call, or the test names one it has not. */
   @Test
   void everyMethodOfTheFactoryIsCalled() {
      TreeSet<String> methods = new TreeSet<>();
      for (Method method : EncoderFactory.class.getMethods()) {
         assertTrue(methods.add(signature(method)), "two methods with the signature " + signature(method));
      }
      assertEquals(methods, new TreeSet<>(calls().keySet()));
      assertEquals(EncoderFactory.class.getMethods().length, calls().size());
   }

   /** Each method returns a new element of the type it declares, holding what it was given. */
   @Test
   void everyMethodReturnsTheElementItNames() {
      Map<String, Call> calls = calls();
      for (Method method : EncoderFactory.class.getMethods()) {
         String signature = signature(method);
         Call call = calls.get(signature);
         assertNotNull(call, "no call of " + signature);
         DataElement element = call.call.get();
         assertNotNull(element, signature);
         assertTrue(method.getReturnType().isInstance(element),
            signature + " returned " + element.getClass().getName() + ", which is no " + method.getReturnType().getSimpleName());
         assertOctets(call.expected, element.toByteArray(), signature);
         assertEquals(call.expected.length, element.getEncodedLength(), signature);
         assertNotSame(element, call.call.get(), signature + " returns a new element each time");
         // The elements are of this package and none of its classes is public but the factory.
         assertEquals(Encoders.class.getPackage(), element.getClass().getPackage(), signature);
         assertTrue(!Modifier.isPublic(element.getClass().getModifiers()), signature + " returned a public class");
      }
   }

   /**
    * What the rest of the client relies on: a public class of this name with a public constructor without
    * arguments, which is an {@link EncoderFactory}.
    */
   @Test
   void theFactoryIsFoundByItsName() throws ReflectiveOperationException {
      Class<?> type = Class.forName("org.microrti.internal.encoding.Encoders");
      assertTrue(Modifier.isPublic(type.getModifiers()));
      Constructor<?> constructor = type.getConstructor();
      assertTrue(Modifier.isPublic(constructor.getModifiers()));
      Object made = constructor.newInstance();
      assertTrue(made instanceof EncoderFactory);
      assertOctets(octets(0, 0, 0, 5), ((EncoderFactory) made).createHLAinteger32BE(5).toByteArray(), "an element of that factory");
   }

   /** The factory has no state: the elements of two factories work together. */
   @Test
   void elementsOfTwoFactoriesWorkTogether() {
      EncoderFactory other = new Encoders();
      HLAfixedRecord record = factory.createHLAfixedRecord();
      record.add(other.createHLAoctet((byte) 1));
      record.add(factory.createHLAvariableArray(index -> other.createHLAinteger16BE(), other.createHLAinteger16BE((short) 2)));
      assertOctets(octets(1, 0, 0, 0, 0, 0, 0, 1, 0, 2), record.toByteArray(), "a record of elements of two factories");
   }
}
