package org.microrti.internal.encoding;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.microrti.internal.encoding.Checks.assertOctets;
import static org.microrti.internal.encoding.Checks.check;
import static org.microrti.internal.encoding.Checks.join;
import static org.microrti.internal.encoding.Checks.octets;
import static org.microrti.internal.encoding.Checks.refusal;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DataElementFactory;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderFactory;
import hla.rti1516_2025.encoding.HLAASCIIstring;
import hla.rti1516_2025.encoding.HLAfixedArray;
import hla.rti1516_2025.encoding.HLAextendableVariantRecord;
import hla.rti1516_2025.encoding.HLAfixedRecord;
import hla.rti1516_2025.encoding.HLAfloat64BE;
import hla.rti1516_2025.encoding.HLAinteger16BE;
import hla.rti1516_2025.encoding.HLAinteger32BE;
import hla.rti1516_2025.encoding.HLAinteger64BE;
import hla.rti1516_2025.encoding.HLAoctet;
import hla.rti1516_2025.encoding.HLAopaqueData;
import hla.rti1516_2025.encoding.HLAunicodeString;
import hla.rti1516_2025.encoding.HLAvariableArray;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.Test;

/** HLAopaqueData, HLAfixedArray (IEEE 1516.2-2025, 4.14.10.4) and HLAvariableArray (4.14.10.5). */
class OpaqueDataAndArraysTest {
   private static final byte[] ONE_FLOAT64 = octets(0x3f, 0xf0, 0, 0, 0, 0, 0, 0);

   private final EncoderFactory factory = new Encoders();

   private final DataElementFactory<HLAoctet> octetFactory = index -> factory.createHLAoctet();
   private final DataElementFactory<HLAinteger32BE> integer32Factory = index -> factory.createHLAinteger32BE();
   private final DataElementFactory<HLAinteger64BE> integer64Factory = index -> factory.createHLAinteger64BE();
   private final DataElementFactory<HLAfloat64BE> float64Factory = index -> factory.createHLAfloat64BE();
   private final DataElementFactory<HLAfixedRecord> recordFactory = index -> record(0, 0);

   /** A record of an HLAinteger32BE and an HLAoctet: five octets, octet boundary 4. */
   private HLAfixedRecord record(int number, int octet) {
      HLAfixedRecord record = factory.createHLAfixedRecord();
      record.add(factory.createHLAinteger32BE(number));
      record.add(factory.createHLAoctet((byte) octet));
      return record;
   }

   private HLAvariableArray<HLAoctet> octetArray(int... values) {
      HLAvariableArray<HLAoctet> array = factory.createHLAvariableArray(octetFactory);
      for (int value : values) {
         array.addElement(factory.createHLAoctet((byte) value));
      }
      return array;
   }

   // --- HLAopaqueData -------------------------------------------------------------------------------------

   @Test
   void opaqueData() throws DecoderException {
      check(factory.createHLAopaqueData(), () -> factory.createHLAopaqueData(octets(9)), 4, octets(0, 0, 0, 0));
      check(factory.createHLAopaqueData(new byte[0]), () -> factory.createHLAopaqueData(octets(9)), 4, octets(0, 0, 0, 0));
      check(factory.createHLAopaqueData(octets(1, 2, 3)), factory::createHLAopaqueData, 4, octets(0, 0, 0, 3, 1, 2, 3));
      check(factory.createHLAopaqueData(octets(0xff, 0xff, 0xff, 0xff, 0xff)), factory::createHLAopaqueData, 4,
         octets(0, 0, 0, 5, 0xff, 0xff, 0xff, 0xff, 0xff));
      byte[] large = new byte[70_000];
      for (int i = 0; i < large.length; i++) {
         large[i] = (byte) (i * 31);
      }
      HLAopaqueData copy = factory.createHLAopaqueData().decode(factory.createHLAopaqueData(large).toByteArray());
      assertArrayEquals(large, copy.getValue());
      assertEquals(4 + 70_000, copy.getEncodedLength());
      assertOctets(octets(0, 1, 0x11, 0x70), java.util.Arrays.copyOf(copy.toByteArray(), 4), "the count of 70 000 octets");

      HLAopaqueData data = factory.createHLAopaqueData(octets(7, 8, 9));
      assertEquals(3, data.size());
      assertEquals((byte) 7, data.get(0));
      assertEquals((byte) 9, data.get(2));
      assertThrows(IndexOutOfBoundsException.class, () -> data.get(3));
      assertThrows(IndexOutOfBoundsException.class, () -> data.get(-1));
      List<Byte> seen = new ArrayList<>();
      for (byte octet : data) {
         seen.add(octet);
      }
      assertEquals(List.of((byte) 7, (byte) 8, (byte) 9), seen);
      Iterator<Byte> iterator = factory.createHLAopaqueData().iterator();
      assertFalse(iterator.hasNext());
      assertThrows(NoSuchElementException.class, iterator::next);

      assertSame(data, data.setValue(octets(1)));
      assertArrayEquals(octets(1), data.getValue());
      assertArrayEquals(octets(0xaa, 0xbb), data.decode(octets(0, 0, 0, 2, 0xaa, 0xbb)).getValue());
      assertEquals(2, data.size());
      assertEquals(0, data.decode(octets(0, 0, 0, 0)).size());
      assertEquals("HLAopaqueData(0 octets)", data.toString());
   }

