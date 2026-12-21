package org.microrti.internal.encoding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
import hla.rti1516_2025.encoding.HLAboolean;
import hla.rti1516_2025.encoding.HLAfixedRecord;
import hla.rti1516_2025.encoding.HLAfloat64BE;
import hla.rti1516_2025.encoding.HLAinteger16BE;
import hla.rti1516_2025.encoding.HLAinteger32BE;
import hla.rti1516_2025.encoding.HLAoctet;
import hla.rti1516_2025.encoding.HLAunicodeString;
import hla.rti1516_2025.encoding.HLAvariantRecord;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** HLAvariantRecord (IEEE 1516.2-2025, 4.14.10.2). */
class VariantRecordTest {
   private static final byte[] ONE_FLOAT64 = octets(0x3f, 0xf0, 0, 0, 0, 0, 0, 0);

   private final EncoderFactory factory = new Encoders();

   /**
    * A record with an HLAoctet discriminant: 1 selects an HLAinteger16BE, 2 an HLAfloat64BE, and 3 is an
    * enumerator without alternative.
    */
   private HLAvariantRecord<HLAoctet> mixed(int discriminant, int small, double big) {
      HLAvariantRecord<HLAoctet> record = factory.createHLAvariantRecord(factory.createHLAoctet((byte) discriminant));
      record.setVariant(factory.createHLAoctet((byte) 1), factory.createHLAinteger16BE((short) small));
      record.setVariant(factory.createHLAoctet((byte) 2), factory.createHLAfloat64BE(big));
      record.setVariant(factory.createHLAoctet((byte) 3), null);
      return record;
   }

   private HLAvariantRecord<HLAoctet> blankMixed() {
      return mixed(1, 0, 0);
   }

   /** The variant record of the example of 4.14.10.2. */
   private HLAvariantRecord<HLAoctet> example(int discriminant, int number, int first, int second) {
      HLAfixedRecord pair = factory.createHLAfixedRecord();
      pair.add(factory.createHLAoctet((byte) first));
      pair.add(factory.createHLAoctet((byte) second));
      HLAvariantRecord<HLAoctet> record = factory.createHLAvariantRecord(factory.createHLAoctet((byte) discriminant));
      record.setVariant(factory.createHLAoctet((byte) 1), factory.createHLAinteger32BE(number));
      record.setVariant(factory.createHLAoctet((byte) 2), pair);
      return record;
   }

   /**
    * The example of 4.14.10.2: an HLAoctet discriminant, an HLAinteger32BE alternative and one that is a
    * record of two HLAoctet. Three octets of padding follow the discriminant whichever is selected.
    */
   @Test
   void theExampleOfTheClause() {
      check(example(1, 0x01020304, 0, 0), () -> example(2, 0, 0, 0), 4, octets(1, 0, 0, 0, 1, 2, 3, 4));
      check(example(2, 0, 0xaa, 0xbb), () -> example(1, 0, 0, 0), 4, octets(2, 0, 0, 0, 0xaa, 0xbb));
   }

   /** The padding after the discriminant follows the largest boundary of all alternatives, whatever is active. */
   @Test
   void alternativesOfDifferentBoundaries() {
      check(mixed(1, 0x0102, 0), this::blankMixed, 8, octets(1, 0, 0, 0, 0, 0, 0, 0, 1, 2));
      check(mixed(2, 0, 1.0), this::blankMixed, 8, join(octets(2, 0, 0, 0, 0, 0, 0, 0), ONE_FLOAT64));
   }

   /** An enumerator without alternative is the discriminant alone: no padding follows it. */
   @Test
   void anEnumeratorWithoutAlternativeIsTheDiscriminantAlone() throws DecoderException {
      check(mixed(3, 0, 0), this::blankMixed, 8, octets(3));

      HLAvariantRecord<HLAoctet> record = mixed(3, 0x0102, 0);
      assertEquals(1, record.getEncodedLength());
      assertEquals("no variant is associated with the active discriminant",
         assertThrows(EncoderException.class, record::getValue).getMessage());
      // Decoding one leaves the alternatives of the others alone.
      record.setDiscriminant(factory.createHLAoctet((byte) 1));
      record.decode(octets(3));
      assertEquals((byte) 3, record.getDiscriminant().getValue());
      assertThrows(EncoderException.class, record::getValue);
      record.getDiscriminant().setValue((byte) 1);
      assertEquals((short) 0x0102, ((HLAinteger16BE) record.getValue()).getValue());
   }

