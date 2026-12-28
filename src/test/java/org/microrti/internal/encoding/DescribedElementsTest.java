package org.microrti.internal.encoding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.microrti.internal.encoding.Checks.FILLER;
import static org.microrti.internal.encoding.Checks.assertOctets;
import static org.microrti.internal.encoding.Checks.check;
import static org.microrti.internal.encoding.Checks.hex;
import static org.microrti.internal.encoding.Checks.refusal;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DataElementFactory;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderException;
import hla.rti1516_2025.encoding.EncoderFactory;
import hla.rti1516_2025.encoding.HLAextendableVariantRecord;
import hla.rti1516_2025.encoding.HLAfixedArray;
import hla.rti1516_2025.encoding.HLAfixedRecord;
import hla.rti1516_2025.encoding.HLAfloat64BE;
import hla.rti1516_2025.encoding.HLAinteger32BE;
import hla.rti1516_2025.encoding.HLAoctet;
import hla.rti1516_2025.encoding.HLAunicodeString;
import hla.rti1516_2025.encoding.HLAvariableArray;
import hla.rti1516_2025.encoding.HLAvariantRecord;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * Where the elements of an array are placed when not all of them, or not the factory, describe their
 * datatype.
 *
 * <p>The octet boundary of an HLAvariantRecord is the largest of all its alternatives (IEEE 1516.2-2025,
 * 4.14.10.2), so an element that was given only the alternative it holds does not tell it. The octets are
 * the right ones or the element is refused: never others without a word.
 *
 * <p>The datatype of most tests is a reading: an HLAinteger32BE discriminant, 1 for a text (octet boundary
 * 4), 2 for a number (8), 3 for no alternative. Its octet boundary is 8. It is put in a record between two
 * octets, where a wrong boundary moves everything.
 */
class DescribedElementsTest {
   private static final int TEXT = 1;
   private static final int NUMBER = 2;
   private static final int NOTHING = 3;

   private final EncoderFactory factory = new Encoders();

   private final DataElementFactory<HLAvariantRecord<HLAinteger32BE>> bare = index -> bare();
   private final DataElementFactory<HLAvariantRecord<HLAinteger32BE>> complete = index -> number(0);

   private HLAinteger32BE key(int discriminant) {
      return factory.createHLAinteger32BE(discriminant);
   }

   /** A record to which nobody gave a variant. */
   private HLAvariantRecord<HLAinteger32BE> bare() {
      return factory.createHLAvariantRecord(key(TEXT));
   }

   /** A record with every variant of the datatype. */
   private HLAvariantRecord<HLAinteger32BE> reading(int discriminant, String text, double number) {
      HLAvariantRecord<HLAinteger32BE> record = factory.createHLAvariantRecord(key(discriminant));
      record.setVariant(key(TEXT), factory.createHLAunicodeString(text));
      record.setVariant(key(NUMBER), factory.createHLAfloat64BE(number));
      record.setVariant(key(NOTHING), null);
      return record;
   }

   private HLAvariantRecord<HLAinteger32BE> text(String text) {
      return reading(TEXT, text, 0);
   }

   private HLAvariantRecord<HLAinteger32BE> number(double number) {
      return reading(NUMBER, "", number);
   }

   /** A record that was only given the alternative it holds. */
   private HLAvariantRecord<HLAinteger32BE> textAlone(String text) {
      return bare().setVariant(key(TEXT), factory.createHLAunicodeString(text));
   }

   private HLAvariantRecord<HLAinteger32BE> nothingAlone() {
      return bare().setVariant(key(NOTHING), null).setDiscriminant(key(NOTHING));
   }

   private HLAfixedRecord record(DataElement... fields) {
      HLAfixedRecord record = factory.createHLAfixedRecord();
      for (DataElement field : fields) {
         record.add(field);
      }
      return record;
   }

   /** The element between the octets 7 and 9. */
   private HLAfixedRecord framed(DataElement element) {
      return record(factory.createHLAoctet((byte) 7), element, factory.createHLAoctet((byte) 9));
   }

   private HLAvariableArray<HLAfloat64BE> numbers(double... values) {
      HLAvariableArray<HLAfloat64BE> array = factory.createHLAvariableArray(index -> factory.createHLAfloat64BE());
      for (double value : values) {
         array.addElement(factory.createHLAfloat64BE(value));
      }
      return array;
   }

   /** The octets of framed readings: the text "ab", then the number 1.5. */
   private static final byte[] TEXT_AND_NUMBER = hex("07 00 00 00 00 00 00 00  00 00 00 02 00 00 00 00"
      + "  00 00 00 01 00 00 00 00  00 00 00 02 00 61 00 62  00 00 00 02 00 00 00 00  3f f8 00 00 00 00 00 00  09");

