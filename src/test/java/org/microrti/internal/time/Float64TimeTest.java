package org.microrti.internal.time;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.microrti.internal.time.TestSupport.bytes;
import static org.microrti.internal.time.TestSupport.deserialize;
import static org.microrti.internal.time.TestSupport.foreign;
import static org.microrti.internal.time.TestSupport.hex;
import static org.microrti.internal.time.TestSupport.serialize;

import hla.rti1516_2025.exceptions.CouldNotDecode;
import hla.rti1516_2025.exceptions.CouldNotEncode;
import hla.rti1516_2025.exceptions.IllegalTimeArithmetic;
import hla.rti1516_2025.exceptions.InvalidLogicalTime;
import hla.rti1516_2025.exceptions.InvalidLogicalTimeInterval;
import hla.rti1516_2025.time.HLAfloat64Interval;
import hla.rti1516_2025.time.HLAfloat64Time;
import hla.rti1516_2025.time.HLAfloat64TimeFactory;
import java.io.InvalidObjectException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/** {@code HLAfloat64Time}: the time, the interval and the factory (12.4.2, Table 21, 12.11.6.24). */
class Float64TimeTest {
   private static final double MAX = Double.MAX_VALUE;
   private static final double INFINITY = Double.POSITIVE_INFINITY;
   /** NaN in several encodings: quiet, signalling, negative, all bits set, the largest positive pattern. */
   private static final String[] NANS =
         {"7ff8000000000000", "7ff0000000000001", "fff8000000000000", "ffffffffffffffff", "7fffffffffffffff"};

   private final HLAfloat64TimeFactory factory = new Float64TimeFactory();

   private HLAfloat64Time time(double value) {
      return factory.makeTime(value);
   }

   private HLAfloat64Interval interval(double value) {
      return factory.makeInterval(value);
   }

   private static String encoded(HLAfloat64Time time) throws CouldNotEncode {
      byte[] buffer = new byte[time.encodedLength()];
      time.encode(buffer, 0);
      return hex(buffer);
   }

   private static String encoded(HLAfloat64Interval interval) throws CouldNotEncode {
      byte[] buffer = new byte[interval.encodedLength()];
      interval.encode(buffer, 0);
      return hex(buffer);
   }

   @Test
   void theFactoryHasTheStandardName() {
      assertEquals("HLAfloat64Time", factory.getName());
      assertEquals("HLAfloat64Time", factory.toString());
   }

   @Test
   void theStandardValuesAreThoseOfTable21() throws Exception {
      assertEquals(0.0, factory.makeInitial().getValue());
      assertEquals("0000000000000000", encoded(factory.makeInitial()));
      assertTrue(factory.makeInitial().isInitial());
      assertFalse(factory.makeInitial().isFinal());

      assertEquals(0x1.FFFFFFFFFFFFFP+1023, factory.makeFinal().getValue());
      assertEquals("7fefffffffffffff", encoded(factory.makeFinal()));
      assertTrue(factory.makeFinal().isFinal());
      assertFalse(factory.makeFinal().isInitial());

      assertEquals(0.0, factory.makeZero().getValue());
      assertEquals("0000000000000000", encoded(factory.makeZero()));
      assertTrue(factory.makeZero().isZero());
      assertFalse(factory.makeZero().isEpsilon());

      assertEquals(0x0.0000000000001P-1022, factory.makeEpsilon().getValue());
      assertEquals("0000000000000001", encoded(factory.makeEpsilon()));
      assertTrue(factory.makeEpsilon().isEpsilon());
      assertFalse(factory.makeEpsilon().isZero());
   }

   @Test
   void onlyTheStandardValuesAnswerToTheirName() {
      for (double value : new double[] {Double.MIN_VALUE, -Double.MIN_VALUE, 1.0, Math.nextDown(MAX), -MAX, INFINITY,
            -INFINITY}) {
         assertFalse(time(value).isInitial(), "initial " + value);
         assertFalse(time(value).isFinal(), "final " + value);
      }
      for (double value : new double[] {2 * Double.MIN_VALUE, -Double.MIN_VALUE, 1.0, MAX, INFINITY, -INFINITY}) {
         assertFalse(interval(value).isZero(), "zero " + value);
         assertFalse(interval(value).isEpsilon(), "epsilon " + value);
      }
      assertTrue(time(0.0).isInitial());
      assertTrue(time(MAX).isFinal());
      assertTrue(interval(0.0).isZero());
      assertTrue(interval(Double.MIN_VALUE).isEpsilon());
   }

