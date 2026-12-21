package org.microrti.internal.encoding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.microrti.internal.encoding.Checks.octets;

import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DataElementFactory;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderFactory;
import hla.rti1516_2025.encoding.HLAASCIIstring;
import hla.rti1516_2025.encoding.HLAextendableVariantRecord;
import hla.rti1516_2025.encoding.HLAfixedRecord;
import hla.rti1516_2025.encoding.HLAfloat64BE;
import hla.rti1516_2025.encoding.HLAinteger16BE;
import hla.rti1516_2025.encoding.HLAinteger32BE;
import hla.rti1516_2025.encoding.HLAinteger64BE;
import hla.rti1516_2025.encoding.HLAlogicalTime;
import hla.rti1516_2025.encoding.HLAlogicalTimeInterval;
import hla.rti1516_2025.encoding.HLAoctet;
import hla.rti1516_2025.encoding.HLAunicodeString;
import hla.rti1516_2025.encoding.HLAvariableArray;
import hla.rti1516_2025.encoding.HLAvariantRecord;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.microrti.internal.encoding.FakeRti.FakeHandle;
import org.microrti.internal.encoding.FakeRti.FakeInterval;
import org.microrti.internal.encoding.FakeRti.FakeTime;

/**
 * The Java elements against the Rust crate {@code microrti-encoding}: the same data travels between a Java
 * federate and a Rust or Python one, so the same values must be the same octets.
 *
 * <p>The resource {@code rust-vectors.txt} holds encodings made by the Rust crate; its header says how to
 * make it again, with the program of the directory {@code rust-vectors} next to it. Each vector has a
 * counterpart here, built with the Java API, which must have the same octet boundary, encode to the same
 * octets and decode them back; the test fails if a vector has no counterpart, or a counterpart no vector.
 */
class CrossVectorsTest {
   private static final String RESOURCE = "rust-vectors.txt";

   /**
    * Vectors of which a proper prefix is an encoding too: an extendable variant record that ends with the
    * padding after a length of zero also decodes without that padding.
    */
   private static final Set<String> A_PREFIX_DECODES = Set.of("extendable_wide_discriminant_without_alternative",
      "extendable_wide_discriminant_without_alternative_then_octet");

   private final EncoderFactory factory = new Encoders();
   private final RTIambassador rti = new FakeRti().ambassador();
   private final Map<String, Counterpart> counterparts = new LinkedHashMap<>();

   private final DataElementFactory<HLAoctet> octetFactory = index -> factory.createHLAoctet();
   private final DataElementFactory<HLAinteger16BE> integer16Factory = index -> factory.createHLAinteger16BE();
   private final DataElementFactory<HLAinteger64BE> integer64Factory = index -> factory.createHLAinteger64BE();
   private final DataElementFactory<HLAfloat64BE> float64Factory = index -> factory.createHLAfloat64BE();
   private final DataElementFactory<HLAunicodeString> stringFactory = index -> factory.createHLAunicodeString();
   private final DataElementFactory<HLAASCIIstring> asciiFactory = index -> factory.createHLAASCIIstring();
   private final DataElementFactory<HLAfixedRecord> pairFactory = index -> pair(0, 0);

   /** One vector of the file. */
   private static final class Vector {
      final String name;
      final int boundary;
      final byte[] octets;

      Vector(String name, int boundary, byte[] octets) {
         this.name = name;
         this.boundary = boundary;
         this.octets = octets;
      }
   }

   /** The Java value of a vector, and an element of the same datatype with another value to decode into. */
   private static final class Counterpart {
      final Supplier<? extends DataElement> value;
      final Supplier<? extends DataElement> blank;

      Counterpart(Supplier<? extends DataElement> value, Supplier<? extends DataElement> blank) {
         this.value = value;
         this.blank = blank;
      }
   }

   CrossVectorsTest() {
      basicRepresentations();
      simpleDatatypesAndStrings();
      handlesAndTimes();
      arraysAndFixedRecords();
      variantRecords();
      extendableVariantRecords();
   }

   private void vector(String name, Supplier<? extends DataElement> value, Supplier<? extends DataElement> blank) {
      assertTrue(counterparts.put(name, new Counterpart(value, blank)) == null, "two counterparts named " + name);
   }

   private static List<Vector> vectors() {
      List<Vector> vectors = new ArrayList<>();
      InputStream resource = CrossVectorsTest.class.getResourceAsStream(RESOURCE);
      assertNotNull(resource, "the resource " + RESOURCE);
      try (BufferedReader reader = new BufferedReader(new InputStreamReader(resource, StandardCharsets.UTF_8))) {
         for (String line = reader.readLine(); line != null; line = reader.readLine()) {
            if (line.isEmpty() || line.startsWith("#")) {
               continue;
            }
            int equals = line.indexOf('=');
            String[] head = line.substring(0, equals).trim().split(" ");
            assertEquals(2, head.length, "a name and an octet boundary in: " + line);
            vectors.add(new Vector(head[0], Integer.parseInt(head[1]), Checks.hex(line.substring(equals + 1))));
         }
      } catch (IOException e) {
         throw new UncheckedIOException(e);
      }
      return vectors;
   }

