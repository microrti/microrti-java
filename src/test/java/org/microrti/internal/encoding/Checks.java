package org.microrti.internal.encoding;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderException;
import java.util.Arrays;
import java.util.function.Supplier;

/** What the tests of this package share: octets written as numbers, and the check of an exact encoding. */
final class Checks {
   /** What surrounds a value in the buffers of {@link #check}: never zero, so that padding is seen. */
   static final byte FILLER = (byte) 0xEE;

   private Checks() {
   }

   /** Octets from numbers, so that a test can write {@code 0xff} without a cast. */
   static byte[] octets(int... values) {
      byte[] octets = new byte[values.length];
      for (int i = 0; i < values.length; i++) {
         octets[i] = (byte) values[i];
      }
      return octets;
   }

   /** Several octet sequences in a row. */
   static byte[] join(byte[]... parts) {
      int length = 0;
      for (byte[] part : parts) {
         length += part.length;
      }
      byte[] joined = new byte[length];
      int at = 0;
      for (byte[] part : parts) {
         System.arraycopy(part, 0, joined, at, part.length);
         at += part.length;
      }
      return joined;
   }

   static String hex(byte[] octets) {
      StringBuilder text = new StringBuilder();
      for (byte octet : octets) {
         if (text.length() > 0) {
            text.append(' ');
         }
         text.append(String.format("%02x", octet & 0xFF));
      }
      return text.toString();
   }

   static byte[] hex(String text) {
      String[] words = text.trim().isEmpty() ? new String[0] : text.trim().split("\\s+");
      byte[] octets = new byte[words.length];
      for (int i = 0; i < words.length; i++) {
         octets[i] = (byte) Integer.parseInt(words[i], 16);
      }
      return octets;
   }

   static void assertOctets(byte[] expected, byte[] actual, String what) {
      assertEquals(hex(expected), hex(actual), what);
   }

   /**
    * Checks an element against its exact encoding by every method of {@link DataElement}, and checks that
    * every proper prefix of the encoding is refused.
    *
    * @param element the element that holds the value
    * @param blank makes an element of the same datatype holding another value, to decode into
    */
   static void check(DataElement element, Supplier<? extends DataElement> blank, int boundary, byte[] expected) {
      check(element, blank, boundary, expected, true);
   }

   /** As {@link #check}, for an encoding of which a proper prefix is an encoding too. */
   static void checkWithoutPrefixes(DataElement element, Supplier<? extends DataElement> blank, int boundary,
                                    byte[] expected) {
      check(element, blank, boundary, expected, false);
   }

