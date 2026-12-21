package org.microrti.internal.encoding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.microrti.internal.encoding.Checks.assertOctets;
import static org.microrti.internal.encoding.Checks.decodesOrRefuses;
import static org.microrti.internal.encoding.Checks.hex;
import static org.microrti.internal.encoding.Checks.octets;

import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DataElementFactory;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderException;
import hla.rti1516_2025.encoding.EncoderFactory;
import hla.rti1516_2025.encoding.HLAextendableVariantRecord;
import hla.rti1516_2025.encoding.HLAfixedRecord;
import hla.rti1516_2025.encoding.HLAinteger32BE;
import hla.rti1516_2025.encoding.HLAinteger64BE;
import hla.rti1516_2025.encoding.HLAoctet;
import hla.rti1516_2025.encoding.HLAopaqueData;
import hla.rti1516_2025.encoding.HLAunicodeString;
import hla.rti1516_2025.encoding.HLAvariableArray;
import hla.rti1516_2025.encoding.HLAvariantRecord;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.microrti.internal.encoding.FakeRti.FakeInterval;
import org.microrti.internal.encoding.FakeRti.FakeTime;

/**
 * Octets that come from the network may be anything. Whatever they are, decoding takes them or refuses them
 * with a {@link DecoderException}: nothing else comes out, and a count read in the octets does not make the
 * decoder allocate beyond what the octets themselves justify.
 */
class HostileInputTest {
   /** The datatype that meets the limit on counts: see {@link #assertStable}. */
   private static final String ELEMENTS_WITHOUT_OCTETS = "array of records without fields";

   private final EncoderFactory factory = new Encoders();
   private final RTIambassador rti = new FakeRti().ambassador();

   private final DataElementFactory<HLAoctet> octetFactory = index -> factory.createHLAoctet();
   private final DataElementFactory<HLAinteger64BE> integer64Factory = index -> factory.createHLAinteger64BE();
   private final DataElementFactory<HLAunicodeString> stringFactory = index -> factory.createHLAunicodeString();
   private final DataElementFactory<HLAvariableArray<HLAoctet>> octetArrays = index -> factory.createHLAvariableArray(octetFactory);
   private final DataElementFactory<HLAvariableArray<HLAvariableArray<HLAoctet>>> octetArrayArrays =
      index -> factory.createHLAvariableArray(octetArrays);

   /** Small deterministic pseudo random generator (xorshift64). */
   private static final class Random {
      private long state;

      Random(long seed) {
         state = seed;
      }

      long next() {
         state ^= state << 13;
         state ^= state >>> 7;
         state ^= state << 17;
         return state;
      }

      int below(int bound) {
         return (int) Long.remainderUnsigned(next(), bound);
      }

      byte[] octets(int length) {
         byte[] octets = new byte[length];
         for (int i = 0; i < length; i++) {
            octets[i] = (byte) next();
         }
         return octets;
      }
   }

   private HLAfixedRecord record(DataElement... fields) {
      HLAfixedRecord record = factory.createHLAfixedRecord();
      for (DataElement field : fields) {
         record.add(field);
      }
      return record;
   }

   private HLAvariantRecord<HLAoctet> variant() {
      HLAvariantRecord<HLAoctet> record = factory.createHLAvariantRecord(factory.createHLAoctet((byte) 1));
      record.setVariant(factory.createHLAoctet((byte) 1), factory.createHLAinteger16BE());
      record.setVariant(factory.createHLAoctet((byte) 2), factory.createHLAfloat64BE());
      record.setVariant(factory.createHLAoctet((byte) 3), null);
      record.setVariant(factory.createHLAoctet((byte) 0), factory.createHLAvariableArray(stringFactory));
      return record;
   }

   private HLAextendableVariantRecord<HLAinteger32BE> extendable() {
      HLAextendableVariantRecord<HLAinteger32BE> record =
         factory.createHLAextendableVariantRecord(factory.createHLAinteger32BE(1));
      record.setVariant(factory.createHLAinteger32BE(1), factory.createHLAboolean());
      record.setVariant(factory.createHLAinteger32BE(2), factory.createHLAinteger32BE());
      record.setVariant(factory.createHLAinteger32BE(0), factory.createHLAvariableArray(octetArrays));
      record.setVariant(factory.createHLAinteger32BE(7), null);
      return record;
   }

   private HLAextendableVariantRecord<HLAinteger64BE> wideExtendable() {
      HLAextendableVariantRecord<HLAinteger64BE> record =
         factory.createHLAextendableVariantRecord(factory.createHLAinteger64BE(1));
      record.setVariant(factory.createHLAinteger64BE(1), factory.createHLAinteger16BE());
      record.setVariant(factory.createHLAinteger64BE(0), null);
      return record;
   }