   @Test
   void everyVectorHasACounterpartAndEveryCounterpartAVector() {
      List<String> names = new ArrayList<>();
      for (Vector vector : vectors()) {
         names.add(vector.name);
      }
      assertEquals(new ArrayList<>(counterparts.keySet()), names, "the vectors of " + RESOURCE + " and their counterparts, in order");
      assertTrue(names.size() >= 117, "the file lost vectors: " + names.size());
   }

   @TestFactory
   Stream<DynamicTest> theJavaElementsEncodeAsTheRustCrateDoes() {
      return vectors().stream().map(vector -> DynamicTest.dynamicTest(vector.name, () -> {
         Counterpart counterpart = counterparts.get(vector.name);
         if (counterpart == null) {
            fail("the vector " + vector.name + " of " + RESOURCE + " has no counterpart in this test");
         }
         if (A_PREFIX_DECODES.contains(vector.name)) {
            Checks.checkWithoutPrefixes(counterpart.value.get(), counterpart.blank, vector.boundary, vector.octets);
         } else {
            Checks.check(counterpart.value.get(), counterpart.blank, vector.boundary, vector.octets);
         }
      }));
   }

   /**
    * The octets of each vector with one of them changed, cut short, or followed by more: the element takes
    * what it is given or refuses it with a DecoderException, and nothing else comes out.
    */
   @Test
   void everyVectorChangedOrCutIsDecodedOrRefused() {
      int[] replacements = {0x00, 0x01, 0x03, 0x04, 0x08, 0x7f, 0x80, 0xd8, 0xdc, 0xfe, 0xff};
      int taken = 0;
      int refused = 0;
      for (Vector vector : vectors()) {
         Counterpart counterpart = counterparts.get(vector.name);
         assertNotNull(counterpart, vector.name);
         for (int index = 0; index < vector.octets.length; index++) {
            for (int replacement : replacements) {
               byte[] changed = vector.octets.clone();
               changed[index] = (byte) replacement;
               if (Checks.decodesOrRefuses(counterpart.blank.get(), changed)) {
                  taken++;
               } else {
                  refused++;
               }
               // The same change, then cut right after it.
               byte[] cut = java.util.Arrays.copyOf(changed, index + 1);
               if (Checks.decodesOrRefuses(counterpart.blank.get(), cut)) {
                  taken++;
               } else {
                  refused++;
               }
            }
         }
      }
      // Both happen: a changed value is still a value, a changed count or discriminant often is not.
      assertTrue(taken > 1000, "changed vectors that were taken: " + taken);
      assertTrue(refused > 1000, "changed vectors that were refused: " + refused);
   }

   // --- The counterparts, in the order of the file --------------------------------------------------------