   private static final byte[] NO_READING = hex("07 00 00 00 00 00 00 00  00 00 00 00  09");

   /** Refused by every method that encodes, and nothing is written. */
   private static String notEncoded(DataElement element) {
      String message = assertThrows(EncoderException.class, element::toByteArray).getMessage();
      assertEquals(message, assertThrows(EncoderException.class, element::getEncodedLength).getMessage());
      assertEquals(message, assertThrows(EncoderException.class, () -> element.encode()).getMessage());
      byte[] buffer = new byte[128];
      Arrays.fill(buffer, FILLER);
      ByteWrapper wrapper = new ByteWrapper(buffer);
      assertEquals(message, assertThrows(EncoderException.class, () -> element.encode(wrapper)).getMessage());
      assertEquals(0, wrapper.getPos());
      byte[] untouched = new byte[128];
      Arrays.fill(untouched, FILLER);
      assertOctets(untouched, buffer, "the buffer after the refused encoding");
      return message;
   }

   private static void assertSaysWhatToDo(String message) {
      assertTrue(message.contains("HLAvariantRecord without variants") && message.contains("setVariant"), message);
   }

   // --- Nobody describes the datatype ------------------------------------------------------------------------

   /** Without an element and with a factory whose record has no variant, nobody can tell the boundary. */
   @Test
   void anEmptyArrayNobodyDescribesHasNoPlaceBehindAnotherField() {
      assertSaysWhatToDo(notEncoded(framed(factory.createHLAvariableArray(bare))));
      assertSaysWhatToDo(refusal(framed(factory.createHLAvariableArray(bare)), NO_READING));
      assertSaysWhatToDo(refusal(framed(factory.createHLAvariableArray(bare)), TEXT_AND_NUMBER));

      check(framed(factory.createHLAvariableArray(complete)), () -> framed(factory.createHLAvariableArray(complete, text("x"))), 8,
         NO_READING);
   }

   /** Where the octets do not depend on the boundary, they are what they always were. */
   @Test
   void anEmptyArrayNobodyDescribesIsItsCountWhereItIsFirst() throws DecoderException {
      HLAvariableArray<HLAvariantRecord<HLAinteger32BE>> alone = factory.createHLAvariableArray(bare);
      assertOctets(hex("00 00 00 00"), alone.toByteArray(), "an array alone");
      assertEquals(0, alone.decode(hex("00 00 00 00")).size());

      HLAfixedRecord first = record(factory.createHLAvariableArray(bare), factory.createHLAoctet((byte) 9));
      assertOctets(hex("00 00 00 00 09"), first.toByteArray(), "an array in front of an octet");
      first.decode(hex("00 00 00 00 08"));
      assertEquals((byte) 8, ((HLAoctet) first.get(1)).getValue());

      ByteWrapper wrapper = new ByteWrapper(4);
      alone.encode(wrapper);
      assertEquals(4, wrapper.getPos());

      // The elements of a value that has some are not at a known place.
      assertSaysWhatToDo(refusal(alone, hex("00 00 00 01 00 00 00 00  00 00 00 01 00 00 00 00  00 00 00 00")));
      assertSaysWhatToDo(refusal(first, hex("00 00 00 01 00 00 00 00  00 00 00 01 00 00 00 00  00 00 00 00  09")));
   }

   /** A wrapper that already holds something is a place like the one behind another field. */
   @Test
   void anArrayNobodyDescribesHasNoPlaceBehindWhatAWrapperHolds() throws DecoderException {
      HLAvariableArray<HLAvariantRecord<HLAinteger32BE>> array = factory.createHLAvariableArray(bare);
      ByteWrapper wrapper = new ByteWrapper(16);
      wrapper.put(7);
      assertSaysWhatToDo(assertThrows(EncoderException.class, () -> array.encode(wrapper)).getMessage());
      assertEquals(1, wrapper.getPos());
      assertSaysWhatToDo(assertThrows(DecoderException.class, () -> array.decode(wrapper)).getMessage());
      assertEquals(1, wrapper.getPos());

      HLAvariableArray<HLAvariantRecord<HLAinteger32BE>> described = factory.createHLAvariableArray(complete);
      described.encode(wrapper);
      assertEquals(12, wrapper.getPos());
   }