   @Test
   void aVariantRecordInsideOtherElements() {
      HLAfixedRecord withSmall = factory.createHLAfixedRecord();
      withSmall.add(mixed(1, 0x0102, 0));
      withSmall.add(factory.createHLAoctet((byte) 9));
      check(withSmall, this::blankMixedThenOctet, 8, octets(1, 0, 0, 0, 0, 0, 0, 0, 1, 2, 9));

      // The octet follows the lone discriminant at once.
      HLAfixedRecord withNothing = factory.createHLAfixedRecord();
      withNothing.add(mixed(3, 0, 0));
      withNothing.add(factory.createHLAoctet((byte) 9));
      check(withNothing, this::blankMixedThenOctet, 8, octets(3, 9));

      // In an array each record starts at a multiple of 8, the boundary of the record.
      DataElementFactory<HLAvariantRecord<HLAoctet>> records = index -> blankMixed();
      check(factory.createHLAvariableArray(records, mixed(3, 0, 0), mixed(1, 5, 0)), () -> factory.createHLAvariableArray(records), 8,
         join(octets(0, 0, 0, 2, 0, 0, 0, 0), // count, padding to the boundary 8
            octets(3, 0, 0, 0, 0, 0, 0, 0), // no alternative, padding to the next element
            octets(1, 0, 0, 0, 0, 0, 0, 0, 0, 5)));
   }

   private HLAfixedRecord blankMixedThenOctet() {
      HLAfixedRecord record = factory.createHLAfixedRecord();
      record.add(blankMixed());
      record.add(factory.createHLAoctet());
      return record;
   }

   /** A discriminant of four octets, as an enumerated datatype has, and alternatives of several kinds. */
   @Test
   void aDiscriminantOfFourOctets() throws DecoderException {
      check(serverValue(0, true, 0, ""), () -> serverValue(3, false, 0, ""), 4, octets(0, 0, 0, 0, 0, 0, 0, 1));
      check(serverValue(4, false, 0, "Ab"), () -> serverValue(0, false, 0, ""), 4,
         octets(0, 0, 0, 4, 0, 0, 0, 2, 0, 0x41, 0, 0x62));
      check(serverValue(3, false, 2, ""), () -> serverValue(0, false, 0, ""), 4, octets(0, 0, 0, 3, 0, 0, 0, 2));

      HLAvariantRecord<HLAinteger32BE> record = serverValue(0, false, 0, "");
      record.decode(octets(0, 0, 0, 4, 0, 0, 0, 2, 0, 0x41, 0, 0x62));
      assertEquals(4, record.getDiscriminant().getValue());
      assertEquals("Ab", ((HLAunicodeString) record.getValue()).getValue());
   }

   private HLAvariantRecord<HLAinteger32BE> serverValue(int level, boolean passed, int rating, String agency) {
      HLAvariantRecord<HLAinteger32BE> record = factory.createHLAvariantRecord(factory.createHLAinteger32BE(level));
      record.setVariant(factory.createHLAinteger32BE(0), factory.createHLAboolean(passed));
      record.setVariant(factory.createHLAinteger32BE(3), factory.createHLAinteger32BE(rating));
      record.setVariant(factory.createHLAinteger32BE(4), factory.createHLAunicodeString(agency));
      return record;
   }

   /** A variant record as the alternative of a variant record: each has its own padding. */
   @Test
   void aVariantRecordInsideAVariantRecord() {
      check(outer(7, mixed(2, 0, 1.0)), () -> outer(7, blankMixed()), 8,
         join(octets(0, 7, 0, 0, 0, 0, 0, 0), octets(2, 0, 0, 0, 0, 0, 0, 0), ONE_FLOAT64));
      check(outer(7, mixed(3, 0, 0)), () -> outer(7, blankMixed()), 8, octets(0, 7, 0, 0, 0, 0, 0, 0, 3));
   }

   private HLAvariantRecord<HLAinteger16BE> outer(int discriminant, HLAvariantRecord<HLAoctet> inner) {
      HLAvariantRecord<HLAinteger16BE> record = factory.createHLAvariantRecord(factory.createHLAinteger16BE((short) discriminant));
      record.setVariant(factory.createHLAinteger16BE((short) 7), inner);
      return record;
   }

