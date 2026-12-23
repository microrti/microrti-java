package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DataElementFactory;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.HLAvariableArray;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * HLAvariableArray (IEEE 1516.2-2025, 4.14.10.5): the number of elements as an HLAinteger32BE, then the
 * elements of one datatype in order, each at its octet boundary, and nothing after the last one.
 *
 * <p>The octet boundary is the larger of 4 and the boundary of the element datatype, which the first element
 * tells. An array without elements asks its factory for an element, once, to learn that boundary; without
 * a factory it cannot know it and takes 4.
 *
 * <p>An array without elements is its count alone: the clause places padding after the count for the first
 * element, and there is none.
 *
 * <p>Decoding keeps the elements the array already has, decodes into them, and asks the factory for the
 * ones that are missing. Elements that take no octets decode on the count alone, up to {@link EmptyElements#MOST}
 * in one value.
 */
final class VariableArray<T extends DataElement> extends Element<HLAvariableArray<T>> implements HLAvariableArray<T> {
   private final DataElementFactory<T> factory;
   private final List<T> elements;

   /** Octet boundary of an element made by the factory, 0 until it has been asked. */
   private int boundaryOfFactoryElement;

   VariableArray(DataElementFactory<T> factory, T[] elements) {
      Objects.requireNonNull(elements, "an HLAvariableArray has no null list of elements");
      this.factory = factory;
      this.elements = new ArrayList<>(elements.length);
      for (T element : elements) {
         this.elements.add(Objects.requireNonNull(element, "an HLAvariableArray has no null element"));
      }
   }

   @Override
   public HLAvariableArray<T> addElement(T dataElement) {
      elements.add(Objects.requireNonNull(dataElement, "an HLAvariableArray has no null element"));
      return this;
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
   public HLAvariableArray<T> resize(int newSize) {
      if (newSize < 0) {
         throw new IllegalArgumentException("an HLAvariableArray cannot have " + newSize + " elements");
      }
      if (newSize > elements.size() && factory == null) {
         throw new IllegalStateException("an HLAvariableArray without a DataElementFactory cannot grow by resize");
      }
      truncate(newSize);
      while (elements.size() < newSize) {
         elements.add(FixedArray.created(factory, elements.size()));
      }
      return this;
   }

   private void truncate(int size) {
      if (elements.size() > size) {
         elements.subList(size, elements.size()).clear();
      }
   }

   private int elementBoundary() {
      if (!elements.isEmpty()) {
         return elements.get(0).getOctetBoundary();
      }
      if (factory == null) {
         return 1;
      }
      if (boundaryOfFactoryElement == 0) {
         boundaryOfFactoryElement = Math.max(1, FixedArray.created(factory, 0).getOctetBoundary());
      }
      return boundaryOfFactoryElement;
   }

   @Override
   public int getOctetBoundary() {
      return Wire.larger(Wire.COUNT_BOUNDARY, elementBoundary());
   }

   @Override
   long endFrom(long start) {
      long at = start + Wire.COUNT_SIZE;
      for (T element : elements) {
         at = Wire.end(element, at);
      }
      return at;
   }

   @Override
   void write(ByteWrapper wrapper) {
      Wire.putCount(wrapper, elements.size());
      for (T element : elements) {
         Wire.encode(element, wrapper);
      }
   }

   @Override
   void read(ByteWrapper wrapper) throws DecoderException {
      int count = Wire.getElementCount(wrapper);
      int remaining = wrapper.remaining();
      // One element at a time: what a count makes this create is bounded by the octets that are there and by
      // the elements without octets a value may have.
      for (int index = 0; index < count; index++) {
         if (index == elements.size()) {
            if (factory == null) {
               throw new DecoderException("an HLAvariableArray without a DataElementFactory cannot decode "
                  + count + " elements into the " + elements.size() + " it has");
            }
            elements.add(FixedArray.created(factory, index));
         }
         int start = wrapper.getPos();
         try {
            Wire.decode(elements.get(index), wrapper);
         } catch (TruncatedInput e) {
            // A count above the octets that follow it only holds for elements without octets.
            throw count > remaining ? Wire.countExceeds(count, remaining) : e;
         }
         EmptyElements.count(wrapper, start);
      }
      truncate(count);
   }

   @Override
   public String toString() {
      return "HLAvariableArray" + elements;
   }
}