   /** The same in the other elements that contain elements. */
   @Test
   void everyContainerRefusesWhatItCannotPlace() throws DecoderException {
      // An alternative of a variant record: the padding in front of any of them depends on all.
      HLAvariantRecord<HLAoctet> choice = factory.createHLAvariantRecord(factory.createHLAoctet((byte) 1));
      choice.setVariant(factory.createHLAoctet((byte) 1), factory.createHLAoctet((byte) 5));
      choice.setVariant(factory.createHLAoctet((byte) 2), factory.createHLAvariableArray(bare));
      choice.setVariant(factory.createHLAoctet((byte) 3), null);
      assertSaysWhatToDo(notEncoded(choice));
      assertSaysWhatToDo(refusal(choice, hex("01 05")));
      choice.setDiscriminant(factory.createHLAoctet((byte) 3));
      assertOctets(hex("03"), choice.toByteArray(), "a discriminant alone");
      choice.decode(hex("03"));
      assertSaysWhatToDo(notEncoded(framed(choice)));

      // The alternative of an extendable record is a value of its own, at a multiple of 8.
      HLAextendableVariantRecord<HLAoctet> extendable =
         factory.createHLAextendableVariantRecord(factory.createHLAoctet((byte) 1));
      extendable.setVariant(factory.createHLAoctet((byte) 1), factory.createHLAvariableArray(bare));
      byte[] octets = hex("07 00 00 00 00 00 00 00  01 00 00 00 00 00 00 04  00 00 00 00  09");
      check(framed(extendable), () -> framed(extendable), 8, octets);

      // Arrays of arrays, and records in arrays.
      DataElementFactory<HLAvariableArray<HLAvariantRecord<HLAinteger32BE>>> arrays =
         index -> factory.createHLAvariableArray(bare);
      assertSaysWhatToDo(notEncoded(factory.createHLAvariableArray(arrays, factory.createHLAvariableArray(bare))));
      assertSaysWhatToDo(refusal(factory.createHLAvariableArray(arrays), hex("00 00 00 01 00 00 00 00 00 00 00 00")));
      assertSaysWhatToDo(notEncoded(framed(factory.createHLAvariableArray(arrays))));
      assertSaysWhatToDo(notEncoded(framed(record(factory.createHLAvariableArray(bare)))));

      // Arrays of a fixed size: none, one, which starts where the array does, and two.
      assertSaysWhatToDo(notEncoded(framed(factory.createHLAfixedArray(bare, 0))));
      assertOctets(hex("00 00 00 00"), factory.createHLAfixedArray(arrays, 1).toByteArray(), "one empty array");
      assertSaysWhatToDo(notEncoded(factory.createHLAfixedArray(arrays, 2)));
      assertSaysWhatToDo(refusal(factory.createHLAfixedArray(arrays, 2), new byte[16]));
      assertSaysWhatToDo(notEncoded(framed(factory.createHLAfixedArray(arrays, 1))));
   }

   // --- Somebody does ----------------------------------------------------------------------------------------

   /** The elements describe the datatype and the factory does not: the usual case of a federate that sends. */
   @Test
   void theElementsDescribeTheDatatypeTheFactoryDoesNot() {
      check(framed(factory.createHLAvariableArray(bare, text("ab"), number(1.5))),
         () -> framed(factory.createHLAvariableArray(complete)), 8, TEXT_AND_NUMBER);

      // A factory that is not made to be called is not a reason to refuse: with elements it never was called.
      HLAvariantRecord<HLAinteger32BE> text = text("ab");
      HLAvariantRecord<HLAinteger32BE> number = number(1.5);
      assertOctets(TEXT_AND_NUMBER, framed(factory.createHLAvariableArray(null, text, number)).toByteArray(), "no factory");
      assertOctets(TEXT_AND_NUMBER, framed(factory.createHLAvariableArray(index -> null, text, number)).toByteArray(),
         "a factory of nothing");
      assertOctets(TEXT_AND_NUMBER, framed(factory.createHLAvariableArray(index -> {
         throw new UnsupportedOperationException("this federate does not receive");
      }, text, number)).toByteArray(), "a factory that fails");
      DataElementFactory<DataElement> octets = index -> factory.createHLAoctet();
      assertOctets(TEXT_AND_NUMBER, framed(factory.createHLAvariableArray(octets, text, number)).toByteArray(),
         "a factory of something else");

      // Without elements it is the only one to ask, and its failure is not hidden behind a boundary.
      HLAvariableArray<HLAvariantRecord<HLAinteger32BE>> empty = factory.createHLAvariableArray(index -> {
         throw new UnsupportedOperationException("this federate does not receive");
      });
      assertThrows(UnsupportedOperationException.class, () -> framed(empty).toByteArray());
   }