   private void basicRepresentations() {
      vector("octet", () -> factory.createHLAoctet((byte) 0xab), factory::createHLAoctet);
      vector("octet_pair_be", () -> factory.createHLAoctetPairBE((short) 0x1234), factory::createHLAoctetPairBE);
      vector("octet_pair_le", () -> factory.createHLAoctetPairLE((short) 0x1234), factory::createHLAoctetPairLE);
      vector("integer16_be", () -> factory.createHLAinteger16BE((short) -2), factory::createHLAinteger16BE);
      vector("integer16_le", () -> factory.createHLAinteger16LE((short) -2), factory::createHLAinteger16LE);
      vector("integer32_be", () -> factory.createHLAinteger32BE(0x01020304), factory::createHLAinteger32BE);
      vector("integer32_le", () -> factory.createHLAinteger32LE(0x01020304), factory::createHLAinteger32LE);
      vector("integer32_be_min", () -> factory.createHLAinteger32BE(Integer.MIN_VALUE), factory::createHLAinteger32BE);
      vector("integer32_le_min", () -> factory.createHLAinteger32LE(Integer.MIN_VALUE), factory::createHLAinteger32LE);
      vector("integer64_be", () -> factory.createHLAinteger64BE(0x0102030405060708L), factory::createHLAinteger64BE);
      vector("integer64_le", () -> factory.createHLAinteger64LE(0x0102030405060708L), factory::createHLAinteger64LE);
      vector("integer64_be_minus_two", () -> factory.createHLAinteger64BE(-2), factory::createHLAinteger64BE);
      vector("integer64_le_minus_two", () -> factory.createHLAinteger64LE(-2), factory::createHLAinteger64LE);
      vector("unsigned_integer16_be", () -> factory.createHLAunsignedInteger16BE((short) 0xfffe),
         factory::createHLAunsignedInteger16BE);
      vector("unsigned_integer16_le", () -> factory.createHLAunsignedInteger16LE((short) 0xfffe),
         factory::createHLAunsignedInteger16LE);
      vector("unsigned_integer32_be", () -> factory.createHLAunsignedInteger32BE(0xdeadbeef),
         factory::createHLAunsignedInteger32BE);
      vector("unsigned_integer32_le", () -> factory.createHLAunsignedInteger32LE(0xdeadbeef),
         factory::createHLAunsignedInteger32LE);
      vector("unsigned_integer64_be", () -> factory.createHLAunsignedInteger64BE(0xfedcba9876543210L),
         factory::createHLAunsignedInteger64BE);
      vector("unsigned_integer64_le", () -> factory.createHLAunsignedInteger64LE(0xfedcba9876543210L),
         factory::createHLAunsignedInteger64LE);
      vector("unsigned_integer64_be_max", () -> factory.createHLAunsignedInteger64BE(-1L), factory::createHLAunsignedInteger64BE);
      vector("float32_be", () -> factory.createHLAfloat32BE(-2.5f), factory::createHLAfloat32BE);
      vector("float32_le", () -> factory.createHLAfloat32LE(-2.5f), factory::createHLAfloat32LE);
      vector("float32_le_nan_with_payload", () -> factory.createHLAfloat32LE(Float.intBitsToFloat(0x7fc0002a)),
         factory::createHLAfloat32LE);
      vector("float64_be", () -> factory.createHLAfloat64BE(-2.5), factory::createHLAfloat64BE);
      vector("float64_le", () -> factory.createHLAfloat64LE(-2.5), factory::createHLAfloat64LE);
      vector("float64_be_infinity", () -> factory.createHLAfloat64BE(Double.POSITIVE_INFINITY), factory::createHLAfloat64BE);
      vector("float64_le_negative_zero", () -> factory.createHLAfloat64LE(-0.0), () -> factory.createHLAfloat64LE(1.0));
      vector("float64_be_nan_with_payload", () -> factory.createHLAfloat64BE(Double.longBitsToDouble(0x7ff800000000002aL)),
         factory::createHLAfloat64BE);
   }

   private void simpleDatatypesAndStrings() {
      vector("ascii_char", () -> factory.createHLAASCIIchar((byte) 'A'), factory::createHLAASCIIchar);
      vector("ascii_char_above_7_bits", () -> factory.createHLAASCIIchar((byte) 0xe9), factory::createHLAASCIIchar);
      vector("unicode_char", () -> factory.createHLAunicodeChar((short) 0x20ac), factory::createHLAunicodeChar);
      vector("byte", () -> factory.createHLAbyte((byte) 7), factory::createHLAbyte);
      vector("boolean_false", () -> factory.createHLAboolean(false), () -> factory.createHLAboolean(true));
      vector("boolean_true", () -> factory.createHLAboolean(true), factory::createHLAboolean);
      vector("ascii_string_empty", () -> factory.createHLAASCIIstring(""), () -> factory.createHLAASCIIstring("other"));
      vector("ascii_string", () -> factory.createHLAASCIIstring("HLA"), factory::createHLAASCIIstring);
      vector("unicode_string_empty", () -> factory.createHLAunicodeString(""), () -> factory.createHLAunicodeString("other"));
      vector("unicode_string", () -> factory.createHLAunicodeString("H\u00e9"), factory::createHLAunicodeString);
      vector("unicode_string_outside_the_bmp", () -> factory.createHLAunicodeString("a\ud83d\ude00"),
         factory::createHLAunicodeString);
      vector("unicode_string_with_byte_order_mark", () -> factory.createHLAunicodeString("\ufeffx"),
         factory::createHLAunicodeString);
      vector("opaque_data_empty", () -> factory.createHLAopaqueData(new byte[0]), () -> factory.createHLAopaqueData(octets(9)));
      vector("opaque_data", () -> factory.createHLAopaqueData(octets(1, 2, 3)), factory::createHLAopaqueData);
   }

