package org.microrti.testing;

import hla.rti1516_2025.time.HLAfloat64Interval;
import hla.rti1516_2025.time.HLAfloat64Time;
import hla.rti1516_2025.time.HLAfloat64TimeFactory;
import hla.rti1516_2025.time.HLAinteger64Interval;
import hla.rti1516_2025.time.HLAinteger64Time;
import hla.rti1516_2025.time.HLAinteger64TimeFactory;
import hla.rti1516_2025.time.LogicalTimeFactoryFactory;

/**
 * Logical times for the tests, made by the factories of the library as a federate finds them: through
 * the service lookup of the standard API.
 */
public final class Times {
   private static final HLAfloat64TimeFactory FLOAT64 =
      LogicalTimeFactoryFactory.getLogicalTimeFactory(HLAfloat64TimeFactory.class);
   private static final HLAinteger64TimeFactory INTEGER64 =
      LogicalTimeFactoryFactory.getLogicalTimeFactory(HLAinteger64TimeFactory.class);

   private Times() {
   }

   public static HLAfloat64Time floatTime(double value) {
      return FLOAT64.makeTime(value);
   }

   public static HLAfloat64Interval floatInterval(double value) {
      return FLOAT64.makeInterval(value);
   }

   public static HLAinteger64Time integerTime(long value) {
      return INTEGER64.makeTime(value);
   }

   public static HLAinteger64Interval integerInterval(long value) {
      return INTEGER64.makeInterval(value);
   }
}
