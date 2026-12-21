package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;

/**
 * A data element that is not of this implementation: a value of 24 bits in three octets, most significant
 * first, as in the examples of IEEE 1516.2-2025, 4.14.10.5. Its octet boundary is 4 (4.14.10: the smallest
 * power of two whose octets hold the bits).
 *
 * <p>It is written the lazy way a user might: it neither aligns itself nor checks the wrapper, so a short
 * wrapper throws an {@code ArrayIndexOutOfBoundsException}. The constructed elements must cope with both.
 */
final class Triplet implements DataElement {
   private final int boundary;
   private int value;

   Triplet(int value) {
      this(value, 4);
   }

   /** A triplet that claims another octet boundary than the one of its size. */
   Triplet(int value, int boundary) {
      this.value = value;
      this.boundary = boundary;
   }

   int value() {
      return value;
   }

   @Override
   public int getOctetBoundary() {
      return boundary;
   }

   @Override
   public void encode(ByteWrapper byteWrapper) {
      byteWrapper.put(value >>> 16);
      byteWrapper.put(value >>> 8);
      byteWrapper.put(value);
   }

   @Override
   public ByteWrapper encode() {
      ByteWrapper wrapper = new ByteWrapper(3);
      encode(wrapper);
      wrapper.reset();
      return wrapper;
   }

   @Override
   public int getEncodedLength() {
      return 3;
   }

   @Override
   public byte[] toByteArray() {
      return encode().array();
   }

   @Override
   public Triplet decode(ByteWrapper byteWrapper) {
      value = byteWrapper.get() << 16 | byteWrapper.get() << 8 | byteWrapper.get();
      return this;
   }

   @Override
   public Triplet decode(byte[] bytes) {
      return decode(new ByteWrapper(bytes));
   }

   @Override
   public String toString() {
      return "Triplet(" + Integer.toHexString(value) + ")";
   }
}