   /** The element keeps its own copy of the octets: neither the array given nor the array returned is it. */
   @Test
   void opaqueDataKeepsItsOwnOctets() {
      byte[] given = octets(1, 2, 3);
      HLAopaqueData data = factory.createHLAopaqueData(given);
      given[0] = 9;
      assertArrayEquals(octets(1, 2, 3), data.getValue());

      byte[] returned = data.getValue();
      returned[1] = 9;
      assertArrayEquals(octets(1, 2, 3), data.getValue());
      assertNotSame(data.getValue(), data.getValue());

      byte[] set = octets(4, 5);
      data.setValue(set);
      set[0] = 9;
      assertOctets(octets(0, 0, 0, 2, 4, 5), data.toByteArray(), "the value after its source changed");

      assertThrows(NullPointerException.class, () -> factory.createHLAopaqueData(null));
      assertThrows(NullPointerException.class, () -> data.setValue(null));
      assertArrayEquals(octets(4, 5), data.getValue());
   }

   @Test
   void opaqueDataRefusesCountsThatCannotBeHonest() {
      HLAopaqueData data = factory.createHLAopaqueData(octets(1));
      assertEquals("element count 2147483647 exceeds the 8 remaining octet(s)",
         refusal(data, octets(0x7f, 0xff, 0xff, 0xff, 0, 0, 0, 0, 0, 0, 0, 0)));
      assertEquals("element count 3 exceeds the 2 remaining octet(s)", refusal(data, octets(0, 0, 0, 3, 1, 2)));
      assertEquals("invalid element count -2147483648", refusal(data, octets(0x80, 0, 0, 0)));
      assertEquals("invalid element count -1", refusal(data, octets(0xff, 0xff, 0xff, 0xff, 1, 2)));
      assertArrayEquals(octets(1), data.getValue());
   }

   // --- HLAfixedArray -------------------------------------------------------------------------------------

   @Test
   void fixedArraysOfBasicElements() {
      check(
         factory.createHLAfixedArray(factory.createHLAinteger16BE((short) 1), factory.createHLAinteger16BE((short) 2),
            factory.createHLAinteger16BE((short) 3)),
         () -> factory.createHLAfixedArray(index -> factory.createHLAinteger16BE(), 3), 2, octets(0, 1, 0, 2, 0, 3));
      check(factory.createHLAfixedArray(factory.createHLAoctet((byte) 0xaa), factory.createHLAoctet((byte) 0xbb)),
         () -> factory.createHLAfixedArray(octetFactory, 2), 1, octets(0xaa, 0xbb));
      check(factory.createHLAfixedArray(factory.createHLAfloat64BE(1.0), factory.createHLAfloat64BE(1.0)),
         () -> factory.createHLAfixedArray(float64Factory, 2), 8, join(ONE_FLOAT64, ONE_FLOAT64));
      check(factory.createHLAfixedArray(factory.createHLAinteger32BE(7)), () -> factory.createHLAfixedArray(integer32Factory, 1),
         4, octets(0, 0, 0, 7));
   }

