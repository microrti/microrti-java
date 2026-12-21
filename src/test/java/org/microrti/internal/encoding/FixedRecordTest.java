package org.microrti.internal.encoding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.microrti.internal.encoding.Checks.FILLER;
import static org.microrti.internal.encoding.Checks.assertOctets;
import static org.microrti.internal.encoding.Checks.check;
import static org.microrti.internal.encoding.Checks.join;
import static org.microrti.internal.encoding.Checks.octets;
import static org.microrti.internal.encoding.Checks.refusal;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DataElementFactory;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderException;
import hla.rti1516_2025.encoding.EncoderFactory;
import hla.rti1516_2025.encoding.HLAfixedArray;
import hla.rti1516_2025.encoding.HLAfixedRecord;
import hla.rti1516_2025.encoding.HLAfloat64BE;
import hla.rti1516_2025.encoding.HLAinteger16BE;
import hla.rti1516_2025.encoding.HLAinteger32BE;
import hla.rti1516_2025.encoding.HLAinteger64BE;
import hla.rti1516_2025.encoding.HLAoctet;
import hla.rti1516_2025.encoding.HLAvariableArray;
import hla.rti1516_2025.encoding.HLAvariantRecord;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * HLAfixedRecord (IEEE 1516.2-2025, 4.14.10.1), nested constructed elements, and elements of another
 * implementation inside the constructed ones.
 */
class FixedRecordTest {
   private static final byte[] ONE_FLOAT64 = octets(0x3f, 0xf0, 0, 0, 0, 0, 0, 0);

   private final EncoderFactory factory = new Encoders();

   private final DataElementFactory<HLAinteger16BE> integer16Factory = index -> factory.createHLAinteger16BE();
   private final DataElementFactory<HLAinteger64BE> integer64Factory = index -> factory.createHLAinteger64BE();
   private final DataElementFactory<HLAfloat64BE> float64Factory = index -> factory.createHLAfloat64BE();

   private HLAfixedRecord record(DataElement... fields) {
      HLAfixedRecord record = factory.createHLAfixedRecord();
      for (DataElement field : fields) {
         record.add(field);
      }
      return record;
   }

   /**
    * The example of 4.14.10.1: an HLAoctet, an HLAboolean and an HLAfloat64BE take sixteen octets, three
    * of padding after the octet; in the reverse order they take thirteen and no padding.
    */
   @Test
   void theExampleOfTheClause() {
      check(record(factory.createHLAoctet((byte) 0xaa), factory.createHLAboolean(true), factory.createHLAfloat64BE(1.0)),
         () -> record(factory.createHLAoctet(), factory.createHLAboolean(), factory.createHLAfloat64BE()), 8,
         join(octets(0xaa, 0, 0, 0, 0, 0, 0, 1), ONE_FLOAT64));
      check(record(factory.createHLAfloat64BE(1.0), factory.createHLAboolean(true), factory.createHLAoctet((byte) 0xaa)),
         () -> record(factory.createHLAfloat64BE(), factory.createHLAboolean(), factory.createHLAoctet()), 8,
         join(ONE_FLOAT64, octets(0, 0, 0, 1, 0xaa)));
   }

   @Test
   void aRecordPadsToTheBoundaryOfTheNextFieldAndNotAfterTheLast() {
      check(record(factory.createHLAoctet((byte) 0xaa), factory.createHLAinteger32BE(5)),
         () -> record(factory.createHLAoctet(), factory.createHLAinteger32BE()), 4, octets(0xaa, 0, 0, 0, 0, 0, 0, 5));
      check(record(factory.createHLAinteger32BE(5), factory.createHLAoctet((byte) 0xaa)),
         () -> record(factory.createHLAinteger32BE(), factory.createHLAoctet()), 4, octets(0, 0, 0, 5, 0xaa));
      check(record(factory.createHLAoctet((byte) 1), factory.createHLAinteger16BE((short) 0x0203), factory.createHLAoctet((byte) 4),
            factory.createHLAinteger64BE(5)),
         () -> record(factory.createHLAoctet(), factory.createHLAinteger16BE(), factory.createHLAoctet(), factory.createHLAinteger64BE()),
         8, octets(1, 0, 2, 3, 4, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 5));
      // Fields of one octet never need padding.
      check(record(factory.createHLAoctet((byte) 1), factory.createHLAbyte((byte) 2), factory.createHLAASCIIchar((byte) 3)),
         () -> record(factory.createHLAoctet(), factory.createHLAbyte(), factory.createHLAASCIIchar()), 1, octets(1, 2, 3));
   }

