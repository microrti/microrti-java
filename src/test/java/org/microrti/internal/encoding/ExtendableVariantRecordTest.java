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
import static org.microrti.internal.encoding.Checks.checkWithoutPrefixes;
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
import hla.rti1516_2025.encoding.HLAextendableVariantRecord;
import hla.rti1516_2025.encoding.HLAfixedRecord;
import hla.rti1516_2025.encoding.HLAinteger32BE;
import hla.rti1516_2025.encoding.HLAinteger64BE;
import hla.rti1516_2025.encoding.HLAoctet;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** HLAextendableVariantRecord (IEEE 1516.2-2025, 4.14.10.3). */
class ExtendableVariantRecordTest {
   private final EncoderFactory factory = new Encoders();

   /** A garnish: enumerator 1 carries an HLAboolean, enumerator 2 an HLAinteger32BE. */
   private HLAextendableVariantRecord<HLAinteger32BE> garnish(int discriminant, boolean saltRim, int olives) {
      HLAextendableVariantRecord<HLAinteger32BE> record =
         factory.createHLAextendableVariantRecord(factory.createHLAinteger32BE(discriminant));
      record.setVariant(factory.createHLAinteger32BE(1), factory.createHLAboolean(saltRim));
      record.setVariant(factory.createHLAinteger32BE(2), factory.createHLAinteger32BE(olives));
      return record;
   }

   private HLAextendableVariantRecord<HLAinteger32BE> blankGarnish() {
      return garnish(1, false, 0);
   }

   /** The garnish after another module added enumerator 3, which carries an HLAboolean. */
   private HLAextendableVariantRecord<HLAinteger32BE> extendedGarnish(int discriminant, boolean cream) {
      HLAextendableVariantRecord<HLAinteger32BE> record = garnish(discriminant, false, 0);
      record.setVariant(factory.createHLAinteger32BE(3), factory.createHLAboolean(cream));
      return record;
   }

   /** An HLAoctet discriminant: 5 carries an HLAinteger64BE, 7 nothing, 4 an HLAunicodeString. */
   private HLAextendableVariantRecord<HLAoctet> shapes(int discriminant, long wide, String note) {
      HLAextendableVariantRecord<HLAoctet> record =
         factory.createHLAextendableVariantRecord(factory.createHLAoctet((byte) discriminant));
      record.setVariant(factory.createHLAoctet((byte) 5), factory.createHLAinteger64BE(wide));
      record.setVariant(factory.createHLAoctet((byte) 7), null);
      record.setVariant(factory.createHLAoctet((byte) 4), factory.createHLAunicodeString(note));
      return record;
   }

   private HLAextendableVariantRecord<HLAoctet> blankShapes() {
      return shapes(5, 0, "");
   }

   /** An HLAinteger64BE discriminant: 1 carries an HLAinteger16BE, 2 nothing. */
   private HLAextendableVariantRecord<HLAinteger64BE> wide(long discriminant, int number) {
      HLAextendableVariantRecord<HLAinteger64BE> record =
         factory.createHLAextendableVariantRecord(factory.createHLAinteger64BE(discriminant));
      record.setVariant(factory.createHLAinteger64BE(1), factory.createHLAinteger16BE((short) number));
      record.setVariant(factory.createHLAinteger64BE(2), null);
      return record;
   }

   /** The variant record of the example of 4.14.10.3. */
   private HLAextendableVariantRecord<HLAoctet> example(int discriminant, float number, int first, int second) {
      HLAfixedRecord pair = factory.createHLAfixedRecord();
      pair.add(factory.createHLAoctet((byte) first));
      pair.add(factory.createHLAoctet((byte) second));
      HLAextendableVariantRecord<HLAoctet> record =
         factory.createHLAextendableVariantRecord(factory.createHLAoctet((byte) discriminant));
      record.setVariant(factory.createHLAoctet((byte) 1), factory.createHLAfloat32LE(number));
      record.setVariant(factory.createHLAoctet((byte) 2), pair);
      return record;
   }

