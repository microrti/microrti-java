package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DecoderException;

/**
 * How many array elements without octets (a record without fields, an array without elements of a fixed
 * size) one decoding may produce.
 *
 * <p>The count of a variable array of such elements is all there is of them in the encoding (IEEE
 * 1516.2-2025, 4.14.10.5): nothing but a limit of the implementation bounds what four octets claim. The limit
 * is the one of the Rust crates of MicroRTI, and belongs to the outermost value: the elements of nested
 * arrays, fixed arrays included, and of the alternatives of extendable variant records count together.
 *
 * <p>The count is kept by thread rather than handed from element to element, so that it also holds across an
 * element of another implementation that decodes elements of this package inside a value.
 */
final class EmptyElements {
   /** The most elements without octets in one value. */
   static final int MOST = 65_536;

   /** Of the decoding of this thread: how many decodings are nested, and how many elements are left. */
   private static final ThreadLocal<int[]> DECODING = ThreadLocal.withInitial(() -> new int[2]);

   private EmptyElements() {
   }

   /** Begins the decoding of a value, outermost or inside another one; {@link #end} must follow. */
   static void begin() {
      int[] decoding = DECODING.get();
      if (decoding[0]++ == 0) {
         decoding[1] = MOST;
      }
   }

   static void end() {
      DECODING.get()[0]--;
   }

   /** How many more elements without octets the decoding in progress may produce. */
   static int left() {
      return DECODING.get()[1];
   }

   /** Counts the element of an array whose decoding started at the position {@code start} of the wrapper. */
   static void count(ByteWrapper wrapper, int start) throws DecoderException {
      if (wrapper.getPos() == start && --DECODING.get()[1] < 0) {
         throw new DecoderException("more than " + MOST + " elements without octets in one value");
      }
   }
}
