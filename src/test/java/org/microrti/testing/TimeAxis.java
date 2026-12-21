package org.microrti.testing;

import hla.rti1516_2025.time.HLAfloat64Interval;
import hla.rti1516_2025.time.HLAfloat64Time;
import hla.rti1516_2025.time.HLAinteger64Interval;
import hla.rti1516_2025.time.HLAinteger64Time;
import hla.rti1516_2025.time.LogicalTime;
import hla.rti1516_2025.time.LogicalTimeInterval;

/**
 * The two logical time representations of the standard, so that one test runs with each of them: whole
 * numbers of both, which a scenario written once names the same way.
 */
public enum TimeAxis {
   FLOAT64("HLAfloat64Time") {
      @Override
      public LogicalTime<?, ?> time(long value) {
         return Times.floatTime(value);
      }

      @Override
      public LogicalTimeInterval<?> interval(long value) {
         return Times.floatInterval(value);
      }

      @Override
      public LogicalTime<?, ?> next(long value) {
         return Times.floatTime(Math.nextUp((double) value));
      }
   },
   INTEGER64("HLAinteger64Time") {
      @Override
      public LogicalTime<?, ?> time(long value) {
         return Times.integerTime(value);
      }

      @Override
      public LogicalTimeInterval<?> interval(long value) {
         return Times.integerInterval(value);
      }

      @Override
      public LogicalTime<?, ?> next(long value) {
         return Times.integerTime(value + 1);
      }
   };

   /** The name of the logical time implementation, as Create Federation Execution takes it. */
   public final String implementation;

   TimeAxis(String implementation) {
      this.implementation = implementation;
   }

   /** The logical time with this value, in this representation. */
   public abstract LogicalTime<?, ?> time(long value);

   /** The interval with this value, in this representation. */
   public abstract LogicalTimeInterval<?> interval(long value);

   /**
    * The smallest logical time beyond this value: the value plus the epsilon of the representation (12.4,
    * Table 21), which is the next whole number or the next floating-point number.
    */
   public abstract LogicalTime<?, ?> next(long value);

   /** The other representation: its times are not logical times of a federation execution with this one. */
   public TimeAxis other() {
      return this == FLOAT64 ? INTEGER64 : FLOAT64;
   }

   /** The value of a logical time of either representation; a fraction is an error of the test. */
   public static long value(LogicalTime<?, ?> time) {
      if (time instanceof HLAinteger64Time) {
         return ((HLAinteger64Time) time).getValue();
      }
      return whole(((HLAfloat64Time) time).getValue());
   }

   /** The value of an interval of either representation; a fraction is an error of the test. */
   public static long value(LogicalTimeInterval<?> interval) {
      if (interval instanceof HLAinteger64Interval) {
         return ((HLAinteger64Interval) interval).getValue();
      }
      return whole(((HLAfloat64Interval) interval).getValue());
   }

   private static long whole(double value) {
      if (value != Math.rint(value)) {
         throw new AssertionError("a whole number was expected: " + value);
      }
      return (long) value;
   }
}