   /**
    * The example of 4.14.10.3: an HLAoctet discriminant, an HLAfloat32LE alternative and one that is a
    * record of two HLAoctet. Three octets of padding follow the discriminant, the length follows them, and
    * the alternative starts at offset 8 without more padding: twelve octets and ten.
    */
   @Test
   void theExampleOfTheClause() {
      check(example(1, 1.0f, 0, 0), () -> example(2, 0, 0, 0), 8, octets(1, 0, 0, 0, 0, 0, 0, 4, 0, 0, 0x80, 0x3f));
      check(example(2, 0, 0xaa, 0xbb), () -> example(1, 0, 0, 0), 8, octets(2, 0, 0, 0, 0, 0, 0, 2, 0xaa, 0xbb));
   }

   @Test
   void discriminantLengthAlternative() {
      check(garnish(1, true, 0), this::blankGarnish, 8, octets(0, 0, 0, 1, 0, 0, 0, 4, 0, 0, 0, 1));
      check(garnish(2, false, 3), this::blankGarnish, 8, octets(0, 0, 0, 2, 0, 0, 0, 4, 0, 0, 0, 3));
      check(extendedGarnish(3, true), () -> extendedGarnish(1, false), 8, octets(0, 0, 0, 3, 0, 0, 0, 4, 0, 0, 0, 1));
   }

   @Test
   void paddingInsideTheRecord() {
      // A discriminant of one octet: padding to the length field.
      check(shapes(5, 1, ""), this::blankShapes, 8, octets(5, 0, 0, 0, 0, 0, 0, 8, 0, 0, 0, 0, 0, 0, 0, 1));
      // No alternative: the length is zero and nothing follows.
      check(shapes(7, 0, ""), this::blankShapes, 8, octets(7, 0, 0, 0, 0, 0, 0, 0));
      // An alternative of variable length.
      check(shapes(4, 0, "ab"), this::blankShapes, 8, octets(4, 0, 0, 0, 0, 0, 0, 8, 0, 0, 0, 2, 0, 0x61, 0, 0x62));
      // A discriminant of eight octets: the length field is followed by padding to the alternative.
      check(wide(1, 7), () -> wide(2, 0), 8, octets(0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 2, 0, 0, 0, 0, 0, 7));
   }

   /**
    * The octet boundary is 8 whatever the alternatives are, and the alternative starts at a multiple of 8;
    * what follows the record follows the alternative at once.
    */
   @Test
   void theBoundaryIsIndependentOfTheAlternatives() {
      assertEquals(8, factory.createHLAextendableVariantRecord(factory.createHLAoctet()).getOctetBoundary());
      assertEquals(8, blankGarnish().getOctetBoundary());

      HLAfixedRecord order = factory.createHLAfixedRecord();
      order.add(factory.createHLAoctet((byte) 4));
      order.add(garnish(2, false, 3));
      order.add(factory.createHLAoctet((byte) 9));
      check(order, this::blankOrder, 8,
         join(octets(4, 0, 0, 0, 0, 0, 0, 0), // table, padding to the boundary 8
            octets(0, 0, 0, 2, 0, 0, 0, 4, 0, 0, 0, 3), // garnish
            octets(9))); // priority, right after the alternative

      // In an array the next record starts at the next multiple of 8.
      DataElementFactory<HLAextendableVariantRecord<HLAinteger32BE>> garnishes = index -> blankGarnish();
      check(factory.createHLAvariableArray(garnishes, garnish(1, false, 0), garnish(2, false, 3)),
         () -> factory.createHLAvariableArray(garnishes), 8,
         join(octets(0, 0, 0, 2, 0, 0, 0, 0), octets(0, 0, 0, 1, 0, 0, 0, 4, 0, 0, 0, 0, 0, 0, 0, 0),
            octets(0, 0, 0, 2, 0, 0, 0, 4, 0, 0, 0, 3)));
   }

