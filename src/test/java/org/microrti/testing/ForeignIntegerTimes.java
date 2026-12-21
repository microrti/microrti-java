package org.microrti.testing;

import hla.rti1516_2025.exceptions.CouldNotDecode;
import hla.rti1516_2025.time.HLAinteger64Interval;
import hla.rti1516_2025.time.HLAinteger64Time;
import hla.rti1516_2025.time.HLAinteger64TimeFactory;
import org.microrti.internal.time.Integer64TimeFactory;

/**
 * A logical time factory of another library, registered under the name {@code HLAinteger64Time}: the RTI
 * ambassador must not take it for its own. It works, so that only its class tells it apart.
 */
public final class ForeignIntegerTimes implements HLAinteger64TimeFactory {
   private static final long serialVersionUID = 1L;

   private final Integer64TimeFactory times = new Integer64TimeFactory();

   @Override
   public HLAinteger64Time decodeTime(byte[] buffer, int offset) throws CouldNotDecode {
      return times.decodeTime(buffer, offset);
   }

   @Override
   public HLAinteger64Interval decodeInterval(byte[] buffer, int offset) throws CouldNotDecode {
      return times.decodeInterval(buffer, offset);
   }

   @Override
   public HLAinteger64Time makeInitial() {
      return times.makeInitial();
   }

   @Override
   public HLAinteger64Time makeFinal() {
      return times.makeFinal();
   }

   @Override
   public HLAinteger64Time makeTime(long value) {
      return times.makeTime(value);
   }

   @Override
   public HLAinteger64Interval makeZero() {
      return times.makeZero();
   }

   @Override
   public HLAinteger64Interval makeEpsilon() {
      return times.makeEpsilon();
   }

   @Override
   public HLAinteger64Interval makeInterval(long value) {
      return times.makeInterval(value);
   }

   @Override
   public String getName() {
      return NAME;
   }
}