   /** The factory is asked for one element per index, in order. */
   @Test
   void aFixedArrayAsksItsFactoryForEachIndex() {
      List<Integer> asked = new ArrayList<>();
      HLAfixedArray<HLAinteger32BE> array = factory.createHLAfixedArray(index -> {
         asked.add(index);
         return factory.createHLAinteger32BE(index * 10);
      }, 3);
      assertEquals(List.of(0, 1, 2), asked);
      assertEquals(3, array.size());
      assertEquals(20, array.get(2).getValue());
      assertOctets(octets(0, 0, 0, 0, 0, 0, 0, 10, 0, 0, 0, 20), array.toByteArray(), "three numbers");
   }

   /**
    * The example of 4.14.10.4: two records of an HLAinteger32BE and an HLAoctet. Each takes five octets and
    * has an octet boundary of 4, so three octets of padding follow the first and nothing follows the last.
    */
   @Test
   void aFixedArrayPadsBetweenItsElementsAndNotAfterTheLast() {
      check(factory.createHLAfixedArray(record(5, 0xaa), record(6, 0xbb)), () -> factory.createHLAfixedArray(recordFactory, 2),
         4, octets(0, 0, 0, 5, 0xaa, 0, 0, 0, 0, 0, 0, 6, 0xbb));
      check(factory.createHLAfixedArray(record(5, 0xaa)), () -> factory.createHLAfixedArray(recordFactory, 1), 4,
         octets(0, 0, 0, 5, 0xaa));
   }

   /**
    * A fixed array without elements has no octets. Its octet boundary is the one of its element datatype,
    * which a factory tells and an empty list of elements cannot.
    */
   @Test
   void fixedArraysWithoutElements() {
      check(factory.createHLAfixedArray(octetFactory, 0), () -> factory.createHLAfixedArray(octetFactory, 0), 1, octets());
      check(factory.createHLAfixedArray(float64Factory, 0), () -> factory.createHLAfixedArray(float64Factory, 0), 8, octets());
      check(factory.<HLAfloat64BE>createHLAfixedArray(), () -> factory.<HLAfloat64BE>createHLAfixedArray(), 1, octets());
      assertEquals(0, factory.createHLAfixedArray(float64Factory, 0).size());
      assertFalse(factory.createHLAfixedArray(float64Factory, 0).iterator().hasNext());
   }

   @Test
   void fixedArrayAccessAndDecodingInPlace() throws DecoderException {
      HLAinteger16BE first = factory.createHLAinteger16BE((short) 1);
      HLAinteger16BE second = factory.createHLAinteger16BE((short) 2);
      HLAfixedArray<HLAinteger16BE> array = factory.createHLAfixedArray(first, second);
      assertEquals(2, array.size());
      assertSame(first, array.get(0));
      assertSame(second, array.get(1));
      assertThrows(IndexOutOfBoundsException.class, () -> array.get(2));
      assertThrows(IndexOutOfBoundsException.class, () -> array.get(-1));

      List<HLAinteger16BE> seen = new ArrayList<>();
      array.forEach(seen::add);
      assertEquals(List.of(first, second), seen);
      Iterator<HLAinteger16BE> iterator = array.iterator();
      iterator.next();
      assertThrows(UnsupportedOperationException.class, iterator::remove);

      // An element changed through the array changes the encoding.
      array.get(1).setValue((short) 0x0102);
      assertOctets(octets(0, 1, 1, 2), array.toByteArray(), "after a change of the second element");

      // Decoding writes into the elements the array has.
      assertSame(array, array.decode(octets(0, 7, 0xff, 0xfe)));
      assertSame(first, array.get(0));
      assertEquals((short) 7, first.getValue());
      assertEquals((short) -2, second.getValue());
   }

   @Test
   void fixedArraysRefuseWhatIsNoArray() {
      assertThrows(IllegalArgumentException.class, () -> factory.createHLAfixedArray(octetFactory, -1));
      assertThrows(NullPointerException.class, () -> factory.createHLAfixedArray((DataElementFactory<HLAoctet>) null, 2));
      assertThrows(NullPointerException.class, () -> factory.createHLAfixedArray(index -> (HLAoctet) null, 2));
      assertThrows(NullPointerException.class, () -> factory.createHLAfixedArray(factory.createHLAoctet(), null));
      assertThrows(NullPointerException.class, () -> factory.createHLAfixedArray((HLAoctet[]) null));
   }

