package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.HLAASCIIchar;
import hla.rti1516_2025.encoding.HLAboolean;
import hla.rti1516_2025.encoding.HLAbyte;
import hla.rti1516_2025.encoding.HLAfloat32BE;
import hla.rti1516_2025.encoding.HLAfloat32LE;
import hla.rti1516_2025.encoding.HLAfloat64BE;
import hla.rti1516_2025.encoding.HLAfloat64LE;
import hla.rti1516_2025.encoding.HLAinteger16BE;
import hla.rti1516_2025.encoding.HLAinteger16LE;
import hla.rti1516_2025.encoding.HLAinteger32BE;
import hla.rti1516_2025.encoding.HLAinteger32LE;
import hla.rti1516_2025.encoding.HLAinteger64BE;
import hla.rti1516_2025.encoding.HLAinteger64LE;
import hla.rti1516_2025.encoding.HLAoctet;
import hla.rti1516_2025.encoding.HLAoctetPairBE;
import hla.rti1516_2025.encoding.HLAoctetPairLE;
import hla.rti1516_2025.encoding.HLAunicodeChar;
import hla.rti1516_2025.encoding.HLAunsignedInteger16BE;
import hla.rti1516_2025.encoding.HLAunsignedInteger16LE;
import hla.rti1516_2025.encoding.HLAunsignedInteger32BE;
import hla.rti1516_2025.encoding.HLAunsignedInteger32LE;
import hla.rti1516_2025.encoding.HLAunsignedInteger64BE;
import hla.rti1516_2025.encoding.HLAunsignedInteger64LE;

/**
 * The basic data representations (IEEE 1516.2-2025, 4.14.3) and the simple datatypes built on them
 * (4.14.4, 4.14.5): elements of 1, 2, 4 or 8 octets.
 *
 * <p>The octet boundary of each is its size (4.14.10). The unsigned representations carry their bits in the
 * signed Java type of the same width, as the interfaces of the standard API prescribe.
 */
final class Scalars {
   private Scalars() {
   }

   /** An element of a fixed number of octets, seen as the low bits of a {@code long}. */
   abstract static class Scalar<S extends DataElement> extends Element<S> {
      private final String name;
      private final int size;
      private final boolean bigEndian;

      Scalar(String name, int size, boolean bigEndian) {
         this.name = name;
         this.size = size;
         this.bigEndian = bigEndian;
      }

      /** The value as the low bits of a {@code long}. */
      abstract long bits();

      /** Takes the value from the low bits of a {@code long}. */
      abstract void bits(long bits) throws DecoderException;

      /** The value, for {@link #toString()}. */
      abstract Object boxed();

      @Override
      public final int getOctetBoundary() {
         return size;
      }

      @Override
      final long endFrom(long start) {
         return start + size;
      }

      @Override
      final void write(ByteWrapper wrapper) {
         Wire.put(wrapper, bits(), size, bigEndian);
      }

      @Override
      final void read(ByteWrapper wrapper) throws DecoderException {
         bits(Wire.get(wrapper, size, bigEndian));
      }

      @Override
      public final String toString() {
         return name + "(" + boxed() + ")";
      }
   }

   /** One octet carried in a {@code byte}. */
   abstract static class OfByte<S extends DataElement> extends Scalar<S> {
      private byte value;

      OfByte(String name, byte value) {
         super(name, 1, true);
         this.value = value;
      }

      public final byte getValue() {
         return value;
      }

      public final S setValue(byte value) {
         this.value = value;
         return self();
      }

      @Override
      final long bits() {
         return value;
      }

      @Override
      final void bits(long bits) {
         value = (byte) bits;
      }

      @Override
      final Object boxed() {
         return value;
      }
   }

   /** Two octets carried in a {@code short}. */
   abstract static class OfShort<S extends DataElement> extends Scalar<S> {
      private short value;

      OfShort(String name, boolean bigEndian, short value) {
         super(name, 2, bigEndian);
         this.value = value;
      }

      public final short getValue() {
         return value;
      }

      public final S setValue(short value) {
         this.value = value;
         return self();
      }

      @Override
      final long bits() {
         return value;
      }

      @Override
      final void bits(long bits) {
         value = (short) bits;
      }

