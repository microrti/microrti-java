package org.microrti.internal.time;

import hla.rti1516_2025.exceptions.CouldNotEncode;
import hla.rti1516_2025.exceptions.IllegalTimeArithmetic;
import hla.rti1516_2025.time.HLAinteger64Interval;
import hla.rti1516_2025.time.HLAinteger64Time;

/**
 * A logical time of the representation {@code HLAinteger64Time} (12.4.1): a 64-bit signed integer,
 * immutable. Values below the initial time are representable; the RTI decides what it accepts.
 */
final class Integer64Time implements HLAinteger64Time {
   private static final long serialVersionUID = 1L;

   static final long INITIAL = 0;
   static final long FINAL = Long.MAX_VALUE;

   private final long value;

   Integer64Time(long value) {
      this.value = value;
   }

   @Override
   public boolean isInitial() {
      return value == INITIAL;
   }

   @Override
   public boolean isFinal() {
      return value == FINAL;
   }

   /** {@code this + val}; {@code IllegalTimeArithmetic} when the sum does not fit in 64 bits. */
   @Override
   public HLAinteger64Time add(HLAinteger64Interval val) throws IllegalTimeArithmetic {
      return new Integer64Time(TimeMath.add(value, val.getValue()));
   }

   /** {@code this - val}; {@code IllegalTimeArithmetic} when the difference does not fit in 64 bits. */
   @Override
   public HLAinteger64Time subtract(HLAinteger64Interval val) throws IllegalTimeArithmetic {
      return new Integer64Time(TimeMath.subtract(value, val.getValue()));
   }

   /**
    * The distance between the two times, never negative.
    *
    * @throws ArithmeticException with an {@code IllegalTimeArithmetic} as its cause, when the distance
    *         does not fit in 64 bits (one of the times is below the initial time). The standard interface
    *         declares no exception here.
    */
   @Override
   public HLAinteger64Interval distance(HLAinteger64Time val) {
      try {
         return new Integer64Interval(TimeMath.distance(value, val.getValue()));
      } catch (IllegalTimeArithmetic overflow) {
         throw TimeMath.unchecked(overflow);
      }
   }

   @Override
   public int compareTo(HLAinteger64Time other) {
      return Long.compare(value, other.getValue());
   }

   @Override
   public boolean equals(Object other) {
      return other instanceof Integer64Time && value == ((Integer64Time) other).value;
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
      return BigEndian64.LENGTH;
   }

   @Override
   public void encode(byte[] buffer, int offset) throws CouldNotEncode {
      BigEndian64.write(value, buffer, offset, "logical time");
   }

   @Override
   public long getValue() {
      return value;
   }
}
