package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DataElementFactory;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderException;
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
 * <p>The octet boundary is the larger of 4 and the boundary of the element datatype, which the elements tell
 * ({@link Layout}). If they leave something open, or if there are none, the elements the array had before and
 * the one its factory makes for the index 0, which it is asked for once, say more. An array that never had an
 * element nor a factory cannot know the boundary and takes 4.
 *
 * <p>An array without elements is its count alone: the clause places padding after the count for the first
 * element, and there is none.
 *
 * <p>Decoding keeps the elements the array already has, decodes into them, and asks the factory for the
 * ones that are missing. Elements that take no octets decode on the count alone, up to {@link EmptyElements#MOST}
 * in one value.
 */
final class VariableArray<T extends DataElement> extends Constructed<HLAvariableArray<T>>
   implements HLAvariableArray<T> {
   private static final String NAME = "HLAvariableArray";

   private final DataElementFactory<T> factory;
   private final List<T> elements;

   /** The element the factory makes for the index 0, {@code null} until it has been asked. */
   private T model;

   /** What elements that are no longer there said of their datatype. */
   private Layout dropped = Layout.UNTOLD;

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
         Layout said = Layout.together(NAME, elements);
         if (said.problem() == null) {
            dropped = said.withHint(dropped);
         }
         elements.subList(size, elements.size()).clear();
      }
   }

   /** The element the factory makes to tell its datatype, {@code null} if there is none. */
   private T model() {
      if (model == null && factory != null) {
         try {
            model = FixedArray.created(factory, 0);
         } catch (RuntimeException e) {
            if (elements.isEmpty()) {
               throw e;
            }
            // The factory of a federate that only sends may not be made to be called; the elements do without.
         }
      }
      return model;
   }

   /** The octet boundary of the elements if they, or the one of the factory if there are none, are settled; or 0. */
   private int settledElement() {
      T made = elements.isEmpty() ? model() : null;
      return made == null ? Layout.settledBoundary(elements) : Layout.settledBoundary(made);
   }

   @Override
   int settledBoundary() {
      int element = settledElement();
      return element == 0 ? 0 : Math.max(Wire.COUNT_BOUNDARY, element);
   }

   /** All that is said of the element datatype: by the elements, and then by what may say more. */
   private Layout said() {
      Layout said = Layout.together(NAME, elements);
      if (Layout.settledBoundary(elements) > 0) {
         return said;
      }
      said = said.withHint(dropped);
      T made = model();
      return made == null ? said : said.withHint(Layout.whole(made));
   }

   /** What there is to know to place the elements, by the layout of the array. */
   private Layout element(Layout layout) {
      if (layout.element() != null) {
         return layout.element();
      }
      int settled = settledElement();
      return settled > 0 ? Layout.value(settled) : said();
   }

   @Override
   public int getOctetBoundary() {
      return Layout.of(this).boundary();
   }

   @Override
   Layout describe() {
      return Layout.counted(said());
   }

   @Override
   boolean covered(Layout layout) {
      return layout.with(describe()) == layout;
   }

   @Override
   long endFrom(long start, Layout layout) {
      long at = start + Wire.COUNT_SIZE;
      if (elements.isEmpty()) {
         return at;
      }
      Layout element = element(layout);
      for (T member : elements) {
         at = Wire.end(member, at, element);
      }
      if (element.problem() != null) {
         throw new EncoderException(element.problem());
      }
      return at;
   }

   @Override
   void write(ByteWrapper wrapper, Layout layout) {
      Wire.putCount(wrapper, elements.size());
      if (elements.isEmpty()) {
         return;
      }
      Layout element = element(layout);
      for (T member : elements) {
         Wire.encode(member, wrapper, element);
      }
   }

   @Override
   void read(ByteWrapper wrapper, Layout layout) throws DecoderException {
      int count = Wire.getElementCount(wrapper);
      if (count == 0) {
         truncate(0);
         return;
      }
      int remaining = wrapper.remaining();
      Layout element = element(layout);
      if (element.problem() != null) {
         throw new DecoderException(element.problem());
      }
      // One element at a time: what a count makes this create is bounded by the octets that are there and by
      // the elements without octets a value may have.
      for (int index = 0; index < count; index++) {
         if (index == elements.size()) {
            if (factory == null) {
               throw new DecoderException("an HLAvariableArray without a DataElementFactory cannot decode "
                  + count + " elements into the " + elements.size() + " it has");
            }
            T made = FixedArray.created(factory, index);
            if (!element.places(made)) {
               throw new DecoderException("the DataElementFactory of an HLAvariableArray makes element " + index
                  + " of another datatype than the elements before it");
            }
            elements.add(made);
         }
         int start = wrapper.getPos();
         try {
            Wire.decode(elements.get(index), wrapper, element);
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