   private void handlesAndTimes() {
      FakeHandle four = new FakeHandle(octets(0, 0, 0, 7));
      FakeHandle eight = new FakeHandle(octets(1, 2, 3, 4, 5, 6, 7, 8));
      FakeHandle three = new FakeHandle(octets(0xaa, 0xbb, 0xcc));
      vector("federate_handle", () -> factory.createHLAfederateHandle(rti, four), () -> factory.createHLAfederateHandle(rti));
      vector("object_class_handle", () -> factory.createHLAobjectClassHandle(rti, four),
         () -> factory.createHLAobjectClassHandle(rti));
      vector("interaction_class_handle", () -> factory.createHLAinteractionClassHandle(rti, four),
         () -> factory.createHLAinteractionClassHandle(rti));
      vector("object_instance_handle", () -> factory.createHLAobjectInstanceHandle(rti, eight),
         () -> factory.createHLAobjectInstanceHandle(rti));
      vector("attribute_handle", () -> factory.createHLAattributeHandle(rti, four), () -> factory.createHLAattributeHandle(rti));
      vector("parameter_handle", () -> factory.createHLAparameterHandle(rti, four), () -> factory.createHLAparameterHandle(rti));
      vector("dimension_handle", () -> factory.createHLAdimensionHandle(rti, four), () -> factory.createHLAdimensionHandle(rti));
      vector("message_retraction_handle", () -> factory.createHLAmessageRetractionHandle(rti, three),
         () -> factory.createHLAmessageRetractionHandle(rti));
      vector("region_handle", () -> factory.createHLAregionHandle(rti, eight), () -> factory.createHLAregionHandle(rti));
      vector("transportation_type_handle", () -> factory.createHLAtransportationTypeHandle(rti, four),
         () -> factory.createHLAtransportationTypeHandle(rti));
      vector("federate_handle_without_value", () -> factory.createHLAfederateHandle(rti),
         () -> factory.createHLAfederateHandle(rti, four));
      // The Rust crate names the time representation when it reads the value; here the stand-in for the
      // RTI has one time type of 64 bits, which carries the bits of either.
      vector("logical_time_integer", () -> time(new FakeTime(5)), () -> time(null));
      vector("logical_time_float", () -> time(new FakeTime(Double.doubleToRawLongBits(1.0))), () -> time(null));
      vector("logical_time_not_defined", () -> time(null), () -> time(new FakeTime(9)));
      vector("logical_time_interval_integer", () -> interval(new FakeInterval(-3)), () -> interval(null));
      vector("logical_time_interval_float", () -> interval(new FakeInterval(Double.doubleToRawLongBits(0.5))),
         () -> interval(null));
      vector("logical_time_interval_not_defined", () -> interval(null), () -> interval(new FakeInterval(9)));
      DataElementFactory<HLAfixedRecord> subscriptions = index -> subscription(null, false);
      vector("interaction_subscription_list",
         () -> factory.createHLAvariableArray(subscriptions, subscription(new FakeHandle(octets(0, 0, 0, 9)), true),
            subscription(new FakeHandle(octets(0, 0, 0, 0x0a, 0x0b)), false)),
         () -> factory.createHLAvariableArray(subscriptions));
   }