   @Test
   void aMadeValueKeepsItsNumber() {
      for (double value : new double[] {0.0, 1.0, -1.0, 12.5, 0.1, Double.MIN_VALUE, MAX, -MAX, INFINITY, -INFINITY}) {
         assertEquals(value, time(value).getValue());
         assertEquals(value, interval(value).getValue());
      }
   }

   @Test
   void aNanIsRefusedWithTheStandardExceptionAsTheCause() {
      for (String nan : NANS) {
         double value = Double.longBitsToDouble(Long.parseUnsignedLong(nan, 16));
         IllegalArgumentException time =
               assertThrows(IllegalArgumentException.class, () -> factory.makeTime(value), nan);
         assertInstanceOf(InvalidLogicalTime.class, time.getCause());
         assertEquals(time.getCause().getMessage(), time.getMessage());

         IllegalArgumentException interval =
               assertThrows(IllegalArgumentException.class, () -> factory.makeInterval(value), nan);
         assertInstanceOf(InvalidLogicalTimeInterval.class, interval.getCause());
         assertEquals(interval.getCause().getMessage(), interval.getMessage());
      }
   }

   @Test
   void negativeZeroKeepsItsSignAndEqualsZero() throws Exception {
      assertEquals("8000000000000000", encoded(time(-0.0)));
      assertEquals("8000000000000000", encoded(interval(-0.0)));
      assertTrue(time(-0.0).isInitial());
      assertTrue(interval(-0.0).isZero());

      assertEquals(time(0.0), time(-0.0));
      assertEquals(time(0.0).hashCode(), time(-0.0).hashCode());
      assertEquals(0, time(0.0).compareTo(time(-0.0)));
      assertEquals(0, time(-0.0).compareTo(time(0.0)));

      assertEquals(interval(0.0), interval(-0.0));
      assertEquals(interval(0.0).hashCode(), interval(-0.0).hashCode());
      assertEquals(0, interval(0.0).compareTo(interval(-0.0)));
      assertEquals(0, interval(-0.0).compareTo(interval(0.0)));
   }

   @Test
   void addingAnIntervalGivesTheSumAndLeavesTheOperandsAlone() throws Exception {
      HLAfloat64Time time = time(1.5);
      HLAfloat64Interval interval = interval(0.25);
      assertEquals(time(1.75), time.add(interval));
      assertEquals(1.5, time.getValue());
      assertEquals(0.25, interval.getValue());

      assertEquals(time(-0.5), time.add(interval(-2.0)));
      assertEquals(time(0.30000000000000004), time(0.1).add(interval(0.2)));
      assertTrue(time(Math.nextDown(MAX)).add(interval(Math.ulp(MAX))).isFinal());
   }

   @Test
   void subtractingAnIntervalGivesTheDifferenceAndLeavesTheOperandsAlone() throws Exception {
      HLAfloat64Time time = time(1.5);
      HLAfloat64Interval interval = interval(0.25);
      assertEquals(time(1.25), time.subtract(interval));
      assertEquals(1.5, time.getValue());
      assertEquals(0.25, interval.getValue());

      assertEquals(time(3.5), time.subtract(interval(-2.0)));
      // A time below the initial time is a value like another.
      assertEquals(time(-0.25), factory.makeInitial().subtract(interval));
   }

   @Test
   void theZeroIntervalLeavesATimeAsItIs() throws Exception {
      for (double value : new double[] {0.0, 1.0, 1.0e9, -3.5, MAX, -MAX}) {
         assertEquals(encoded(time(value)), encoded(time(value).add(factory.makeZero())));
         assertEquals(encoded(time(value)), encoded(time(value).subtract(factory.makeZero())));
         assertEquals(encoded(time(value)), encoded(time(value).add(interval(-0.0))));
         assertEquals(encoded(time(value)), encoded(time(value).subtract(interval(-0.0))));
      }
   }

