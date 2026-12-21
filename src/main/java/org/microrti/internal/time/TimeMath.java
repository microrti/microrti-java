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
    * {@code a + b}. When rounding gives {@code a} back although {@code b} is not zero, the result is the
    * neighbour of {@code a} on the side of {@code b}: a non-zero operand always changes the value
    * (12.4.2). A result that is not finite is refused.
    */
   static double add(double a, double b) throws IllegalTimeArithmetic {
      double sum = a + b;
      if (sum == a && b > 0.0) {
         sum = Math.nextUp(a);
      } else if (sum == a && b < 0.0) {
         sum = Math.nextDown(a);
      }
      return finite(sum, a + " + " + b);
   }

   /** {@code a - b}, with the rule of {@link #add(double, double)}. */
   static double subtract(double a, double b) throws IllegalTimeArithmetic {
      double difference = a - b;
      if (difference == a && b > 0.0) {
         difference = Math.nextDown(a);
      } else if (difference == a && b < 0.0) {
         difference = Math.nextUp(a);
      }
      return finite(difference, a + " - " + b);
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