   private void arraysAndFixedRecords() {
      vector("fixed_array_integer16",
         () -> factory.createHLAfixedArray(factory.createHLAinteger16BE((short) 1), factory.createHLAinteger16BE((short) 2),
            factory.createHLAinteger16BE((short) 3)),
         () -> factory.createHLAfixedArray(integer16Factory, 3));
      vector("fixed_array_example_4_14_10_4", () -> factory.createHLAfixedArray(pair(5, 0xaa), pair(6, 0xbb)),
         () -> factory.createHLAfixedArray(pairFactory, 2));
      vector("fixed_array_of_octets_empty", () -> factory.createHLAfixedArray(octetFactory, 0),
         () -> factory.createHLAfixedArray(octetFactory, 0));
      vector("fixed_array_of_float64_empty", () -> factory.createHLAfixedArray(float64Factory, 0),
         () -> factory.createHLAfixedArray(float64Factory, 0));
      vector("variable_array_integer64",
         () -> factory.createHLAvariableArray(integer64Factory, factory.createHLAinteger64BE(1), factory.createHLAinteger64BE(2)),
         () -> factory.createHLAvariableArray(integer64Factory));
      vector("variable_array_example_4_14_10_5", () -> factory.createHLAvariableArray(float64Factory, factory.createHLAfloat64BE(1.0)),
         () -> factory.createHLAvariableArray(float64Factory));
      vector("variable_array_octets", () -> octetArray(1, 2, 3), () -> factory.createHLAvariableArray(octetFactory));
      vector("variable_array_integer16",
         () -> factory.createHLAvariableArray(integer16Factory, factory.createHLAinteger16BE((short) 1),
            factory.createHLAinteger16BE((short) 2)),
         () -> factory.createHLAvariableArray(integer16Factory));
      vector("variable_array_of_records", () -> factory.createHLAvariableArray(pairFactory, pair(5, 0xaa), pair(6, 0xbb)),
         () -> factory.createHLAvariableArray(pairFactory));
      DataElementFactory<HLAvariableArray<HLAoctet>> octetArrays = index -> factory.createHLAvariableArray(octetFactory);
      vector("variable_array_of_variable_arrays", () -> factory.createHLAvariableArray(octetArrays, octetArray(1), octetArray(2, 3)),
         () -> factory.createHLAvariableArray(octetArrays));
      vector("variable_array_of_strings",
         () -> factory.createHLAvariableArray(stringFactory, factory.createHLAunicodeString("a"), factory.createHLAunicodeString("bc")),
         () -> factory.createHLAvariableArray(stringFactory));
      vector("variable_array_of_ascii_strings",
         () -> factory.createHLAvariableArray(asciiFactory, factory.createHLAASCIIstring("abc"), factory.createHLAASCIIstring(""),
            factory.createHLAASCIIstring("d")),
         () -> factory.createHLAvariableArray(asciiFactory));
      DataElementFactory<HLAvariableArray<HLAinteger64BE>> wideArrays = index -> factory.createHLAvariableArray(integer64Factory);
      vector("variable_array_of_wide_arrays",
         () -> factory.createHLAvariableArray(wideArrays, factory.createHLAvariableArray(integer64Factory, factory.createHLAinteger64BE(9)),
            factory.createHLAvariableArray(integer64Factory)),
         () -> factory.createHLAvariableArray(wideArrays));
      vector("variable_array_integer64_empty", () -> factory.createHLAvariableArray(integer64Factory),
         () -> factory.createHLAvariableArray(integer64Factory, factory.createHLAinteger64BE(4)));
      vector("variable_array_octets_empty", () -> factory.createHLAvariableArray(octetFactory), () -> octetArray(1, 2));

      vector("fixed_record_example_4_14_10_1",
         () -> record(factory.createHLAoctet((byte) 0xaa), factory.createHLAboolean(true), factory.createHLAfloat64BE(1.0)),
         () -> record(factory.createHLAoctet(), factory.createHLAboolean(), factory.createHLAfloat64BE()));
      vector("fixed_record_example_4_14_10_1_reversed",
         () -> record(factory.createHLAfloat64BE(1.0), factory.createHLAboolean(true), factory.createHLAoctet((byte) 0xaa)),
         () -> record(factory.createHLAfloat64BE(), factory.createHLAboolean(), factory.createHLAoctet()));
      vector("fixed_record_octet_then_integer32", () -> record(factory.createHLAoctet((byte) 0xaa), factory.createHLAinteger32BE(5)),
         () -> record(factory.createHLAoctet(), factory.createHLAinteger32BE()));
      vector("fixed_record_integer32_then_octet", () -> pair(5, 0xaa), () -> pair(0, 0));
      vector("fixed_record_of_four_sizes",
         () -> record(factory.createHLAoctet((byte) 1), factory.createHLAinteger16BE((short) 0x0203), factory.createHLAoctet((byte) 4),
            factory.createHLAinteger64BE(5)),
         () -> record(factory.createHLAoctet(), factory.createHLAinteger16BE(), factory.createHLAoctet(), factory.createHLAinteger64BE()));
      vector("fixed_record_empty", factory::createHLAfixedRecord, factory::createHLAfixedRecord);
      vector("fixed_record_nested",
         () -> record(factory.createHLAoctet((byte) 1),
            record(factory.createHLAinteger16BE((short) 0x0203), factory.createHLAfloat64BE(1.0)),
            factory.createHLAvariableArray(integer16Factory, factory.createHLAinteger16BE((short) 1),
               factory.createHLAinteger16BE((short) 2))),
         () -> record(factory.createHLAoctet(), record(factory.createHLAinteger16BE(), factory.createHLAfloat64BE()),
            factory.createHLAvariableArray(integer16Factory)));
      vector("fixed_record_of_many_datatypes",
         () -> record(factory.createHLAfloat64LE(1.0),
            factory.createHLAvariableArray(index -> factory.createHLAunsignedInteger16LE(),
               factory.createHLAunsignedInteger16LE((short) 0x0102), factory.createHLAunsignedInteger16LE((short) 0x0304)),
            factory.createHLAfixedArray(factory.createHLAfloat32BE(1.0f), factory.createHLAfloat32BE(2.0f)),
            factory.createHLAboolean(true), factory.createHLAopaqueData(octets(9, 8, 7)), factory.createHLAunicodeString("z")),
         () -> record(factory.createHLAfloat64LE(), factory.createHLAvariableArray(index -> factory.createHLAunsignedInteger16LE()),
            factory.createHLAfixedArray(index -> factory.createHLAfloat32BE(), 2), factory.createHLAboolean(),
            factory.createHLAopaqueData(), factory.createHLAunicodeString()));
      vector("fixed_record_empty_array_then_octet",
         () -> record(factory.createHLAvariableArray(integer64Factory), factory.createHLAoctet((byte) 7)),
         () -> record(factory.createHLAvariableArray(integer64Factory, factory.createHLAinteger64BE(1)), factory.createHLAoctet()));
      vector("fixed_record_array_then_octet",
         () -> record(factory.createHLAvariableArray(integer64Factory, factory.createHLAinteger64BE(9)), factory.createHLAoctet((byte) 7)),
         () -> record(factory.createHLAvariableArray(integer64Factory), factory.createHLAoctet()));
      vector("fixed_record_octet_then_empty_array",
         () -> record(factory.createHLAoctet((byte) 7), factory.createHLAvariableArray(float64Factory)),
         () -> record(factory.createHLAoctet(), factory.createHLAvariableArray(float64Factory, factory.createHLAfloat64BE(1))));
      vector("fixed_record_octet_empty_fixed_array_octet",
         () -> record(factory.createHLAoctet((byte) 7), factory.createHLAfixedArray(float64Factory, 0), factory.createHLAoctet((byte) 8)),
         () -> record(factory.createHLAoctet(), factory.createHLAfixedArray(float64Factory, 0), factory.createHLAoctet()));
   }

