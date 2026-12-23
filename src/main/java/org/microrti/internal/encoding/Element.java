package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderException;

/**
 * Base of every data element of this package.
 *
 * <p>An element aligns itself: before it writes or reads, it moves to the next multiple of its octet
 * boundary, counted from the start of the outermost value (the origin of the {@link ByteWrapper}). A
 * constructed element therefore only encodes its parts in order: the padding in front of a part is the
 * padding IEEE 1516.2-2025, 4.14.10.1 to 4.14.10.5 place after the previous one, and nothing follows the
 * last part.
 *
 * @param <S> the interface of the standard API the element implements, returned by {@code decode}
 */
abstract class Element<S extends DataElement> implements DataElement {
   /** Writes the encoding at the position of the wrapper, which is aligned for this element. */
   abstract void write(ByteWrapper wrapper);

   /** Reads the encoding at the position of the wrapper, which is aligned for this element. */
   abstract void read(ByteWrapper wrapper) throws DecoderException;

   /** Offset after this element when its encoding starts at {@code start}, an offset aligned for it. */
   abstract long endFrom(long start);

   /** Offset after this element when its encoding is asked for at {@code offset}, padding included. */
   final long end(long offset) {
      return endFrom(Wire.aligned(offset, getOctetBoundary()));
   }

   @SuppressWarnings("unchecked")
   final S self() {
      return (S) this;
   }

   /** Pads up to the octet boundary and writes the encoding: what a constructed element does with a part. */
   final void place(ByteWrapper wrapper) {
      Wire.pad(wrapper, getOctetBoundary());
      write(wrapper);
   }

   /** Skips the padding up to the octet boundary and reads the encoding. */
   final void take(ByteWrapper wrapper) throws DecoderException {
      Wire.skip(wrapper, getOctetBoundary());
      read(wrapper);
   }

   /**
    * {@inheritDoc}
    *
    * <p>Either the whole encoding is written, padding in front of it included, or nothing is: an element
    * that cannot be encoded, or a wrapper too short for it, leaves the wrapper as it was.
    */
   @Override
   public final void encode(ByteWrapper byteWrapper) {
      if (byteWrapper == null) {
         throw new EncoderException("no ByteWrapper to encode into");
      }
      int offset = Wire.offset(byteWrapper);
      // Fails here if a part cannot be encoded, before anything is written.
      long length = end(offset) - offset;
      if (length > byteWrapper.remaining()) {
         throw new EncoderException("the ByteWrapper is too short: " + length + " octet(s) to write at offset "
            + offset + ", room for " + byteWrapper.remaining());
      }
      place(byteWrapper);
   }

   /**
    * {@inheritDoc}
    *
    * <p>The wrapper has exactly the encoded length and its position is at the start, ready to be read.
    */
   @Override
   public final ByteWrapper encode() {
      ByteWrapper wrapper = new ByteWrapper(getEncodedLength());
      place(wrapper);
      wrapper.reset();
      return wrapper;
   }

   /** {@inheritDoc} This is the length of the encoding as an outermost value. */
   @Override
   public final int getEncodedLength() {
      return Wire.length(end(0));
   }

   @Override
   public final byte[] toByteArray() {
      return encode().array();
   }

   @Override
   public final S decode(ByteWrapper byteWrapper) throws DecoderException {
      if (byteWrapper == null) {
         throw new DecoderException("no ByteWrapper to decode from");
      }
      EmptyElements.begin();
      try {
         take(byteWrapper);
      } finally {
         EmptyElements.end();
      }
      return self();
   }

   /** {@inheritDoc} Octets after the value are ignored. */
   @Override
   public final S decode(byte[] bytes) throws DecoderException {
      if (bytes == null) {
         throw new DecoderException("no octets to decode");
      }
      return decode(new ByteWrapper(bytes));
   }
}
