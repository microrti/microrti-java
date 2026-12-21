package org.microrti.internal.time;

import hla.rti1516_2025.exceptions.CouldNotDecode;
import hla.rti1516_2025.exceptions.InvalidLogicalTime;
import hla.rti1516_2025.exceptions.InvalidLogicalTimeInterval;
import hla.rti1516_2025.time.HLAfloat64Interval;
import hla.rti1516_2025.time.HLAfloat64Time;
import hla.rti1516_2025.time.HLAfloat64TimeFactory;

/**
 * The factory of the representation {@code HLAfloat64Time} (12.4.2, 12.11.6.24.2), registered as a
 * service of {@code hla.rti1516_2025.time.LogicalTimeFactory}. It has no state: two instances are equal.
 */
public final class Float64TimeFactory implements HLAfloat64TimeFactory {
   private static final long serialVersionUID = 1L;

   public Float64TimeFactory() {
   }

   /**
    * Reads the 8 bytes at {@code offset}; {@code CouldNotDecode} when the buffer does not hold them or when
    * they are a NaN. What follows them is not looked at.
    */
   @Override
   public HLAfloat64Time decodeTime(byte[] buffer, int offset) throws CouldNotDecode {
      double value = Double.longBitsToDouble(BigEndian64.read(buffer, offset, "logical time"));
      if (Double.isNaN(value)) {
         throw new CouldNotDecode("logical time is NaN");
      }
      return new Float64Time(value);
   }

   /** As {@link #decodeTime(byte[], int)}. */
   @Override
   public HLAfloat64Interval decodeInterval(byte[] buffer, int offset) throws CouldNotDecode {
      double value = Double.longBitsToDouble(BigEndian64.read(buffer, offset, "logical time interval"));
      if (Double.isNaN(value)) {
         throw new CouldNotDecode("logical time interval is NaN");
      }
      return new Float64Interval(value);
   }

   @Override
   public HLAfloat64Time makeInitial() {
      return new Float64Time(Float64Time.INITIAL);
   }

   @Override
   public HLAfloat64Time makeFinal() {
      return new Float64Time(Float64Time.FINAL);
   }

   /**
    * A time of this value.
    *
    * @throws IllegalArgumentException with an {@code InvalidLogicalTime} as its cause, for a NaN. The
    *         standard interface declares no exception here.
    */
   @Override
   public HLAfloat64Time makeTime(double value) {
      if (Double.isNaN(value)) {
         InvalidLogicalTime invalid = new InvalidLogicalTime("a logical time cannot be NaN");
         throw new IllegalArgumentException(invalid.getMessage(), invalid);
      }
      return new Float64Time(value);
   }

   @Override
   public HLAfloat64Interval makeZero() {
      return new Float64Interval(Float64Interval.ZERO);
   }

   @Override
   public HLAfloat64Interval makeEpsilon() {
      return new Float64Interval(Float64Interval.EPSILON);
   }

   /**
    * An interval of this value.
    *
    * @throws IllegalArgumentException with an {@code InvalidLogicalTimeInterval} as its cause, for a NaN.
    *         The standard interface declares no exception here.
    */
   @Override
   public HLAfloat64Interval makeInterval(double value) {
      if (Double.isNaN(value)) {
         InvalidLogicalTimeInterval invalid = new InvalidLogicalTimeInterval("a logical time interval cannot be NaN");
         throw new IllegalArgumentException(invalid.getMessage(), invalid);
      }
      return new Float64Interval(value);
   }

   @Override
   public String getName() {
      return NAME;
   }

   @Override
   public boolean equals(Object other) {
      return other instanceof Float64TimeFactory;
   }

   @Override
   public int hashCode() {
      return NAME.hashCode();
   }

   @Override
   public String toString() {
      return NAME;
   }
}