   private void variantRecords() {
      vector("variant_record_example_4_14_10_2_integer", () -> example2(1, 0x01020304, 0, 0), () -> example2(2, 0, 0, 0));
      vector("variant_record_example_4_14_10_2_record", () -> example2(2, 0, 0xaa, 0xbb), () -> example2(1, 0, 0, 0));
      vector("variant_record_small_alternative", () -> mixed(1, 0x0102, 0), () -> mixed(2, 0, 0));
      vector("variant_record_big_alternative", () -> mixed(2, 0, 1.0), () -> mixed(1, 0, 0));
      vector("variant_record_without_alternative", () -> mixed(3, 0, 0), () -> mixed(1, 0, 0));
      vector("variant_record_then_octet", () -> record(mixed(1, 0x0102, 0), factory.createHLAoctet((byte) 9)),
         () -> record(mixed(3, 0, 0), factory.createHLAoctet()));
      vector("variant_record_without_alternative_then_octet", () -> record(mixed(3, 0, 0), factory.createHLAoctet((byte) 9)),
         () -> record(mixed(1, 0, 0), factory.createHLAoctet()));
      DataElementFactory<HLAvariantRecord<HLAoctet>> mixedFactory = index -> mixed(1, 0, 0);
      vector("variable_array_of_variant_records", () -> factory.createHLAvariableArray(mixedFactory, mixed(3, 0, 0), mixed(1, 5, 0)),
         () -> factory.createHLAvariableArray(mixedFactory));
      vector("variant_record_boolean_alternative", () -> serverValue(0, true, 0, ""), () -> serverValue(3, false, 0, ""));
      vector("variant_record_integer_alternative", () -> serverValue(3, false, 2, ""), () -> serverValue(0, false, 0, ""));
      vector("variant_record_string_alternative", () -> serverValue(4, false, 0, "Ab"), () -> serverValue(0, false, 0, ""));
      vector("variant_record_in_variant_record", () -> outer(mixed(2, 0, 1.0)), () -> outer(mixed(1, 0, 0)));
      vector("variant_record_without_alternative_in_variant_record", () -> outer(mixed(3, 0, 0)), () -> outer(mixed(1, 0, 0)));
      vector("variant_record_with_wide_discriminant", () -> wideVariant(5), () -> wideVariant(0));
   }

