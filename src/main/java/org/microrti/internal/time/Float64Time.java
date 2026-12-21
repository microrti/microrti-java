package org.microrti.internal.time;

import hla.rti1516_2025.exceptions.CouldNotEncode;
import hla.rti1516_2025.exceptions.IllegalTimeArithmetic;
import hla.rti1516_2025.time.HLAfloat64Interval;
import hla.rti1516_2025.time.HLAfloat64Time;
import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;

/**
 * A logical time of the representation {@code HLAfloat64Time} (12.4.2): a double that is not NaN,
 * immutable. An infinite value and a value below the initial time are representable; the RTI decides
 * what it accepts. {@code -0.0} keeps its sign in the encoded form and equals {@code 0.0}.
 */
final class Float64Time implements HLAfloat64Time {
   private static final long serialVersionUID = 1L;

   static final double INITIAL = 0.0;
   static final double FINAL = Double.MAX_VALUE;

   private final double value;

   /** The caller has refused NaN. */
   Float64Time(double value) {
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

   /**
    * {@code this + val}. An interval that is not zero always changes the time: when rounding would give
    * the same time back, the result is the next representable time on the side of the interval (12.4.2).
    * {@code IllegalTimeArithmetic} when the result is not finite.
    */
   @Override
   public HLAfloat64Time add(HLAfloat64Interval val) throws IllegalTimeArithmetic {
      return new Float64Time(TimeMath.add(value, val.getValue()));
   }

   /** {@code this - val}, with the rule of {@link #add(HLAfloat64Interval)}. */
   @Override
   public HLAfloat64Time subtract(HLAfloat64Interval val) throws IllegalTimeArithmetic {
      return new Float64Time(TimeMath.subtract(value, val.getValue()));
   }

   /**
    * The distance between the two times, never negative.
    *
    * @throws ArithmeticException with an {@code IllegalTimeArithmetic} as its cause, when the distance is
    *         not finite. The standard interface declares no exception here.
    */
   @Override
   public HLAfloat64Interval distance(HLAfloat64Time val) {
      try {
         return new Float64Interval(TimeMath.distance(value, val.getValue()));
      } catch (IllegalTimeArithmetic overflow) {
         throw TimeMath.unchecked(overflow);
      }
   }

   @Override
   public int compareTo(HLAfloat64Time other) {
      return TimeMath.compare(value, other.getValue());
   }

   @Override
   public boolean equals(Object other) {
      return other instanceof Float64Time && value == ((Float64Time) other).value;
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
      BigEndian64.write(Double.doubleToRawLongBits(value), buffer, offset, "logical time");
   }

   @Override
   public double getValue() {
      return value;
   }

   private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
      in.defaultReadObject();
      if (Double.isNaN(value)) {
         throw new InvalidObjectException("a logical time cannot be NaN");
      }
   }
}
