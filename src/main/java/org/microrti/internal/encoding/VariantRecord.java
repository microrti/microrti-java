package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderException;
import hla.rti1516_2025.encoding.HLAvariantRecord;

/**
 * HLAvariantRecord (IEEE 1516.2-2025, 4.14.10.2): the discriminant, padding to the largest octet boundary
 * of all the alternatives, then the alternative the discriminant selects, and nothing after it. The octet
 * boundary of the record is the largest boundary of the discriminant and of all the alternatives.
 *
 * <p>The layout depends on every alternative, so sender and receiver must associate the same ones.
 *
 * <p>An enumerator that carries no alternative is encoded as the discriminant alone, without padding. The
 * interface has no method of its own for it: associate such a discriminant with {@code null}. The record
 * can then be encoded and decoded with that discriminant, and {@link #getValue()} fails as it does for a
 * discriminant without association.
 *
 * <p>The datatype is what has been associated: decoding a discriminant without association is refused.
 *
 * <p>{@link #setVariant} associates and does not change the active discriminant; {@link #setDiscriminant}
 * does. Decoding writes into the active discriminant and into the alternative it selects.
 */
final class VariantRecord<T extends DataElement> extends Element<HLAvariantRecord<T>> implements HLAvariantRecord<T> {
   private final Variants<T> variants;

   VariantRecord(T discriminant) {
      variants = new Variants<>(discriminant);
   }

   @Override
   public HLAvariantRecord<T> setVariant(T discriminant, DataElement dataElement) {
      variants.associate(discriminant, dataElement);
      return this;
   }

   @Override
   public HLAvariantRecord<T> setDiscriminant(T discriminant) {
      variants.select(discriminant);
      return this;
   }

   @Override
   public T getDiscriminant() {
      return variants.discriminant();
   }

   @Override
   public DataElement getValue() {
      return variants.value();
   }

   @Override
   public int getOctetBoundary() {
      return Wire.larger(variants.discriminant().getOctetBoundary(), variants.alternativeBoundary());
   }

   @Override
   long endFrom(long start) {
      DataElement alternative = variants.alternativeToEncode();
      long at = Wire.end(variants.discriminant(), start);
      if (alternative != null) {
         at = Wire.end(alternative, Wire.aligned(at, variants.alternativeBoundary()));
      }
      return at;
   }

   @Override
   void write(ByteWrapper wrapper) {
      DataElement alternative = variants.alternativeToEncode();
      Wire.encode(variants.discriminant(), wrapper);
      if (alternative != null) {
         Wire.pad(wrapper, variants.alternativeBoundary());
         Wire.encode(alternative, wrapper);
      }
   }

   @Override
   void read(ByteWrapper wrapper) throws DecoderException {
      Wire.decode(variants.discriminant(), wrapper);
      boolean known;
      try {
         known = variants.known();
      } catch (EncoderException e) {
         throw new DecoderException("the decoded discriminant of an HLAvariantRecord has no encoding", e);
      }
      if (!known) {
         throw new DecoderException("unknown discriminant " + variants.discriminant() + " for an HLAvariantRecord");
      }
      DataElement alternative = variants.alternative();
      if (alternative != null) {
         Wire.skip(wrapper, variants.alternativeBoundary());
         Wire.decode(alternative, wrapper);
      }
   }

   /**
    * {@inheritDoc}
    *
    * <p>Two discriminants, or two variants, are the same when they have the same class and the same
    * encoding; a discriminant without a variant only equals another one without a variant.
    */
   @Override
   public boolean equals(Object o) {
      if (this == o) {
         return true;
      }
      if (!(o instanceof HLAvariantRecord)) {
         return false;
      }
      HLAvariantRecord<?> other = (HLAvariantRecord<?>) o;
      return Variants.same(getDiscriminant(), other.getDiscriminant())
         && Variants.same(variants.alternative(), valueOf(other));
   }

   private static DataElement valueOf(HLAvariantRecord<?> record) {
      try {
         return record.getValue();
      } catch (EncoderException e) {
         return null;
      }
   }

   @Override
   public int hashCode() {
      return 31 * Variants.hash(getDiscriminant()) + Variants.hash(valueOf(this));
   }

   @Override
   public String toString() {
      return "HLAvariantRecord(" + variants + ")";
   }
}