   private void extendableVariantRecords() {
      vector("extendable_example_4_14_10_3_float", () -> example3(1, 1.0f, 0, 0), () -> example3(2, 0, 0, 0));
      vector("extendable_example_4_14_10_3_record", () -> example3(2, 0, 0xaa, 0xbb), () -> example3(1, 0, 0, 0));
      vector("extendable_boolean_alternative", () -> garnish(1, true, 0), () -> garnish(2, false, 0));
      vector("extendable_integer_alternative", () -> garnish(2, false, 3), () -> garnish(1, false, 0));
      vector("extendable_wide_alternative", () -> shapes(5, 1, ""), () -> shapes(7, 0, ""));
      vector("extendable_without_alternative", () -> shapes(7, 0, ""), () -> shapes(5, 0, ""));
      vector("extendable_string_alternative", () -> shapes(4, 0, "ab"), () -> shapes(5, 0, ""));
      vector("extendable_wide_discriminant", () -> wideDiscriminant(1, 7), () -> wideDiscriminant(2, 0));
      vector("extendable_wide_discriminant_without_alternative", () -> wideDiscriminant(2, 0), () -> wideDiscriminant(1, 0));
      vector("extendable_in_record",
         () -> record(factory.createHLAoctet((byte) 4), garnish(2, false, 3), factory.createHLAoctet((byte) 9)),
         () -> record(factory.createHLAoctet(), garnish(1, false, 0), factory.createHLAoctet()));
      vector("extendable_wide_discriminant_without_alternative_then_octet",
         () -> record(wideDiscriminant(2, 0), factory.createHLAoctet((byte) 9)),
         () -> record(wideDiscriminant(1, 0), factory.createHLAoctet()));
      DataElementFactory<HLAextendableVariantRecord<HLAinteger32BE>> garnishes = index -> garnish(1, false, 0);
      vector("variable_array_of_extendable",
         () -> factory.createHLAvariableArray(garnishes, garnish(1, false, 0), garnish(2, false, 3)),
         () -> factory.createHLAvariableArray(garnishes));
      vector("extendable_record_alternative", () -> recordAlternative(0xaa, 5), () -> recordAlternative(0, 0));
      vector("extendable_in_extendable", () -> extendableOuter(garnish(2, false, 3)), () -> extendableOuter(garnish(1, false, 0)));
      vector("extendable_in_variant_record", () -> variantOuter(garnish(2, false, 3)), () -> variantOuter(garnish(1, false, 0)));
      // The value of this one is what decoding makes of the octets: they are kept, and encoded back.
      vector("extendable_octets_passed_on", () -> {
         HLAextendableVariantRecord<HLAoctet> passing = shapes(5, 0, "");
         try {
            return passing.decode(octets(7, 0, 0, 0, 0, 0, 0, 2, 1, 2));
         } catch (DecoderException e) {
            throw new AssertionError(e);
         }
      }, () -> shapes(5, 0, ""));
   }

   // --- The datatypes of the vectors, as the program of rust-vectors builds them ---------------------------

   private HLAfixedRecord record(DataElement... fields) {
      HLAfixedRecord record = factory.createHLAfixedRecord();
      for (DataElement field : fields) {
         record.add(field);
      }
      return record;
   }

   /** A record of an HLAinteger32BE and an HLAoctet. */
   private HLAfixedRecord pair(int number, int octet) {
      return record(factory.createHLAinteger32BE(number), factory.createHLAoctet((byte) octet));
   }

   private HLAvariableArray<HLAoctet> octetArray(int... values) {
      HLAvariableArray<HLAoctet> array = factory.createHLAvariableArray(octetFactory);
      for (int value : values) {
         array.addElement(factory.createHLAoctet((byte) value));
      }
      return array;
   }

   private HLAlogicalTime<FakeTime, FakeInterval> time(FakeTime value) {
      return factory.createHLAlogicalTime(rti, value);
   }

   private HLAlogicalTimeInterval<FakeTime, FakeInterval> interval(FakeInterval value) {
      return factory.createHLAlogicalTimeInterval(rti, value);
   }

   private HLAfixedRecord subscription(FakeHandle interactionClass, boolean active) {
      return record(factory.createHLAinteractionClassHandle(rti, interactionClass), factory.createHLAboolean(active));
   }

   /** HLAoctet discriminant: 1 selects an HLAinteger16BE, 2 an HLAfloat64BE, 3 has no alternative. */
   private HLAvariantRecord<HLAoctet> mixed(int discriminant, int small, double big) {
      HLAvariantRecord<HLAoctet> record = factory.createHLAvariantRecord(factory.createHLAoctet((byte) discriminant));
      record.setVariant(factory.createHLAoctet((byte) 1), factory.createHLAinteger16BE((short) small));
      record.setVariant(factory.createHLAoctet((byte) 2), factory.createHLAfloat64BE(big));
      record.setVariant(factory.createHLAoctet((byte) 3), null);
      return record;
   }

   /** The variant record of the example of IEEE 1516.2-2025, 4.14.10.2. */
   private HLAvariantRecord<HLAoctet> example2(int discriminant, int number, int first, int second) {
      HLAvariantRecord<HLAoctet> record = factory.createHLAvariantRecord(factory.createHLAoctet((byte) discriminant));
      record.setVariant(factory.createHLAoctet((byte) 1), factory.createHLAinteger32BE(number));
      record.setVariant(factory.createHLAoctet((byte) 2),
         record(factory.createHLAoctet((byte) first), factory.createHLAoctet((byte) second)));
      return record;
   }