      @Override
      final Object boxed() {
         return value;
      }
   }

   /** Four octets carried in an {@code int}. */
   abstract static class OfInt<S extends DataElement> extends Scalar<S> {
      private int value;

      OfInt(String name, boolean bigEndian, int value) {
         super(name, 4, bigEndian);
         this.value = value;
      }

      public final int getValue() {
         return value;
      }

      public final S setValue(int value) {
         this.value = value;
         return self();
      }

      @Override
      final long bits() {
         return value;
      }

      @Override
      final void bits(long bits) {
         value = (int) bits;
      }

      @Override
      final Object boxed() {
         return value;
      }
   }

   /** Eight octets carried in a {@code long}. */
   abstract static class OfLong<S extends DataElement> extends Scalar<S> {
      private long value;

      OfLong(String name, boolean bigEndian, long value) {
         super(name, 8, bigEndian);
         this.value = value;
      }

      public final long getValue() {
         return value;
      }

      public final S setValue(long value) {
         this.value = value;
         return self();
      }

      @Override
      final long bits() {
         return value;
      }

      @Override
      final void bits(long bits) {
         value = bits;
      }

      @Override
      final Object boxed() {
         return value;
      }
   }

   /** An IEEE 754 single precision number. Its bit pattern travels unchanged, a NaN keeps its payload. */
   abstract static class OfFloat<S extends DataElement> extends Scalar<S> {
      private float value;

      OfFloat(String name, boolean bigEndian, float value) {
         super(name, 4, bigEndian);
         this.value = value;
      }

      public final float getValue() {
         return value;
      }

      public final S setValue(float value) {
         this.value = value;
         return self();
      }

      @Override
      final long bits() {
         return Float.floatToRawIntBits(value);
      }

      @Override
      final void bits(long bits) {
         value = Float.intBitsToFloat((int) bits);
      }

      @Override
      final Object boxed() {
         return value;
      }
   }

   /** An IEEE 754 double precision number. Its bit pattern travels unchanged, a NaN keeps its payload. */
   abstract static class OfDouble<S extends DataElement> extends Scalar<S> {
      private double value;

      OfDouble(String name, boolean bigEndian, double value) {
         super(name, 8, bigEndian);
         this.value = value;
      }

      public final double getValue() {
         return value;
      }

      public final S setValue(double value) {
         this.value = value;
         return self();
      }

      @Override
      final long bits() {
         return Double.doubleToRawLongBits(value);
      }

      @Override
      final void bits(long bits) {
         value = Double.longBitsToDouble(bits);
      }

      @Override
      final Object boxed() {
         return value;
      }
   }

   static final class Octet extends OfByte<HLAoctet> implements HLAoctet {
      Octet(byte value) {
         super("HLAoctet", value);
      }
   }

   /** HLAbyte: an uninterpreted octet (table of simple datatypes, 4.14.4). */
   static final class PlainByte extends OfByte<HLAbyte> implements HLAbyte {
      PlainByte(byte value) {
         super("HLAbyte", value);
      }
   }

   /** HLAASCIIchar: one character in an octet. The value is carried as it is, also above 0x7F. */
   static final class AsciiChar extends OfByte<HLAASCIIchar> implements HLAASCIIchar {
      AsciiChar(byte value) {
         super("HLAASCIIchar", value);
      }
   }

   static final class OctetPairBE extends OfShort<HLAoctetPairBE> implements HLAoctetPairBE {
      OctetPairBE(short value) {
         super("HLAoctetPairBE", true, value);
      }
   }

   static final class OctetPairLE extends OfShort<HLAoctetPairLE> implements HLAoctetPairLE {
      OctetPairLE(short value) {
         super("HLAoctetPairLE", false, value);
      }
   }

   /** HLAunicodeChar: one UTF-16 code unit in an HLAoctetPairBE (4.14.4). */
   static final class UnicodeChar extends OfShort<HLAunicodeChar> implements HLAunicodeChar {
      UnicodeChar(short value) {
         super("HLAunicodeChar", true, value);
      }
   }

   static final class Integer16BE extends OfShort<HLAinteger16BE> implements HLAinteger16BE {
      Integer16BE(short value) {
         super("HLAinteger16BE", true, value);
      }
   }