   private HLAfixedRecord blankOrder() {
      HLAfixedRecord order = factory.createHLAfixedRecord();
      order.add(factory.createHLAoctet());
      order.add(blankGarnish());
      order.add(factory.createHLAoctet());
      return order;
   }

   /** An alternative that is itself constructed: its length is the one it has as a value of its own. */
   @Test
   void constructedAlternatives() {
      check(nested(1, 0xaa, 5), () -> nested(1, 0, 0), 8,
         octets(1, 0, 0, 0, 0, 0, 0, 16, 0xaa, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 5));
      // An extendable variant record as the alternative of another.
      HLAextendableVariantRecord<HLAoctet> outer = factory.createHLAextendableVariantRecord(factory.createHLAoctet((byte) 9));
      outer.setVariant(factory.createHLAoctet((byte) 9), garnish(2, false, 3));
      check(outer, () -> {
         HLAextendableVariantRecord<HLAoctet> blank = factory.createHLAextendableVariantRecord(factory.createHLAoctet((byte) 9));
         blank.setVariant(factory.createHLAoctet((byte) 9), blankGarnish());
         return blank;
      }, 8, octets(9, 0, 0, 0, 0, 0, 0, 12, 0, 0, 0, 2, 0, 0, 0, 4, 0, 0, 0, 3));
   }

   private HLAextendableVariantRecord<HLAoctet> nested(int discriminant, int octet, long number) {
      HLAfixedRecord pair = factory.createHLAfixedRecord();
      pair.add(factory.createHLAoctet((byte) octet));
      pair.add(factory.createHLAinteger64BE(number));
      HLAextendableVariantRecord<HLAoctet> record =
         factory.createHLAextendableVariantRecord(factory.createHLAoctet((byte) discriminant));
      record.setVariant(factory.createHLAoctet((byte) 1), pair);
      return record;
   }

   /**
    * The padding after the length is written whatever the length: equation (4) of the clause computes it
    * from the discriminant and the length field alone. With a discriminant of eight octets and no
    * alternative the record so ends with four octets of padding.
    */
   @Test
   void thePaddingAfterTheLengthIsWrittenWithoutAlternativeToo() {
      checkWithoutPrefixes(wide(2, 0), () -> wide(1, 0), 8, octets(0, 0, 0, 0, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0));
   }

   /**
    * When decoding, a length of zero followed by fewer octets than that padding is a record that ends
    * without it. Followed by as many or more, they are the padding.
    */
   @Test
   void aRecordThatEndsAtItsLengthIsDecoded() throws DecoderException {
      byte[] ending = octets(0, 0, 0, 0, 0, 0, 0, 2, 0, 0, 0, 0);
      HLAextendableVariantRecord<HLAinteger64BE> record = wide(1, 7);
      record.decode(ending);
      assertEquals(2, record.getDiscriminant().getValue());

      for (int extra = 0; extra < 4; extra++) {
         ByteWrapper wrapper = new ByteWrapper(join(ending, new byte[extra]));
         wide(1, 7).decode(wrapper);
         assertEquals(12, wrapper.getPos(), "position with " + extra + " octet(s) after the length");
      }
      for (int extra = 4; extra < 7; extra++) {
         ByteWrapper wrapper = new ByteWrapper(join(ending, new byte[extra]));
         wide(1, 7).decode(wrapper);
         assertEquals(16, wrapper.getPos(), "position with " + extra + " octet(s) after the length");
      }

      // Inside a record: the octet that follows a garnish without padding is found.
      HLAfixedRecord pair = factory.createHLAfixedRecord();
      HLAoctet last = factory.createHLAoctet();
      pair.add(wide(1, 7));
      pair.add(last);
      pair.decode(join(ending, octets(9)));
      assertEquals((byte) 9, last.getValue());
      // With the padding, the octet is after it.
      pair.decode(join(ending, octets(0xee, 0xee, 0xee, 0xee, 8)));
      assertEquals((byte) 8, last.getValue());

      // Only a length of zero ends a record early.
      assertEquals("truncated input: 4 octet(s) needed at offset 12, 0 remaining",
         refusal(wide(1, 7), octets(0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 2)));
   }