   /** Datatypes of every kind, each made anew for each decoding. */
   private Map<String, Supplier<DataElement>> shapes() {
      Map<String, Supplier<DataElement>> shapes = new LinkedHashMap<>();
      shapes.put("HLAinteger32BE", factory::createHLAinteger32BE);
      shapes.put("HLAfloat64LE", factory::createHLAfloat64LE);
      shapes.put("HLAboolean", factory::createHLAboolean);
      shapes.put("HLAASCIIstring", factory::createHLAASCIIstring);
      shapes.put("HLAunicodeString", factory::createHLAunicodeString);
      shapes.put("HLAopaqueData", factory::createHLAopaqueData);
      shapes.put("array of octets", () -> factory.createHLAvariableArray(octetFactory));
      shapes.put("array of HLAinteger64BE", () -> factory.createHLAvariableArray(integer64Factory));
      shapes.put("array of strings", () -> factory.createHLAvariableArray(stringFactory));
      shapes.put("array of arrays of arrays", () -> factory.createHLAvariableArray(octetArrayArrays));
      shapes.put(ELEMENTS_WITHOUT_OCTETS, () -> factory.createHLAvariableArray(index -> factory.createHLAfixedRecord()));
      shapes.put("fixed array of records",
         () -> factory.createHLAfixedArray(index -> record(factory.createHLAinteger32BE(), factory.createHLAoctet()), 3));
      shapes.put("record", () -> record(factory.createHLAoctet(), factory.createHLAboolean(), factory.createHLAfloat64BE(),
         factory.createHLAunicodeString(), factory.createHLAvariableArray(index -> record(factory.createHLAoctet(), variant()))));
      shapes.put("variant record", this::variant);
      shapes.put("array of variant records", () -> factory.createHLAvariableArray(index -> variant()));
      shapes.put("handle", () -> factory.createHLAobjectInstanceHandle(rti));
      shapes.put("time", () -> factory.<FakeTime, FakeInterval>createHLAlogicalTime(rti));
      shapes.put("interval", () -> factory.<FakeTime, FakeInterval>createHLAlogicalTimeInterval(rti));
      shapes.put("record of handles and times",
         () -> record(factory.createHLAfederateHandle(rti), factory.<FakeTime, FakeInterval>createHLAlogicalTime(rti),
            factory.createHLAboolean(), factory.createHLAattributeHandle(rti)));
      return shapes;
   }

   /** Datatypes with an extendable variant record: a discriminant they do not know leaves them without encoding. */
   private Map<String, Supplier<DataElement>> extendableShapes() {
      Map<String, Supplier<DataElement>> shapes = new LinkedHashMap<>();
      shapes.put("extendable variant record", this::extendable);
      shapes.put("extendable variant record with a wide discriminant", this::wideExtendable);
      shapes.put("array of extendable variant records", () -> factory.createHLAvariableArray(index -> extendable()));
      shapes.put("record of extendable variant records",
         () -> record(factory.createHLAoctet(), extendable(), factory.createHLAoctet(), wideExtendable(), factory.createHLAoctet()));
      shapes.put("extendable in extendable", () -> {
         HLAextendableVariantRecord<HLAoctet> outer = factory.createHLAextendableVariantRecord(factory.createHLAoctet());
         outer.setVariant(factory.createHLAoctet(), extendable());
         outer.setVariant(factory.createHLAoctet((byte) 1), variant());
         return outer;
      });
      return shapes;
   }

   /** Octets that look like encodings: small numbers, counts, and now and then anything. */
   private static byte[] plausible(Random random) {
      byte[] octets = new byte[random.below(48)];
      for (int i = 0; i < octets.length; i++) {
         switch (random.below(8)) {
            case 0:
               octets[i] = (byte) random.next();
               break;
            case 1:
               octets[i] = (byte) random.below(9);
               break;
            case 2:
               octets[i] = (byte) (random.below(2) == 0 ? 0xff : 0x7f);
               break;
            default:
               octets[i] = (byte) random.below(3);
               break;
         }
      }
      return octets;
   }

   /** The encoding of a value of the datatype with a few octets changed, cut short or followed by more. */
   private static byte[] damaged(Random random, byte[] encoding) {
      byte[] octets = encoding.clone();
      for (int changes = random.below(3); changes > 0 && octets.length > 0; changes--) {
         octets[random.below(octets.length)] = (byte) (random.below(2) == 0 ? random.below(9) : random.next());
      }
      switch (random.below(4)) {
         case 0:
            return Arrays.copyOf(octets, random.below(octets.length + 1));
         case 1:
            byte[] longer = Arrays.copyOf(octets, octets.length + random.below(12));
            for (int i = octets.length; i < longer.length; i++) {
               longer[i] = (byte) random.below(3);
            }
            return longer;
         default:
            return octets;
      }
   }

