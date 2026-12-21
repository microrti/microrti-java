package org.microrti.internal.time;

import hla.rti1516_2025.exceptions.CouldNotEncode;
import hla.rti1516_2025.exceptions.IllegalTimeArithmetic;
import hla.rti1516_2025.time.HLAfloat64Interval;
import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;

/**
 * A logical time interval of the representation {@code HLAfloat64Time} (12.4.2): a double that is not
 * NaN, immutable. An infinite or negative interval is representable; the RTI decides what it accepts.
 * {@code -0.0} keeps its sign in the encoded form and equals {@code 0.0}.
 */
final class Float64Interval implements HLAfloat64Interval {
   private static final long serialVersionUID = 1L;

   static final double ZERO = 0.0;
   /** The smallest positive double (Table 21). */
   static final double EPSILON = Double.MIN_VALUE;

   private final double value;

   /** The caller has refused NaN. */
   Float64Interval(double value) {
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

   /**
    * {@code this + addend}. An addend that is not zero always changes the interval, as the standard
    * interface requires: when rounding would give the same interval back, the result is the next
    * representable interval on the side of the addend. {@code IllegalTimeArithmetic} when the result is
    * not finite.
    */
   @Override
   public HLAfloat64Interval add(HLAfloat64Interval addend) throws IllegalTimeArithmetic {
      return new Float64Interval(TimeMath.addIntervals(value, addend.getValue()));
   }

   /** {@code this - subtrahend}, with the rule of {@link #add(HLAfloat64Interval)}. */
   @Override
   public HLAfloat64Interval subtract(HLAfloat64Interval subtrahend) throws IllegalTimeArithmetic {
      return new Float64Interval(TimeMath.subtractIntervals(value, subtrahend.getValue()));
   }

   @Override
   public int compareTo(HLAfloat64Interval other) {
      return TimeMath.compare(value, other.getValue());
   }

   @Override
   public boolean equals(Object other) {
      return other instanceof Float64Interval && value == ((Float64Interval) other).value;
   }

   @Override
   public int hashCode() {
      return TimeMath.hashCode(value);
   }

   @Override
   public String toString() {
      return Double.toString(value);
   }

   @Override
   public int encodedLength() {
      return BigEndian64.LENGTH;
   }

   @Override
   public void encode(byte[] buffer, int offset) throws CouldNotEncode {
      BigEndian64.write(Double.doubleToRawLongBits(value), buffer, offset, "logical time interval");
   }

   @Override
   public double getValue() {
      return value;
   }

   private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
      in.defaultReadObject();
      if (Double.isNaN(value)) {
         throw new InvalidObjectException("a logical time interval cannot be NaN");
      }
   }
}
