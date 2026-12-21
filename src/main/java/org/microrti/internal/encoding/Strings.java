package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderException;
import hla.rti1516_2025.encoding.HLAASCIIstring;
import hla.rti1516_2025.encoding.HLAopaqueData;
import hla.rti1516_2025.encoding.HLAunicodeString;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Strings and opaque data: the variable arrays of characters and of bytes of the standard MIM. Each is an
 * element count on four octets followed by the elements (IEEE 1516.2-2025, 4.14.10.5), with an octet
 * boundary of 4.
 */
final class Strings {
   private Strings() {
   }

   /**
    * HLAASCIIstring: one octet per character.
    *
    * <p>The standard does not say what happens to a character that is not ASCII. Here the value is always
    * ASCII: {@link #setValue(String)} refuses any other character with an {@link EncoderException}, and
    * decoding refuses an octet above 0x7F.
    */
   static final class Ascii extends Element<HLAASCIIstring> implements HLAASCIIstring {
      private String value;

      Ascii(String value) {
         this.value = ascii(value);
      }

      private static String ascii(String text) {
         Objects.requireNonNull(text, "an HLAASCIIstring has no null value");
         for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 0x7F) {
               throw new EncoderException("invalid value for HLAASCIIstring: the character at index " + i
                  + " (U+" + String.format("%04X", (int) text.charAt(i)) + ") is not an ASCII character");
            }
         }
         return text;
      }

      @Override
      public String getValue() {
         return value;
      }

      @Override
      public HLAASCIIstring setValue(String value) {
         this.value = ascii(value);
         return this;
      }

      @Override
      public int getOctetBoundary() {
         return Wire.COUNT_BOUNDARY;
      }

      @Override
      long endFrom(long start) {
         return start + Wire.COUNT_SIZE + value.length();
      }

      @Override
      void write(ByteWrapper wrapper) {
         Wire.putCount(wrapper, value.length());
         Wire.put(wrapper, value.getBytes(StandardCharsets.US_ASCII));
      }

      @Override
      void read(ByteWrapper wrapper) throws DecoderException {
         byte[] octets = Wire.take(wrapper, Wire.getCount(wrapper));
         for (int i = 0; i < octets.length; i++) {
            if (octets[i] < 0) {
               throw new DecoderException("invalid value for HLAASCIIstring: the octet at index " + i + " (0x"
                  + String.format("%02x", octets[i] & 0xFF) + ") is not an ASCII character");
            }
         }
         value = new String(octets, StandardCharsets.US_ASCII);
      }

      @Override
      public String toString() {
         return "HLAASCIIstring(" + value + ")";
      }
   }

   /**
    * HLAunicodeString: UTF-16 code units, each in an HLAoctetPairBE (4.14.4, 4.14.6). The count is in code
    * units, so a character outside the Basic Multilingual Plane counts for two. A byte order mark is an
    * ordinary character.
    *
    * <p>The standard does not say what a receiver does with half of a surrogate pair. Here the value is
    * always well-formed UTF-16: {@link #setValue(String)} refuses an unpaired surrogate with an
    * {@link EncoderException}, and decoding refuses one.
    */
   static final class Unicode extends Element<HLAunicodeString> implements HLAunicodeString {
      private String value;

      Unicode(String value) {
         this.value = wellFormed(value);
      }

      private static String wellFormed(String text) {
         Objects.requireNonNull(text, "an HLAunicodeString has no null value");
         int index = unpairedSurrogate(text);
         if (index >= 0) {
            throw new EncoderException("invalid value for HLAunicodeString: unpaired surrogate 0x"
               + String.format("%04x", (int) text.charAt(index)) + " at index " + index);
         }
         return text;
      }

      /** Index of the first surrogate that is not half of a pair, or -1. */
      private static int unpairedSurrogate(CharSequence text) {
         for (int i = 0; i < text.length(); i++) {
            char unit = text.charAt(i);
            if (Character.isHighSurrogate(unit)) {
               if (i + 1 == text.length() || !Character.isLowSurrogate(text.charAt(i + 1))) {
                  return i;
               }
               i++;
            } else if (Character.isLowSurrogate(unit)) {
               return i;
            }
         }
         return -1;
      }

      @Override
      public String getValue() {
         return value;
      }

      @Override
      public HLAunicodeString setValue(String value) {
         this.value = wellFormed(value);
         return this;
      }

      @Override
      public int getOctetBoundary() {
         return Wire.COUNT_BOUNDARY;
      }

      @Override
      long endFrom(long start) {
         return start + Wire.COUNT_SIZE + 2L * value.length();
      }

      @Override
      void write(ByteWrapper wrapper) {
         Wire.putCount(wrapper, value.length());
         Wire.put(wrapper, value.getBytes(StandardCharsets.UTF_16BE));
      }

      @Override
      void read(ByteWrapper wrapper) throws DecoderException {
         int count = Wire.getCount(wrapper);
         Wire.need(wrapper, 2L * count);
         char[] units = new char[count];
         for (int i = 0; i < count; i++) {
            units[i] = (char) Wire.get(wrapper, 2, true);
         }
         String text = new String(units);
         int index = unpairedSurrogate(text);
         if (index >= 0) {
            throw new DecoderException("invalid value for HLAunicodeString: unpaired surrogate 0x"
               + String.format("%04x", (int) units[index]) + " at index " + index);
         }
         value = text;
      }

      @Override
      public String toString() {
         return "HLAunicodeString(" + value + ")";
      }
   }

   /** HLAopaqueData: octets that are not interpreted. The element keeps its own copy of them. */
   static final class Opaque extends Element<HLAopaqueData> implements HLAopaqueData {
      private byte[] value;

      Opaque(byte[] value) {
         this.value = Objects.requireNonNull(value, "an HLAopaqueData has no null value").clone();
      }

      @Override
      public int size() {
         return value.length;
      }

      @Override
      public byte get(int index) {
         Objects.checkIndex(index, value.length);
         return value[index];
      }

      @Override
      public Iterator<Byte> iterator() {
         byte[] octets = value;
         return new Iterator<>() {
            private int next;

            @Override
            public boolean hasNext() {
               return next < octets.length;
            }

            @Override
            public Byte next() {
               if (next >= octets.length) {
                  throw new NoSuchElementException();
               }
               return octets[next++];
            }
         };
      }

      @Override
      public byte[] getValue() {
         return value.clone();
      }

      @Override
      public HLAopaqueData setValue(byte[] value) {
         this.value = Objects.requireNonNull(value, "an HLAopaqueData has no null value").clone();
         return this;
      }

      @Override
      public int getOctetBoundary() {
         return Wire.COUNT_BOUNDARY;
      }

      @Override
      long endFrom(long start) {
         return start + Wire.COUNT_SIZE + value.length;
      }

      @Override
      void write(ByteWrapper wrapper) {
         Wire.putCount(wrapper, value.length);
         Wire.put(wrapper, value);
      }

      @Override
      void read(ByteWrapper wrapper) throws DecoderException {
         value = Wire.take(wrapper, Wire.getCount(wrapper));
      }

      @Override
      public String toString() {
         return "HLAopaqueData(" + value.length + " octets)";
      }
   }
}