   @Test
   void aRecordWithoutFieldsHasNoOctets() {
      check(factory.createHLAfixedRecord(), factory::createHLAfixedRecord, 1, octets());
      assertEquals(0, factory.createHLAfixedRecord().size());
      assertFalse(factory.createHLAfixedRecord().iterator().hasNext());
      assertEquals("HLAfixedRecord[]", factory.createHLAfixedRecord().toString());
   }

   /** A record in a record: the inner record starts at its own octet boundary, the largest of its fields. */
   @Test
   void nestedRecordsAndArrays() {
      HLAfixedRecord inner = record(factory.createHLAinteger16BE((short) 0x0203), factory.createHLAfloat64BE(1.0));
      HLAvariableArray<HLAinteger16BE> tail = factory.createHLAvariableArray(integer16Factory,
         factory.createHLAinteger16BE((short) 1), factory.createHLAinteger16BE((short) 2));
      HLAfixedRecord outer = record(factory.createHLAoctet((byte) 1), inner, tail);
      byte[] expected = join(
         octets(1, 0, 0, 0, 0, 0, 0, 0), // the octet, padding to the boundary 8 of the inner record
         octets(2, 3, 0, 0, 0, 0, 0, 0), // its first field, padding to the boundary of the second
         ONE_FLOAT64,
         octets(0, 0, 0, 2, 0, 1, 0, 2)); // the array: count and two elements
      assertEquals(32, expected.length);
      check(outer,
         () -> record(factory.createHLAoctet(), record(factory.createHLAinteger16BE(), factory.createHLAfloat64BE()),
            factory.createHLAvariableArray(integer16Factory)),
         8, expected);
      assertEquals(8, inner.getOctetBoundary());
   }

