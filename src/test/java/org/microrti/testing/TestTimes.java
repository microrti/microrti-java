package org.microrti.testing;

import hla.rti1516_2025.exceptions.CouldNotDecode;
import hla.rti1516_2025.time.HLAfloat64Interval;
import hla.rti1516_2025.time.HLAfloat64Time;
import hla.rti1516_2025.time.HLAfloat64TimeFactory;
import hla.rti1516_2025.time.HLAinteger64Interval;
import hla.rti1516_2025.time.HLAinteger64Time;
import hla.rti1516_2025.time.HLAinteger64TimeFactory;
import java.nio.ByteBuffer;

/**
 * Minimal logical times for the tests of the core, which must not depend on the time implementation of
 * the library: the two standardized representations (12.4), eight bytes big endian, with just the
 * arithmetic the tests need. Registered as services for the tests only.
 */
public final class TestTimes {
   private TestTimes() {
   }

   private static long bits(byte[] buffer, int offset) throws CouldNotDecode {
      if (buffer == null || offset < 0 || buffer.length - offset < 8) {
         throw new CouldNotDecode("a logical time needs eight bytes");
      }
      return ByteBuffer.wrap(buffer, offset, 8).getLong();
   }

   /** A float64 time. */
   public static final class FloatTime implements HLAfloat64Time {
      private static final long serialVersionUID = 1L;
      private final double value;

      public FloatTime(double value) {
         this.value = value;
      }

      @Override
      public boolean isInitial() {
         return value == 0.0;
      }

      @Override
      public boolean isFinal() {
         return value == Double.MAX_VALUE;
      }

      @Override
      public HLAfloat64Time add(HLAfloat64Interval interval) {
         return new FloatTime(value + interval.getValue());
      }

      @Override
      public HLAfloat64Time subtract(HLAfloat64Interval interval) {
         return new FloatTime(value - interval.getValue());
      }

      @Override
      public HLAfloat64Interval distance(HLAfloat64Time other) {
         return new FloatInterval(Math.abs(value - other.getValue()));
      }

      @Override
      public int compareTo(HLAfloat64Time other) {
         return Double.compare(value, other.getValue());
      }

      @Override
      public int encodedLength() {
         return 8;
      }

      @Override
      public void encode(byte[] buffer, int offset) {
         ByteBuffer.wrap(buffer, offset, 8).putDouble(value);
      }

      @Override
      public double getValue() {
         return value;
      }

      @Override
      public boolean equals(Object other) {
         return other instanceof FloatTime && ((FloatTime) other).value == value;
      }

      @Override
      public int hashCode() {
         return Double.hashCode(value);
      }

      @Override
      public String toString() {
         return Double.toString(value);
      }
   }

   /** A float64 interval. */
   public static final class FloatInterval implements HLAfloat64Interval {
      private static final long serialVersionUID = 1L;
      private final double value;

      public FloatInterval(double value) {
         this.value = value;
      }

      @Override
      public boolean isZero() {
         return value == 0.0;
      }

      @Override
      public boolean isEpsilon() {
         return value == Double.MIN_VALUE;
      }

      @Override
      public HLAfloat64Interval add(HLAfloat64Interval other) {
         return new FloatInterval(value + other.getValue());
      }

      @Override
      public HLAfloat64Interval subtract(HLAfloat64Interval other) {
         return new FloatInterval(value - other.getValue());
      }

      @Override
      public int compareTo(HLAfloat64Interval other) {
         return Double.compare(value, other.getValue());
      }

      @Override
      public int encodedLength() {
         return 8;
      }

      @Override
      public void encode(byte[] buffer, int offset) {
         ByteBuffer.wrap(buffer, offset, 8).putDouble(value);
      }

      @Override
      public double getValue() {
         return value;
      }

      @Override
      public boolean equals(Object other) {
         return other instanceof FloatInterval && ((FloatInterval) other).value == value;
      }

      @Override
      public int hashCode() {
         return Double.hashCode(value);
      }

      @Override
      public String toString() {
         return Double.toString(value);
      }
   }

   /** The factory of the float64 times, named {@code HLAfloat64Time}. */
   public static final class Float64Factory implements HLAfloat64TimeFactory {
      private static final long serialVersionUID = 1L;

      @Override
      public HLAfloat64Time decodeTime(byte[] buffer, int offset) throws CouldNotDecode {
         return new FloatTime(Double.longBitsToDouble(bits(buffer, offset)));
      }

      @Override
      public HLAfloat64Interval decodeInterval(byte[] buffer, int offset) throws CouldNotDecode {
         return new FloatInterval(Double.longBitsToDouble(bits(buffer, offset)));
      }

      @Override
      public HLAfloat64Time makeInitial() {
         return new FloatTime(0.0);
      }

