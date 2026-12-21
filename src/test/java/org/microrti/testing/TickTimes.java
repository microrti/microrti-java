package org.microrti.testing;

import hla.rti1516_2025.exceptions.CouldNotDecode;
import hla.rti1516_2025.exceptions.IllegalTimeArithmetic;
import hla.rti1516_2025.exceptions.InvalidLogicalTime;
import hla.rti1516_2025.exceptions.InvalidLogicalTimeInterval;
import hla.rti1516_2025.time.LogicalTime;
import hla.rti1516_2025.time.LogicalTimeFactory;
import hla.rti1516_2025.time.LogicalTimeInterval;
import java.nio.ByteBuffer;

/**
 * A logical time implementation of a federate's own (4.1.5 of IEEE Std 1516.1-2025), found by its name as a
 * service of the class path ({@code META-INF/services} of the tests): a count of ticks, encoded on twelve
 * bytes, the tag {@code TICK} then the count (big endian), a length no standard time has.
 */
public final class TickTimes implements LogicalTimeFactory<TickTimes.Time, TickTimes.Interval> {
   private static final long serialVersionUID = 1L;

   /** The name of the implementation, which the RTI gives at Join. */
   public static final String NAME = "TestTickTime";

   private static final int TAG = 0x5449434B;

   private static final int LENGTH = 12;

   public static Time time(long ticks) {
      return new Time(ticks);
   }

   public static Interval interval(long ticks) {
      return new Interval(ticks);
   }

   /** The encoded form of a time or an interval of this many ticks. */
   public static byte[] encoded(long ticks) {
      return ByteBuffer.allocate(LENGTH).putInt(TAG).putLong(ticks).array();
   }

   private static long decode(byte[] buffer, int offset) throws CouldNotDecode {
      if (buffer.length - offset != LENGTH) {
         throw new CouldNotDecode("a tick time has " + LENGTH + " bytes, not " + (buffer.length - offset));
      }
      ByteBuffer bytes = ByteBuffer.wrap(buffer, offset, LENGTH);
      if (bytes.getInt() != TAG) {
         throw new CouldNotDecode("not a tick time");
      }
      return bytes.getLong();
   }

   @Override
   public Time decodeTime(byte[] buffer, int offset) throws CouldNotDecode {
      return new Time(decode(buffer, offset));
   }

   @Override
   public Interval decodeInterval(byte[] buffer, int offset) throws CouldNotDecode {
      return new Interval(decode(buffer, offset));
   }

   @Override
   public Time makeInitial() {
      return new Time(0);
   }

   @Override
   public Time makeFinal() {
      return new Time(Long.MAX_VALUE);
   }

   @Override
   public Interval makeZero() {
      return new Interval(0);
   }

   @Override
   public Interval makeEpsilon() {
      return new Interval(1);
   }

   @Override
   public String getName() {
      return NAME;
   }

   /** A number of ticks. */
   public static final class Time implements LogicalTime<Time, Interval> {
      private static final long serialVersionUID = 1L;

      public final long ticks;

      Time(long ticks) {
         this.ticks = ticks;
      }

      @Override
      public boolean isInitial() {
         return ticks == 0;
      }

      @Override
      public boolean isFinal() {
         return ticks == Long.MAX_VALUE;
      }

      @Override
      public Time add(Interval value) throws IllegalTimeArithmetic {
         try {
            return new Time(Math.addExact(ticks, value.ticks));
         } catch (ArithmeticException e) {
            throw new IllegalTimeArithmetic("overflow");
         }
      }

      @Override
      public Time subtract(Interval value) throws IllegalTimeArithmetic {
         try {
            return new Time(Math.subtractExact(ticks, value.ticks));
         } catch (ArithmeticException e) {
            throw new IllegalTimeArithmetic("overflow");
         }
      }

      @Override
      public Interval distance(Time value) throws InvalidLogicalTime {
         return new Interval(Math.abs(ticks - value.ticks));
      }

      @Override
      public int compareTo(Time other) {
         return Long.compare(ticks, other.ticks);
      }

      @Override
      public boolean equals(Object other) {
         return other instanceof Time && ((Time) other).ticks == ticks;
      }

      @Override
      public int hashCode() {
         return Long.hashCode(ticks);
      }

      @Override
      public String toString() {
         return ticks + " ticks";
      }

      @Override
      public int encodedLength() {
         return LENGTH;
      }

      @Override
      public void encode(byte[] buffer, int offset) {
         System.arraycopy(encoded(ticks), 0, buffer, offset, LENGTH);
      }
   }

   /** A distance in ticks. */
   public static final class Interval implements LogicalTimeInterval<Interval> {
      private static final long serialVersionUID = 1L;

      public final long ticks;

      Interval(long ticks) {
         this.ticks = ticks;
      }

      @Override
      public boolean isZero() {
         return ticks == 0;
      }

      @Override
      public boolean isEpsilon() {
         return ticks == 1;
      }

      @Override
      public Interval add(Interval addend) throws IllegalTimeArithmetic, InvalidLogicalTimeInterval {
         return new Interval(ticks + addend.ticks);
      }

      @Override
      public Interval subtract(Interval subtrahend) throws IllegalTimeArithmetic, InvalidLogicalTimeInterval {
         return new Interval(ticks - subtrahend.ticks);
      }

      @Override
      public int compareTo(Interval other) {
         return Long.compare(ticks, other.ticks);
      }

      @Override
      public boolean equals(Object other) {
         return other instanceof Interval && ((Interval) other).ticks == ticks;
      }

      @Override
      public int hashCode() {
         return Long.hashCode(ticks);
      }

      @Override
      public String toString() {
         return ticks + " ticks";
      }

      @Override
      public int encodedLength() {
         return LENGTH;
      }

      @Override
      public void encode(byte[] buffer, int offset) {
         System.arraycopy(encoded(ticks), 0, buffer, offset, LENGTH);
      }
   }
}