   /**
    * The interface: a record without a variant for its active discriminant has no encoding and no value.
    */
   @Test
   void aRecordWithoutVariantForItsDiscriminantCannotBeEncoded() {
      HLAvariantRecord<HLAinteger32BE> record = factory.createHLAvariantRecord(factory.createHLAinteger32BE(0));
      assertEquals(4, record.getOctetBoundary());
      assertNoEncoding(record);
      assertThrows(EncoderException.class, record::getValue);

      record.setVariant(factory.createHLAinteger32BE(1), factory.createHLAoctet((byte) 5));
      // Associating does not select: the active discriminant still is the one the record was made with.
      assertEquals(0, record.getDiscriminant().getValue());
      assertNoEncoding(record);

      record.setDiscriminant(factory.createHLAinteger32BE(1));
      assertOctets(octets(0, 0, 0, 1, 5), record.toByteArray(), "the discriminant 1 and its octet");
      assertEquals((byte) 5, ((HLAoctet) record.getValue()).getValue());

      record.setDiscriminant(factory.createHLAinteger32BE(2));
      assertNoEncoding(record);
      assertThrows(EncoderException.class, record::getValue);
   }

   private static void assertNoEncoding(DataElement element) {
      String message = "no variant is associated with the active discriminant";
      assertEquals(message, assertThrows(EncoderException.class, element::toByteArray).getMessage());
      assertEquals(message, assertThrows(EncoderException.class, element::getEncodedLength).getMessage());
      assertEquals(message, assertThrows(EncoderException.class, () -> element.encode()).getMessage());
      byte[] buffer = new byte[24];
      Arrays.fill(buffer, FILLER);
      ByteWrapper wrapper = new ByteWrapper(buffer);
      wrapper.advance(1);
      assertEquals(message, assertThrows(EncoderException.class, () -> element.encode(wrapper)).getMessage());
      assertEquals(1, wrapper.getPos());
      byte[] untouched = new byte[24];
      Arrays.fill(untouched, FILLER);
      assertOctets(untouched, buffer, "the buffer after the refused encoding");
   }

   @Test
   void theActiveDiscriminantAndItsValue() {
      HLAoctet created = factory.createHLAoctet((byte) 1);
      HLAinteger16BE small = factory.createHLAinteger16BE((short) 7);
      HLAfloat64BE big = factory.createHLAfloat64BE(2.0);
      HLAvariantRecord<HLAoctet> record = factory.createHLAvariantRecord(created);
      assertSame(record, record.setVariant(factory.createHLAoctet((byte) 1), small));
      assertSame(record, record.setVariant(factory.createHLAoctet((byte) 2), big));
      assertSame(created, record.getDiscriminant());
      assertSame(small, record.getValue());

      HLAoctet selected = factory.createHLAoctet((byte) 2);
      assertSame(record, record.setDiscriminant(selected));
      assertSame(selected, record.getDiscriminant());
      assertSame(big, record.getValue());

      // The active discriminant is an element like any other: changing it selects another variant.
      selected.setValue((byte) 1);
      assertSame(small, record.getValue());
      assertOctets(octets(1, 0, 0, 0, 0, 0, 0, 0, 0, 7), record.toByteArray(), "after the discriminant changed");

      // A variant given again for the same discriminant replaces the first.
      HLAinteger16BE other = factory.createHLAinteger16BE((short) 9);
      record.setVariant(factory.createHLAoctet((byte) 1), other);
      assertSame(other, record.getValue());

      assertThrows(NullPointerException.class, () -> factory.createHLAvariantRecord(null));
      assertThrows(NullPointerException.class, () -> record.setDiscriminant(null));
      assertThrows(NullPointerException.class, () -> record.setVariant(null, small));
      assertSame(selected, record.getDiscriminant());
   }

   /**
    * Discriminants are compared by their encoding, taken when the variant is given: the element used to
    * give it may serve again with another value.
    */
   @Test
   void aDiscriminantElementMayBeReusedToGiveSeveralVariants() {
      HLAoctet key = factory.createHLAoctet((byte) 1);
      HLAinteger16BE small = factory.createHLAinteger16BE((short) 7);
      HLAfloat64BE big = factory.createHLAfloat64BE(2.0);
      HLAvariantRecord<HLAoctet> record = factory.createHLAvariantRecord(key);
      record.setVariant(key, small);
      key.setValue((byte) 2);
      record.setVariant(key, big);

      assertSame(big, record.getValue());
      key.setValue((byte) 1);
      assertSame(small, record.getValue());
      key.setValue((byte) 3);
      assertThrows(EncoderException.class, record::getValue);
   }

