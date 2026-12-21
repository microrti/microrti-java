package org.microrti.internal.time;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.microrti.internal.time.TestSupport.bytes;
import static org.microrti.internal.time.TestSupport.hex;

import hla.rti1516_2025.exceptions.RTIexception;
import hla.rti1516_2025.time.LogicalTime;
import hla.rti1516_2025.time.LogicalTimeFactory;
import hla.rti1516_2025.time.LogicalTimeFactoryFactory;
import hla.rti1516_2025.time.LogicalTimeInterval;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The answers of the MicroRTI Rust client, replayed through the standard interfaces: same bytes, same
 * results, same exceptions. {@code rust-vectors.txt} was printed by a program calling the published crate
 * {@code microrti-core}; its header says how.
 */
class RustVectorsTest {
   private static final String VECTORS = "rust-vectors.txt";

   /** How many vectors were replayed, and how many of them this client answers differently on purpose. */
   private static final class Tally {
      int replayed;
      int moved;
      final List<String> differences = new ArrayList<>();
   }

   @Test
   void theIntegerTimeAnswersLikeTheRustClient() throws Exception {
      Tally tally = replay("HLAinteger64Time");
      assertEquals(List.of(), tally.differences);
      assertEquals(451, tally.replayed);
      assertEquals(0, tally.moved);
   }

   @Test
   void theFloatTimeAnswersLikeTheRustClient() throws Exception {
      Tally tally = replay("HLAfloat64Time");
      assertEquals(List.of(), tally.differences);
      assertEquals(1104, tally.replayed);
      // The interval sums and differences that rounding absorbs: see expected().
      assertEquals(56, tally.moved);
   }

   private static Tally replay(String representation) throws Exception {
      LogicalTimeFactory<?, ?> factory = LogicalTimeFactoryFactory.getLogicalTimeFactory(representation);
      assertNotNull(factory, representation);
      Tally tally = new Tally();
      InputStream resource = RustVectorsTest.class.getResourceAsStream(VECTORS);
      assertNotNull(resource, VECTORS);
      try (BufferedReader reader = new BufferedReader(new InputStreamReader(resource, StandardCharsets.US_ASCII))) {
         for (String line = reader.readLine(); line != null; line = reader.readLine()) {
            if (line.startsWith("#") || !line.startsWith(representation + " ")) {
               continue;
            }
            String[] sides = line.split(" = ");
            String[] words = sides[0].split(" ");
            String operation = words[1];
            String[] operands = Arrays.copyOfRange(words, 2, words.length);
            String expected = expected(representation, operation, operands, sides[1]);
            String actual = outcome(factory, operation, operands);
            tally.replayed++;
            if (!expected.equals(sides[1])) {
               tally.moved++;
            }
            if (!expected.equals(actual)) {
               tally.differences.add(line + ", here " + actual + (expected.equals(sides[1]) ? "" : " for " + expected));
            }
         }
      }
      return tally;
   }

   /**
    * What this client answers where the Rust client answers {@code rust}: the same, with one exception. An
    * interval plus or minus an interval that is not zero differs from the first interval, as the standard
    * interface requires of {@code LogicalTimeInterval}: where rounding makes the Rust client return the
    * first operand, this client returns its neighbour on the side of the operation, or fails with
    * {@code IllegalTimeArithmetic} when that neighbour is not finite.
    */
   private static String expected(String representation, String operation, String[] operands, String rust) {
      boolean add = operation.equals("interval-add");
      boolean floatIntervals =
            representation.equals("HLAfloat64Time") && (add || operation.equals("interval-subtract"));
      if (!floatIntervals || !rust.matches("[0-9a-f]{16}")) {
         return rust;
      }
      double first = number(operands[0]);
      double second = number(operands[1]);
      if (number(rust) != first || second == 0.0) {
         return rust;
      }
      double neighbour = add == (second > 0.0) ? Math.nextUp(first) : Math.nextDown(first);
      return Double.isInfinite(neighbour)
            ? "IllegalTimeArithmetic"
            : String.format("%016x", Double.doubleToRawLongBits(neighbour));
   }

   private static double number(String encoded) {
      return Double.longBitsToDouble(Long.parseUnsignedLong(encoded, 16));
   }

   /** The outcome of one operation, written as the vectors write it. */
   private static <T extends LogicalTime<T, U>, U extends LogicalTimeInterval<U>> String outcome(
         LogicalTimeFactory<T, U> factory, String operation, String[] operands) throws Exception {
      try {
         switch (operation) {
            case "initial":
               return encoded(factory.makeInitial());
            case "final":
               return encoded(factory.makeFinal());
            case "zero":
               return encoded(factory.makeZero());
            case "epsilon":
               return encoded(factory.makeEpsilon());
            case "decode-time":
               return encoded(factory.decodeTime(bytes(operands[0]), 0));
            case "decode-interval":
               return encoded(factory.decodeInterval(bytes(operands[0]), 0));
            case "time-is-initial":
               return String.valueOf(time(factory, operands[0]).isInitial());
            case "time-is-final":
               return String.valueOf(time(factory, operands[0]).isFinal());
            case "interval-is-zero":
               return String.valueOf(interval(factory, operands[0]).isZero());
            case "interval-is-epsilon":
               return String.valueOf(interval(factory, operands[0]).isEpsilon());
            case "time-add":
               return encoded(time(factory, operands[0]).add(interval(factory, operands[1])));
            case "time-subtract":
               return encoded(time(factory, operands[0]).subtract(interval(factory, operands[1])));
            case "time-distance":
               try {
                  return encoded(time(factory, operands[0]).distance(time(factory, operands[1])));
               } catch (ArithmeticException unchecked) {
                  // The standard types declare no exception for a distance: the standard one is the cause.
                  return ((RTIexception) unchecked.getCause()).name();
               }
            case "time-compare":
               return order(time(factory, operands[0]), time(factory, operands[1]));
            case "interval-add":
               return encoded(interval(factory, operands[0]).add(interval(factory, operands[1])));
            case "interval-subtract":
               return encoded(interval(factory, operands[0]).subtract(interval(factory, operands[1])));
            case "interval-compare":
               return order(interval(factory, operands[0]), interval(factory, operands[1]));
            default:
               return "an operation this test does not know";
         }
      } catch (RTIexception refused) {
         return refused.name();
      }
   }

   private static <T extends LogicalTime<T, U>, U extends LogicalTimeInterval<U>> T time(
         LogicalTimeFactory<T, U> factory, String encoded) throws Exception {
      return factory.decodeTime(bytes(encoded), 0);
   }

   private static <T extends LogicalTime<T, U>, U extends LogicalTimeInterval<U>> U interval(
         LogicalTimeFactory<T, U> factory, String encoded) throws Exception {
      return factory.decodeInterval(bytes(encoded), 0);
   }

   private static String encoded(LogicalTime<?, ?> time) throws Exception {
      byte[] buffer = new byte[time.encodedLength()];
      time.encode(buffer, 0);
      return hex(buffer);
   }

   private static String encoded(LogicalTimeInterval<?> interval) throws Exception {
      byte[] buffer = new byte[interval.encodedLength()];
      interval.encode(buffer, 0);
      return hex(buffer);
   }

   /** The order of two values; equals and hashCode have to agree with it. */
   private static <V extends Comparable<V>> String order(V first, V second) {
      int order = first.compareTo(second);
      if (first.equals(second) != (order == 0)) {
         return "equals that disagrees with compareTo";
      }
      if (order == 0 && first.hashCode() != second.hashCode()) {
         return "equal values with two hash codes";
      }
      return order < 0 ? "less" : order == 0 ? "equal" : "greater";
   }
}
