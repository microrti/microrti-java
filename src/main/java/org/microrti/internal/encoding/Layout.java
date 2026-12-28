package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.DataElement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What is said of a datatype, as far as it decides where the parts of a value are placed (IEEE 1516.2-2025,
 * 4.14.10).
 *
 * <p>The octet boundary of an HLAvariantRecord is the largest of all its alternatives, and an element of the
 * standard API only knows those it was given: a record made for one value may have a single one, and the
 * record a DataElementFactory makes may have none. The elements of an array are of one datatype, so an array
 * puts together what its elements and its factory say ({@link #with}) and places every element by the
 * result. A part of which nobody said enough has a {@link #problem()}: its place is not known, and an element
 * that depends on it is refused rather than given octets that are not those of its datatype.
 *
 * <p>Elements that leave nothing open, which are all but those with a variant record in them or an array nobody
 * describes, are {@linkplain Element#settledBoundary() settled}: their boundary is all there is to say.
 *
 * <p>The layout of a value is made once, before it is encoded or decoded, and each element hands their part of
 * it to its parts.
 */
final class Layout {
   private enum Kind { UNTOLD, VALUE, RECORD, VARIANTS, EXTENDABLE, COUNTED, REPEATED, CONFLICT }

   /** The one part of an array: its element datatype. */
   private static final Object ELEMENT = "element";

   /** Nothing was said, which leaves a boundary of 1 and gives way to anything that is. */
   static final Layout UNTOLD = new Layout(Kind.UNTOLD, 1, Map.of(), null);

   private static final Layout[] VALUES = new Layout[9];

   static {
      for (int boundary = 1; boundary < VALUES.length; boundary++) {
         VALUES[boundary] = new Layout(Kind.VALUE, boundary, Map.of(), null);
      }
   }

   private static final String UNDESCRIBED = "the octet boundary of an HLAvariantRecord without variants is not "
      + "known: give the record, and the one a DataElementFactory makes, every variant of its datatype with setVariant";

   private final Kind kind;

   /** The boundary without the parts. */
   private final int own;

   /** Fields by index, alternatives by discriminant ({@code null} for none), or the element of an array. */
   private final Map<Object, Layout> parts;

   /** What is wrong with the description itself, whatever its parts are; {@code null} if nothing is. */
   private final String doubt;

   private final int boundary;
   private final int partsBoundary;
   private final String problem;

   private Layout(Kind kind, int own, Map<Object, Layout> parts, String doubt) {
      this.kind = kind;
      this.own = own;
      this.parts = parts;
      this.doubt = doubt;
      int largest = 1;
      boolean alternatives = false;
      String first = null;
      for (Layout part : parts.values()) {
         if (part != null) {
            alternatives = true;
            largest = Math.max(largest, part.boundary);
            first = first == null ? part.problem : first;
         }
      }
      // Who gave a record no variant left them all to others, and enumerators without alternative are not enough.
      first = alternatives ? first : doubt;
      partsBoundary = largest;
      // An extendable record is placed the same whatever its alternatives are (4.14.10.3).
      boundary = kind == Kind.EXTENDABLE ? own : Math.max(own, largest);
      this.problem = kind == Kind.EXTENDABLE ? null : first;
   }

   /** An element of which only the octet boundary matters. */
   static Layout value(int boundary) {
      int least = Math.max(1, boundary);
      return least < VALUES.length ? VALUES[least] : new Layout(Kind.VALUE, least, Map.of(), null);
   }

   static Layout record(List<DataElement> fields) {
      Map<Object, Layout> parts = new LinkedHashMap<>();
      for (DataElement field : fields) {
         parts.put(parts.size(), whole(field));
      }
      return new Layout(Kind.RECORD, 1, parts, null);
   }

   static Layout variants(DataElement discriminant, Map<?, DataElement> alternatives) {
      return new Layout(Kind.VARIANTS, discriminant.getOctetBoundary(), describe(alternatives),
         alternatives.isEmpty() ? UNDESCRIBED : null);
   }

   static Layout extendable(int boundary, Map<?, DataElement> alternatives) {
      return new Layout(Kind.EXTENDABLE, boundary, describe(alternatives), null);
   }

   private static Map<Object, Layout> describe(Map<?, DataElement> alternatives) {
      Map<Object, Layout> parts = new LinkedHashMap<>();
      alternatives.forEach((key, alternative) -> parts.put(key, alternative == null ? null : whole(alternative)));
      return parts;
   }

   /** An array with an element count. */
   static Layout counted(Layout element) {
      return new Layout(Kind.COUNTED, Wire.COUNT_BOUNDARY, Map.of(ELEMENT, element), null);
   }

   /** An array without one. */
   static Layout repeated(Layout element) {
      return new Layout(Kind.REPEATED, 1, Map.of(ELEMENT, element), null);
   }

   /** All an element says of its datatype. One of another implementation is taken at its word. */
   static Layout whole(DataElement element) {
      return element instanceof Element ? ((Element<?>) element).describe() : value(element.getOctetBoundary());
   }

   /** What there is to know to place an element and its parts: the boundary if it is settled. */
   static Layout of(DataElement element) {
      int boundary = settledBoundary(element);
      return boundary > 0 ? value(boundary) : whole(element);
   }

   /** The octet boundary of an element if nothing said elsewhere can move it or its parts, 0 otherwise. */
   static int settledBoundary(DataElement element) {
      return element instanceof Element ? ((Element<?>) element).settledBoundary() : Math.max(1, element.getOctetBoundary());
   }

   /** The octet boundary the elements of an array have if all are settled and have the same one, 0 otherwise. */
   static int settledBoundary(List<? extends DataElement> elements) {
      int boundary = 0;
      for (DataElement element : elements) {
         int next = settledBoundary(element);
         if (next == 0 || boundary != 0 && next != boundary) {
            return 0;
         }
         boundary = next;
      }
      return boundary;
   }

   int boundary() {
      return boundary;
   }

   /** The largest octet boundary of the alternatives of a variant record. */
   int alternativeBoundary() {
      return partsBoundary;
   }

   String problem() {
      return problem;
   }

   /** The layout of a field of a record. */
   Layout field(int index, DataElement field) {
      return known(parts.get(index), field);
   }

   /** True if a discriminant is known to have an alternative. */
   boolean hasAlternative(Object discriminant) {
      return parts.get(discriminant) != null;
   }

   /** The layout of the alternative of a discriminant. */
   Layout alternative(Object discriminant, DataElement alternative) {
      return known(parts.get(discriminant), alternative);
   }

   /** What this says of a part, or what the part says itself: this may be of a value without it. */
   private static Layout known(Layout said, DataElement part) {
      return said == null ? of(part) : said;
   }

   /** The element datatype of an array; {@code null} if this says nothing of it. */
   Layout element() {
      Layout element = parts.get(ELEMENT);
      return element == null || element.kind == Kind.UNTOLD ? null : element;
   }

   /** True if the boundary is all this says. */
   boolean isValue() {
      return kind == Kind.VALUE;
   }

   /**
    * What two elements of one datatype say together: this layout itself if the other adds nothing, and
    * {@code null} if they cannot be of one datatype.
    */
   Layout with(Layout other) {
      if (other == this || other.kind == Kind.UNTOLD) {
         return this;
      }
      if (kind == Kind.UNTOLD) {
         return other;
      }
      if (kind == Kind.VALUE || other.kind == Kind.VALUE) {
         return boundary != other.boundary ? null : kind == Kind.VALUE ? other : this;
      }
      if (kind != other.kind || own != other.own || kind == Kind.RECORD && parts.size() != other.parts.size()) {
         return null;
      }
      Map<Object, Layout> together = null;
      for (Map.Entry<Object, Layout> part : other.parts.entrySet()) {
         Layout ours = parts.get(part.getKey());
         Layout theirs = part.getValue();
         Layout both;
         if (!parts.containsKey(part.getKey())) {
            both = theirs;
         } else if (ours == null || theirs == null) {
            // The one that has the alternative knows; the other is refused if it holds this discriminant.
            both = ours == null ? theirs : ours;
         } else {
            both = ours.with(theirs);
            if (both == null) {
               return null;
            }
         }
         if (both != ours || !parts.containsKey(part.getKey())) {
            if (together == null) {
               together = new LinkedHashMap<>(parts);
            }
            together.put(part.getKey(), both);
         }
      }
      String either = doubt == null ? other.doubt : doubt;
      if (together == null && either == doubt) {
         return this;
      }
      return new Layout(kind, own, together == null ? parts : together, either);
   }

   /** What this says with a hint, which is left aside if it is of something else. */
   Layout withHint(Layout hint) {
      Layout both = with(hint);
      return both == null ? this : both;
   }

   /**
    * What the elements of an array say together of their datatype.
    *
    * @param name the interface of the array, for the message if they cannot be of one datatype
    */
   static Layout together(String name, List<? extends DataElement> elements) {
      Layout layout = UNTOLD;
      for (int index = 0; index < elements.size(); index++) {
         DataElement element = elements.get(index);
         if (layout.covers(element)) {
            continue;
         }
         Layout next = whole(element);
         Layout both = layout.with(next);
         if (both == null) {
            return new Layout(Kind.CONFLICT, Math.max(layout.boundary, next.boundary), Map.of(), "element " + index
               + " of an " + name + " is not of the datatype of the elements before it");
         }
         layout = both;
      }
      return layout;
   }

   /** True if an element says nothing that this does not: {@link #with} what it says would be this layout. */
   boolean covers(DataElement element) {
      return element instanceof Element ? ((Element<?>) element).covered(this)
         : kind == Kind.VALUE && boundary == Math.max(1, element.getOctetBoundary());
   }

   boolean coversRecord(List<DataElement> fields) {
      if (kind != Kind.RECORD || parts.size() != fields.size()) {
         return false;
      }
      for (int index = 0; index < fields.size(); index++) {
         if (!parts.get(index).covers(fields.get(index))) {
            return false;
         }
      }
      return true;
   }

   boolean coversVariants(Map<?, DataElement> alternatives) {
      if (kind != Kind.VARIANTS || alternatives.isEmpty()) {
         return false;
      }
      for (Map.Entry<?, DataElement> alternative : alternatives.entrySet()) {
         Layout part = parts.get(alternative.getKey());
         DataElement value = alternative.getValue();
         if (value != null && (part == null || !part.covers(value))) {
            return false;
         }
      }
      return true;
   }

   /** True if what an element says besides this does not move it, nor any of its parts. */
   boolean places(DataElement element) {
      if (kind == Kind.VALUE && settledBoundary(element) == boundary || covers(element)) {
         return true;
      }
      Layout both = with(whole(element));
      return both != null && samePlaces(both);
   }

   private boolean samePlaces(Layout other) {
      if (kind == Kind.UNTOLD) {
         // Nothing was placed by it: the array it is the element of had none.
         return true;
      }
      if (boundary != other.boundary || kind == Kind.VARIANTS && partsBoundary != other.partsBoundary) {
         return false;
      }
      for (Map.Entry<Object, Layout> part : parts.entrySet()) {
         Layout theirs = other.parts.get(part.getKey());
         if (part.getValue() != null && theirs != null && !part.getValue().samePlaces(theirs)) {
            return false;
         }
      }
      return true;
   }
}