   /**
    * Three kinds of input for each datatype: octets drawn at random, octets that look like encodings, and
    * the encoding of a value of the datatype after some damage.
    */
   @Test
   void arbitraryOctetsAreDecodedOrRefused() {
      Random random = new Random(0x9e3779b97f4a7c15L);
      Map<String, Supplier<DataElement>> plain = shapes();
      Map<String, Supplier<DataElement>> extendable = extendableShapes();
      Map<String, Supplier<DataElement>> all = new LinkedHashMap<>(plain);
      all.putAll(extendable);
      Map<String, Integer> taken = new LinkedHashMap<>();
      Map<String, Integer> refused = new LinkedHashMap<>();
      for (int round = 0; round < 6000; round++) {
         byte[] shared = round % 3 == 0 ? random.octets(random.below(48)) : plausible(random);
         for (Map.Entry<String, Supplier<DataElement>> shape : all.entrySet()) {
            byte[] octets = round % 3 == 2 ? damaged(random, shape.getValue().get().toByteArray()) : shared;
            DataElement element = shape.getValue().get();
            if (decodesOrRefuses(element, octets)) {
               taken.merge(shape.getKey(), 1, Integer::sum);
               assertStable(shape.getKey(), shape.getValue(), element, octets, extendable.containsKey(shape.getKey()),
                  shape.getKey().equals(ELEMENTS_WITHOUT_OCTETS));
            } else {
               refused.merge(shape.getKey(), 1, Integer::sum);
            }
         }
      }
      // Every datatype took some octets and refused others: both paths were walked for each.
      for (String shape : all.keySet()) {
         assertTrue(taken.getOrDefault(shape, 0) >= 100, shape + " took " + taken.get(shape) + " inputs");
         assertTrue(refused.getOrDefault(shape, 0) >= 100, shape + " refused " + refused.get(shape) + " inputs");
      }
   }

   /**
    * What was taken is a value: it has an encoding of the length it announces, and that encoding decodes
    * to the same encoding again.
    *
    * <p>Two exceptions, both documented where they arise. An extendable variant record that took a
    * discriminant it does not know has no encoding. And an array of elements without octets is only
    * decoded while its count does not exceed the octets after it, so its own encoding, which ends at the
    * count, is refused.
    */
   private static void assertStable(String shape, Supplier<DataElement> blank, DataElement element, byte[] octets,
                                    boolean mayHaveNoEncoding, boolean countMayExceedItsOwnEncoding) {
      byte[] encoded;
      try {
         encoded = element.toByteArray();
      } catch (EncoderException e) {
         assertTrue(mayHaveNoEncoding, shape + " took " + hex(octets) + " and has no encoding: " + e.getMessage());
         assertEquals("no variant is associated with the active discriminant", e.getMessage());
         return;
      }
      assertEquals(encoded.length, element.getEncodedLength(), shape + " after " + hex(octets));
      DataElement again = blank.get();
      if (countMayExceedItsOwnEncoding && encoded.length == 4 && encoded[3] != 0) {
         assertEquals("element count " + (encoded[3] & 0xFF) + " exceeds the 0 remaining octet(s)", Checks.refusal(again, encoded));
         return;
      }
      assertTrue(decodesOrRefuses(again, encoded), shape + " refuses its own encoding " + hex(encoded) + " of " + hex(octets));
      assertOctets(encoded, again.toByteArray(), shape + " after " + hex(octets));
   }