   // --- HLAvariableArray ----------------------------------------------------------------------------------

   /**
    * 4.14.10.5: the count, padding to the boundary of the first element, then the elements. With elements
    * of eight octets the array has an octet boundary of 8 and four octets of padding follow the count.
    */
   @Test
   void aVariableArrayPadsAfterItsCount() {
      HLAvariableArray<HLAinteger64BE> numbers =
         factory.createHLAvariableArray(integer64Factory, factory.createHLAinteger64BE(1), factory.createHLAinteger64BE(2));
      check(numbers, () -> factory.createHLAvariableArray(integer64Factory), 8,
         octets(0, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 2));

      // The example of the clause: one HLAfloat64BE, sixteen octets.
      check(factory.createHLAvariableArray(float64Factory, factory.createHLAfloat64BE(1.0)),
         () -> factory.createHLAvariableArray(float64Factory), 8, join(octets(0, 0, 0, 1, 0, 0, 0, 0), ONE_FLOAT64));

      // Elements of one, two and four octets: no padding after the count, octet boundary 4.
      check(octetArray(1, 2, 3), () -> factory.createHLAvariableArray(octetFactory), 4, octets(0, 0, 0, 3, 1, 2, 3));
      check(
         factory.createHLAvariableArray(index -> factory.createHLAinteger16BE(), factory.createHLAinteger16BE((short) 1),
            factory.createHLAinteger16BE((short) 2)),
         () -> factory.createHLAvariableArray(index -> factory.createHLAinteger16BE()), 4, octets(0, 0, 0, 2, 0, 1, 0, 2));
      check(factory.createHLAvariableArray(integer32Factory, factory.createHLAinteger32BE(-1)),
         () -> factory.createHLAvariableArray(integer32Factory), 4, octets(0, 0, 0, 1, 0xff, 0xff, 0xff, 0xff));
   }

   /** Between elements the padding is the one of a fixed array, and nothing follows the last element. */
   @Test
   void aVariableArrayPadsBetweenItsElementsAndNotAfterTheLast() {
      check(factory.createHLAvariableArray(recordFactory, record(5, 0xaa), record(6, 0xbb)),
         () -> factory.createHLAvariableArray(recordFactory), 4,
         octets(0, 0, 0, 2, 0, 0, 0, 5, 0xaa, 0, 0, 0, 0, 0, 0, 6, 0xbb));
   }

   /** Each inner array starts at a multiple of 4, its own octet boundary. */
   @Test
   void variableArraysOfVariableArrays() {
      DataElementFactory<HLAvariableArray<HLAoctet>> innerFactory = index -> factory.createHLAvariableArray(octetFactory);
      check(factory.createHLAvariableArray(innerFactory, octetArray(1), octetArray(2, 3)),
         () -> factory.createHLAvariableArray(innerFactory), 4,
         octets(0, 0, 0, 2, 0, 0, 0, 1, 1, 0, 0, 0, 0, 0, 0, 2, 2, 3));

      DataElementFactory<HLAunicodeString> stringFactory = index -> factory.createHLAunicodeString();
      check(factory.createHLAvariableArray(stringFactory, factory.createHLAunicodeString("a"), factory.createHLAunicodeString("bc")),
         () -> factory.createHLAvariableArray(stringFactory), 4,
         octets(0, 0, 0, 2, 0, 0, 0, 1, 0, 0x61, 0, 0, 0, 0, 0, 2, 0, 0x62, 0, 0x63));

      DataElementFactory<HLAASCIIstring> asciiFactory = index -> factory.createHLAASCIIstring();
      check(factory.createHLAvariableArray(asciiFactory, factory.createHLAASCIIstring("abc"), factory.createHLAASCIIstring(""),
            factory.createHLAASCIIstring("d")),
         () -> factory.createHLAvariableArray(asciiFactory), 4,
         octets(0, 0, 0, 3, 0, 0, 0, 3, 'a', 'b', 'c', 0, 0, 0, 0, 0, 0, 0, 0, 1, 'd'));

      // An array of arrays of eight-octet elements: every count is followed by padding.
      DataElementFactory<HLAvariableArray<HLAinteger64BE>> wideFactory = index -> factory.createHLAvariableArray(integer64Factory);
      HLAvariableArray<HLAvariableArray<HLAinteger64BE>> wide = factory.createHLAvariableArray(wideFactory,
         factory.createHLAvariableArray(integer64Factory, factory.createHLAinteger64BE(9)),
         factory.createHLAvariableArray(integer64Factory));
      check(wide, () -> factory.createHLAvariableArray(wideFactory), 8,
         octets(0, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 9, 0, 0, 0, 0));
   }

