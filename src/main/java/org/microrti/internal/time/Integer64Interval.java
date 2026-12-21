package org.microrti.internal.time;

import hla.rti1516_2025.exceptions.CouldNotEncode;
import hla.rti1516_2025.exceptions.IllegalTimeArithmetic;
import hla.rti1516_2025.time.HLAinteger64Interval;

/**
 * A logical time interval of the representation {@code HLAinteger64Time} (12.4.1): a 64-bit signed
 * integer, immutable. A negative interval is representable; the RTI decides what it accepts.
 */
final class Integer64Interval implements HLAinteger64Interval {
   private static final long serialVersionUID = 1L;

   static final long ZERO = 0;
   static final long EPSILON = 1;

   private final long value;

   Integer64Interval(long value) {
      this.value = value;
   }

   @Override
   public boolean isZero() {
      return value == ZERO;
   }

   @Override
   public boolean isEpsilon() {
      return value == EPSILON;
   }

   /** {@code this + addend}; {@code IllegalTimeArithmetic} when the sum does not fit in 64 bits. */
   @Override
   public HLAinteger64Interval add(HLAinteger64Interval addend) throws IllegalTimeArithmetic {
      return new Integer64Interval(TimeMath.add(value, addend.getValue()));
   }

   /** {@code this - subtrahend}; {@code IllegalTimeArithmetic} when the difference does not fit in 64 bits. */
   @Override
   public HLAinteger64Interval subtract(HLAinteger64Interval subtrahend) throws IllegalTimeArithmetic {
      return new Integer64Interval(TimeMath.subtract(value, subtrahend.getValue()));
   }

   @Override
   public int compareTo(HLAinteger64Interval other) {
      return Long.compare(value, other.getValue());
   }

   @Override
   public boolean equals(Object other) {
      return other instanceof Integer64Interval && value == ((Integer64Interval) other).value;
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
      BigEndian64.write(value, buffer, offset, "logical time interval");
   }

   @Override
   public long getValue() {
      return value;
   }
}
