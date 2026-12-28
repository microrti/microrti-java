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

   /**
    * Offset after this element when its encoding starts at {@code start}. The layout is what is known of the
    * datatype, which may be more than this element says ({@link Layout}); only elements that have parts need it.
    */
   long endFrom(long start, Layout layout) {
      return endFrom(start);
   }

   /** Writes the encoding, with a layout as in {@link #endFrom(long, Layout)}. */
   void write(ByteWrapper wrapper, Layout layout) {
      write(wrapper);
   }

   /** Reads the encoding, with a layout as in {@link #endFrom(long, Layout)}. */
   void read(ByteWrapper wrapper, Layout layout) throws DecoderException {
      read(wrapper);
   }

   /** All this element says of its datatype. */
   Layout describe() {
      return Layout.value(getOctetBoundary());
   }

   /** The octet boundary if nothing said elsewhere can move the element or its parts, 0 otherwise. */
   int settledBoundary() {
      return Math.max(1, getOctetBoundary());
   }

   /** True if the layout holds all that {@link #describe()} says. */
   boolean covered(Layout layout) {
      return layout.isValue() && layout.boundary() == settledBoundary();
   }

   @SuppressWarnings("unchecked")
   final S self() {
      return (S) this;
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
      Layout layout = Layout.of(this);
      // Fails here if a part cannot be encoded, before anything is written.
      long length = Wire.end(this, offset, layout) - offset;
      // At the origin every octet boundary is met; behind other octets it has to be known.
      if (offset != 0 && layout.problem() != null) {
         throw new EncoderException(layout.problem());
      }
      if (length > byteWrapper.remaining()) {
         throw new EncoderException("the ByteWrapper is too short: " + length + " octet(s) to write at offset "
            + offset + ", room for " + byteWrapper.remaining());
      }
      Wire.encode(this, byteWrapper, layout);
   }

   /**
    * {@inheritDoc}
    *
    * <p>The wrapper has exactly the encoded length and its position is at the start, ready to be read.
    */
   @Override
   public final ByteWrapper encode() {
      Layout layout = Layout.of(this);
      ByteWrapper wrapper = new ByteWrapper(Wire.length(Wire.end(this, 0, layout)));
      Wire.encode(this, wrapper, layout);
      wrapper.reset();
      return wrapper;
   }

   /** {@inheritDoc} This is the length of the encoding as an outermost value. */
   @Override
   public final int getEncodedLength() {
      return Wire.length(Wire.end(this, 0, Layout.of(this)));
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
      Layout layout = Layout.of(this);
      if (layout.problem() != null && Wire.offset(byteWrapper) != 0) {
         throw new DecoderException(layout.problem());
      }
      EmptyElements.begin();
      try {
         Wire.decode(this, byteWrapper, layout);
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