   /**
    * An array without elements is its count alone: the padding of 4.14.10.5 is there for a first element.
    * Its octet boundary still is the one of its datatype, which the factory tells.
    */
   @Test
   void variableArraysWithoutElements() {
      check(factory.createHLAvariableArray(integer64Factory),
         () -> factory.createHLAvariableArray(integer64Factory, factory.createHLAinteger64BE(4)), 8, octets(0, 0, 0, 0));
      check(factory.createHLAvariableArray(octetFactory), () -> octetArray(1, 2), 4, octets(0, 0, 0, 0));
      // Without a factory and without an element nothing tells the element datatype.
      check(factory.<HLAinteger64BE>createHLAvariableArray(null), () -> factory.<HLAinteger64BE>createHLAvariableArray(null), 4,
         octets(0, 0, 0, 0));
   }

   /** The factory is asked once for the boundary of an array without elements, whatever is done with it. */
   @Test
   void theBoundaryOfAnEmptyArrayAsksTheFactoryOnce() {
      List<Integer> asked = new ArrayList<>();
      HLAvariableArray<HLAfloat64BE> array = factory.createHLAvariableArray(index -> {
         asked.add(index);
         return factory.createHLAfloat64BE();
      });
      assertEquals(List.of(), asked);
      assertEquals(8, array.getOctetBoundary());
      assertEquals(8, array.getOctetBoundary());
      assertOctets(octets(0, 0, 0, 0), array.toByteArray(), "an empty array");
      assertEquals(List.of(0), asked);
   }

   @Test
   void variableArrayAccess() {
      HLAvariableArray<HLAinteger32BE> array = factory.createHLAvariableArray(integer32Factory);
      assertEquals(0, array.size());
      assertFalse(array.iterator().hasNext());
      HLAinteger32BE first = factory.createHLAinteger32BE(1);
      HLAinteger32BE second = factory.createHLAinteger32BE(2);
      assertSame(array, array.addElement(first));
      assertSame(array, array.addElement(second));
      assertEquals(2, array.size());
      assertSame(first, array.get(0));
      assertSame(second, array.get(1));
      assertThrows(IndexOutOfBoundsException.class, () -> array.get(2));
      assertThrows(IndexOutOfBoundsException.class, () -> array.get(-1));
      assertThrows(NullPointerException.class, () -> array.addElement(null));
      assertThrows(NullPointerException.class, () -> factory.createHLAvariableArray(integer32Factory, first, null));
      assertEquals(2, array.size());

      List<HLAinteger32BE> seen = new ArrayList<>();
      array.forEach(seen::add);
      assertEquals(List.of(first, second), seen);
      Iterator<HLAinteger32BE> iterator = array.iterator();
      iterator.next();
      assertThrows(UnsupportedOperationException.class, iterator::remove);
      assertEquals(2, array.size());

      second.setValue(3);
      assertOctets(octets(0, 0, 0, 2, 0, 0, 0, 1, 0, 0, 0, 3), array.toByteArray(), "after a change of the second element");
   }