   /**
    * A discriminant without variant is not an error when decoding: another module may have added it. It
    * becomes the active one, and the record then has no value and, as the interface prescribes, no
    * encoding.
    */
   @Test
   void anAlternativeThatIsNotKnownIsSkipped() throws DecoderException {
      byte[] cream = extendedGarnish(3, true).toByteArray();
      HLAextendableVariantRecord<HLAinteger32BE> record = blankGarnish();
      assertSame(record, record.decode(cream));
      assertEquals(3, record.getDiscriminant().getValue());
      assertEquals("no variant is associated with the active discriminant",
         assertThrows(EncoderException.class, record::getValue).getMessage());
      assertThrows(EncoderException.class, record::toByteArray);
      assertThrows(EncoderException.class, record::getEncodedLength);

      // What follows the record is found whatever the alternative is.
      HLAfixedRecord extendedOrder = factory.createHLAfixedRecord();
      extendedOrder.add(factory.createHLAoctet((byte) 4));
      extendedOrder.add(extendedGarnish(3, true));
      extendedOrder.add(factory.createHLAoctet((byte) 9));
      HLAfixedRecord order = blankOrder();
      order.decode(extendedOrder.toByteArray());
      assertEquals((byte) 4, ((HLAoctet) order.get(0)).getValue());
      assertEquals((byte) 9, ((HLAoctet) order.get(2)).getValue());

      // Alternatives both sides know are understood by both.
      record.decode(extendedGarnish(2, false).setVariant(factory.createHLAinteger32BE(2), factory.createHLAinteger32BE(6)).toByteArray());
      assertEquals(6, ((HLAinteger32BE) record.getValue()).getValue());

      // A discriminant that is not known, without octets, and one with octets of any length.
      record.decode(octets(0, 0, 0, 9, 0, 0, 0, 0));
      assertEquals(9, record.getDiscriminant().getValue());
      assertThrows(EncoderException.class, record::getValue);
      HLAextendableVariantRecord<HLAoctet> shapes = blankShapes();
      ByteWrapper wrapper = new ByteWrapper(octets(9, 0, 0, 0, 0, 0, 0, 3, 1, 2, 3, 0xee));
      shapes.decode(wrapper);
      assertEquals(11, wrapper.getPos());
      assertEquals((byte) 9, shapes.getDiscriminant().getValue());

      // Selecting a discriminant that is known gives the record its encoding back.
      record.setDiscriminant(factory.createHLAinteger32BE(2));
      assertOctets(octets(0, 0, 0, 2, 0, 0, 0, 4, 0, 0, 0, 6), record.toByteArray(), "after selecting a known discriminant");
   }

   /**
    * An enumerator without alternative here may have one in another module (annex C merges alternatives).
    * The octets received for it are kept and encoded back as they came; selecting a discriminant forgets
    * them.
    */
   @Test
   void octetsReceivedForAnEnumeratorWithoutAlternativeArePassedOn() throws DecoderException {
      byte[] extended = octets(7, 0, 0, 0, 0, 0, 0, 2, 1, 2);
      HLAextendableVariantRecord<HLAoctet> record = blankShapes();
      record.decode(extended);
      assertEquals((byte) 7, record.getDiscriminant().getValue());
      assertThrows(EncoderException.class, record::getValue);
      assertOctets(extended, record.toByteArray(), "the octets passed on");
      assertEquals(10, record.getEncodedLength());

      // Passed on inside a record as well, where the next field follows them.
      HLAfixedRecord pair = factory.createHLAfixedRecord();
      pair.add(record);
      pair.add(factory.createHLAoctet((byte) 9));
      assertOctets(join(extended, octets(9)), pair.toByteArray(), "the octets passed on, then an octet");

      // Decoding the enumerator without octets, or selecting a discriminant, forgets them.
      record.decode(octets(7, 0, 0, 0, 0, 0, 0, 0));
      assertOctets(octets(7, 0, 0, 0, 0, 0, 0, 0), record.toByteArray(), "after decoding it without octets");
      record.decode(extended);
      record.setDiscriminant(factory.createHLAoctet((byte) 7));
      assertOctets(octets(7, 0, 0, 0, 0, 0, 0, 0), record.toByteArray(), "after selecting the discriminant");
      record.decode(extended);
      record.setVariant(factory.createHLAoctet((byte) 8), factory.createHLAoctet());
      assertOctets(octets(7, 0, 0, 0, 0, 0, 0, 0), record.toByteArray(), "after giving a variant");
   }