   @Test
   void epsilonMovesATimeToItsNeighbour() throws Exception {
      // 1.0e9 is 41cdcd6500000000: rounding would absorb epsilon (12.4.2).
      assertEquals("41cdcd6500000001", encoded(time(1.0e9).add(factory.makeEpsilon())));
      assertEquals("41cdcd64ffffffff", encoded(time(1.0e9).subtract(factory.makeEpsilon())));
      assertEquals("3ff0000000000001", encoded(time(1.0).add(factory.makeEpsilon())));
      assertEquals("3fefffffffffffff", encoded(time(1.0).subtract(factory.makeEpsilon())));
      assertEquals("bfefffffffffffff", encoded(time(-1.0).add(factory.makeEpsilon())));
      assertEquals("bff0000000000001", encoded(time(-1.0).subtract(factory.makeEpsilon())));
      assertEquals("7feffffffffffffe", encoded(factory.makeFinal().subtract(factory.makeEpsilon())));

      // Around zero epsilon is exact.
      assertEquals("0000000000000001", encoded(factory.makeInitial().add(factory.makeEpsilon())));
      assertEquals("8000000000000001", encoded(factory.makeInitial().subtract(factory.makeEpsilon())));
      assertEquals("0000000000000001", encoded(time(-0.0).add(factory.makeEpsilon())));
      assertTrue(time(Double.MIN_VALUE).subtract(factory.makeEpsilon()).isInitial());
   }

   @Test
   void anyIntervalThatRoundingWouldAbsorbMovesATimeToItsNeighbour() throws Exception {
      assertEquals("3ff0000000000001", encoded(time(1.0).add(interval(1.0e-17))));
      assertEquals("3fefffffffffffff", encoded(time(1.0).subtract(interval(1.0e-17))));
      assertEquals("3fefffffffffffff", encoded(time(1.0).add(interval(-1.0e-17))));
      assertEquals("3ff0000000000001", encoded(time(1.0).subtract(interval(-1.0e-17))));
      assertEquals("41cdcd6500000001", encoded(time(1.0e9).add(interval(1.0e-8))));
      assertEquals("41cdcd64ffffffff", encoded(time(1.0e9).add(interval(-1.0e-8))));
      // The neighbour of the lowest infinity is the lowest finite value.
      assertEquals(time(-MAX), time(-INFINITY).add(interval(1.0)));
      assertEquals(time(MAX), time(INFINITY).subtract(interval(1.0)));
   }

   @Test
   void aTimeThatIsNotFiniteIsIllegalTimeArithmetic() {
      assertThrows(IllegalTimeArithmetic.class, () -> factory.makeFinal().add(factory.makeEpsilon()));
      assertThrows(IllegalTimeArithmetic.class, () -> factory.makeFinal().add(interval(MAX)));
      assertThrows(IllegalTimeArithmetic.class, () -> factory.makeFinal().subtract(interval(-MAX)));
      assertThrows(IllegalTimeArithmetic.class, () -> time(-MAX).subtract(factory.makeEpsilon()));
      assertThrows(IllegalTimeArithmetic.class, () -> time(-MAX).subtract(interval(MAX)));
      assertThrows(IllegalTimeArithmetic.class, () -> time(-MAX).add(interval(-MAX)));
      assertThrows(IllegalTimeArithmetic.class, () -> time(1.0).add(interval(INFINITY)));
      assertThrows(IllegalTimeArithmetic.class, () -> time(1.0).subtract(interval(INFINITY)));
      assertThrows(IllegalTimeArithmetic.class, () -> time(INFINITY).add(interval(1.0)));
      assertThrows(IllegalTimeArithmetic.class, () -> time(INFINITY).subtract(interval(INFINITY)));
      assertThrows(IllegalTimeArithmetic.class, () -> time(INFINITY).add(interval(-INFINITY)));
   }