   static final class Integer16LE extends OfShort<HLAinteger16LE> implements HLAinteger16LE {
      Integer16LE(short value) {
         super("HLAinteger16LE", false, value);
      }
   }

   static final class UnsignedInteger16BE extends OfShort<HLAunsignedInteger16BE> implements HLAunsignedInteger16BE {
      UnsignedInteger16BE(short value) {
         super("HLAunsignedInteger16BE", true, value);
      }
   }

   static final class UnsignedInteger16LE extends OfShort<HLAunsignedInteger16LE> implements HLAunsignedInteger16LE {
      UnsignedInteger16LE(short value) {
         super("HLAunsignedInteger16LE", false, value);
      }
   }

   static final class Integer32BE extends OfInt<HLAinteger32BE> implements HLAinteger32BE {
      Integer32BE(int value) {
         super("HLAinteger32BE", true, value);
      }
   }

   static final class Integer32LE extends OfInt<HLAinteger32LE> implements HLAinteger32LE {
      Integer32LE(int value) {
         super("HLAinteger32LE", false, value);
      }
   }

   static final class UnsignedInteger32BE extends OfInt<HLAunsignedInteger32BE> implements HLAunsignedInteger32BE {
      UnsignedInteger32BE(int value) {
         super("HLAunsignedInteger32BE", true, value);
      }
   }

   static final class UnsignedInteger32LE extends OfInt<HLAunsignedInteger32LE> implements HLAunsignedInteger32LE {
      UnsignedInteger32LE(int value) {
         super("HLAunsignedInteger32LE", false, value);
      }
   }

   static final class Integer64BE extends OfLong<HLAinteger64BE> implements HLAinteger64BE {
      Integer64BE(long value) {
         super("HLAinteger64BE", true, value);
      }
   }

   static final class Integer64LE extends OfLong<HLAinteger64LE> implements HLAinteger64LE {
      Integer64LE(long value) {
         super("HLAinteger64LE", false, value);
      }
   }

   static final class UnsignedInteger64BE extends OfLong<HLAunsignedInteger64BE> implements HLAunsignedInteger64BE {
      UnsignedInteger64BE(long value) {
         super("HLAunsignedInteger64BE", true, value);
      }
   }

   static final class UnsignedInteger64LE extends OfLong<HLAunsignedInteger64LE> implements HLAunsignedInteger64LE {
      UnsignedInteger64LE(long value) {
         super("HLAunsignedInteger64LE", false, value);
      }
   }

   static final class Float32BE extends OfFloat<HLAfloat32BE> implements HLAfloat32BE {
      Float32BE(float value) {
         super("HLAfloat32BE", true, value);
      }
   }

   static final class Float32LE extends OfFloat<HLAfloat32LE> implements HLAfloat32LE {
      Float32LE(float value) {
         super("HLAfloat32LE", false, value);
      }
   }

   static final class Float64BE extends OfDouble<HLAfloat64BE> implements HLAfloat64BE {
      Float64BE(double value) {
         super("HLAfloat64BE", true, value);
      }
   }

   static final class Float64LE extends OfDouble<HLAfloat64LE> implements HLAfloat64LE {
      Float64LE(double value) {
         super("HLAfloat64LE", false, value);
      }
   }

   /**
    * HLAboolean: the enumerated datatype of the standard MIM, HLAfalse = 0 and HLAtrue = 1 in an
    * HLAinteger32BE. Any other number is refused when decoding.
    */
   static final class Bool extends Scalar<HLAboolean> implements HLAboolean {
      private boolean value;

      Bool(boolean value) {
         super("HLAboolean", 4, true);
         this.value = value;
      }

      @Override
      public boolean getValue() {
         return value;
      }

      @Override
      public HLAboolean setValue(boolean value) {
         this.value = value;
         return this;
      }

      @Override
      long bits() {
         return value ? 1 : 0;
      }

      @Override
      void bits(long bits) throws DecoderException {
         int number = (int) bits;
         if (number != 0 && number != 1) {
            throw new DecoderException("invalid value for HLAboolean: " + number
               + " is neither HLAfalse (0) nor HLAtrue (1)");
         }
         value = number == 1;
      }

      @Override
      Object boxed() {
         return value ? "HLAtrue" : "HLAfalse";
      }
   }
}