   @Test
   void aRecordWithoutVariantForItsDiscriminantCannotBeEncoded() {
      HLAextendableVariantRecord<HLAinteger32BE> record =
         factory.createHLAextendableVariantRecord(factory.createHLAinteger32BE(0));
      String message = "no variant is associated with the active discriminant";
      assertEquals(message, assertThrows(EncoderException.class, record::toByteArray).getMessage());
      assertEquals(message, assertThrows(EncoderException.class, record::getEncodedLength).getMessage());
      assertEquals(message, assertThrows(EncoderException.class, () -> record.encode()).getMessage());
      assertEquals(message, assertThrows(EncoderException.class, record::getValue).getMessage());
      byte[] buffer = new byte[24];
      Arrays.fill(buffer, FILLER);
      ByteWrapper wrapper = new ByteWrapper(buffer);
      wrapper.advance(1);
      assertEquals(message, assertThrows(EncoderException.class, () -> record.encode(wrapper)).getMessage());
      assertEquals(1, wrapper.getPos());
      byte[] untouched = new byte[24];
      Arrays.fill(untouched, FILLER);
      assertOctets(untouched, buffer, "the buffer after the refused encoding");

      assertSame(record, record.setVariant(factory.createHLAinteger32BE(1), factory.createHLAboolean(false)));
      assertSame(record, record.setVariant(factory.createHLAinteger32BE(2), factory.createHLAinteger32BE(3)));
      // Associating does not select.
      assertEquals(0, record.getDiscriminant().getValue());
      assertThrows(EncoderException.class, record::toByteArray);
      HLAinteger32BE selected = factory.createHLAinteger32BE(2);
      assertSame(record, record.setDiscriminant(selected));
      assertSame(selected, record.getDiscriminant());
      assertOctets(octets(0, 0, 0, 2, 0, 0, 0, 4, 0, 0, 0, 3), record.toByteArray(), "the discriminant 2");
      assertEquals(12, record.getEncodedLength());

      // An enumerator without alternative has an encoding and no value.
      record.setVariant(factory.createHLAinteger32BE(7), null);
      selected.setValue(7);
      assertOctets(octets(0, 0, 0, 7, 0, 0, 0, 0), record.toByteArray(), "an enumerator without alternative");
      assertThrows(EncoderException.class, record::getValue);

      assertThrows(NullPointerException.class, () -> factory.createHLAextendableVariantRecord(null));
      assertThrows(NullPointerException.class, () -> record.setDiscriminant(null));
      assertThrows(NullPointerException.class, () -> record.setVariant(null, factory.createHLAoctet()));
   }

   /** Decoding writes into the active discriminant and into the alternative it then selects. */
   @Test
   void decodingWritesIntoTheDiscriminantAndTheAlternative() throws DecoderException {
      HLAinteger32BE discriminant = factory.createHLAinteger32BE(1);
      HLAboolean saltRim = factory.createHLAboolean(false);
      HLAinteger32BE olives = factory.createHLAinteger32BE(0);
      HLAextendableVariantRecord<HLAinteger32BE> record = factory.createHLAextendableVariantRecord(discriminant);
      record.setVariant(factory.createHLAinteger32BE(1), saltRim);
      record.setVariant(factory.createHLAinteger32BE(2), olives);

      record.decode(octets(0, 0, 0, 2, 0, 0, 0, 4, 0, 0, 0, 3));
      assertSame(discriminant, record.getDiscriminant());
      assertEquals(2, discriminant.getValue());
      assertSame(olives, record.getValue());
      assertEquals(3, olives.getValue());
      assertFalse(saltRim.getValue());

      record.decode(octets(0, 0, 0, 1, 0, 0, 0, 4, 0, 0, 0, 1));
      assertSame(saltRim, record.getValue());
      assertTrue(saltRim.getValue());
      assertEquals(3, olives.getValue());
   }

