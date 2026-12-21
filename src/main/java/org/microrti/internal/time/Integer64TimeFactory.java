package org.microrti.internal.time;

import hla.rti1516_2025.exceptions.CouldNotDecode;
import hla.rti1516_2025.time.HLAinteger64Interval;
import hla.rti1516_2025.time.HLAinteger64Time;
import hla.rti1516_2025.time.HLAinteger64TimeFactory;

/**
 * The factory of the representation {@code HLAinteger64Time} (12.4.1, 12.11.6.24.2), registered as a
 * service of {@code hla.rti1516_2025.time.LogicalTimeFactory}. It has no state: two instances are equal.
 */
public final class Integer64TimeFactory implements HLAinteger64TimeFactory {
   private static final long serialVersionUID = 1L;

   public Integer64TimeFactory() {
   }

   /**
    * Reads the 8 bytes at {@code offset}; {@code CouldNotDecode} when the buffer does not hold them. What
    * follows them is not looked at.
    */
   @Override
   public HLAinteger64Time decodeTime(byte[] buffer, int offset) throws CouldNotDecode {
      return new Integer64Time(BigEndian64.read(buffer, offset, "logical time"));
   }

   /** As {@link #decodeTime(byte[], int)}. */
   @Override
   public HLAinteger64Interval decodeInterval(byte[] buffer, int offset) throws CouldNotDecode {
      return new Integer64Interval(BigEndian64.read(buffer, offset, "logical time interval"));
   }

   @Override
   public HLAinteger64Time makeInitial() {
      return new Integer64Time(Integer64Time.INITIAL);
   }

   @Override
   public HLAinteger64Time makeFinal() {
      return new Integer64Time(Integer64Time.FINAL);
   }

   @Override
   public HLAinteger64Time makeTime(long value) {
      return new Integer64Time(value);
   }

   @Override
   public HLAinteger64Interval makeZero() {
      return new Integer64Interval(Integer64Interval.ZERO);
   }

   @Override
   public HLAinteger64Interval makeEpsilon() {
      return new Integer64Interval(Integer64Interval.EPSILON);
   }

   @Override
   public HLAinteger64Interval makeInterval(long value) {
      return new Integer64Interval(value);
   }

   @Override
   public String getName() {
      return NAME;
   }

   @Override
   public boolean equals(Object other) {
      return other instanceof Integer64TimeFactory;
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