   /** HLAinteger32BE discriminant: 0 selects an HLAboolean, 3 an HLAinteger32BE, 4 an HLAunicodeString. */
   private HLAvariantRecord<HLAinteger32BE> serverValue(int level, boolean passed, int rating, String agency) {
      HLAvariantRecord<HLAinteger32BE> record = factory.createHLAvariantRecord(factory.createHLAinteger32BE(level));
      record.setVariant(factory.createHLAinteger32BE(0), factory.createHLAboolean(passed));
      record.setVariant(factory.createHLAinteger32BE(3), factory.createHLAinteger32BE(rating));
      record.setVariant(factory.createHLAinteger32BE(4), factory.createHLAunicodeString(agency));
      return record;
   }

   private HLAvariantRecord<HLAinteger16BE> outer(HLAvariantRecord<HLAoctet> inner) {
      HLAvariantRecord<HLAinteger16BE> record = factory.createHLAvariantRecord(factory.createHLAinteger16BE((short) 7));
      record.setVariant(factory.createHLAinteger16BE((short) 7), inner);
      return record;
   }

   private HLAvariantRecord<HLAfloat64BE> wideVariant(int octet) {
      HLAvariantRecord<HLAfloat64BE> record = factory.createHLAvariantRecord(factory.createHLAfloat64BE(0.0));
      record.setVariant(factory.createHLAfloat64BE(0.0), factory.createHLAoctet((byte) octet));
      return record;
   }

   /** HLAinteger32BE discriminant: 1 selects an HLAboolean, 2 an HLAinteger32BE. */
   private HLAextendableVariantRecord<HLAinteger32BE> garnish(int discriminant, boolean saltRim, int olives) {
      HLAextendableVariantRecord<HLAinteger32BE> record =
         factory.createHLAextendableVariantRecord(factory.createHLAinteger32BE(discriminant));
      record.setVariant(factory.createHLAinteger32BE(1), factory.createHLAboolean(saltRim));
      record.setVariant(factory.createHLAinteger32BE(2), factory.createHLAinteger32BE(olives));
      return record;
   }

   /** HLAoctet discriminant: 5 selects an HLAinteger64BE, 7 has no alternative, 4 an HLAunicodeString. */
   private HLAextendableVariantRecord<HLAoctet> shapes(int discriminant, long wide, String note) {
      HLAextendableVariantRecord<HLAoctet> record =
         factory.createHLAextendableVariantRecord(factory.createHLAoctet((byte) discriminant));
      record.setVariant(factory.createHLAoctet((byte) 5), factory.createHLAinteger64BE(wide));
      record.setVariant(factory.createHLAoctet((byte) 7), null);
      record.setVariant(factory.createHLAoctet((byte) 4), factory.createHLAunicodeString(note));
      return record;
   }

   /** HLAinteger64BE discriminant: 1 selects an HLAinteger16BE, 2 has no alternative. */
   private HLAextendableVariantRecord<HLAinteger64BE> wideDiscriminant(long discriminant, int number) {
      HLAextendableVariantRecord<HLAinteger64BE> record =
         factory.createHLAextendableVariantRecord(factory.createHLAinteger64BE(discriminant));
      record.setVariant(factory.createHLAinteger64BE(1), factory.createHLAinteger16BE((short) number));
      record.setVariant(factory.createHLAinteger64BE(2), null);
      return record;
   }

   /** The variant record of the example of IEEE 1516.2-2025, 4.14.10.3. */
   private HLAextendableVariantRecord<HLAoctet> example3(int discriminant, float number, int first, int second) {
      HLAextendableVariantRecord<HLAoctet> record =
         factory.createHLAextendableVariantRecord(factory.createHLAoctet((byte) discriminant));
      record.setVariant(factory.createHLAoctet((byte) 1), factory.createHLAfloat32LE(number));
      record.setVariant(factory.createHLAoctet((byte) 2),
         record(factory.createHLAoctet((byte) first), factory.createHLAoctet((byte) second)));
      return record;
   }

   private HLAextendableVariantRecord<HLAoctet> recordAlternative(int octet, long number) {
      HLAextendableVariantRecord<HLAoctet> record = factory.createHLAextendableVariantRecord(factory.createHLAoctet((byte) 1));
      record.setVariant(factory.createHLAoctet((byte) 1),
         record(factory.createHLAoctet((byte) octet), factory.createHLAinteger64BE(number)));
      return record;
   }

   private HLAextendableVariantRecord<HLAoctet> extendableOuter(DataElement inner) {
      HLAextendableVariantRecord<HLAoctet> record = factory.createHLAextendableVariantRecord(factory.createHLAoctet((byte) 9));
      record.setVariant(factory.createHLAoctet((byte) 9), inner);
      return record;
   }

   private HLAvariantRecord<HLAoctet> variantOuter(DataElement inner) {
      HLAvariantRecord<HLAoctet> record = factory.createHLAvariantRecord(factory.createHLAoctet((byte) 9));
      record.setVariant(factory.createHLAoctet((byte) 9), inner);
      return record;
   }
}