   @Test
   void resizeKeepsTheFirstElementsAndAsksTheFactoryForTheOthers() {
      List<Integer> asked = new ArrayList<>();
      DataElementFactory<HLAinteger32BE> counting = index -> {
         asked.add(index);
         return factory.createHLAinteger32BE(100 + index);
      };
      HLAinteger32BE first = factory.createHLAinteger32BE(1);
      HLAvariableArray<HLAinteger32BE> array = factory.createHLAvariableArray(counting, first);

      assertSame(array, array.resize(3));
      assertEquals(List.of(1, 2), asked);
      assertSame(first, array.get(0));
      assertOctets(octets(0, 0, 0, 3, 0, 0, 0, 1, 0, 0, 0, 101, 0, 0, 0, 102), array.toByteArray(), "grown to three");

      array.resize(1);
      assertEquals(1, array.size());
      assertSame(first, array.get(0));
      array.resize(1);
      assertEquals(List.of(1, 2), asked);
      array.resize(0);
      assertOctets(octets(0, 0, 0, 0), array.toByteArray(), "shrunk to nothing");

      assertThrows(IllegalArgumentException.class, () -> array.resize(-1));
      HLAvariableArray<HLAinteger32BE> withoutFactory = factory.createHLAvariableArray(null, factory.createHLAinteger32BE(1));
      withoutFactory.resize(1);
      withoutFactory.resize(0);
      assertThrows(IllegalStateException.class, () -> withoutFactory.resize(1));
      assertThrows(NullPointerException.class, () -> factory.createHLAvariableArray(index -> (HLAoctet) null).resize(1));
   }

   /** Decoding writes into the elements the array has, asks the factory for the others, drops the rest. */
   @Test
   void decodingKeepsTheElementsTheArrayHas() throws DecoderException {
      List<Integer> asked = new ArrayList<>();
      DataElementFactory<HLAinteger32BE> counting = index -> {
         asked.add(index);
         return factory.createHLAinteger32BE();
      };
      HLAinteger32BE first = factory.createHLAinteger32BE(1);
      HLAinteger32BE second = factory.createHLAinteger32BE(2);
      HLAvariableArray<HLAinteger32BE> array = factory.createHLAvariableArray(counting, first, second);

      assertSame(array, array.decode(octets(0, 0, 0, 3, 0, 0, 0, 7, 0, 0, 0, 8, 0, 0, 0, 9)));
      assertEquals(List.of(2), asked);
      assertEquals(3, array.size());
      assertSame(first, array.get(0));
      assertSame(second, array.get(1));
      assertEquals(7, first.getValue());
      assertEquals(8, second.getValue());
      assertEquals(9, array.get(2).getValue());

      array.decode(octets(0, 0, 0, 1, 0, 0, 0, 5));
      assertEquals(1, array.size());
      assertSame(first, array.get(0));
      assertEquals(5, first.getValue());

      array.decode(octets(0, 0, 0, 0));
      assertEquals(0, array.size());
      assertEquals(List.of(2), asked);
   }

   @Test
   void anArrayWithoutFactoryDecodesOnlyIntoItsElements() throws DecoderException {
      HLAvariableArray<HLAinteger32BE> array =
         factory.createHLAvariableArray(null, factory.createHLAinteger32BE(1), factory.createHLAinteger32BE(2));
      array.decode(octets(0, 0, 0, 2, 0, 0, 0, 7, 0, 0, 0, 8));
      assertEquals(8, array.get(1).getValue());
      array.decode(octets(0, 0, 0, 1, 0, 0, 0, 9));
      assertEquals(1, array.size());
      assertEquals(
         "an HLAvariableArray without a DataElementFactory cannot decode 2 elements into the 1 it has",
         refusal(array, octets(0, 0, 0, 2, 0, 0, 0, 7, 0, 0, 0, 8)));
   }

   /** The refusal of a count that neither the octets left nor the elements without octets explain. */
   private static String tooManyElements(int count, int remaining) {
      return "element count " + count + " exceeds the " + remaining
         + " remaining octet(s), and one value has at most 65536 elements without octets";
   }

