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
import static org.microrti.internal.time.TestSupport.hex;
import static org.microrti.internal.time.TestSupport.serialize;

import hla.rti1516_2025.exceptions.CouldNotDecode;
import hla.rti1516_2025.exceptions.CouldNotEncode;
import hla.rti1516_2025.exceptions.IllegalTimeArithmetic;
import hla.rti1516_2025.time.HLAinteger64Interval;
import hla.rti1516_2025.time.HLAinteger64Time;
import hla.rti1516_2025.time.HLAinteger64TimeFactory;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/** {@code HLAinteger64Time}: the time, the interval and the factory (12.4.1, Table 21, 12.11.6.24). */
class Integer64TimeTest {
   private static final long MIN = Long.MIN_VALUE;
   private static final long MAX = Long.MAX_VALUE;

   private final HLAinteger64TimeFactory factory = new Integer64TimeFactory();

   private HLAinteger64Time time(long value) {
      return factory.makeTime(value);
   }

   private HLAinteger64Interval interval(long value) {
      return factory.makeInterval(value);
   }

   private static String encoded(HLAinteger64Time time) throws CouldNotEncode {
      byte[] buffer = new byte[time.encodedLength()];
      time.encode(buffer, 0);
      return hex(buffer);
   }

   private static String encoded(HLAinteger64Interval interval) throws CouldNotEncode {
      byte[] buffer = new byte[interval.encodedLength()];
      interval.encode(buffer, 0);
      return hex(buffer);
   }

   @Test
   void theFactoryHasTheStandardName() {
      assertEquals("HLAinteger64Time", factory.getName());
      assertEquals("HLAinteger64Time", factory.toString());
   }

   @Test
   void theStandardValuesAreThoseOfTable21() {
      assertEquals(0, factory.makeInitial().getValue());
      assertTrue(factory.makeInitial().isInitial());
      assertFalse(factory.makeInitial().isFinal());

      assertEquals(MAX, factory.makeFinal().getValue());
      assertTrue(factory.makeFinal().isFinal());
      assertFalse(factory.makeFinal().isInitial());

      assertEquals(0, factory.makeZero().getValue());
      assertTrue(factory.makeZero().isZero());
      assertFalse(factory.makeZero().isEpsilon());

      assertEquals(1, factory.makeEpsilon().getValue());
      assertTrue(factory.makeEpsilon().isEpsilon());
      assertFalse(factory.makeEpsilon().isZero());
   }

   @Test
   void onlyTheStandardValuesAnswerToTheirName() {
      for (long value : new long[] {1, -1, MAX - 1, MIN}) {
         assertFalse(time(value).isInitial(), "initial " + value);
         assertFalse(time(value).isFinal(), "final " + value);
      }
      for (long value : new long[] {2, -1, MAX, MIN}) {
         assertFalse(interval(value).isZero(), "zero " + value);
         assertFalse(interval(value).isEpsilon(), "epsilon " + value);
      }
      assertTrue(time(0).isInitial());
      assertTrue(time(MAX).isFinal());
      assertTrue(interval(0).isZero());
      assertTrue(interval(1).isEpsilon());
   }

   @Test
   void aMadeValueKeepsItsNumber() {
      for (long value : new long[] {0, 1, -1, 42, MIN, MAX}) {
         assertEquals(value, time(value).getValue());
         assertEquals(value, interval(value).getValue());
      }
   }

   @Test
   void addingAnIntervalGivesTheSumAndLeavesTheOperandsAlone() throws Exception {
      HLAinteger64Time five = time(5);
      HLAinteger64Interval three = interval(3);
      assertEquals(time(8), five.add(three));
      assertEquals(5, five.getValue());
      assertEquals(3, three.getValue());

      assertEquals(time(-2), five.add(interval(-7)));
      assertEquals(five, five.add(factory.makeZero()));
      assertEquals(time(6), five.add(factory.makeEpsilon()));
      assertTrue(time(MAX - 1).add(factory.makeEpsilon()).isFinal());
      assertEquals(time(MAX), time(-1).add(interval(MAX)).add(factory.makeEpsilon()));
      assertEquals(time(MIN), time(0).add(interval(MIN)));
   }