   /** One element or the factory describes the datatype: every element is placed by it, whatever its order. */
   @Test
   void oneDescriptionServesEveryElement() {
      byte[] octets = TEXT_AND_NUMBER;
      assertOctets(octets, framed(factory.createHLAvariableArray(complete, textAlone("ab"), number(1.5))).toByteArray(),
         "the second element and the factory");
      assertOctets(octets, framed(factory.createHLAvariableArray(bare, textAlone("ab"), number(1.5))).toByteArray(),
         "the second element");
      assertOctets(octets, framed(factory.createHLAvariableArray(null, textAlone("ab"), number(1.5))).toByteArray(),
         "the second element, without a factory");
      HLAvariantRecord<HLAinteger32BE> numberAlone = bare().setVariant(key(NUMBER), factory.createHLAfloat64BE(1.5));
      numberAlone.setDiscriminant(key(NUMBER));
      assertOctets(octets, framed(factory.createHLAvariableArray(bare, textAlone("ab"), numberAlone)).toByteArray(),
         "both elements together");

      byte[] oneText = hex("07 00 00 00 00 00 00 00  00 00 00 01 00 00 00 00  00 00 00 01 00 00 00 00"
         + "  00 00 00 02 00 61 00 62  09");
      assertOctets(oneText, framed(factory.createHLAvariableArray(complete, textAlone("ab"))).toByteArray(), "the factory alone");
      byte[] twoNothings = hex("07 00 00 00 00 00 00 00  00 00 00 02 00 00 00 00  00 00 00 03 00 00 00 00  00 00 00 03  09");
      assertOctets(twoNothings, framed(factory.createHLAvariableArray(complete, nothingAlone(), nothingAlone())).toByteArray(),
         "discriminants without alternative, and the factory");

      // The same of an array of a fixed size, which has no count.
      byte[] fixed = hex("07 00 00 00 00 00 00 00  00 00 00 01 00 00 00 00  00 00 00 02 00 61 00 62"
         + "  00 00 00 02 00 00 00 00  3f f8 00 00 00 00 00 00  09");
      assertOctets(fixed, framed(factory.createHLAfixedArray(textAlone("ab"), number(1.5))).toByteArray(), "a fixed array");
      check(framed(factory.createHLAfixedArray(text("ab"), number(1.5))),
         () -> framed(factory.createHLAfixedArray(complete, 2)), 8, fixed);
   }

   /** What an element does not say is seen behind a field of the same octet boundary too. */
   @Test
   void aDescriptionServesTheVariantsInsideTheElements() throws DecoderException {
      HLAfixedRecord partial = record(factory.createHLAfloat64BE(1.5), textAlone("a"));
      HLAfixedRecord whole = record(factory.createHLAfloat64BE(1.5), text("a"));
      byte[] one = hex("3f f8 00 00 00 00 00 00  00 00 00 01 00 00 00 00  00 00 00 01 00 61");
      byte[] octets = Checks.join(one, hex("00 00"), one);
      assertOctets(octets, factory.createHLAfixedArray(whole, whole).toByteArray(), "described elements");
      assertOctets(octets, factory.createHLAfixedArray(partial, whole).toByteArray(), "the second describes");
      assertOctets(octets, factory.createHLAfixedArray(whole, partial).toByteArray(), "the first describes");
      assertOctets(Checks.join(hex("00 00 00 01 00 00 00 00"), one),
         factory.createHLAvariableArray(index -> record(factory.createHLAfloat64BE(), text("")), partial).toByteArray(),
         "the factory describes");

      // Decoding places them the same way.
      HLAfixedRecord into = record(factory.createHLAfloat64BE(), textAlone(""));
      factory.createHLAfixedArray(into, record(factory.createHLAfloat64BE(), text(""))).decode(octets);
      assertEquals("a", ((HLAunicodeString) ((HLAvariantRecord<?>) into.get(1)).getValue()).getValue());

      // In an array, in an alternative and in an extendable record.
      assertOctets(
         factory.createHLAfixedArray(numbers(), factory.createHLAvariableArray(complete, text("a"), text("b"))).toByteArray(),
         factory.createHLAfixedArray(numbers(), factory.createHLAvariableArray(bare, textAlone("a"), text("b"))).toByteArray(),
         "an array in an array");
      assertOctets(factory.createHLAfixedArray(chosen(text("a")), chosen(text("b"))).toByteArray(),
         factory.createHLAfixedArray(chosen(textAlone("a")), chosen(text("b"))).toByteArray(), "an alternative");
      byte[] extendables = factory.createHLAfixedArray(extended(text("a")), extended(text("b"))).toByteArray();
      HLAextendableVariantRecord<HLAoctet> partly = extended(textAlone("a"));
      assertOctets(extendables, factory.createHLAfixedArray(partly, extended(text("b"))).toByteArray(), "an extendable record");
      factory.createHLAfixedArray(partly, extended(text(""))).decode(extendables);
      assertEquals("a", ((HLAunicodeString) ((HLAvariantRecord<?>) partly.getValue()).getValue()).getValue());
      assertOctets(
         factory.createHLAfixedArray(factory.createHLAfixedArray(text("a"), text("b")), factory.createHLAfixedArray(number(1), number(2)))
            .toByteArray(),
         factory.createHLAfixedArray(factory.createHLAfixedArray(textAlone("a"), textAlone("b")),
            factory.createHLAfixedArray(number(1), number(2))).toByteArray(), "a fixed array in a fixed array");
   }