   /** Every count of every array-like datatype, announcing what is not there. */
   @Test
   void countsThatCannotBeHonestAreRefusedByEveryDatatype() {
      byte[] huge = octets(0x7f, 0xff, 0xff, 0xff, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
      byte[] negative = octets(0x80, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
      List<Supplier<DataElement>> counted = List.of(factory::createHLAASCIIstring, factory::createHLAunicodeString,
         factory::createHLAopaqueData, () -> factory.createHLAvariableArray(octetFactory),
         () -> factory.createHLAvariableArray(integer64Factory), () -> factory.createHLAvariableArray(octetArrayArrays),
         () -> factory.createHLAvariableArray(index -> factory.createHLAfixedRecord()),
         () -> factory.createHLAobjectInstanceHandle(rti), () -> factory.<FakeTime, FakeInterval>createHLAlogicalTime(rti),
         () -> factory.<FakeTime, FakeInterval>createHLAlogicalTimeInterval(rti));
      for (Supplier<DataElement> shape : counted) {
         DataElement element = shape.get();
         assertEquals("element count 2147483647 exceeds the 12 remaining octet(s)", Checks.refusal(element, huge),
            element.toString());
         assertEquals("invalid element count -2147483648", Checks.refusal(element, negative), element.toString());
      }
   }

   /**
    * A count read in the octets does not drive allocations: refusing sixteen hostile octets allocates no
    * more than the exception and its message, and a large hostile input is bounded by its own size (under
    * a hundred octets per octet of input: an element object for each octet that may be one). The meter is
    * checked against a decoding that must allocate.
    */
   @Test
   void aHostileCountDoesNotDriveAllocations() throws DecoderException {
      assumeTrue(ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean,
         "this JVM does not count the allocations of a thread");
      com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
      assumeTrue(threads.isThreadAllocatedMemorySupported() && threads.isThreadAllocatedMemoryEnabled(),
         "this JVM does not count the allocations of a thread");
      long thread = Thread.currentThread().getId();

      // The meter sees an allocation that must happen: a megabyte of opaque data is copied.
      byte[] megabyte = factory.createHLAopaqueData(new byte[1 << 20]).toByteArray();
      HLAopaqueData data = factory.createHLAopaqueData();
      long before = threads.getThreadAllocatedBytes(thread);
      data.decode(megabyte);
      long honest = threads.getThreadAllocatedBytes(thread) - before;
      assertTrue(honest >= 1 << 20, "decoding a megabyte allocated " + honest + " octets");

      // Sixteen octets that announce two billion elements, to every datatype that counts.
      byte[] huge = octets(0x7f, 0xff, 0xff, 0xff, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
      List<DataElement> counted = List.of(factory.createHLAASCIIstring(), factory.createHLAunicodeString(),
         factory.createHLAopaqueData(), factory.createHLAvariableArray(octetFactory),
         factory.createHLAvariableArray(integer64Factory), factory.createHLAvariableArray(octetArrayArrays),
         factory.createHLAvariableArray(index -> factory.createHLAfixedRecord()), factory.createHLAobjectInstanceHandle(rti),
         factory.<FakeTime, FakeInterval>createHLAlogicalTime(rti));
      // And an extendable variant record whose alternative announces two billion octets.
      byte[] hugeAlternative = octets(0, 0, 0, 9, 0x7f, 0xff, 0xff, 0xff, 0, 0, 0, 0, 0, 0, 0, 0);
      DataElement record = extendable();
      // Once before measuring, so that classes are loaded.
      for (DataElement element : counted) {
         assertThrows(DecoderException.class, () -> element.decode(huge));
      }
      assertThrows(DecoderException.class, () -> record.decode(hugeAlternative));
      before = threads.getThreadAllocatedBytes(thread);
      for (DataElement element : counted) {
         assertThrows(DecoderException.class, () -> element.decode(huge));
      }
      assertThrows(DecoderException.class, () -> record.decode(hugeAlternative));
      long refused = threads.getThreadAllocatedBytes(thread) - before;
      assertTrue(refused < 256 * 1024, "refusing ten hostile inputs of sixteen octets allocated " + refused + " octets");

      // Sixty-four kilobytes in which every count is as large as the octets allow, to nested arrays and to
      // an alternative of an extendable variant record.
      byte[] large = new byte[64 * 1024];
      for (int i = 0; i + 4 <= large.length; i += 4) {
         int remaining = large.length - i - 4;
         large[i] = (byte) (remaining >>> 24);
         large[i + 1] = (byte) (remaining >>> 16);
         large[i + 2] = (byte) (remaining >>> 8);
         large[i + 3] = (byte) remaining;
      }
      List<Supplier<DataElement>> nested = List.of(() -> factory.createHLAvariableArray(octetArrayArrays),
         () -> factory.createHLAvariableArray(index -> factory.createHLAfixedRecord()),
         () -> factory.createHLAvariableArray(stringFactory), this::extendable);
      for (Supplier<DataElement> shape : nested) {
         decodesOrRefuses(shape.get(), large);
      }
      before = threads.getThreadAllocatedBytes(thread);
      for (Supplier<DataElement> shape : nested) {
         decodesOrRefuses(shape.get(), large);
      }
      long nestedAllocated = threads.getThreadAllocatedBytes(thread) - before;
      long limit = 4L * 96 * large.length;
      assertTrue(nestedAllocated < limit,
         "decoding four hostile inputs of " + large.length + " octets allocated " + nestedAllocated + " octets, limit " + limit);
   }

   /** Deep nesting made of honest counts: the decoder follows it as far as the octets go, and no further. */
   @Test
   void aLongInputOfOnesIsDecodedOrRefusedByEveryDatatype() {
      byte[] ones = new byte[4096];
      Arrays.fill(ones, (byte) 1);
      byte[] counts = new byte[4096];
      for (int i = 3; i < counts.length; i += 4) {
         counts[i] = 1;
      }
      Map<String, Supplier<DataElement>> shapes = shapes();
      shapes.putAll(extendableShapes());
      for (Supplier<DataElement> shape : shapes.values()) {
         decodesOrRefuses(shape.get(), ones);
         decodesOrRefuses(shape.get(), counts);
         decodesOrRefuses(shape.get(), new byte[4096]);
      }
   }
}
