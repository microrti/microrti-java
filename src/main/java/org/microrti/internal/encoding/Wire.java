package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderException;

/**
 * What every element does to a {@link ByteWrapper}: padding, bounded reads and writes, element counts.
 *
 * <p>Offsets are counted from the start of the outermost value, which is the origin of the wrapper (the
 * position {@link ByteWrapper#reset()} goes back to): the padding rules of IEEE 1516.2-2025, 4.14.10 are
 * relative to it, and {@link ByteWrapper#align(int)} counts from it as well.
 *
 * <p>Nothing here lets an {@code ArrayIndexOutOfBoundsException} of the wrapper escape: room is checked
 * before every write ({@link EncoderException}) and every read ({@link DecoderException}).
 */
final class Wire {
   /** Octet boundary of an element count and of the length field of an extendable variant record. */
   static final int COUNT_BOUNDARY = 4;

   /** Size in octets of an element count. */
   static final int COUNT_SIZE = 4;

   private Wire() {
   }

   /**
    * Octets between the origin of the wrapper and its position.
    *
    * <p>The wrapper does not show its origin; going back to it and forward again does, and leaves the wrapper
    * as it was.
    */
   static int offset(ByteWrapper wrapper) {
      int position = wrapper.getPos();
      wrapper.reset();
      int origin = wrapper.getPos();
      wrapper.advance(position - origin);
      return position - origin;
   }

   /** Padding octets needed at {@code offset} to reach the next multiple of {@code boundary}. */
   static int padding(long offset, int boundary) {
      if (boundary <= 1) {
         return 0;
      }
      int beyond = (int) (offset % boundary);
      return beyond == 0 ? 0 : boundary - beyond;
   }

   /** The first multiple of {@code boundary} at or after {@code offset}. */
   static long aligned(long offset, int boundary) {
      return offset + padding(offset, boundary);
   }

   /** The larger of two octet boundaries, at least 1. */
   static int larger(int left, int right) {
      return Math.max(1, Math.max(left, right));
   }

   /** An encoded length as the {@code int} the interfaces return. */
   static int length(long length) {
      if (length > Integer.MAX_VALUE) {
         throw new EncoderException("an encoding of " + length + " octets is longer than a byte array can be");
      }
      return (int) length;
   }

   /** Fails unless {@code length} octets can be written. */
   static void room(ByteWrapper wrapper, int length) {
      if (length > wrapper.remaining()) {
         throw new EncoderException("the ByteWrapper is too short: " + length + " octet(s) to write at offset "
            + offset(wrapper) + ", room for " + wrapper.remaining());
      }
   }

   /** Fails unless {@code length} octets can be read. */
   static void need(ByteWrapper wrapper, long length) throws DecoderException {
      if (length > wrapper.remaining()) {
         throw new TruncatedInput("truncated input: " + length + " octet(s) needed at offset " + offset(wrapper)
            + ", " + wrapper.remaining() + " remaining");
      }
   }

   /** Writes zero octets up to the next multiple of {@code boundary} (4.14.10: padding is zeros). */
   static void pad(ByteWrapper wrapper, int boundary) {
      int padding = padding(offset(wrapper), boundary);
      room(wrapper, padding);
      for (int i = 0; i < padding; i++) {
         wrapper.put(0);
      }
   }

   /**
    * Skips the padding up to the next multiple of {@code boundary}, whatever it holds: 4.14.10 requires zeros
    * of the sender and says nothing of a receiver that finds other octets.
    */
   static void skip(ByteWrapper wrapper, int boundary) throws DecoderException {
      int padding = padding(offset(wrapper), boundary);
      need(wrapper, padding);
      wrapper.advance(padding);
   }

   /** Writes the {@code size} low octets of {@code bits}, most significant first if {@code bigEndian}. */
   static void put(ByteWrapper wrapper, long bits, int size, boolean bigEndian) {
      room(wrapper, size);
      for (int i = 0; i < size; i++) {
         int shift = 8 * (bigEndian ? size - 1 - i : i);
         wrapper.put((int) (bits >>> shift) & 0xFF);
      }
   }