   /** Decoding writes into the active discriminant and into the alternative it then selects. */
   @Test
   void decodingWritesIntoTheDiscriminantAndTheAlternative() throws DecoderException {
      HLAoctet discriminant = factory.createHLAoctet((byte) 1);
      HLAinteger16BE small = factory.createHLAinteger16BE((short) 7);
      HLAfloat64BE big = factory.createHLAfloat64BE(2.0);
      HLAvariantRecord<HLAoctet> record = factory.createHLAvariantRecord(discriminant);
      record.setVariant(factory.createHLAoctet((byte) 1), small);
      record.setVariant(factory.createHLAoctet((byte) 2), big);

      assertSame(record, record.decode(join(octets(2, 0xee, 0xee, 0xee, 0xee, 0xee, 0xee, 0xee), ONE_FLOAT64)));
      assertSame(discriminant, record.getDiscriminant());
      assertEquals((byte) 2, discriminant.getValue());
      assertSame(big, record.getValue());
      assertEquals(1.0, big.getValue());
      assertEquals((short) 7, small.getValue());
      assertEquals(16, record.getEncodedLength());

      record.decode(octets(1, 0, 0, 0, 0, 0, 0, 0, 0xff, 0xfe));
      assertSame(small, record.getValue());
      assertEquals((short) -2, small.getValue());
      assertEquals(1.0, big.getValue());
   }

   /** The datatype is what has been associated: a discriminant without variant is refused when decoding. */
   @Test
   void aDiscriminantWithoutVariantIsRefusedWhenDecoding() {
      HLAvariantRecord<HLAoctet> record = blankMixed();
      assertEquals("unknown discriminant HLAoctet(4) for an HLAvariantRecord",
         refusal(record, octets(4, 0, 0, 0, 0, 0, 0, 0, 1, 2)));
      assertEquals("unknown discriminant HLAoctet(0) for an HLAvariantRecord", refusal(record, octets(0)));

      HLAvariantRecord<HLAinteger32BE> nothing = factory.createHLAvariantRecord(factory.createHLAinteger32BE());
      assertEquals("unknown discriminant HLAinteger32BE(1) for an HLAvariantRecord", refusal(nothing, octets(0, 0, 0, 1)));
   }

   @Test
   void badAlternativesAreRefused() {
      HLAvariantRecord<HLAinteger32BE> record = serverValue(0, false, 0, "");
      assertEquals("invalid value for HLAboolean: 2 is neither HLAfalse (0) nor HLAtrue (1)",
         refusal(record, octets(0, 0, 0, 0, 0, 0, 0, 2)));
      assertEquals("element count 2147483647 exceeds the 2 remaining octet(s)",
         refusal(record, octets(0, 0, 0, 4, 0x7f, 0xff, 0xff, 0xff, 0, 0x41)));
      assertEquals("truncated input: 4 octet(s) needed at offset 4, 0 remaining", refusal(record, octets(0, 0, 0, 3)));
      // The padding in front of the alternative is missing.
      assertEquals("truncated input: 7 octet(s) needed at offset 1, 2 remaining", refusal(blankMixed(), octets(1, 0, 0)));
   }

   /**
    * The interface: two records are equal when they have the same active discriminant and the same active
    * variant.
    */
   @Test
   void equalityIsTheActiveDiscriminantAndTheActiveVariant() {
      assertEquals(mixed(1, 5, 0), mixed(1, 5, 0));
      assertEquals(mixed(1, 5, 0).hashCode(), mixed(1, 5, 0).hashCode());
      // What the other alternatives hold does not matter.
      assertEquals(mixed(1, 5, 1.0), mixed(1, 5, 2.0));
      assertEquals(mixed(1, 5, 1.0).hashCode(), mixed(1, 5, 2.0).hashCode());
      assertNotEquals(mixed(1, 5, 0), mixed(1, 6, 0));
      assertNotEquals(mixed(1, 5, 0), mixed(2, 5, 0));
      assertEquals(mixed(3, 5, 0), mixed(3, 6, 1.0));
      assertEquals(mixed(3, 5, 0).hashCode(), mixed(3, 6, 1.0).hashCode());
      assertNotEquals(mixed(3, 5, 0), mixed(1, 5, 0));

      HLAvariantRecord<HLAoctet> record = mixed(1, 5, 0);
      assertEquals(record, record);
      assertNotEquals(record, null);
      assertNotEquals(record, factory.createHLAoctet((byte) 1));
      assertFalse(record.equals(factory.createHLAextendableVariantRecord(factory.createHLAoctet((byte) 1))));

      // The same octets in another datatype are another discriminant, and another variant.
      HLAvariantRecord<HLAoctet> octetKeyed = factory.createHLAvariantRecord(factory.createHLAoctet((byte) 1));
      octetKeyed.setVariant(factory.createHLAoctet((byte) 1), factory.createHLAinteger16BE((short) 5));
      assertEquals(record, octetKeyed);
      HLAvariantRecord<hla.rti1516_2025.encoding.HLAbyte> byteKeyed =
         factory.createHLAvariantRecord(factory.createHLAbyte((byte) 1));
      byteKeyed.setVariant(factory.createHLAbyte((byte) 1), factory.createHLAinteger16BE((short) 5));
      assertFalse(record.equals(byteKeyed));
      HLAvariantRecord<HLAoctet> otherValue = factory.createHLAvariantRecord(factory.createHLAoctet((byte) 1));
      otherValue.setVariant(factory.createHLAoctet((byte) 1), factory.createHLAinteger16LE((short) 0x0500));
      assertOctets(record.toByteArray(), join(octets(1, 0, 0, 0, 0, 0, 0, 0), otherValue.getValue().toByteArray()),
         "the two variants have the same octets");
      assertFalse(record.equals(otherValue));

      // Records without a variant for their discriminant: equal to each other, not to one that has a variant.
      HLAvariantRecord<HLAoctet> none = factory.createHLAvariantRecord(factory.createHLAoctet((byte) 1));
      HLAvariantRecord<HLAoctet> alsoNone = factory.createHLAvariantRecord(factory.createHLAoctet((byte) 1));
      assertEquals(none, alsoNone);
      assertEquals(none.hashCode(), alsoNone.hashCode());
      assertNotEquals(none, record);
      assertTrue(none.equals(none));
   }

