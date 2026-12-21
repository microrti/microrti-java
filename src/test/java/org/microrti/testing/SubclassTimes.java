package org.microrti.testing;

import hla.rti1516_2025.time.LogicalTime;
import hla.rti1516_2025.time.LogicalTimeFactory;
import java.nio.ByteBuffer;

/**
 * A logical time implementation of a federate whose factory makes its initial time of a subclass of its
 * other times, and its zero interval null: a factory may, and its times are still its own. Eight bytes, a
 * signed count. Registered only by the tests that name it.
 */
public final class SubclassTimes implements LogicalTimeFactory<SubclassTimes.Time, TickTimes.Interval> {
   private static final long serialVersionUID = 1L;

   public static final String NAME = "TestSubclassTime";

   /** A count, eight bytes big endian. */
   public static class Time implements LogicalTime<Time, TickTimes.Interval> {
      private static final long serialVersionUID = 1L;

      public final long value;

      Time(long value) {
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
      public Time add(TickTimes.Interval interval) {
         return new Time(value + interval.ticks);
      }

      @Override
      public Time subtract(TickTimes.Interval interval) {
         return new Time(value - interval.ticks);
      }

      @Override
      public TickTimes.Interval distance(Time other) {
         return TickTimes.interval(Math.abs(value - other.value));
      }

      @Override
      public int compareTo(Time other) {
         return Long.compare(value, other.value);
      }

      @Override
      public boolean equals(Object other) {
         return other instanceof Time && ((Time) other).value == value;
      }

      @Override
      public int hashCode() {
         return Long.hashCode(value);
      }

      @Override
      public String toString() {
         return Long.toString(value);
      }

      @Override
      public int encodedLength() {
         return 8;
      }

      @Override
      public void encode(byte[] buffer, int offset) {
         ByteBuffer.wrap(buffer, offset, 8).putLong(value);
      }
   }

   /** The initial time, of its own class. */
   public static final class Initial extends Time {
      private static final long serialVersionUID = 1L;

      Initial() {
         super(0);
      }
   }

   public Time makeTime(long value) {
      return new Time(value);
   }

   @Override
   public Time decodeTime(byte[] buffer, int offset) {
      return new Time(ByteBuffer.wrap(buffer, offset, 8).getLong());
   }

   @Override
   public TickTimes.Interval decodeInterval(byte[] buffer, int offset) {
      return TickTimes.interval(ByteBuffer.wrap(buffer, offset, 8).getLong());
   }

   @Override
   public Time makeInitial() {
      return new Initial();
   }

   @Override
   public Time makeFinal() {
      return new Time(Long.MAX_VALUE);
   }

   @Override
   public TickTimes.Interval makeZero() {
      return null;
   }

   @Override
   public TickTimes.Interval makeEpsilon() {
      return TickTimes.interval(1);
   }

   @Override
   public String getName() {
      return NAME;
   }
}