   /** What one element knows of an alternative is not lost to another that gives none for it. */
   @Test
   void anAlternativeGivenAsNoneDoesNotHideTheOneThatIsKnown() {
      HLAvariantRecord<HLAinteger32BE> numberAlone = bare().setVariant(key(NUMBER), factory.createHLAfloat64BE(1.5));
      numberAlone.setDiscriminant(key(NUMBER));
      HLAvariantRecord<HLAinteger32BE> other = bare().setVariant(key(NUMBER), null);
      other.setVariant(key(TEXT), factory.createHLAunicodeString("ab"));
      byte[] octets = factory.createHLAfixedArray(number(1.5), text("ab")).toByteArray();
      assertOctets(octets, factory.createHLAfixedArray(numberAlone, other).toByteArray(), "the number first");
   }

   /** The boundary of an extendable record is 8, also when an alternative it does not hold cannot be used. */
   @Test
   void anExtendableRecordIsPlacedTheSameWhateverItsAlternativesAre() {
      HLAextendableVariantRecord<HLAoctet> record = extended(text("a"));
      record.setVariant(factory.createHLAoctet((byte) 2), new Triplet(1, 16));
      DataElement first = factory.createHLAinteger64BE(1);
      byte[] octets = record(first, extended(text("a"))).toByteArray();
      assertOctets(octets, record(first, record).toByteArray(), "an alternative of boundary 16 that is not held");
   }

   private HLAvariantRecord<HLAoctet> chosen(DataElement alternative) {
      HLAvariantRecord<HLAoctet> record = factory.createHLAvariantRecord(factory.createHLAoctet((byte) 1));
      record.setVariant(factory.createHLAoctet((byte) 1), record(factory.createHLAfloat64BE(1.5), alternative));
      return record;
   }

   private HLAextendableVariantRecord<HLAoctet> extended(DataElement alternative) {
      HLAextendableVariantRecord<HLAoctet> record =
         factory.createHLAextendableVariantRecord(factory.createHLAoctet((byte) 1));
      record.setVariant(factory.createHLAoctet((byte) 1), alternative);
      return record;
   }

   /** Elements stay modifiable: what counts is what they say when the array is encoded or decoded. */
   @Test
   void anElementMayBeDescribedAfterItWasAdded() throws DecoderException {
      HLAvariantRecord<HLAinteger32BE> later = bare();
      HLAfixedRecord record = framed(factory.createHLAvariableArray(bare, later, number(1.5)));
      assertEquals("no variant is associated with the active discriminant", notEncoded(record));
      later.setVariant(key(TEXT), factory.createHLAunicodeString("ab"));
      assertOctets(TEXT_AND_NUMBER, record.toByteArray(), "once the element has its variant");
      record.decode(TEXT_AND_NUMBER);
      assertOctets(TEXT_AND_NUMBER, record.toByteArray(), "decoded into the same elements");
   }

