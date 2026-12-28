package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DataElementFactory;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderException;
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
 * <p>The octet boundary is the boundary of the element datatype, which the elements tell together
 * ({@link Layout}). An array without elements made from a factory asks the factory for an element, to learn that
 * boundary; one made from an empty list of elements cannot know it and takes 1.
 */
final class FixedArray<T extends DataElement> extends Constructed<HLAfixedArray<T>> implements HLAfixedArray<T> {
   private static final String NAME = "HLAfixedArray";

   private final List<T> elements;

   /** Tells the element datatype of an array without elements, {@code null} if nothing does. */
   private final T model;

   FixedArray(DataElementFactory<T> factory, int size) {
      Objects.requireNonNull(factory, "an HLAfixedArray of a given size needs a factory for its elements");
      if (size < 0) {
         throw new IllegalArgumentException("an HLAfixedArray cannot have " + size + " elements");
      }
      elements = new ArrayList<>(size);
      for (int index = 0; index < size; index++) {
         elements.add(created(factory, index));
      }
      model = size == 0 ? created(factory, 0) : null;
   }

   FixedArray(T[] elements) {
      Objects.requireNonNull(elements, "an HLAfixedArray has no null list of elements");
      this.elements = new ArrayList<>(elements.length);
      for (T element : elements) {
         this.elements.add(Objects.requireNonNull(element, "an HLAfixedArray has no null element"));
      }
      model = null;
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
   int settledBoundary() {
      return model == null ? Layout.settledBoundary(elements) : Layout.settledBoundary(model);
   }

   /** All that is said of the element datatype. */
   private Layout said() {
      return model == null ? Layout.together(NAME, elements) : Layout.whole(model);
   }

   /** What there is to know to place the elements, by the layout of the array. */
   private Layout element(Layout layout) {
      if (layout.element() != null) {
         return layout.element();
      }
      int settled = settledBoundary();
      return settled > 0 ? Layout.value(settled) : said();
   }

   @Override
   public int getOctetBoundary() {
      return Layout.of(this).boundary();
   }

   @Override
   Layout describe() {
      return Layout.repeated(said());
   }

   @Override
   boolean covered(Layout layout) {
      return layout.with(describe()) == layout;
   }

   /** Why the elements have no place, {@code null} if they have: the first one starts where the array does. */
   private String misplaced(Layout element) {
      return elements.size() > 1 ? element.problem() : null;
   }

   @Override
   long endFrom(long start, Layout layout) {
      Layout element = element(layout);
      long at = start;
      for (T member : elements) {
         at = Wire.end(member, at, element);
      }
      if (misplaced(element) != null) {
         throw new EncoderException(misplaced(element));
      }
      return at;
   }

   @Override
   void write(ByteWrapper wrapper, Layout layout) {
      Layout element = element(layout);
      for (T member : elements) {
         Wire.encode(member, wrapper, element);
      }
   }

   @Override
   void read(ByteWrapper wrapper, Layout layout) throws DecoderException {
      Layout element = element(layout);
      if (misplaced(element) != null) {
         throw new DecoderException(misplaced(element));
      }
      for (T member : elements) {
         int start = wrapper.getPos();
         Wire.decode(member, wrapper, element);
         EmptyElements.count(wrapper, start);
      }
   }

   @Override
   public String toString() {
      return "HLAfixedArray" + elements;
   }
}