   @Test
   void malformedRecordsAreRefused() {
      // A known alternative must use exactly the announced length.
      assertEquals("an alternative of an HLAextendableVariantRecord announces 8 octet(s) but its datatype uses 4",
         refusal(blankGarnish(), octets(0, 0, 0, 1, 0, 0, 0, 8, 0, 0, 0, 1, 0, 0, 0, 0)));
      // It cannot read past the announced length, even if octets follow.
      assertEquals("truncated input: 4 octet(s) needed at offset 0, 2 remaining",
         refusal(blankGarnish(), octets(0, 0, 0, 1, 0, 0, 0, 2, 0, 0, 0, 1)));
      assertEquals("truncated input: 4 octet(s) needed at offset 0, 0 remaining",
         refusal(blankGarnish(), octets(0, 0, 0, 1, 0, 0, 0, 0)));
      // The announced length exceeds the input, for known and unknown alternatives alike.
      assertEquals("truncated input: 2147483647 octet(s) needed at offset 8, 2 remaining",
         refusal(blankGarnish(), octets(0, 0, 0, 9, 0x7f, 0xff, 0xff, 0xff, 1, 2)));
      assertEquals("truncated input: 2147483647 octet(s) needed at offset 8, 2 remaining",
         refusal(blankGarnish(), octets(0, 0, 0, 1, 0x7f, 0xff, 0xff, 0xff, 1, 2)));
      assertEquals("truncated input: 9 octet(s) needed at offset 8, 1 remaining",
         refusal(blankGarnish(), octets(0, 0, 0, 2, 0, 0, 0, 9, 1)));
      // The length is an HLAinteger32BE: 0xffffffff is -1, not a length.
      assertEquals("invalid value for HLAextendableVariantRecord: negative encoded_length -1",
         refusal(blankGarnish(), octets(0, 0, 0, 9, 0xff, 0xff, 0xff, 0xff, 1, 2)));
      assertEquals("invalid value for HLAextendableVariantRecord: negative encoded_length -2147483648",
         refusal(blankGarnish(), octets(0, 0, 0, 1, 0x80, 0, 0, 0, 1, 2)));
      // Truncated in the alternative, in the length, in the padding before the length.
      assertEquals("truncated input: 4 octet(s) needed at offset 8, 2 remaining",
         refusal(blankGarnish(), octets(0, 0, 0, 1, 0, 0, 0, 4, 0, 0)));
      assertEquals("truncated input: 4 octet(s) needed at offset 4, 2 remaining",
         refusal(blankGarnish(), octets(0, 0, 0, 1, 0, 0)));
      assertEquals("truncated input: 3 octet(s) needed at offset 1, 1 remaining", refusal(blankShapes(), octets(5, 0)));
      // The padding before an alternative that is announced is missing.
      assertEquals("truncated input: 4 octet(s) needed at offset 12, 2 remaining",
         refusal(wide(1, 0), octets(0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 2, 0, 7)));
      // A bad value inside the alternative is reported as such.
      assertEquals("invalid value for HLAboolean: 2 is neither HLAfalse (0) nor HLAtrue (1)",
         refusal(blankGarnish(), octets(0, 0, 0, 1, 0, 0, 0, 4, 0, 0, 0, 2)));
   }