   /** An array that had elements still knows their datatype. */
   @Test
   void anArrayThatWasEmptiedKeepsWhatItsElementsSaid() throws DecoderException {
      HLAvariableArray<HLAvariantRecord<HLAinteger32BE>> array = factory.createHLAvariableArray(bare, number(1.5));
      HLAfixedRecord record = framed(array);
      array.resize(0);
      assertOctets(NO_READING, record.toByteArray(), "after resize");
      record.decode(NO_READING);
      record.decode(NO_READING);
      assertEquals((byte) 9, ((HLAoctet) record.get(2)).getValue());

      HLAvariableArray<HLAfloat64BE> withoutFactory = factory.createHLAvariableArray(null, factory.createHLAfloat64BE(1));
      HLAfixedRecord second = framed(withoutFactory);
      second.decode(NO_READING);
      second.decode(NO_READING);
      assertEquals((byte) 9, ((HLAoctet) second.get(2)).getValue());
      assertOctets(NO_READING, second.toByteArray(), "an array without factory, emptied");

      // The element that described the others was dropped.
      HLAvariableArray<HLAvariantRecord<HLAinteger32BE>> shrunk =
         factory.createHLAvariableArray(bare, textAlone("ab"), number(1.5));
      byte[] before = shrunk.toByteArray();
      assertOctets(Arrays.copyOfRange(before, 4, 24), Arrays.copyOfRange(shrunk.resize(1).toByteArray(), 4, 24),
         "the first element after the second was dropped");
      assertOctets(NO_READING, framed(shrunk.resize(0)).toByteArray(), "once both were dropped, one after the other");

      // Elements that were not of one datatype say nothing.
      HLAvariantRecord<HLAinteger32BE> other = bare().setVariant(key(TEXT), factory.createHLAfloat64BE());
      HLAvariableArray<HLAvariantRecord<HLAinteger32BE>> repaired =
         factory.createHLAvariableArray(bare, textAlone("ab"), other);
      notEncoded(repaired);
      assertOctets(factory.createHLAvariableArray(null, textAlone("ab")).toByteArray(), repaired.resize(1).toByteArray(),
         "without the element that did not belong there");
      HLAvariableArray<HLAvariantRecord<HLAinteger32BE>> emptied =
         factory.createHLAvariableArray(complete, textAlone("ab"), other);
      assertOctets(NO_READING, framed(emptied.resize(0)).toByteArray(), "without any of them");
   }

   // --- Descriptions that are not of one datatype ------------------------------------------------------------

   @Test
   void elementsOfSeveralDatatypesAreRefused() {
      DataElement integer = factory.createHLAinteger32BE(1);
      DataElement number = factory.createHLAfloat64BE(1);
      assertEquals("element 1 of an HLAvariableArray is not of the datatype of the elements before it",
         notEncoded(factory.<DataElement>createHLAvariableArray(null, integer, number)));
      assertEquals("element 2 of an HLAfixedArray is not of the datatype of the elements before it",
         notEncoded(factory.<DataElement>createHLAfixedArray(number, number, integer)));
      assertEquals("element 1 of an HLAfixedArray is not of the datatype of the elements before it",
         refusal(factory.<DataElement>createHLAfixedArray(integer, number), new byte[16]));
      // Among the elements of an array, the message is of the inner one.
      DataElement mixed = factory.<DataElement>createHLAvariableArray(null, integer, number);
      DataElement plain = factory.<DataElement>createHLAvariableArray(null, integer);
      String inner = "element 1 of an HLAvariableArray is not of the datatype of the elements before it";
      assertEquals(inner, notEncoded(factory.<DataElement>createHLAfixedArray(mixed, plain)));
      assertEquals(inner, notEncoded(factory.<DataElement>createHLAfixedArray(plain, mixed)));

      // Variant records: another discriminant, another alternative of the same one, another record around them.
      String second = "element 1 of an HLAfixedArray is not of the datatype of the elements before it";
      HLAvariantRecord<HLAoctet> small = factory.createHLAvariantRecord(factory.createHLAoctet((byte) 1));
      small.setVariant(factory.createHLAoctet((byte) 1), factory.createHLAoctet());
      assertEquals(second, notEncoded(factory.<DataElement>createHLAfixedArray(textAlone(""), small)));
      assertEquals(second, notEncoded(factory.createHLAfixedArray(textAlone(""),
         bare().setVariant(key(TEXT), factory.createHLAfloat64BE()))));
      assertEquals(second, notEncoded(factory.createHLAfixedArray(record(text("")), record(text(""), integer))));
      assertEquals(second, notEncoded(factory.createHLAfixedArray(record(text(""), integer), record(text("")))));
      assertEquals(second, notEncoded(factory.createHLAfixedArray(record(text(""), new Triplet(1)),
         record(text(""), new Triplet(1, 8)))));

      // The boundary such an array gives to an element of another implementation is the largest.
      assertEquals(8, factory.<DataElement>createHLAvariableArray(null, integer, number).getOctetBoundary());
   }

   /** An enumerator with an alternative in one element and without in the other: the one that has it knows. */
   @Test
   void anAlternativeGivenAsNoneIsRefusedOnlyWhereItIsSelected() throws DecoderException {
      HLAvariantRecord<HLAinteger32BE> filled = textAlone("ab").setVariant(key(NUMBER), null).setVariant(key(NOTHING), null);
      HLAvariableArray<HLAvariantRecord<HLAinteger32BE>> array = factory.createHLAvariableArray(bare, filled, number(1.5));
      assertOctets(TEXT_AND_NUMBER, framed(array).toByteArray(), "the text does not know the number");
      framed(array).decode(TEXT_AND_NUMBER);

      String message = "the discriminant HLAinteger32BE(2) has no alternative in this HLAvariantRecord and has one in another "
         + "element of the array";
      // The octets of two numbers, of which the first element cannot take one.
      byte[] numbers = factory.createHLAvariableArray(complete, number(1), number(2)).toByteArray();
      assertEquals(message, refusal(array, numbers));
      assertEquals(message, notEncoded(array));
   }