   @Test
   void addingPastEitherEndIsIllegalTimeArithmetic() {
      assertThrows(IllegalTimeArithmetic.class, () -> factory.makeFinal().add(factory.makeEpsilon()));
      assertThrows(IllegalTimeArithmetic.class, () -> time(1).add(interval(MAX)));
      assertThrows(IllegalTimeArithmetic.class, () -> time(MAX).add(interval(MAX)));
      assertThrows(IllegalTimeArithmetic.class, () -> time(MIN).add(interval(-1)));
      assertThrows(IllegalTimeArithmetic.class, () -> time(-1).add(interval(MIN)));
   }

   @Test
   void subtractingAnIntervalGivesTheDifferenceAndLeavesTheOperandsAlone() throws Exception {
      HLAinteger64Time five = time(5);
      HLAinteger64Interval three = interval(3);
      assertEquals(time(2), five.subtract(three));
      assertEquals(5, five.getValue());
      assertEquals(3, three.getValue());

      assertEquals(time(12), five.subtract(interval(-7)));
      assertEquals(five, five.subtract(factory.makeZero()));
      assertEquals(time(4), five.subtract(factory.makeEpsilon()));
      // A time below the initial time is a value like another.
      assertEquals(time(-1), factory.makeInitial().subtract(factory.makeEpsilon()));
      assertEquals(time(MAX), time(-1).subtract(interval(MIN)));
      assertEquals(time(MIN), time(-1).subtract(interval(MAX)));
   }

   @Test
   void subtractingPastEitherEndIsIllegalTimeArithmetic() {
      assertThrows(IllegalTimeArithmetic.class, () -> time(MIN).subtract(factory.makeEpsilon()));
      assertThrows(IllegalTimeArithmetic.class, () -> time(-2).subtract(interval(MAX)));
      assertThrows(IllegalTimeArithmetic.class, () -> time(0).subtract(interval(MIN)));
      assertThrows(IllegalTimeArithmetic.class, () -> factory.makeFinal().subtract(interval(-1)));
   }

   @Test
   void theDistanceIsTheAbsoluteDifference() {
      assertEquals(interval(7), time(3).distance(time(10)));
      assertEquals(interval(7), time(10).distance(time(3)));
      assertEquals(interval(13), time(-3).distance(time(10)));
      assertTrue(time(10).distance(time(10)).isZero());
      assertEquals(interval(MAX), factory.makeInitial().distance(factory.makeFinal()));
      assertEquals(interval(MAX), time(-1).distance(time(MIN)));
   }

   @Test
   void aDistanceThatDoesNotFitIsAnArithmeticExceptionCausedByIllegalTimeArithmetic() {
      ArithmeticException overflow =
            assertThrows(ArithmeticException.class, () -> time(-1).distance(factory.makeFinal()));
      assertInstanceOf(IllegalTimeArithmetic.class, overflow.getCause());
      assertEquals(overflow.getCause().getMessage(), overflow.getMessage());

      assertInstanceOf(IllegalTimeArithmetic.class,
            assertThrows(ArithmeticException.class, () -> factory.makeFinal().distance(time(-1))).getCause());
      assertInstanceOf(IllegalTimeArithmetic.class,
            assertThrows(ArithmeticException.class, () -> time(MIN).distance(time(MAX))).getCause());
      assertInstanceOf(IllegalTimeArithmetic.class,
            assertThrows(ArithmeticException.class, () -> time(0).distance(time(MIN))).getCause());
   }

   @Test
   void timesAreOrderedByValue() {
      assertTrue(time(1).compareTo(time(2)) < 0);
      assertTrue(time(2).compareTo(time(1)) > 0);
      assertEquals(0, time(2).compareTo(time(2)));
      assertTrue(time(MIN).compareTo(time(MAX)) < 0);
      assertTrue(time(MAX).compareTo(time(MIN)) > 0);
      assertTrue(time(-1).compareTo(time(0)) < 0);

      List<HLAinteger64Time> times = new ArrayList<>(Arrays.asList(time(5), time(-3), time(MAX), time(0), time(MIN)));
      Collections.sort(times);
      assertEquals(Arrays.asList(time(MIN), time(-3), time(0), time(5), time(MAX)), times);
   }