   /**
    * The clause: an alternative with an octet boundary above 8 cannot use this encoding. No standard
    * datatype has one; an element of another implementation can claim one.
    */
   @Test
   void anAlternativeWithABoundaryAboveEightIsRefused() {
      HLAextendableVariantRecord<HLAoctet> record = factory.createHLAextendableVariantRecord(factory.createHLAoctet((byte) 1));
      record.setVariant(factory.createHLAoctet((byte) 1), new Triplet(0x010203, 16));
      record.setVariant(factory.createHLAoctet((byte) 2), new Triplet(0x010203, 8));
      assertEquals(8, record.getOctetBoundary());
      String message = "an alternative of an HLAextendableVariantRecord has an octet boundary of 16, above 8";
      assertEquals(message, assertThrows(EncoderException.class, record::toByteArray).getMessage());
      assertEquals(message, assertThrows(EncoderException.class, record::getEncodedLength).getMessage());
      assertEquals(message, refusal(record, octets(1, 0, 0, 0, 0, 0, 0, 3, 1, 2, 3)));

      // A boundary of 8 is the largest that is accepted.
      record.setDiscriminant(factory.createHLAoctet((byte) 2));
      assertOctets(octets(2, 0, 0, 0, 0, 0, 0, 3, 1, 2, 3), record.toByteArray(), "an alternative with a boundary of 8");
   }

   /** An alternative of another implementation that runs off its octets is refused, whatever follows it. */
   @Test
   void anAlternativeOfAnotherImplementationCannotReadPastItsLength() throws DecoderException {
      HLAextendableVariantRecord<HLAoctet> record = factory.createHLAextendableVariantRecord(factory.createHLAoctet((byte) 1));
      Triplet triplet = new Triplet(0);
      record.setVariant(factory.createHLAoctet((byte) 1), triplet);
      record.decode(octets(1, 0, 0, 0, 0, 0, 0, 3, 4, 5, 6));
      assertEquals(0x040506, triplet.value());
      // Two octets announced, three wanted, and a third octet is there after the record.
      assertEquals("truncated or inconsistent input for an element", refusal(record, octets(1, 0, 0, 0, 0, 0, 0, 2, 4, 5, 6)));
   }

   /**
    * The interface: two records are equal when they have the same active discriminant and the same active
    * variant. Octets that were not interpreted count as the variant they stand for.
    */
   @Test
   void equalityIsTheActiveDiscriminantAndTheActiveVariant() throws DecoderException {
      assertEquals(garnish(2, false, 3), garnish(2, true, 3));
      assertEquals(garnish(2, false, 3).hashCode(), garnish(2, true, 3).hashCode());
      assertNotEquals(garnish(2, false, 3), garnish(2, false, 4));
      assertNotEquals(garnish(2, false, 1), garnish(1, true, 1));
      assertEquals(shapes(7, 1, "a"), shapes(7, 2, "b"));
      assertEquals(shapes(7, 1, "a").hashCode(), shapes(7, 2, "b").hashCode());

      HLAextendableVariantRecord<HLAinteger32BE> record = garnish(2, false, 3);
      assertEquals(record, record);
      assertNotEquals(record, null);
      assertNotEquals(record, factory.createHLAinteger32BE(2));
      // A variant record of the other kind is another datatype.
      DataElement plain = factory.createHLAvariantRecord(factory.createHLAinteger32BE(2))
         .setVariant(factory.createHLAinteger32BE(2), factory.createHLAinteger32BE(3));
      assertFalse(record.equals(plain));

      HLAextendableVariantRecord<HLAoctet> first = blankShapes();
      HLAextendableVariantRecord<HLAoctet> second = blankShapes();
      first.decode(octets(7, 0, 0, 0, 0, 0, 0, 2, 1, 2));
      second.decode(octets(7, 0, 0, 0, 0, 0, 0, 2, 1, 2));
      assertEquals(first, second);
      assertEquals(first.hashCode(), second.hashCode());
      second.decode(octets(7, 0, 0, 0, 0, 0, 0, 2, 1, 3));
      assertNotEquals(first, second);
      assertNotEquals(first, shapes(7, 0, ""));
   }

   @Test
   void theRecordDescribesItself() {
      assertEquals("HLAextendableVariantRecord(HLAinteger32BE(2) of 2 variant(s))", garnish(2, false, 3).toString());
   }
}