   @Test
   void theDistanceIsTheAbsoluteDifference() {
      assertEquals(interval(6.5), time(3.5).distance(time(10.0)));
      assertEquals(interval(6.5), time(10.0).distance(time(3.5)));
      assertEquals(interval(13.5), time(-3.5).distance(time(10.0)));
      assertTrue(time(10.0).distance(time(10.0)).isZero());
      assertTrue(time(0.0).distance(time(-0.0)).isZero());
      assertEquals(interval(MAX), factory.makeInitial().distance(factory.makeFinal()));
   }

   @Test
   void aDistanceThatIsNotFiniteIsAnArithmeticExceptionCausedByIllegalTimeArithmetic() {
      ArithmeticException overflow =
            assertThrows(ArithmeticException.class, () -> time(-MAX).distance(factory.makeFinal()));
      assertInstanceOf(IllegalTimeArithmetic.class, overflow.getCause());
      assertEquals(overflow.getCause().getMessage(), overflow.getMessage());

      assertInstanceOf(IllegalTimeArithmetic.class,
            assertThrows(ArithmeticException.class, () -> factory.makeFinal().distance(time(-MAX))).getCause());
      assertInstanceOf(IllegalTimeArithmetic.class,
            assertThrows(ArithmeticException.class, () -> time(INFINITY).distance(time(1.0))).getCause());
      assertInstanceOf(IllegalTimeArithmetic.class,
            assertThrows(ArithmeticException.class, () -> time(INFINITY).distance(time(INFINITY))).getCause());
   }

   @Test
   void timesAreOrderedByValue() {
      assertTrue(time(1.0).compareTo(time(2.0)) < 0);
      assertTrue(time(2.0).compareTo(time(1.0)) > 0);
      assertEquals(0, time(2.0).compareTo(time(2.0)));
      assertTrue(time(-MAX).compareTo(time(MAX)) < 0);
      assertTrue(time(-INFINITY).compareTo(time(-MAX)) < 0);
      assertTrue(time(INFINITY).compareTo(time(MAX)) > 0);
      assertTrue(time(-Double.MIN_VALUE).compareTo(time(0.0)) < 0);
      assertTrue(time(Double.MIN_VALUE).compareTo(time(-0.0)) > 0);

      List<HLAfloat64Time> times = new ArrayList<>(
            Arrays.asList(time(2.0), time(INFINITY), time(-1.0), time(MAX), time(0.5), time(-INFINITY)));
      Collections.sort(times);
      assertEquals(Arrays.asList(time(-INFINITY), time(-1.0), time(0.5), time(2.0), time(MAX), time(INFINITY)), times);
   }

   @Test
   void intervalsAreOrderedByValue() {
      assertTrue(interval(1.0).compareTo(interval(2.0)) < 0);
      assertTrue(interval(2.0).compareTo(interval(1.0)) > 0);
      assertEquals(0, interval(2.0).compareTo(interval(2.0)));
      assertTrue(interval(-Double.MIN_VALUE).compareTo(factory.makeZero()) < 0);
      assertTrue(factory.makeEpsilon().compareTo(factory.makeZero()) > 0);

      List<HLAfloat64Interval> intervals = new ArrayList<>(Arrays.asList(interval(0.5), interval(MAX), interval(-3.0)));
      Collections.sort(intervals);
      assertEquals(Arrays.asList(interval(-3.0), interval(0.5), interval(MAX)), intervals);
   }

   @Test
   void equalValuesAreEqualAndHashAlike() {
      assertEquals(time(1.5), time(1.5));
      assertEquals(time(1.5).hashCode(), time(1.5).hashCode());
      assertNotEquals(time(1.5), time(1.75));
      assertNotEquals(time(1.5), time(-1.5));
      assertNotEquals(time(1.0), time(Math.nextUp(1.0)));
      assertEquals(time(INFINITY), time(INFINITY));
      assertNotEquals(time(INFINITY), time(-INFINITY));

      assertEquals(interval(1.5), interval(1.5));
      assertEquals(interval(1.5).hashCode(), interval(1.5).hashCode());
      assertNotEquals(interval(1.5), interval(1.75));

      // A time is not an interval, nor a number.
      assertNotEquals(time(1.5), interval(1.5));
      assertNotEquals(interval(1.5), time(1.5));
      assertNotEquals(time(1.5), Double.valueOf(1.5));
      assertNotEquals(interval(1.5), Double.valueOf(1.5));
      assertFalse(time(1.5).equals(null));
      assertFalse(interval(1.5).equals(null));
   }