   @Test
   void variableArraysRefuseCountsThatCannotBeHonest() {
      byte[] huge = octets(0x7f, 0xff, 0xff, 0xff, 0, 0, 0, 0, 0, 0, 0, 0);
      assertEquals(tooManyElements(2147483647, 8),
         refusal(factory.createHLAvariableArray(integer64Factory), huge));
      assertEquals(tooManyElements(2147483647, 8),
         refusal(factory.createHLAvariableArray(octetFactory), huge));

      byte[] negative = octets(0xff, 0xff, 0xff, 0xff, 0, 0, 0, 0);
      assertEquals("invalid element count -1", refusal(factory.createHLAvariableArray(octetFactory), negative));
      assertEquals("invalid element count -1", refusal(factory.createHLAvariableArray(integer64Factory), negative));

      // A count that fits the octets but not the elements.
      assertEquals("truncated input: 8 octet(s) needed at offset 16, 0 remaining",
         refusal(factory.createHLAvariableArray(integer64Factory), octets(0, 0, 0, 3, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1)));

      // A count above the octets, within what elements without octets could add: these elements take some.
      assertEquals("element count 3 exceeds the 2 remaining octet(s)",
         refusal(factory.createHLAvariableArray(octetFactory), octets(0, 0, 0, 3, 1, 2)));

      // A hostile count nested inside an honest one.
      DataElementFactory<HLAvariableArray<HLAoctet>> innerFactory = index -> factory.createHLAvariableArray(octetFactory);
      byte[] nested = join(octets(0, 0, 0, 2, 0, 0, 0, 1, 0xaa, 0, 0, 0), octets(0x7f, 0xff, 0xff, 0xf0, 1, 2, 3));
      assertEquals(tooManyElements(2147483632, 3),
         refusal(factory.createHLAvariableArray(innerFactory), nested));
   }

   /**
    * Elements without octets decode on the count alone (4.14.10.5), and do not make a huge count acceptable:
    * one value has at most 65 536 of them, the limit of the Rust crates.
    */
   @Test
   void elementsWithoutOctetsDoNotMakeAHugeCountAcceptable() throws DecoderException {
      List<Integer> asked = new ArrayList<>();
      DataElementFactory<HLAfixedRecord> emptyRecords = index -> {
         asked.add(index);
         return factory.createHLAfixedRecord();
      };
      HLAvariableArray<HLAfixedRecord> array = factory.createHLAvariableArray(emptyRecords);
      assertEquals(tooManyElements(2147483647, 8),
         refusal(array, octets(0x7f, 0xff, 0xff, 0xff, 0, 0, 0, 0, 0, 0, 0, 0)));
      assertEquals(tooManyElements(65537, 0), refusal(array, octets(0, 1, 0, 1)));
      assertEquals(0, array.size());
      assertTrue(asked.size() <= 1, "nothing but the boundary was asked: " + asked);

      // Three empty records, whatever follows them: something else, too little or nothing.
      for (byte[] input : List.of(octets(0, 0, 0, 3, 1, 2, 3), octets(0, 0, 0, 3, 1, 2), octets(0, 0, 0, 3))) {
         array = factory.createHLAvariableArray(emptyRecords);
         array.decode(input);
         assertEquals(3, array.size());
         assertOctets(octets(0, 0, 0, 3), array.toByteArray(), "three records without fields");
      }

      // The most there may be; one more is refused before or after the count, whatever follows it.
      array.decode(octets(0, 1, 0, 0));
      assertEquals(65_536, array.size());
      array.decode(octets(0, 1, 0, 0));
      assertEquals(65_536, array.size(), "each decoding has its own elements");
      assertEquals("more than 65536 elements without octets in one value",
         refusal(factory.createHLAvariableArray(emptyRecords), octets(0, 1, 0, 1, 9)));
   }

   /** An element that is not of this library, around one that is. */
   private static final class Foreign implements DataElement {
      private final DataElement inner;

      Foreign(DataElement inner) {
         this.inner = inner;
      }

      @Override
      public int getOctetBoundary() {
         return inner.getOctetBoundary();
      }

      @Override
      public void encode(ByteWrapper wrapper) {
         inner.encode(wrapper);
      }

      @Override
      public ByteWrapper encode() {
         return inner.encode();
      }

      @Override
      public int getEncodedLength() {
         return inner.getEncodedLength();
      }

      @Override
      public byte[] toByteArray() {
         return inner.toByteArray();
      }

      @Override
      public DataElement decode(ByteWrapper wrapper) throws DecoderException {
         inner.decode(wrapper);
         return this;
      }

      @Override
      public DataElement decode(byte[] bytes) throws DecoderException {
         inner.decode(bytes);
         return this;
      }
   }