   @Test
   void theBoundaryFollowsTheDiscriminantAndTheAlternatives() {
      HLAvariantRecord<HLAoctet> record = factory.createHLAvariantRecord(factory.createHLAoctet());
      assertEquals(1, record.getOctetBoundary());
      record.setVariant(factory.createHLAoctet((byte) 1), factory.createHLAinteger16BE());
      assertEquals(2, record.getOctetBoundary());
      record.setVariant(factory.createHLAoctet((byte) 2), null);
      assertEquals(2, record.getOctetBoundary());
      record.setVariant(factory.createHLAoctet((byte) 3), factory.createHLAfloat64BE());
      assertEquals(8, record.getOctetBoundary());

      HLAvariantRecord<HLAfloat64BE> wide = factory.createHLAvariantRecord(factory.createHLAfloat64BE());
      wide.setVariant(factory.createHLAfloat64BE(), factory.createHLAoctet((byte) 5));
      assertEquals(8, wide.getOctetBoundary());
      assertOctets(octets(0, 0, 0, 0, 0, 0, 0, 0, 5), wide.toByteArray(), "an eight-octet discriminant and an octet");
      assertEquals("HLAvariantRecord(HLAfloat64BE(0.0) of 1 variant(s))", wide.toString());
   }

   /** An alternative of another implementation is aligned by the record. */
   @Test
   void anAlternativeOfAnotherImplementation() throws DecoderException {
      HLAvariantRecord<HLAoctet> record = factory.createHLAvariantRecord(factory.createHLAoctet((byte) 1));
      Triplet triplet = new Triplet(0x010203);
      record.setVariant(factory.createHLAoctet((byte) 1), triplet);
      assertEquals(4, record.getOctetBoundary());
      assertOctets(octets(1, 0, 0, 0, 1, 2, 3), record.toByteArray(), "a discriminant and a triplet");
      record.decode(octets(1, 0xee, 0xee, 0xee, 4, 5, 6));
      assertEquals(0x040506, triplet.value());
      assertThrows(DecoderException.class, () -> record.decode(octets(1, 0, 0, 0, 4, 5)));
   }

   @Test
   void aBooleanDiscriminant() throws DecoderException {
      HLAvariantRecord<HLAboolean> record = factory.createHLAvariantRecord(factory.createHLAboolean(true));
      record.setVariant(factory.createHLAboolean(true), factory.createHLAoctet((byte) 5));
      record.setVariant(factory.createHLAboolean(false), null);
      assertOctets(octets(0, 0, 0, 1, 5), record.toByteArray(), "true and its octet");
      record.decode(octets(0, 0, 0, 0));
      assertFalse(record.getDiscriminant().getValue());
      // A discriminant that is not a value of its datatype is refused as such.
      assertEquals("invalid value for HLAboolean: 2 is neither HLAfalse (0) nor HLAtrue (1)",
         refusal(record, octets(0, 0, 0, 2, 5)));
   }
}