   @Test
   void intervalsAreOrderedByValue() {
      assertTrue(interval(1).compareTo(interval(2)) < 0);
      assertTrue(interval(2).compareTo(interval(1)) > 0);
      assertEquals(0, interval(2).compareTo(interval(2)));
      assertTrue(interval(MIN).compareTo(interval(MAX)) < 0);
      assertTrue(interval(-1).compareTo(factory.makeZero()) < 0);

      List<HLAinteger64Interval> intervals = new ArrayList<>(Arrays.asList(interval(5), interval(MAX), interval(-3)));
      Collections.sort(intervals);
      assertEquals(Arrays.asList(interval(-3), interval(5), interval(MAX)), intervals);
   }

   @Test
   void equalValuesAreEqualAndHashAlike() {
      assertEquals(time(7), time(7));
      assertEquals(time(7).hashCode(), time(7).hashCode());
      assertNotEquals(time(7), time(8));
      assertNotEquals(time(7), time(-7));
      assertNotEquals(time(1L << 32), time(0));

      assertEquals(interval(7), interval(7));
      assertEquals(interval(7).hashCode(), interval(7).hashCode());
      assertNotEquals(interval(7), interval(8));

      // A time is not an interval, nor a number.
      assertNotEquals(time(7), interval(7));
      assertNotEquals(interval(7), time(7));
      assertNotEquals(time(7), Long.valueOf(7));
      assertNotEquals(interval(7), Long.valueOf(7));
      assertFalse(time(7).equals(null));
      assertFalse(interval(7).equals(null));
   }

   @Test
   void theTextIsTheDecimalNumber() {
      assertEquals("42", time(42).toString());
      assertEquals("-42", time(-42).toString());
      assertEquals("0", factory.makeInitial().toString());
      assertEquals("9223372036854775807", factory.makeFinal().toString());
      assertEquals("-9223372036854775808", time(MIN).toString());
      assertEquals("42", interval(42).toString());
      assertEquals("-42", interval(-42).toString());
      assertEquals("1", factory.makeEpsilon().toString());
   }

   @Test
   void theEncodedFormIsEightBytesBigEndian() throws Exception {
      assertEquals(8, time(0).encodedLength());
      assertEquals(8, interval(0).encodedLength());

      assertEquals("0102030405060708", encoded(time(0x0102030405060708L)));
      assertEquals("0000000000000000", encoded(factory.makeInitial()));
      assertEquals("7fffffffffffffff", encoded(factory.makeFinal()));
      assertEquals("000000000000002a", encoded(time(42)));
      assertEquals("ffffffffffffffd6", encoded(time(-42)));
      assertEquals("8000000000000000", encoded(time(MIN)));

      assertEquals("0102030405060708", encoded(interval(0x0102030405060708L)));
      assertEquals("0000000000000000", encoded(factory.makeZero()));
      assertEquals("0000000000000001", encoded(factory.makeEpsilon()));
      assertEquals("ffffffffffffffff", encoded(interval(-1)));
   }

   @Test
   void encodingAtAnOffsetWritesEightBytesAndNothingElse() throws Exception {
      byte[] buffer = bytes("5555555555555555555555555555");
      time(0x0102030405060708L).encode(buffer, 3);
      assertEquals("5555550102030405060708555555", hex(buffer));

      interval(-2).encode(buffer, 6);
      assertEquals("555555010203fffffffffffffffe", hex(buffer));
   }

   @Test
   void encodingIntoABufferThatIsTooShortIsCouldNotEncode() {
      HLAinteger64Time time = time(-1);
      HLAinteger64Interval interval = interval(-1);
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
      assertEquals(time(0x0102030405060708L), factory.decodeTime(bytes("0102030405060708"), 0));
      assertEquals(time(-42), factory.decodeTime(bytes("ffffffffffffffd6"), 0));
      assertEquals(time(MIN), factory.decodeTime(bytes("8000000000000000"), 0));
      assertTrue(factory.decodeTime(bytes("7fffffffffffffff"), 0).isFinal());
      assertTrue(factory.decodeTime(bytes("0000000000000000"), 0).isInitial());

      assertEquals(interval(0x0102030405060708L), factory.decodeInterval(bytes("0102030405060708"), 0));
      assertEquals(interval(-1), factory.decodeInterval(bytes("ffffffffffffffff"), 0));
      assertTrue(factory.decodeInterval(bytes("0000000000000001"), 0).isEpsilon());

      // The bytes before the offset and after the value are not part of it.
      byte[] buffer = bytes("aabb000000000000002accdd");
      assertEquals(time(42), factory.decodeTime(buffer, 2));
      assertEquals(interval(42), factory.decodeInterval(buffer, 2));
      assertEquals(time(0xbb00000000000000L), factory.decodeTime(buffer, 1));
      assertEquals(interval(0x2accddL), factory.decodeInterval(buffer, 4));
   }