   /** The elements without octets of all the arrays of a value count together, wherever they are. */
   @Test
   void theElementsWithoutOctetsOfOneValueCountTogether() throws DecoderException {
      String tooMany = "more than 65536 elements without octets in one value";
      DataElementFactory<HLAfixedRecord> emptyRecords = index -> factory.createHLAfixedRecord();
      DataElementFactory<HLAvariableArray<HLAfixedRecord>> arrays = index -> factory.createHLAvariableArray(emptyRecords);
      byte[] half = octets(0, 0, 0x80, 0);
      byte[] halfAndOne = octets(0, 0, 0x80, 1);

      // Nested variable arrays: the inner ones take octets, their elements do not.
      HLAvariableArray<HLAvariableArray<HLAfixedRecord>> nested = factory.createHLAvariableArray(arrays);
      nested.decode(join(octets(0, 0, 0, 2), half, half));
      assertEquals(0x8000, nested.get(1).size());
      assertEquals(tooManyElements(32769, 0),
         refusal(factory.createHLAvariableArray(arrays), join(octets(0, 0, 0, 2), half, halfAndOne)));

      // The fields of a record.
      HLAfixedRecord record = factory.createHLAfixedRecord();
      record.add(factory.createHLAvariableArray(emptyRecords));
      record.add(factory.createHLAvariableArray(emptyRecords));
      record.decode(join(half, half));
      assertEquals(tooManyElements(32769, 0), refusal(record, join(half, halfAndOne)));

      // A fixed array: its elements, and itself as an element.
      DataElementFactory<HLAfixedArray<HLAfixedRecord>> triples = index -> factory.createHLAfixedArray(emptyRecords, 3);
      factory.createHLAvariableArray(triples).decode(octets(0, 0, 0x40, 0));
      assertEquals(tooMany, refusal(factory.createHLAvariableArray(triples), octets(0, 0, 0x40, 1)));

      // The alternative of an extendable variant record, decoded within its announced length.
      HLAfixedRecord withAlternative = factory.createHLAfixedRecord();
      HLAextendableVariantRecord<HLAoctet> extendable =
         factory.createHLAextendableVariantRecord(factory.createHLAoctet((byte) 1));
      extendable.setVariant(factory.createHLAoctet((byte) 1), factory.createHLAvariableArray(emptyRecords));
      withAlternative.add(extendable);
      withAlternative.add(factory.createHLAvariableArray(emptyRecords));
      byte[] alternative = octets(1, 0, 0, 0, 0, 0, 0, 4, 0, 0, 0x80, 0);
      withAlternative.decode(join(alternative, half));
      assertEquals(tooManyElements(32769, 0),
         refusal(withAlternative, join(alternative, halfAndOne)));

      // Inside an element of another implementation, which decodes an array of this one.
      DataElementFactory<DataElement> foreign = index -> new Foreign(factory.createHLAvariableArray(emptyRecords));
      factory.createHLAvariableArray(foreign).decode(join(octets(0, 0, 0, 2), half, half));
      assertEquals(tooManyElements(32769, 0),
         refusal(factory.createHLAvariableArray(foreign), join(octets(0, 0, 0, 2), half, halfAndOne)));

      // A refused value leaves nothing behind for the next one.
      withAlternative.decode(join(alternative, half));
   }

   /** Elements are made one at a time while decoding: a count cannot make the array create ahead. */
   @Test
   void aCountDoesNotMakeTheArrayCreateAhead() {
      List<Integer> asked = new ArrayList<>();
      DataElementFactory<HLAinteger32BE> counting = index -> {
         asked.add(index);
         return factory.createHLAinteger32BE();
      };
      HLAvariableArray<HLAinteger32BE> array = factory.createHLAvariableArray(counting);
      // Eight elements announced, eight octets present: the third element is missing.
      assertEquals("truncated input: 4 octet(s) needed at offset 12, 0 remaining",
         refusal(array, octets(0, 0, 0, 8, 0, 0, 0, 1, 0, 0, 0, 2)));
      assertEquals(List.of(0, 0, 1, 2), asked, "one probe for the boundary, then the elements up to the missing one");
   }

   @Test
   void arraysDescribeThemselves() {
      assertEquals("HLAfixedArray[HLAoctet(1), HLAoctet(2)]",
         factory.createHLAfixedArray(factory.createHLAoctet((byte) 1), factory.createHLAoctet((byte) 2)).toString());
      assertEquals("HLAvariableArray[HLAoctet(1)]", octetArray(1).toString());
   }
}