   /**
    * The octet boundary of a field counts even when the field has no octets of its own to align: an empty
    * variable array still has its count, an empty fixed array of eight-octet elements still has a boundary
    * of 8.
    */
   @Test
   void emptyArraysInsideARecord() {
      check(record(factory.createHLAvariableArray(integer64Factory), factory.createHLAoctet((byte) 7)),
         () -> record(factory.createHLAvariableArray(integer64Factory, factory.createHLAinteger64BE(1)), factory.createHLAoctet()),
         8, octets(0, 0, 0, 0, 7));
      check(record(factory.createHLAvariableArray(integer64Factory, factory.createHLAinteger64BE(9)), factory.createHLAoctet((byte) 7)),
         () -> record(factory.createHLAvariableArray(integer64Factory), factory.createHLAoctet()), 8,
         octets(0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 9, 7));
      check(record(factory.createHLAoctet((byte) 7), factory.createHLAvariableArray(float64Factory)),
         () -> record(factory.createHLAoctet(), factory.createHLAvariableArray(float64Factory, factory.createHLAfloat64BE(1))),
         8, octets(7, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
      check(record(factory.createHLAoctet((byte) 7), factory.createHLAfixedArray(float64Factory, 0), factory.createHLAoctet((byte) 8)),
         () -> record(factory.createHLAoctet(), factory.createHLAfixedArray(float64Factory, 0), factory.createHLAoctet()),
         8, octets(7, 0, 0, 0, 0, 0, 0, 0, 8));
   }

   /** Little-endian fields, arrays of both kinds, a boolean, opaque data and a string in one record. */
   @Test
   void aRecordOfManyDatatypes() {
      HLAfixedRecord value = record(
         factory.createHLAfloat64LE(1.0),
         factory.createHLAvariableArray(index -> factory.createHLAunsignedInteger16LE(),
            factory.createHLAunsignedInteger16LE((short) 0x0102), factory.createHLAunsignedInteger16LE((short) 0x0304)),
         factory.createHLAfixedArray(factory.createHLAfloat32BE(1.0f), factory.createHLAfloat32BE(2.0f)),
         factory.createHLAboolean(true),
         factory.createHLAopaqueData(octets(9, 8, 7)),
         factory.createHLAunicodeString("z"));
      byte[] expected = join(
         octets(0, 0, 0, 0, 0, 0, 0xf0, 0x3f), // 1.0, least significant octet first
         octets(0, 0, 0, 2, 2, 1, 4, 3), // count, two little-endian elements
         octets(0x3f, 0x80, 0, 0, 0x40, 0, 0, 0), // 1.0f and 2.0f
         octets(0, 0, 0, 1), // true
         octets(0, 0, 0, 3, 9, 8, 7, 0), // opaque data, padding to the boundary of the string
         octets(0, 0, 0, 1, 0, 0x7a)); // "z"
      assertEquals(42, expected.length);
      check(value,
         () -> record(factory.createHLAfloat64LE(), factory.createHLAvariableArray(index -> factory.createHLAunsignedInteger16LE()),
            factory.createHLAfixedArray(index -> factory.createHLAfloat32BE(), 2), factory.createHLAboolean(),
            factory.createHLAopaqueData(), factory.createHLAunicodeString()),
         8, expected);
   }

   @Test
   void recordAccessAndDecodingInPlace() throws DecoderException {
      HLAoctet first = factory.createHLAoctet((byte) 1);
      HLAinteger32BE second = factory.createHLAinteger32BE(2);
      HLAfixedRecord record = factory.createHLAfixedRecord();
      record.add(first);
      record.add(second);
      assertEquals(2, record.size());
      assertSame(first, record.get(0));
      assertSame(second, record.get(1));
      assertThrows(IndexOutOfBoundsException.class, () -> record.get(2));
      assertThrows(IndexOutOfBoundsException.class, () -> record.get(-1));
      assertThrows(NullPointerException.class, () -> record.add(null));
      assertEquals(2, record.size());

      List<DataElement> seen = new ArrayList<>();
      record.forEach(seen::add);
      assertEquals(List.of(first, second), seen);
      Iterator<DataElement> iterator = record.iterator();
      iterator.next();
      assertThrows(UnsupportedOperationException.class, iterator::remove);

      // A field changed through the record changes the encoding; the boundary follows the fields.
      second.setValue(0x01020304);
      assertOctets(octets(1, 0, 0, 0, 1, 2, 3, 4), record.toByteArray(), "after a change of the second field");
      assertEquals(4, record.getOctetBoundary());
      record.add(factory.createHLAfloat64BE(1.0));
      assertEquals(8, record.getOctetBoundary());
      assertEquals(16, record.getEncodedLength());

      // Decoding writes into the fields the record has.
      assertSame(record, record.decode(join(octets(9, 0xee, 0xee, 0xee, 0, 0, 0, 7), ONE_FLOAT64)));
      assertSame(first, record.get(0));
      assertEquals((byte) 9, first.getValue());
      assertEquals(7, second.getValue());
      assertEquals("HLAfixedRecord[HLAoctet(9), HLAinteger32BE(7), HLAfloat64BE(1.0)]", record.toString());
   }

   /** A value inside a field that cannot be decoded is reported as such, with the offset in the record. */
   @Test
   void aBadFieldIsRefused() {
      HLAfixedRecord flags = record(factory.createHLAboolean(), factory.createHLAboolean());
      assertEquals("invalid value for HLAboolean: -1 is neither HLAfalse (0) nor HLAtrue (1)",
         refusal(flags, octets(0, 0, 0, 1, 0xff, 0xff, 0xff, 0xff)));
      assertEquals("truncated input: 4 octet(s) needed at offset 4, 3 remaining",
         refusal(flags, octets(0, 0, 0, 1, 0, 0, 0)));
      HLAfixedRecord padded = record(factory.createHLAoctet(), factory.createHLAinteger64BE());
      assertEquals("truncated input: 7 octet(s) needed at offset 1, 2 remaining", refusal(padded, octets(1, 0, 0)));
   }

   /**
    * A record that holds a part without an encoding has none itself, and encoding it into a wrapper writes
    * nothing: neither the fields before the part nor padding.
    */
   @Test
   void aRecordThatCannotBeEncodedLeavesTheWrapperAsItWas() {
      HLAvariantRecord<HLAinteger32BE> withoutVariant = factory.createHLAvariantRecord(factory.createHLAinteger32BE());
      HLAfixedRecord inner = record(factory.createHLAoctet((byte) 1), withoutVariant);
      HLAfixedRecord outer = record(factory.createHLAinteger32BE(7), inner);
      assertThrows(EncoderException.class, outer::toByteArray);
      assertThrows(EncoderException.class, outer::getEncodedLength);
      assertThrows(EncoderException.class, () -> outer.encode());

      byte[] buffer = new byte[32];
      Arrays.fill(buffer, FILLER);
      ByteWrapper wrapper = new ByteWrapper(buffer);
      wrapper.advance(1);
      assertEquals("no variant is associated with the active discriminant",
         assertThrows(EncoderException.class, () -> outer.encode(wrapper)).getMessage());
      assertEquals(1, wrapper.getPos());
      byte[] untouched = new byte[32];
      Arrays.fill(untouched, FILLER);
      assertOctets(untouched, buffer, "the buffer after the refused encoding");
   }

   /** A wrapper too short for the whole record gets nothing, not the fields that would have fitted. */
   @Test
   void aWrapperTooShortGetsNothing() {
      HLAfixedRecord value = record(factory.createHLAoctet((byte) 1), factory.createHLAinteger32BE(2), factory.createHLAoctet((byte) 3));
      byte[] buffer = new byte[9];
      Arrays.fill(buffer, FILLER);
      ByteWrapper wrapper = new ByteWrapper(buffer);
      wrapper.advance(1);
      // From offset 1: three octets of padding, then nine octets. Eight are left.
      assertEquals("the ByteWrapper is too short: 12 octet(s) to write at offset 1, room for 8",
         assertThrows(EncoderException.class, () -> value.encode(wrapper)).getMessage());
      assertEquals(1, wrapper.getPos());
      byte[] untouched = new byte[9];
      Arrays.fill(untouched, FILLER);
      assertOctets(untouched, buffer, "the buffer after the refused encoding");

      // With exactly the room it needs, the record is written.
      byte[] exact = new byte[13];
      ByteWrapper fitting = new ByteWrapper(exact);
      fitting.advance(1);
      value.encode(fitting);
      assertEquals(0, fitting.remaining());
      assertOctets(octets(0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 2, 3), exact, "the record from offset 1");
   }

   // --- Elements of another implementation ----------------------------------------------------------------

   /**
    * The second example of 4.14.10.5: a variable array of 24-bit values. Each takes three octets and has
    * an octet boundary of 4, so one octet of padding follows each but the last. The element here is not of
    * this implementation and does not align itself: the array does it.
    */
   @Test
   void anArrayOfElementsOfAnotherImplementationFollowsTheClause() throws DecoderException {
      DataElementFactory<Triplet> triplets = index -> new Triplet(0);
      HLAvariableArray<Triplet> array = factory.createHLAvariableArray(triplets, new Triplet(0x010203), new Triplet(0x040506));
      check(array, () -> factory.createHLAvariableArray(triplets), 4, octets(0, 0, 0, 2, 1, 2, 3, 0, 4, 5, 6));
      assertEquals(0x040506, factory.createHLAvariableArray(triplets).decode(array.toByteArray()).get(1).value());

      // The third example: an array of two such arrays, of one and of two elements, in 23 octets.
      DataElementFactory<HLAvariableArray<Triplet>> arrays = index -> factory.createHLAvariableArray(triplets);
      HLAvariableArray<HLAvariableArray<Triplet>> outer = factory.createHLAvariableArray(arrays,
         factory.createHLAvariableArray(triplets, new Triplet(0x0a0b0c)),
         factory.createHLAvariableArray(triplets, new Triplet(0x010203), new Triplet(0x040506)));
      check(outer, () -> factory.createHLAvariableArray(arrays), 4,
         octets(0, 0, 0, 2, 0, 0, 0, 1, 0x0a, 0x0b, 0x0c, 0, 0, 0, 0, 2, 1, 2, 3, 0, 4, 5, 6));

      HLAfixedArray<Triplet> fixed = factory.createHLAfixedArray(new Triplet(0x010203), new Triplet(0x040506));
      check(fixed, () -> factory.createHLAfixedArray(triplets, 2), 4, octets(1, 2, 3, 0, 4, 5, 6));
   }

   @Test
   void aRecordAlignsElementsOfAnotherImplementation() {
      check(record(factory.createHLAoctet((byte) 9), new Triplet(0x010203), factory.createHLAoctet((byte) 8), new Triplet(0x040506)),
         () -> record(factory.createHLAoctet(), new Triplet(0), factory.createHLAoctet(), new Triplet(0)), 4,
         octets(9, 0, 0, 0, 1, 2, 3, 8, 4, 5, 6));
   }

   /**
    * An element of another implementation that runs off the end of the input throws what the wrapper
    * throws; inside a constructed element of this implementation that is a DecoderException all the same.
    */
   @Test
   void anElementOfAnotherImplementationThatOverrunsIsRefused() {
      assertThrows(ArrayIndexOutOfBoundsException.class, () -> new Triplet(0).decode(octets(1, 2)));
      HLAfixedRecord value = record(factory.createHLAoctet(), new Triplet(0));
      DecoderException refused = assertThrows(DecoderException.class, () -> value.decode(octets(9, 0, 0, 0, 1, 2)));
      assertEquals("truncated or inconsistent input for an element", refused.getMessage());
      assertTrue(refused.getCause() instanceof ArrayIndexOutOfBoundsException);
      // The padding in front of it is checked by the record itself.
      assertEquals("truncated input: 3 octet(s) needed at offset 1, 1 remaining", refusal(value, octets(9, 0)));

      DataElementFactory<Triplet> triplets = index -> new Triplet(0);
      assertThrows(DecoderException.class, () -> factory.createHLAvariableArray(triplets).decode(octets(0, 0, 0, 2, 1, 2, 3, 0, 4, 5)));
      assertThrows(DecoderException.class, () -> factory.createHLAfixedArray(triplets, 2).decode(octets(1, 2, 3, 0, 4)));
   }

   /** A boundary that is no boundary (zero or less) aligns nothing and does not break the arithmetic. */
   @Test
   void anElementOfAnotherImplementationWithoutABoundaryIsNotAligned() {
      check(record(factory.createHLAoctet((byte) 9), new Triplet(0x010203, 0)),
         () -> record(factory.createHLAoctet(), new Triplet(0, 0)), 1, octets(9, 1, 2, 3));
      check(record(factory.createHLAoctet((byte) 9), new Triplet(0x010203, -4)),
         () -> record(factory.createHLAoctet(), new Triplet(0, -4)), 1, octets(9, 1, 2, 3));
   }
}