   @Test
   void theTextIsThatOfADouble() {
      assertEquals("12.5", time(12.5).toString());
      assertEquals("-12.5", time(-12.5).toString());
      assertEquals("0.0", factory.makeInitial().toString());
      assertEquals("-0.0", time(-0.0).toString());
      assertEquals("1.0E10", time(1.0e10).toString());
      assertEquals("1.7976931348623157E308", factory.makeFinal().toString());
      assertEquals("Infinity", time(INFINITY).toString());
      assertEquals("0.25", interval(0.25).toString());
      assertEquals("-0.25", interval(-0.25).toString());
      assertEquals("4.9E-324", factory.makeEpsilon().toString());
   }

   @Test
   void theEncodedFormIsEightBytesBigEndian() throws Exception {
      assertEquals(8, time(0.0).encodedLength());
      assertEquals(8, interval(0.0).encodedLength());

      assertEquals("4029000000000000", encoded(time(12.5)));
      assertEquals("3ff0000000000000", encoded(time(1.0)));
      assertEquals("bff0000000000000", encoded(time(-1.0)));
      assertEquals("3fb999999999999a", encoded(time(0.1)));
      assertEquals("41cdcd6500000000", encoded(time(1.0e9)));
      assertEquals("7ff0000000000000", encoded(time(INFINITY)));
      assertEquals("fff0000000000000", encoded(time(-INFINITY)));
      assertEquals("ffefffffffffffff", encoded(time(-MAX)));

      assertEquals("3fd0000000000000", encoded(interval(0.25)));
      assertEquals("bfd0000000000000", encoded(interval(-0.25)));
      assertEquals("0010000000000000", encoded(interval(Double.MIN_NORMAL)));
      assertEquals("7ff0000000000000", encoded(interval(INFINITY)));
   }

   @Test
   void encodingAtAnOffsetWritesEightBytesAndNothingElse() throws Exception {
      byte[] buffer = bytes("5555555555555555555555555555");
      time(12.5).encode(buffer, 3);
      assertEquals("5555554029000000000000555555", hex(buffer));

      interval(-0.25).encode(buffer, 6);
      assertEquals("555555402900bfd0000000000000", hex(buffer));
   }

   @Test
   void encodingIntoABufferThatIsTooShortIsCouldNotEncode() {
      HLAfloat64Time time = time(-1.0);
      HLAfloat64Interval interval = interval(-1.0);
      for (int[] lengthAndOffset : new int[][] {{0, 0}, {7, 0}, {8, 1}, {8, 8}, {8, -1}, {16, 9}, {16, 16}, {16, 17},
            {16, Integer.MAX_VALUE}, {16, Integer.MIN_VALUE}}) {
         byte[] buffer = new byte[lengthAndOffset[0]];
         int offset = lengthAndOffset[1];
         String what = "length " + buffer.length + ", offset " + offset;
         assertThrows(CouldNotEncode.class, () -> time.encode(buffer, offset), what);
         assertThrows(CouldNotEncode.class, () -> interval.encode(buffer, offset), what);
         assertArrayEquals(new byte[buffer.length], buffer, what);
      }
   }

