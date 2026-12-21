package org.microrti.internal.time;

import hla.rti1516_2025.exceptions.CouldNotDecode;
import hla.rti1516_2025.exceptions.CouldNotEncode;
import java.util.Objects;

/** The encoded form of the standardized time types: 8 bytes, big endian (12.4, Table 21). */
final class BigEndian64 {
   static final int LENGTH = 8;

   private BigEndian64() {
   }

   /** Reads the 8 bytes at {@code offset}; what follows them in the buffer is not looked at. */
   static long read(byte[] buffer, int offset, String what) throws CouldNotDecode {
      Objects.requireNonNull(buffer, "buffer");
      if (offset < 0 || buffer.length - offset < LENGTH) {
         throw new CouldNotDecode(what + ": expected 8 bytes at offset " + offset + ", the buffer has " + buffer.length);
      }
      long bits = 0;
      for (int i = 0; i < LENGTH; i++) {
         bits = bits << 8 | (buffer[offset + i] & 0xFF);
      }
      return bits;
   }

   /** Writes 8 bytes at {@code offset} and nothing else. */
   static void write(long bits, byte[] buffer, int offset, String what) throws CouldNotEncode {
      Objects.requireNonNull(buffer, "buffer");
      if (offset < 0 || buffer.length - offset < LENGTH) {
         throw new CouldNotEncode(what + ": needs 8 bytes at offset " + offset + ", the buffer has " + buffer.length);
      }
      for (int i = 0; i < LENGTH; i++) {
         buffer[offset + i] = (byte) (bits >>> (56 - 8 * i));
      }
   }
}
