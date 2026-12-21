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
    * The form {@code failure} takes where the standard interface declares no exception: an unchecked
    * exception that carries it as its cause.
    */
   static ArithmeticException unchecked(IllegalTimeArithmetic failure) {
      ArithmeticException unchecked = new ArithmeticException(failure.getMessage());
      unchecked.initCause(failure);
      return unchecked;
   }
}