   /** A factory may make another element for each index: as long as they can be of one datatype, it serves. */
   @Test
   void aFactoryMayDescribeOneVariantForEachIndex() throws DecoderException {
      DataElementFactory<HLAvariantRecord<HLAinteger32BE>> small = index -> index % 2 == 0 ? textAlone("")
         : bare().setVariant(key(4), factory.createHLAinteger32BE());
      byte[] octets = hex("00 00 00 02  00 00 00 01 00 00 00 01 00 61 00 00  00 00 00 04 00 00 00 05");
      HLAvariableArray<HLAvariantRecord<HLAinteger32BE>> array = factory.createHLAvariableArray(small);
      array.decode(octets);
      assertOctets(octets, array.toByteArray(), "a text and an integer");

      // The second element tells that the first was not where it was looked for.
      DataElementFactory<HLAvariantRecord<HLAinteger32BE>> uneven = index -> index % 2 == 0 ? textAlone("")
         : bare().setVariant(key(NUMBER), factory.createHLAfloat64BE());
      assertEquals("the DataElementFactory of an HLAvariableArray makes element 1 of another datatype than the elements before it",
         refusal(factory.createHLAvariableArray(uneven), hex("00 00 00 02  00 00 00 01 00 00 00 00  00 00 00 02 00 00 00 00")));
      String other = "the DataElementFactory of an HLAvariableArray makes element 1 of another datatype than the elements before it";
      assertEquals(other, refusal(factory.<DataElement>createHLAvariableArray(
         index -> index == 0 ? factory.createHLAinteger32BE() : factory.createHLAfloat64BE()), hex("00 00 00 02 00 00 00 01"
            + " 00 00 00 00 00 00 00 00 00 00 00 00")));
      // Behind a field of the largest boundary, and behind a discriminant that does not fill its own.
      assertEquals(other, refusal(factory.createHLAvariableArray(index -> record(factory.createHLAfloat64BE(), uneven.createElement(index))),
         Checks.join(hex("00 00 00 02 00 00 00 00"), new byte[8], hex("00 00 00 01 00 00 00 00 00 00 00 00"), new byte[40])));
      assertEquals(other, refusal(factory.createHLAvariableArray(index -> {
         HLAvariantRecord<Triplet> record = factory.createHLAvariantRecord(new Triplet(0));
         return record.setVariant(new Triplet(index), index == 0 ? factory.createHLAoctet() : factory.createHLAinteger32BE());
      }), hex("00 00 00 02 00 00 00 05 00 00 01 00 00 00 00 06")));
   }

   /** The factory first makes an element that says less than the next, which only counts where it was placed by it. */
   @Test
   void aFactoryMaySayMoreForALaterIndex() throws DecoderException {
      DataElementFactory<HLAunicodeString> strings = index -> factory.createHLAunicodeString();
      DataElementFactory<HLAvariableArray<HLAunicodeString>> arrays =
         index -> factory.createHLAvariableArray(index == 0 ? null : strings);
      byte[] octets = hex("00 00 00 02 00 00 00 00 00 00 00 02 00 00 00 01 00 61 00 00 00 00 00 01 00 62");
      HLAvariableArray<HLAvariableArray<HLAunicodeString>> array = factory.createHLAvariableArray(arrays);
      array.decode(octets);
      assertEquals("b", array.get(1).get(1).getValue());

      // An element of another implementation says its boundary, and the next one says the rest.
      HLAvariableArray<DataElement> mixed = factory.createHLAvariableArray(index -> index == 0 ? new Triplet(0, 8) : text(""));
      mixed.decode(hex("00 00 00 02 00 00 00 00  00 00 07 00 00 00 00 00  00 00 00 01 00 00 00 00  00 00 00 01 00 61"));
      assertEquals("a", ((HLAunicodeString) ((HLAvariantRecord<?>) mixed.get(1)).getValue()).getValue());
   }

   // --- What is taken at its word ----------------------------------------------------------------------------

   /**
    * Without a factory and without an element an array has the boundary of its count, as documented; an array
    * of such arrays knows better as soon as one of them has an element.
    */
   @Test
   void anArrayWithoutFactoryAndWithoutElementGivesWay() {
      assertOctets(hex("07 00 00 00 00 00 00 00 09"), framed(factory.<HLAoctet>createHLAvariableArray(null)).toByteArray(),
         "the documented boundary");
      assertOctets(factory.createHLAfixedArray(numbers(), numbers(1), numbers()).toByteArray(),
         factory.createHLAfixedArray(factory.<HLAfloat64BE>createHLAvariableArray(null), numbers(1),
            factory.<HLAfloat64BE>createHLAvariableArray(null)).toByteArray(), "arrays of numbers");
   }

