package org.microrti.internal.time;

import hla.rti1516_2025.exceptions.IllegalTimeArithmetic;

/** The arithmetic of the standardized time types, with the results of the MicroRTI Rust client. */
final class TimeMath {
   private TimeMath() {
   }

   /** {@code a + b}, refused when it does not fit in 64 bits. */
   static long add(long a, long b) throws IllegalTimeArithmetic {
      long sum = a + b;
      if (((a ^ sum) & (b ^ sum)) < 0) {
         throw new IllegalTimeArithmetic(a + " + " + b + " overflows");
      }
      return sum;
   }

   /** {@code a - b}, refused when it does not fit in 64 bits. */
   static long subtract(long a, long b) throws IllegalTimeArithmetic {
      long difference = a - b;
      if (((a ^ b) & (a ^ difference)) < 0) {
         throw new IllegalTimeArithmetic(a + " - " + b + " overflows");
      }
      return difference;
   }

   /** The distance between two values, refused when it does not fit in 64 bits. */
   static long distance(long a, long b) throws IllegalTimeArithmetic {
      long distance = Math.max(a, b) - Math.min(a, b);
      if (distance < 0) {
         throw new IllegalTimeArithmetic("the distance between " + a + " and " + b + " overflows");
      }
      return distance;
   }

   /**
    * A time plus an interval. When rounding gives the time back although the interval is not zero, the
    * result is the neighbour of the time on the side of the interval: an interval that is not zero always
    * changes the time (12.4.2). A result that is not finite is refused.
    */
   static double add(double time, double interval) throws IllegalTimeArithmetic {
      return finite(moved(time, time + interval, interval), time + " + " + interval);
   }

   /** A time minus an interval, with the rule of {@link #add(double, double)}. */
   static double subtract(double time, double interval) throws IllegalTimeArithmetic {
      return finite(moved(time, time - interval, -interval), time + " - " + interval);
   }

   /**
    * An interval plus an interval: the rounded sum, refused when it is not finite, then the rule of
    * {@link #add(double, double)}, which the standard interface asks of intervals too.
    */
   static double addIntervals(double a, double b) throws IllegalTimeArithmetic {
      String operation = a + " + " + b;
      return finite(moved(a, finite(a + b, operation), b), operation);
   }

   /** An interval minus an interval, with the rule of {@link #addIntervals(double, double)}. */
   static double subtractIntervals(double a, double b) throws IllegalTimeArithmetic {
      String operation = a + " - " + b;
      return finite(moved(a, finite(a - b, operation), -b), operation);
   }

   /**
    * {@code result}, unless it is {@code operand} again: then the neighbour of {@code operand} on the side
    * of {@code direction}, when that is not zero.
    */
   private static double moved(double operand, double result, double direction) {
      if (result == operand && direction > 0.0) {
         return Math.nextUp(operand);
      }
      if (result == operand && direction < 0.0) {
         return Math.nextDown(operand);
      }
      return result;
   }

   /** The distance between two values, refused when it is not finite. */
   static double distance(double a, double b) throws IllegalTimeArithmetic {
      return finite(Math.abs(a - b), "the distance between " + a + " and " + b);
   }

   /** Order by value: {@code -0.0} equals {@code 0.0}. */
   static int compare(double a, double b) {
      return a == b ? 0 : Double.compare(a, b);
   }

   /** One hash code for all the values that {@link #compare(double, double)} holds equal. */
   static int hashCode(double value) {
      return Double.hashCode(value == 0.0 ? 0.0 : value);
   }

   /**
    * The form {@code failure} takes where the standard interface declares no exception: an unchecked
    * exception that carries it as its cause.
    */
   static ArithmeticException unchecked(IllegalTimeArithmetic failure) {
      ArithmeticException unchecked = new ArithmeticException(failure.getMessage());
      unchecked.initCause(failure);
      return unchecked;
   }

   private static double finite(double value, String operation) throws IllegalTimeArithmetic {
      if (!Double.isFinite(value)) {
         throw new IllegalTimeArithmetic(operation + " has no finite result");
      }
      return value;
   }
}
