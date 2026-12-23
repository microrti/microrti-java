package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DataElementFactory;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.HLAfixedArray;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * HLAfixedArray (IEEE 1516.2-2025, 4.14.10.4): a fixed number of elements of one datatype, encoded in order
 * without a count, each at its octet boundary, and nothing after the last one.
 *
 * <p>The octet boundary is the boundary of the element datatype, which the first element tells. An array
 * without elements made from a factory asks the factory for an element, to learn that boundary; one made
 * from an empty list of elements cannot know it and takes 1.
 */
final class FixedArray<T extends DataElement> extends Element<HLAfixedArray<T>> implements HLAfixedArray<T> {
   private final List<T> elements;

   /** Octet boundary of the element datatype of an array without elements. */
   private final int boundaryWhenEmpty;

   FixedArray(DataElementFactory<T> factory, int size) {
      Objects.requireNonNull(factory, "an HLAfixedArray of a given size needs a factory for its elements");
      if (size < 0) {
         throw new IllegalArgumentException("an HLAfixedArray cannot have " + size + " elements");
      }
      elements = new ArrayList<>(size);
      for (int index = 0; index < size; index++) {
         elements.add(created(factory, index));
      }
      boundaryWhenEmpty = size == 0 ? created(factory, 0).getOctetBoundary() : 1;
   }

   FixedArray(T[] elements) {
      Objects.requireNonNull(elements, "an HLAfixedArray has no null list of elements");
      this.elements = new ArrayList<>(elements.length);
      for (T element : elements) {
         this.elements.add(Objects.requireNonNull(element, "an HLAfixedArray has no null element"));
      }
      boundaryWhenEmpty = 1;
   }

   static <T extends DataElement> T created(DataElementFactory<T> factory, int index) {
      return Objects.requireNonNull(factory.createElement(index), "the DataElementFactory returned no element");
   }

   @Override
   public int size() {
      return elements.size();
   }

   @Override
   public T get(int index) {
      return elements.get(index);
   }

   @Override
   public Iterator<T> iterator() {
      return Collections.unmodifiableList(elements).iterator();
   }

   @Override
   public int getOctetBoundary() {
      return elements.isEmpty() ? boundaryWhenEmpty : elements.get(0).getOctetBoundary();
   }

   @Override
   long endFrom(long start) {
      long at = start;
      for (T element : elements) {
         at = Wire.end(element, at);
      }
      return at;
   }

   @Override
   void write(ByteWrapper wrapper) {
      for (T element : elements) {
         Wire.encode(element, wrapper);
      }
   }

   @Override
   void read(ByteWrapper wrapper) throws DecoderException {
      for (T element : elements) {
         int start = wrapper.getPos();
         Wire.decode(element, wrapper);
         EmptyElements.count(wrapper, start);
      }
   }

   @Override
   public String toString() {
      return "HLAfixedArray" + elements;
   }
}