   /** A record that only has enumerators without alternative says that there is none. */
   @Test
   void enumeratorsWithoutAlternativeAreADescription() {
      check(framed(nothingAlone()), () -> framed(nothingAlone()), 4, hex("07 00 00 00 00 00 00 03 09"));
      check(framed(factory.createHLAvariableArray(index -> nothingAlone(), nothingAlone(), nothingAlone())),
         () -> framed(factory.createHLAvariableArray(index -> nothingAlone())), 4,
         hex("07 00 00 00 00 00 00 02 00 00 00 03 00 00 00 03 09"));
   }

   /** It does not say so next to a record without variants, whose variants are those somebody left out. */
   @Test
   void enumeratorsWithoutAlternativeDoNotReplaceTheVariantsLeftOut() throws DecoderException {
      HLAvariableArray<HLAvariantRecord<HLAinteger32BE>> array =
         factory.createHLAvariableArray(bare, nothingAlone(), nothingAlone());
      assertSaysWhatToDo(notEncoded(array));
      assertSaysWhatToDo(refusal(array, hex("00 00 00 01 00 00 00 03")));
      assertSaysWhatToDo(notEncoded(framed(array)));
      HLAfixedArray<HLAvariableArray<HLAvariantRecord<HLAinteger32BE>>> arrays = factory.createHLAfixedArray(
         factory.createHLAvariableArray(null, nothingAlone()), factory.createHLAvariableArray(bare));
      assertSaysWhatToDo(notEncoded(arrays));

      // Nor next to such an element: it cannot be encoded, and tells before that the array has no known place.
      HLAfixedRecord record = framed(factory.createHLAvariableArray(null, nothingAlone(), bare()));
      assertSaysWhatToDo(refusal(record, NO_READING));

      array.addElement(number(1.5));
      assertOctets(factory.createHLAvariableArray(complete, reading(NOTHING, "", 0), reading(NOTHING, "", 0), number(1.5)).toByteArray(),
         array.toByteArray(), "once an element has an alternative");
   }

   /**
    * A record given one variant, where nothing says that there are others, is encoded as if there were none:
    * nothing in it tells the difference.
    */
   @Test
   void aRecordGivenSomeOfItsVariantsIsTakenAtItsWord() {
      check(framed(textAlone("a")), () -> framed(textAlone("")), 4, hex("07 00 00 00 00 00 00 01 00 00 00 01 00 61 09"));
   }

   // --- Any datatype, any description ------------------------------------------------------------------------

   /**
    * Values of datatypes drawn at random, encoded by a second encoder written from 4.14.10, which knows the
    * datatype. Every array here has at least one element or a factory that describes it, or none does: the
    * library then gives the same octets, and refuses only in the last case. What it decodes is the value.
    */
   @Test
   void theOctetsAreThoseOfTheDatatypeOrNone() {
      int[] outcome = new int[4];
      for (int seed = 1; seed <= DescribedValues.ROUNDS; seed++) {
         DescribedValues values = new DescribedValues(factory, seed);
         DescribedValues.Type type = values.type();
         Object value = values.value(type);
         byte[] expected = DescribedValues.octets(type, value);
         String what = "seed " + seed + ", " + type;

         // Everything described: the same octets, both ways, without exception.
         assertOctets(expected, values.element(type, value).toByteArray(), what);
         DataElement blank = values.blank(type);
         Checks.decoded(blank, expected);
         assertOctets(expected, blank.toByteArray(), what + ", decoded");

         // Some descriptions left out where others remain, or all of them.
         values.leaveOut();
         DataElement element = values.element(type, value);
         if (values.undescribed()) {
            try {
               assertOctets(expected, element.toByteArray(), what);
               outcome[0]++;
            } catch (EncoderException e) {
               outcome[1]++;
            }
         } else {
            assertOctets(expected, element.toByteArray(), what);
         }
         values.leaveOut();
         blank = values.blank(type);
         try {
            blank.decode(expected);
            assertOctets(expected, blank.toByteArray(), what + ", decoded without every description");
            outcome[2]++;
         } catch (DecoderException | EncoderException e) {
            assertTrue(values.undescribed(), () -> what + " was refused: " + e.getMessage());
            outcome[3]++;
         }
      }
      // Each path was walked often enough to mean something.
      for (int count : outcome) {
         assertTrue(count >= 25, Arrays.toString(outcome));
      }
   }
}