   @Test
   void decodingReadsEightBytesAtTheOffset() throws Exception {
      assertEquals(12.5, factory.decodeTime(bytes("4029000000000000"), 0).getValue());
      assertEquals(-1.0, factory.decodeTime(bytes("bff0000000000000"), 0).getValue());
      assertEquals(0.1, factory.decodeTime(bytes("3fb999999999999a"), 0).getValue());
      assertEquals(INFINITY, factory.decodeTime(bytes("7ff0000000000000"), 0).getValue());
      assertEquals(-INFINITY, factory.decodeTime(bytes("fff0000000000000"), 0).getValue());
      assertTrue(factory.decodeTime(bytes("7fefffffffffffff"), 0).isFinal());
      assertTrue(factory.decodeTime(bytes("0000000000000000"), 0).isInitial());

      assertEquals(0.25, factory.decodeInterval(bytes("3fd0000000000000"), 0).getValue());
      assertEquals(-0.25, factory.decodeInterval(bytes("bfd0000000000000"), 0).getValue());
      assertEquals(INFINITY, factory.decodeInterval(bytes("7ff0000000000000"), 0).getValue());
      assertTrue(factory.decodeInterval(bytes("0000000000000001"), 0).isEpsilon());
      assertTrue(factory.decodeInterval(bytes("0000000000000000"), 0).isZero());

      // The bytes before the offset and after the value are not part of it.
      byte[] buffer = bytes("aabb4029000000000000ccdd");
      assertEquals(time(12.5), factory.decodeTime(buffer, 2));
      assertEquals(interval(12.5), factory.decodeInterval(buffer, 2));
      assertEquals(Double.longBitsToDouble(0x29000000000000ccL), factory.decodeTime(buffer, 3).getValue());
      assertEquals(Double.longBitsToDouble(0x000000000000ccddL), factory.decodeInterval(buffer, 4).getValue());
   }

   @Test
   void whatIsEncodedDecodesToTheSameBytes() throws Exception {
      for (double value : new double[] {0.0, -0.0, 1.0, -1.0, 0.1, 12.5, Double.MIN_VALUE, MAX, -MAX, INFINITY,
            -INFINITY}) {
         byte[] buffer = new byte[10];
         time(value).encode(buffer, 1);
         assertEquals(encoded(time(value)), encoded(factory.decodeTime(buffer, 1)));
         interval(value).encode(buffer, 2);
         assertEquals(encoded(interval(value)), encoded(factory.decodeInterval(buffer, 2)));
      }
   }

   @Test
   void decodingANanIsCouldNotDecode() {
      for (String nan : NANS) {
         assertThrows(CouldNotDecode.class, () -> factory.decodeTime(bytes(nan), 0), nan);
         assertThrows(CouldNotDecode.class, () -> factory.decodeInterval(bytes(nan), 0), nan);
         assertThrows(CouldNotDecode.class, () -> factory.decodeTime(bytes("00" + nan + "00"), 1), nan);
         assertThrows(CouldNotDecode.class, () -> factory.decodeInterval(bytes("00" + nan + "00"), 1), nan);
      }
   }

   @Test
   void decodingFewerThanEightBytesIsCouldNotDecode() {
      for (int[] lengthAndOffset : new int[][] {{0, 0}, {3, 0}, {7, 0}, {8, 1}, {8, 8}, {8, -1}, {16, 9}, {16, 16},
            {16, 17}, {16, Integer.MAX_VALUE}, {16, Integer.MIN_VALUE}}) {
         byte[] buffer = new byte[lengthAndOffset[0]];
         int offset = lengthAndOffset[1];
         String what = "length " + buffer.length + ", offset " + offset;
         assertThrows(CouldNotDecode.class, () -> factory.decodeTime(buffer, offset), what);
         assertThrows(CouldNotDecode.class, () -> factory.decodeInterval(buffer, offset), what);
      }
   }

   @Test
   void intervalsAddAndSubtract() throws Exception {
      HLAfloat64Interval half = interval(0.5);
      HLAfloat64Interval quarter = interval(0.25);
      assertEquals(interval(0.75), half.add(quarter));
      assertEquals(interval(0.25), half.subtract(quarter));
      assertEquals(interval(-0.25), quarter.subtract(half));
      assertEquals(0.5, half.getValue());
      assertEquals(0.25, quarter.getValue());

      assertEquals(interval(0.30000000000000004), interval(0.1).add(interval(0.2)));
      assertEquals(encoded(half), encoded(half.add(factory.makeZero())));
      assertEquals(encoded(half), encoded(half.subtract(factory.makeZero())));
      assertEquals(encoded(half), encoded(half.add(interval(-0.0))));
      assertEquals("0000000000000002", encoded(factory.makeEpsilon().add(factory.makeEpsilon())));
      assertTrue(factory.makeEpsilon().subtract(factory.makeEpsilon()).isZero());
      assertEquals(interval(MAX), interval(Math.nextDown(MAX)).add(interval(Math.ulp(MAX))));
   }

