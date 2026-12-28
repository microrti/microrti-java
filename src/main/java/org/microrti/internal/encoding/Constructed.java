package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DecoderException;

/**
 * Base of the elements made of other elements, which place their parts by a {@link Layout}: what they say
 * themselves, or what the array they are in knows.
 */
abstract class Constructed<S extends DataElement> extends Element<S> {
   @Override
   abstract long endFrom(long start, Layout layout);

   @Override
   abstract void write(ByteWrapper wrapper, Layout layout);

   @Override
   abstract void read(ByteWrapper wrapper, Layout layout) throws DecoderException;

   @Override
   abstract Layout describe();

   @Override
   abstract int settledBoundary();

   @Override
   abstract boolean covered(Layout layout);

   @Override
   final long endFrom(long start) {
      return endFrom(start, Layout.of(this));
   }

   @Override
   final void write(ByteWrapper wrapper) {
      write(wrapper, Layout.of(this));
   }

   @Override
   final void read(ByteWrapper wrapper) throws DecoderException {
      read(wrapper, Layout.of(this));
   }
}