      @Override
      public HLAfloat64Time makeFinal() {
         return new FloatTime(Double.MAX_VALUE);
      }

      @Override
      public HLAfloat64Time makeTime(double value) {
         return new FloatTime(value);
      }

      @Override
      public HLAfloat64Interval makeZero() {
         return new FloatInterval(0.0);
      }

      @Override
      public HLAfloat64Interval makeEpsilon() {
         return new FloatInterval(Double.MIN_VALUE);
      }

      @Override
      public HLAfloat64Interval makeInterval(double value) {
         return new FloatInterval(value);
      }

      @Override
      public String getName() {
         return NAME;
      }
   }

   /** An integer64 time. */
   public static final class IntegerTime implements HLAinteger64Time {
      private static final long serialVersionUID = 1L;
      private final long value;

      public IntegerTime(long value) {
         this.value = value;
      }

      @Override
      public boolean isInitial() {
         return value == 0;
      }

      @Override
      public boolean isFinal() {
         return value == Long.MAX_VALUE;
      }

      @Override
      public HLAinteger64Time add(HLAinteger64Interval interval) {
         return new IntegerTime(value + interval.getValue());
      }

      @Override
      public HLAinteger64Time subtract(HLAinteger64Interval interval) {
         return new IntegerTime(value - interval.getValue());
      }

      @Override
      public HLAinteger64Interval distance(HLAinteger64Time other) {
         return new IntegerInterval(Math.abs(value - other.getValue()));
      }

      @Override
      public int compareTo(HLAinteger64Time other) {
         return Long.compare(value, other.getValue());
      }

      @Override
      public int encodedLength() {
         return 8;
      }

      @Override
      public void encode(byte[] buffer, int offset) {
         ByteBuffer.wrap(buffer, offset, 8).putLong(value);
      }

      @Override
      public long getValue() {
         return value;
      }

      @Override
      public boolean equals(Object other) {
         return other instanceof IntegerTime && ((IntegerTime) other).value == value;
      }

      @Override
      public int hashCode() {
         return Long.hashCode(value);
      }

      @Override
      public String toString() {
         return Long.toString(value);
      }
   }

   /** An integer64 interval. */
   public static final class IntegerInterval implements HLAinteger64Interval {
      private static final long serialVersionUID = 1L;
      private final long value;

      public IntegerInterval(long value) {
         this.value = value;
      }

      @Override
      public boolean isZero() {
         return value == 0;
      }

      @Override
      public boolean isEpsilon() {
         return value == 1;
      }

      @Override
      public HLAinteger64Interval add(HLAinteger64Interval other) {
         return new IntegerInterval(value + other.getValue());
      }

      @Override
      public HLAinteger64Interval subtract(HLAinteger64Interval other) {
         return new IntegerInterval(value - other.getValue());
      }

      @Override
      public int compareTo(HLAinteger64Interval other) {
         return Long.compare(value, other.getValue());
      }

      @Override
      public int encodedLength() {
         return 8;
      }

      @Override
      public void encode(byte[] buffer, int offset) {
         ByteBuffer.wrap(buffer, offset, 8).putLong(value);
      }

      @Override
      public long getValue() {
         return value;
      }

      @Override
      public boolean equals(Object other) {
         return other instanceof IntegerInterval && ((IntegerInterval) other).value == value;
      }

      @Override
      public int hashCode() {
         return Long.hashCode(value);
      }

      @Override
      public String toString() {
         return Long.toString(value);
      }
   }

   /** The factory of the integer64 times, named {@code HLAinteger64Time}. */
   public static final class Integer64Factory implements HLAinteger64TimeFactory {
      private static final long serialVersionUID = 1L;

      @Override
      public HLAinteger64Time decodeTime(byte[] buffer, int offset) throws CouldNotDecode {
         return new IntegerTime(bits(buffer, offset));
      }

      @Override
      public HLAinteger64Interval decodeInterval(byte[] buffer, int offset) throws CouldNotDecode {
         return new IntegerInterval(bits(buffer, offset));
      }

      @Override
      public HLAinteger64Time makeInitial() {
         return new IntegerTime(0);
      }

      @Override
      public HLAinteger64Time makeFinal() {
         return new IntegerTime(Long.MAX_VALUE);
      }

      @Override
      public HLAinteger64Time makeTime(long value) {
         return new IntegerTime(value);
      }

      @Override
      public HLAinteger64Interval makeZero() {
         return new IntegerInterval(0);
      }

      @Override
      public HLAinteger64Interval makeEpsilon() {
         return new IntegerInterval(1);
      }

      @Override
      public HLAinteger64Interval makeInterval(long value) {
         return new IntegerInterval(value);
      }

      @Override
      public String getName() {
         return NAME;
      }
   }
}