   @Test
   void whatIsEncodedDecodesToTheSameValue() throws Exception {
      for (long value : new long[] {0, 1, -1, 42, -42, 1L << 53, MIN, MAX}) {
         byte[] buffer = new byte[10];
         time(value).encode(buffer, 1);
         assertEquals(time(value), factory.decodeTime(buffer, 1));
         interval(value).encode(buffer, 2);
         assertEquals(interval(value), factory.decodeInterval(buffer, 2));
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
      HLAinteger64Interval five = interval(5);
      HLAinteger64Interval three = interval(3);
      assertEquals(interval(8), five.add(three));
      assertEquals(interval(2), five.subtract(three));
      assertEquals(interval(-2), three.subtract(five));
      assertEquals(5, five.getValue());
      assertEquals(3, three.getValue());

      assertEquals(five, five.add(factory.makeZero()));
      assertEquals(five, five.subtract(factory.makeZero()));
      assertEquals(interval(6), five.add(factory.makeEpsilon()));
      assertEquals(interval(4), five.subtract(factory.makeEpsilon()));
      assertEquals(interval(MAX), interval(MAX - 1).add(factory.makeEpsilon()));
      assertEquals(interval(MIN), interval(MIN + 1).subtract(factory.makeEpsilon()));
      assertEquals(interval(MAX), interval(-1).subtract(interval(MIN)));
   }

   @Test
   void anIntervalThatDoesNotFitIsIllegalTimeArithmetic() {
      assertThrows(IllegalTimeArithmetic.class, () -> interval(MAX).add(factory.makeEpsilon()));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(MAX).add(interval(MAX)));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(MIN).add(interval(-1)));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(MIN).subtract(factory.makeEpsilon()));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(0).subtract(interval(MIN)));
      assertThrows(IllegalTimeArithmetic.class, () -> interval(MAX).subtract(interval(-1)));
   }

   @Test
   void anotherImplementationOfTheStandardInterfacesIsAnOperandLikeOurs() throws Exception {
      HLAinteger64Interval three = new ForeignInterval(3);
      assertEquals(time(8), time(5).add(three));
      assertEquals(time(2), time(5).subtract(three));
      assertEquals(interval(8), interval(5).add(three));
      assertEquals(interval(2), interval(5).subtract(three));
      assertTrue(interval(5).compareTo(three) > 0);
      assertEquals(0, interval(3).compareTo(three));
      assertThrows(IllegalTimeArithmetic.class, () -> time(MAX - 2).add(three));

      HLAinteger64Time ten = new ForeignTime(10);
      assertEquals(interval(7), time(3).distance(ten));
      assertTrue(time(3).compareTo(ten) < 0);
      assertEquals(0, time(10).compareTo(ten));
      // Equality stays between values of this implementation, so that it is symmetric.
      assertNotEquals(time(10), ten);
      assertNotEquals(interval(3), three);
   }

   @Test
   void aNullOperandIsANullPointerException() {
      assertThrows(NullPointerException.class, () -> time(1).add(null));
      assertThrows(NullPointerException.class, () -> time(1).subtract(null));
      assertThrows(NullPointerException.class, () -> time(1).distance(null));
      assertThrows(NullPointerException.class, () -> time(1).compareTo(null));
      assertThrows(NullPointerException.class, () -> time(1).encode(null, 0));
      assertThrows(NullPointerException.class, () -> interval(1).add(null));
      assertThrows(NullPointerException.class, () -> interval(1).subtract(null));
      assertThrows(NullPointerException.class, () -> interval(1).compareTo(null));
      assertThrows(NullPointerException.class, () -> interval(1).encode(null, 0));
      assertThrows(NullPointerException.class, () -> factory.decodeTime(null, 0));
      assertThrows(NullPointerException.class, () -> factory.decodeInterval(null, 0));
   }

   @Test
   void javaSerializationGivesBackEqualValues() throws Exception {
      for (long value : new long[] {0, -42, MIN, MAX}) {
         HLAinteger64Time time = time(value);
         Object timeCopy = deserialize(serialize(time));
         assertNotSame(time, timeCopy);
         assertEquals(time, timeCopy);
         assertEquals(value, ((HLAinteger64Time) timeCopy).getValue());

         HLAinteger64Interval interval = interval(value);
         Object intervalCopy = deserialize(serialize(interval));
         assertNotSame(interval, intervalCopy);
         assertEquals(interval, intervalCopy);
         assertEquals(value, ((HLAinteger64Interval) intervalCopy).getValue());
      }

      Object factoryCopy = deserialize(serialize(factory));
      assertNotSame(factory, factoryCopy);
      assertEquals(factory, factoryCopy);
      assertEquals("HLAinteger64Time", ((HLAinteger64TimeFactory) factoryCopy).getName());
      assertTrue(((HLAinteger64TimeFactory) factoryCopy).makeFinal().isFinal());
   }

   @Test
   void twoFactoriesAreEqual() {
      assertEquals(new Integer64TimeFactory(), new Integer64TimeFactory());
      assertEquals(new Integer64TimeFactory().hashCode(), new Integer64TimeFactory().hashCode());
      assertNotEquals(new Integer64TimeFactory(), "HLAinteger64Time");
      assertFalse(new Integer64TimeFactory().equals(null));
   }

   @Test
   void theValueClassesCannotChange() {
      for (Class<?> type : new Class<?>[] {Integer64Time.class, Integer64Interval.class, Integer64TimeFactory.class}) {
         assertTrue(Modifier.isFinal(type.getModifiers()), type + " is final");
         for (Field field : type.getDeclaredFields()) {
            assertTrue(field.isSynthetic() || Modifier.isFinal(field.getModifiers()), field + " is final");
         }
      }
      assertEquals(1, instanceFields(Integer64Time.class));
      assertEquals(1, instanceFields(Integer64Interval.class));
      assertEquals(0, instanceFields(Integer64TimeFactory.class));
   }

   private static long instanceFields(Class<?> type) {
      return Arrays.stream(type.getDeclaredFields())
            .filter(field -> !field.isSynthetic() && !Modifier.isStatic(field.getModifiers()))
            .count();
   }

   /** An interval of another implementation: only its value can be read. */
   private static final class ForeignInterval implements HLAinteger64Interval {
      private static final long serialVersionUID = 1L;
      private final long value;

      ForeignInterval(long value) {
         this.value = value;
      }

      @Override
      public long getValue() {
         return value;
      }

      @Override
      public boolean isZero() {
         throw new UnsupportedOperationException();
      }

      @Override
      public boolean isEpsilon() {
         throw new UnsupportedOperationException();
      }

      @Override
      public HLAinteger64Interval add(HLAinteger64Interval addend) {
         throw new UnsupportedOperationException();
      }

      @Override
      public HLAinteger64Interval subtract(HLAinteger64Interval subtrahend) {
         throw new UnsupportedOperationException();
      }

      @Override
      public int compareTo(HLAinteger64Interval other) {
         throw new UnsupportedOperationException();
      }

      @Override
      public int encodedLength() {
         throw new UnsupportedOperationException();
      }

      @Override
      public void encode(byte[] buffer, int offset) {
         throw new UnsupportedOperationException();
      }
   }

   /** A time of another implementation: only its value can be read. */
   private static final class ForeignTime implements HLAinteger64Time {
      private static final long serialVersionUID = 1L;
      private final long value;

      ForeignTime(long value) {
         this.value = value;
      }

      @Override
      public long getValue() {
         return value;
      }

      @Override
      public boolean isInitial() {
         throw new UnsupportedOperationException();
      }

      @Override
      public boolean isFinal() {
         throw new UnsupportedOperationException();
      }

      @Override
      public HLAinteger64Time add(HLAinteger64Interval val) {
         throw new UnsupportedOperationException();
      }

      @Override
      public HLAinteger64Time subtract(HLAinteger64Interval val) {
         throw new UnsupportedOperationException();
      }

      @Override
      public HLAinteger64Interval distance(HLAinteger64Time val) {
         throw new UnsupportedOperationException();
      }

      @Override
      public int compareTo(HLAinteger64Time other) {
         throw new UnsupportedOperationException();
      }

      @Override
      public int encodedLength() {
         throw new UnsupportedOperationException();
      }

      @Override
      public void encode(byte[] buffer, int offset) {
         throw new UnsupportedOperationException();
      }
   }
}
