package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.EncoderException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The discriminants of a variant record and what each is associated with; shared by the two variant record
 * elements.
 *
 * <p>Discriminants are compared by their encoding, which is copied when the association is made: the
 * element given to {@code setVariant} may change afterwards, and decoding writes into the active
 * discriminant, without disturbing the associations.
 *
 * <p>A discriminant associated with {@code null} is an enumerator that carries no alternative. It is known,
 * which makes the record encodable, but it has no value.
 */
final class Variants<T extends DataElement> {
   private static final String NO_VARIANT = "no variant is associated with the active discriminant";

   private final Map<Key, DataElement> alternatives = new LinkedHashMap<>();
   private T discriminant;

   Variants(T discriminant) {
      this.discriminant = Objects.requireNonNull(discriminant, "a variant record has no null discriminant");
   }

   /** The active discriminant. */
   T discriminant() {
      return discriminant;
   }

   void select(T discriminant) {
      this.discriminant = Objects.requireNonNull(discriminant, "a variant record has no null discriminant");
   }

   void associate(T discriminant, DataElement alternative) {
      Objects.requireNonNull(discriminant, "a variant record has no null discriminant");
      alternatives.put(new Key(discriminant.toByteArray()), alternative);
   }

   /** True if the active discriminant has an association, with or without an alternative. */
   boolean known() {
      return alternatives.containsKey(new Key(discriminant.toByteArray()));
   }

   /** The alternative of the active discriminant; {@code null} without association or without alternative. */
   DataElement alternative() {
      return alternatives.get(new Key(discriminant.toByteArray()));
   }

   /**
    * The alternative of the active discriminant, {@code null} for an enumerator without alternative.
    *
    * @throws EncoderException if the active discriminant has no association
    */
   DataElement alternativeToEncode() {
      Key key = new Key(discriminant.toByteArray());
      DataElement alternative = alternatives.get(key);
      if (alternative == null && !alternatives.containsKey(key)) {
         throw new EncoderException(NO_VARIANT);
      }
      return alternative;
   }

   /**
    * The alternative of the active discriminant.
    *
    * @throws EncoderException if the active discriminant has no association or no alternative
    */
   DataElement value() {
      DataElement alternative = alternative();
      if (alternative == null) {
         throw new EncoderException(NO_VARIANT);
      }
      return alternative;
   }

   /** All the alternatives by discriminant, {@code null} for a discriminant without one. */
   Map<?, DataElement> alternatives() {
      return alternatives;
   }

   /**
    * What is wrong with an active discriminant that has no alternative here and has one by the layout of the record,
    * {@code null} if nothing is.
    */
   String missing(Layout layout) {
      return !layout.hasAlternative(new Key(discriminant.toByteArray())) ? null : "the discriminant " + discriminant
         + " has no alternative in this HLAvariantRecord and has one in another element of the array";
   }

   /** How to place the alternative of the active discriminant, by the layout of the record. */
   Layout place(DataElement alternative, Layout layout) {
      return layout.alternative(new Key(discriminant.toByteArray()), alternative);
   }

   /** The largest octet boundary of all the alternatives, 1 without any. */
   int alternativeBoundary() {
      int boundary = 1;
      for (DataElement alternative : alternatives.values()) {
         if (alternative != null) {
            boundary = Math.max(boundary, alternative.getOctetBoundary());
         }
      }
      return boundary;
   }

   /** True if two elements have the same class and the same encoding; false if one cannot be encoded. */
   static boolean same(DataElement left, DataElement right) {
      if (left == null || right == null) {
         return left == right;
      }
      if (left.getClass() != right.getClass()) {
         return false;
      }
      try {
         return Arrays.equals(left.toByteArray(), right.toByteArray());
      } catch (EncoderException e) {
         return false;
      }
   }

   /** A hash of the encoding of an element, 0 if it has none. */
   static int hash(DataElement element) {
      if (element == null) {
         return 0;
      }
      try {
         return Arrays.hashCode(element.toByteArray());
      } catch (EncoderException e) {
         return 0;
      }
   }

   @Override
   public String toString() {
      return discriminant + " of " + alternatives.size() + " variant(s)";
   }

   /** The encoding of a discriminant, as a map key. */
   private static final class Key {
      private final byte[] octets;

      Key(byte[] octets) {
         this.octets = octets;
      }

      @Override
      public boolean equals(Object other) {
         return other instanceof Key && Arrays.equals(octets, ((Key) other).octets);
      }

      @Override
      public int hashCode() {
         return Arrays.hashCode(octets);
      }
   }
}