   private static void check(DataElement element, Supplier<? extends DataElement> blank, int boundary,
                             byte[] expected, boolean everyPrefixFails) {
      String what = element.toString();
      assertEquals(boundary, element.getOctetBoundary(), "octet boundary of " + what);
      assertOctets(expected, element.toByteArray(), "toByteArray of " + what);
      assertEquals(expected.length, element.getEncodedLength(), "getEncodedLength of " + what);

      // encode(): a wrapper of exactly the encoding, ready to be read from its start.
      ByteWrapper encoded = element.encode();
      assertOctets(expected, encoded.array(), "encode() of " + what);
      assertEquals(0, encoded.getPos(), "position of the wrapper of encode() of " + what);
      assertEquals(expected.length, encoded.remaining(), "octets of the wrapper of encode() of " + what);
      DataElement fromWrapper = blank.get();
      decoded(fromWrapper, encoded);
      assertEquals(0, encoded.remaining());
      assertOctets(expected, fromWrapper.toByteArray(), "re-encoding after decode(encode()) of " + what);

      // encode(ByteWrapper) at an offset that is not aligned: zeros up to the boundary, the encoding, and
      // not one octet more.
      int padding = Wire.padding(1, boundary);
      byte[] buffer = new byte[1 + padding + expected.length + 2];
      Arrays.fill(buffer, FILLER);
      ByteWrapper wrapper = new ByteWrapper(buffer);
      wrapper.advance(1);
      element.encode(wrapper);
      assertEquals(1 + padding + expected.length, wrapper.getPos(), "position after encode(ByteWrapper) of " + what);
      byte[] framed = join(octets(FILLER), new byte[padding], expected, octets(FILLER, FILLER));
      assertOctets(framed, buffer, "encode(ByteWrapper) of " + what + " at offset 1");

      // decode(byte[]): the same instance comes back, holding the value.
      DataElement fromOctets = blank.get();
      assertSame(fromOctets, decoded(fromOctets, expected), "decode(byte[]) returns the element");
      assertOctets(expected, fromOctets.toByteArray(), "re-encoding after decode(byte[]) of " + what);
      assertEquals(boundary, fromOctets.getOctetBoundary());

      // decode(ByteWrapper) at an offset that is not aligned, behind padding that is not zero: the padding
      // is skipped whatever it holds, and the position stops right after the value.
      byte[] dirty = join(octets(FILLER), new byte[padding], expected, octets(FILLER, FILLER));
      Arrays.fill(dirty, 1, 1 + padding, FILLER);
      ByteWrapper source = new ByteWrapper(dirty);
      source.advance(1);
      DataElement fromOffset = blank.get();
      assertSame(fromOffset, decoded(fromOffset, source), "decode(ByteWrapper) returns the element");
      assertEquals(1 + padding + expected.length, source.getPos(), "position after decode(ByteWrapper) of " + what);
      assertOctets(expected, fromOffset.toByteArray(), "re-encoding after decode(ByteWrapper) of " + what);

      // Octets after the value are ignored by decode(byte[]).
      DataElement withTail = blank.get();
      decoded(withTail, join(expected, octets(FILLER, FILLER, FILLER)));
      assertOctets(expected, withTail.toByteArray(), "re-encoding after decoding " + what + " with a tail");

      // A wrapper one octet too short is an EncoderException, never an ArrayIndexOutOfBoundsException.
      if (expected.length > 0) {
         assertThrows(EncoderException.class, () -> element.encode(new ByteWrapper(expected.length - 1)),
            "encode(ByteWrapper) of " + what + " without room");
      }

      // Every truncation is refused.
      if (everyPrefixFails) {
         for (int length = 0; length < expected.length; length++) {
            byte[] prefix = Arrays.copyOf(expected, length);
            assertThrows(DecoderException.class, () -> blank.get().decode(prefix),
               "decoding the first " + length + " octet(s) of " + what);
            assertThrows(DecoderException.class, () -> blank.get().decode(new ByteWrapper(prefix)),
               "decoding the first " + length + " octet(s) of " + what + " from a ByteWrapper");
         }
      }
   }

   /** Decodes, turning the checked exception into a test failure that shows it. */
   static DataElement decoded(DataElement element, byte[] octets) {
      try {
         return element.decode(octets);
      } catch (DecoderException e) {
         throw new AssertionError("decoding " + hex(octets) + " into " + element + " failed: " + e.getMessage(), e);
      }
   }

   static DataElement decoded(DataElement element, ByteWrapper wrapper) {
      try {
         return element.decode(wrapper);
      } catch (DecoderException e) {
         throw new AssertionError("decoding into " + element + " failed: " + e.getMessage(), e);
      }
   }

   /**
    * Decodes octets that may be anything: the element takes them or refuses them with a
    * {@link DecoderException}, and nothing else may come out.
    *
    * @return true if the element took the octets
    */
   static boolean decodesOrRefuses(DataElement element, byte[] octets) {
      try {
         element.decode(octets);
         return true;
      } catch (DecoderException e) {
         if (e.getMessage() == null || e.getMessage().isEmpty()) {
            throw new AssertionError("decoding " + hex(octets) + " was refused without a reason", e);
         }
         return false;
      } catch (RuntimeException | Error e) {
         throw new AssertionError("decoding " + hex(octets) + " threw " + e, e);
      }
   }

   /** The message of the {@link DecoderException} that decoding {@code octets} must throw. */
   static String refusal(DataElement element, byte[] octets) {
      return assertThrows(DecoderException.class, () -> element.decode(octets),
         "decoding " + hex(octets) + " into " + element).getMessage();
   }
}