   /** Reads {@code size} octets as the low bits of a {@code long}, most significant first if {@code bigEndian}. */
   static long get(ByteWrapper wrapper, int size, boolean bigEndian) throws DecoderException {
      need(wrapper, size);
      long bits = 0;
      for (int i = 0; i < size; i++) {
         int shift = 8 * (bigEndian ? size - 1 - i : i);
         bits |= (long) wrapper.get() << shift;
      }
      return bits;
   }

   /** Writes octets as they are. */
   static void put(ByteWrapper wrapper, byte[] octets) {
      room(wrapper, octets.length);
      wrapper.put(octets);
   }

   /** Reads {@code length} octets. The caller has bounded {@code length} by what the input holds. */
   static byte[] take(ByteWrapper wrapper, int length) throws DecoderException {
      need(wrapper, length);
      byte[] octets = new byte[length];
      wrapper.get(octets);
      return octets;
   }

   /** Writes the element count of a variable array, an HLAinteger32BE (4.14.10.5). No alignment. */
   static void putCount(ByteWrapper wrapper, int count) {
      room(wrapper, COUNT_SIZE);
      wrapper.putInt(count);
   }

   /**
    * Reads the element count of a variable array whose elements take an octet or more each, an HLAinteger32BE
    * (4.14.10.5). No alignment.
    *
    * <p>A negative count is refused, and so is a count above the number of octets left: refusing early keeps
    * a hostile count from driving allocations.
    */
   static int getCount(ByteWrapper wrapper) throws DecoderException {
      return getCount(wrapper, 0);
   }

   /**
    * Reads the element count of a variable array of any elements, as {@link #getCount(ByteWrapper)} does, but
    * accepts a count above the octets left by as many elements without octets as the decoding may still
    * produce ({@link EmptyElements}).
    */
   static int getElementCount(ByteWrapper wrapper) throws DecoderException {
      return getCount(wrapper, EmptyElements.left());
   }

   private static int getCount(ByteWrapper wrapper, int withoutOctets) throws DecoderException {
      need(wrapper, COUNT_SIZE);
      int count = wrapper.getInt();
      if (count < 0) {
         throw new DecoderException("invalid element count " + count);
      }
      if (count > (long) wrapper.remaining() + withoutOctets) {
         if (withoutOctets > 0) {
            throw new DecoderException("element count " + count + " exceeds the " + wrapper.remaining()
               + " remaining octet(s), and one value has at most " + EmptyElements.MOST + " elements without octets");
         }
         throw countExceeds(count, wrapper.remaining());
      }
      return count;
   }

   static DecoderException countExceeds(int count, int remaining) {
      return new DecoderException("element count " + count + " exceeds the " + remaining + " remaining octet(s)");
   }

   /**
    * Offset after {@code member} when its encoding is asked for at {@code offset}, padding included.
    *
    * @param layout how to place it and its parts
    */
   static long end(DataElement member, long offset, Layout layout) {
      long start = aligned(offset, layout.boundary());
      return member instanceof Element ? ((Element<?>) member).endFrom(start, layout) : start + member.getEncodedLength();
   }

   /** Encodes a member of a constructed element at its octet boundary; the layout is as for {@link #end}. */
   static void encode(DataElement member, ByteWrapper wrapper, Layout layout) {
      pad(wrapper, layout.boundary());
      if (member instanceof Element) {
         ((Element<?>) member).write(wrapper, layout);
         return;
      }
      // An element of another implementation: aligned above in case it does not align itself, and a wrapper
      // it overruns is reported as what it is.
      try {
         member.encode(wrapper);
      } catch (IndexOutOfBoundsException e) {
         throw new EncoderException("the ByteWrapper is too short for an element", e);
      }
   }

   /** Decodes a member of a constructed element at its octet boundary; the layout is as for {@link #end}. */
   static void decode(DataElement member, ByteWrapper wrapper, Layout layout) throws DecoderException {
      skip(wrapper, layout.boundary());
      if (member instanceof Element) {
         ((Element<?>) member).read(wrapper, layout);
         return;
      }
      try {
         member.decode(wrapper);
      } catch (IndexOutOfBoundsException | NegativeArraySizeException e) {
         throw new DecoderException("truncated or inconsistent input for an element", e);
      }
   }
}