   @Test
   void anOperandThatRoundingWouldAbsorbMovesAnIntervalToItsNeighbour() throws Exception {
      // The standard interface requires a result that differs from the interval when the operand is not zero.
      assertEquals("41cdcd6500000001", encoded(interval(1.0e9).add(factory.makeEpsilon())));
      assertEquals("41cdcd64ffffffff", encoded(interval(1.0e9).subtract(factory.makeEpsilon())));
      assertEquals("41cdcd64ffffffff", encoded(interval(1.0e9).add(interval(-Double.MIN_VALUE))));
      assertEquals("41cdcd6500000001", encoded(interval(1.0e9).subtract(interval(-Double.MIN_VALUE))));
      assertEquals("3ff0000000000001", encoded(interval(1.0).add(interval(1.0e-17))));
      assertEquals("3fefffffffffffff", encoded(interval(1.0).subtract(interval(1.0e-17))));
      assertEquals("7feffffffffffffe", encoded(interval(MAX).subtract(factory.makeEpsilon())));
   }

   @Test
   void anIntervalThatIsNotFiniteIsIllegalTimeArithmetic() {
      assertThrows(IllegalTimeArithmetic.class, () -> interval(MAX).add(interval(MAX)));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(MAX).add(factory.makeEpsilon()));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(MAX).subtract(interval(-MAX)));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(-MAX).subtract(interval(MAX)));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(-MAX).subtract(factory.makeEpsilon()));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(1.0).add(interval(INFINITY)));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(INFINITY).add(interval(1.0)));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(INFINITY).subtract(interval(INFINITY)));
      // An infinite interval has no neighbour to move to: the sum is refused first.
      assertThrows(IllegalTimeArithmetic.class, () -> interval(INFINITY).add(interval(-1.0)));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(INFINITY).subtract(interval(1.0)));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(-INFINITY).add(interval(1.0)));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(-INFINITY).subtract(interval(-1.0)));
   }

   @Test
   void anotherImplementationOfTheStandardInterfacesIsAnOperandLikeOurs() throws Exception {
      HLAfloat64Interval quarter = foreign(HLAfloat64Interval.class, 0.25);
      assertEquals(time(1.75), time(1.5).add(quarter));
      assertEquals(time(1.25), time(1.5).subtract(quarter));
      assertEquals(interval(0.75), interval(0.5).add(quarter));
      assertEquals(interval(0.25), interval(0.5).subtract(quarter));
      assertTrue(interval(0.5).compareTo(quarter) > 0);
      assertEquals(0, interval(0.25).compareTo(quarter));

      HLAfloat64Time ten = foreign(HLAfloat64Time.class, 10.0);
      assertEquals(interval(6.5), time(3.5).distance(ten));
      assertTrue(time(3.5).compareTo(ten) < 0);
      assertEquals(0, time(10.0).compareTo(ten));
      // Equality stays between values of this implementation, so that it is symmetric.
      assertNotEquals(time(10.0), ten);
      assertNotEquals(interval(0.25), quarter);
   }

   @Test
   void aNanFromAnotherImplementationNeverBecomesAValue() {
      HLAfloat64Interval interval = foreign(HLAfloat64Interval.class, Double.NaN);
      assertThrows(IllegalTimeArithmetic.class, () -> time(1.5).add(interval));
      assertThrows(IllegalTimeArithmetic.class, () -> time(1.5).subtract(interval));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(1.5).add(interval));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(1.5).subtract(interval));

      HLAfloat64Time time = foreign(HLAfloat64Time.class, Double.NaN);
      assertInstanceOf(IllegalTimeArithmetic.class,
            assertThrows(ArithmeticException.class, () -> time(1.5).distance(time)).getCause());
   }

   @Test
   void aNullOperandIsANullPointerException() {
      assertThrows(NullPointerException.class, () -> time(1.0).add(null));
      assertThrows(NullPointerException.class, () -> time(1.0).subtract(null));
      assertThrows(NullPointerException.class, () -> time(1.0).distance(null));
      assertThrows(NullPointerException.class, () -> time(1.0).compareTo(null));
      assertThrows(NullPointerException.class, () -> time(1.0).encode(null, 0));
      assertThrows(NullPointerException.class, () -> interval(1.0).add(null));
      assertThrows(NullPointerException.class, () -> interval(1.0).subtract(null));
      assertThrows(NullPointerException.class, () -> interval(1.0).compareTo(null));
      assertThrows(NullPointerException.class, () -> interval(1.0).encode(null, 0));
      assertThrows(NullPointerException.class, () -> factory.decodeTime(null, 0));
      assertThrows(NullPointerException.class, () -> factory.decodeInterval(null, 0));
   }

   @Test
   void javaSerializationGivesBackTheSameBytes() throws Exception {
      for (double value : new double[] {0.0, -0.0, -12.5, Double.MIN_VALUE, MAX, INFINITY}) {
         HLAfloat64Time time = time(value);
         Object timeCopy = deserialize(serialize(time));
         assertNotSame(time, timeCopy);
         assertEquals(time, timeCopy);
         assertEquals(encoded(time), encoded((HLAfloat64Time) timeCopy));

         HLAfloat64Interval interval = interval(value);
         Object intervalCopy = deserialize(serialize(interval));
         assertNotSame(interval, intervalCopy);
         assertEquals(interval, intervalCopy);
         assertEquals(encoded(interval), encoded((HLAfloat64Interval) intervalCopy));
      }

      Object factoryCopy = deserialize(serialize(factory));
      assertNotSame(factory, factoryCopy);
      assertEquals(factory, factoryCopy);
      assertEquals("HLAfloat64Time", ((HLAfloat64TimeFactory) factoryCopy).getName());
      assertTrue(((HLAfloat64TimeFactory) factoryCopy).makeFinal().isFinal());
   }

   @Test
   void aSerializedNanIsRefused() throws Exception {
      for (Object value : new Object[] {time(1.5), interval(1.5)}) {
         // The stream ends with the only field: the double, 3ff8000000000000 for 1.5.
         byte[] stream = serialize(value);
         int field = stream.length - 8;
         assertEquals("3ff8000000000000", hex(Arrays.copyOfRange(stream, field, stream.length)));
         assertEquals(value, deserialize(stream));

         for (String nan : NANS) {
            System.arraycopy(bytes(nan), 0, stream, field, 8);
            assertThrows(InvalidObjectException.class, () -> deserialize(stream), value.getClass() + " " + nan);
         }
      }
   }

   @Test
   void twoFactoriesAreEqual() {
      assertEquals(new Float64TimeFactory(), new Float64TimeFactory());
      assertEquals(new Float64TimeFactory().hashCode(), new Float64TimeFactory().hashCode());
      assertNotEquals(new Float64TimeFactory(), new Integer64TimeFactory());
      assertNotEquals(new Integer64TimeFactory(), new Float64TimeFactory());
      assertNotEquals(new Float64TimeFactory(), "HLAfloat64Time");
      assertFalse(new Float64TimeFactory().equals(null));
   }

   @Test
   void theValueClassesCannotChange() {
      for (Class<?> type : new Class<?>[] {Float64Time.class, Float64Interval.class, Float64TimeFactory.class}) {
         assertTrue(Modifier.isFinal(type.getModifiers()), type + " is final");
         for (Field field : type.getDeclaredFields()) {
            assertTrue(field.isSynthetic() || Modifier.isFinal(field.getModifiers()), field + " is final");
         }
      }
      assertEquals(1, instanceFields(Float64Time.class));
      assertEquals(1, instanceFields(Float64Interval.class));
      assertEquals(0, instanceFields(Float64TimeFactory.class));
   }

   private static long instanceFields(Class<?> type) {
      return Arrays.stream(type.getDeclaredFields())
            .filter(field -> !field.isSynthetic() && !Modifier.isStatic(field.getModifiers()))
            .count();
   }
}
