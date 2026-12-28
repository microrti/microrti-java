package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderException;
import hla.rti1516_2025.encoding.HLAextendableVariantRecord;
import java.util.Arrays;

/**
 * HLAextendableVariantRecord (IEEE 1516.2-2025, 4.14.10.3): a variant record whose encoding states the
 * length of the alternative, so that a receiver skips an alternative it does not know and other FOM modules
 * can add alternatives (4.14.8, annex C).
 *
 * <table>
 * <caption>Layout, offsets from the start of the record</caption>
 * <tr><td>record</td><td>octet boundary 8, whatever the alternatives are</td></tr>
 * <tr><td>discriminant</td><td>at offset 0</td></tr>
 * <tr><td>padding</td><td>to a multiple of 4, equation (3)</td></tr>
 * <tr><td>encoded_length</td><td>HLAinteger32BE: octets of the alternative; 0 when none applies</td></tr>
 * <tr><td>padding</td><td>to a multiple of 8, equation (4)</td></tr>
 * <tr><td>alternative</td><td>exactly encoded_length octets, nothing after it</td></tr>
 * </table>
 *
 * <p>Where the clause leaves room, this follows the Rust crate {@code microrti-encoding}:
 * <ul>
 * <li>The padding before the alternative is written whatever the length: equation (4) computes it from the
 * sizes of the discriminant and of the length field only. When decoding, a length of 0 followed by fewer
 * octets than that padding is taken as a record that ends without it.</li>
 * <li>A decoded discriminant without association is not an error: it becomes the active one, the octets of
 * its alternative are kept, and {@link #getValue()} and encoding fail as the interface prescribes. The
 * same happens to octets received for an enumerator associated with {@code null} (one without alternative
 * here, to which another module gave one); encoding passes those octets on.</li>
 * <li>A known alternative must use exactly the announced length.</li>
 * </ul>
 *
 * <p>An alternative whose octet boundary exceeds 8 cannot use this encoding (4.14.10.3) and is refused,
 * when encoding and when decoding.
 *
 * <p>{@link #setVariant} associates and does not change the active discriminant; {@link #setDiscriminant}
 * does. Decoding writes into the active discriminant and into the alternative it selects.
 */
final class ExtendableVariantRecord<T extends DataElement> extends Constructed<HLAextendableVariantRecord<T>>
   implements HLAextendableVariantRecord<T> {
   /** Octet boundary of the record and of its alternatives, and the largest one an alternative may have. */
   private static final int BOUNDARY = 8;

   private static final byte[] NO_OCTETS = new byte[0];

   private final Variants<T> variants;

   /** The alternative the last decoding could not interpret, {@code null} if it interpreted it. */
   private byte[] uninterpreted;

   ExtendableVariantRecord(T discriminant) {
      variants = new Variants<>(discriminant);
   }

   @Override
   public HLAextendableVariantRecord<T> setVariant(T discriminant, DataElement dataElement) {
      variants.associate(discriminant, dataElement);
      uninterpreted = null;
      return this;
   }

   @Override
   public HLAextendableVariantRecord<T> setDiscriminant(T discriminant) {
      variants.select(discriminant);
      uninterpreted = null;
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
      return BOUNDARY;
   }

   @Override
   Layout describe() {
      return Layout.extendable(BOUNDARY, variants.alternatives());
   }

   /** The record always is where its boundary tells; an alternative may be open. */
   @Override
   int settledBoundary() {
      for (DataElement alternative : variants.alternatives().values()) {
         if (alternative != null && Layout.settledBoundary(alternative) == 0) {
            return 0;
         }
      }
      return BOUNDARY;
   }

   @Override
   boolean covered(Layout layout) {
      return layout.with(describe()) == layout;
   }

   /** The alternative to encode, {@code null} for an enumerator without one. */
   private DataElement alternativeToEncode(Layout layout) {
      DataElement alternative = variants.alternativeToEncode();
      if (alternative != null) {
         int boundary = variants.place(alternative, layout).boundary();
         if (boundary > BOUNDARY) {
            throw new EncoderException("an alternative of an HLAextendableVariantRecord has an octet boundary of "
               + boundary + ", above 8");
         }
      }
      return alternative;
   }

   /**
    * The length of the alternative as a value of its own; it starts at a multiple of 8, the largest boundary it
    * may have, so this is also its length inside the record.
    */
   private int length(DataElement alternative, Layout layout) {
      return alternative == null ? passedOn().length
         : Wire.length(Wire.end(alternative, 0, variants.place(alternative, layout)));
   }

   /** The octets an enumerator without alternative passes on. */
   private byte[] passedOn() {
      return uninterpreted == null ? NO_OCTETS : uninterpreted;
   }

   @Override
   long endFrom(long start, Layout layout) {
      DataElement alternative = alternativeToEncode(layout);
      long at = Wire.end(variants.discriminant(), start, Layout.of(variants.discriminant()));
      at = Wire.aligned(at, Wire.COUNT_BOUNDARY) + Wire.COUNT_SIZE;
      at = Wire.aligned(at, BOUNDARY);
      return at + length(alternative, layout);
   }

   @Override
   void write(ByteWrapper wrapper, Layout layout) {
      DataElement alternative = alternativeToEncode(layout);
      int length = length(alternative, layout);
      Wire.encode(variants.discriminant(), wrapper, Layout.of(variants.discriminant()));
      Wire.pad(wrapper, Wire.COUNT_BOUNDARY);
      Wire.put(wrapper, length, Wire.COUNT_SIZE, true);
      Wire.pad(wrapper, BOUNDARY);
      if (alternative == null) {
         Wire.put(wrapper, passedOn());
         return;
      }
      Wire.room(wrapper, length);
      ByteWrapper window = wrapper.slice(length);
      Wire.encode(alternative, window, variants.place(alternative, layout));
      if (window.remaining() != 0) {
         throw new EncoderException("an alternative of an HLAextendableVariantRecord announced " + length
            + " octet(s) and wrote " + (length - window.remaining()));
      }
      wrapper.advance(length);
   }

   @Override
   void read(ByteWrapper wrapper, Layout layout) throws DecoderException {
      Wire.decode(variants.discriminant(), wrapper, Layout.of(variants.discriminant()));
      Wire.skip(wrapper, Wire.COUNT_BOUNDARY);
      int length = (int) Wire.get(wrapper, Wire.COUNT_SIZE, true);
      if (length < 0) {
         throw new DecoderException("invalid value for HLAextendableVariantRecord: negative encoded_length " + length);
      }
      boolean endsWithoutPadding = length == 0 && wrapper.remaining() < Wire.padding(Wire.offset(wrapper), BOUNDARY);
      if (!endsWithoutPadding) {
         Wire.skip(wrapper, BOUNDARY);
      }
      Wire.need(wrapper, length);

      boolean known;
      try {
         known = variants.known();
      } catch (EncoderException e) {
         throw new DecoderException("the decoded discriminant of an HLAextendableVariantRecord has no encoding", e);
      }
      DataElement alternative = known ? variants.alternative() : null;
      uninterpreted = null;
      if (alternative != null) {
         Layout place = variants.place(alternative, layout);
         if (place.boundary() > BOUNDARY) {
            throw new DecoderException("an alternative of an HLAextendableVariantRecord has an octet boundary of "
               + place.boundary() + ", above 8");
         }
         // The alternative cannot read past the announced length, whatever follows the record.
         ByteWrapper window = wrapper.slice(length);
         Wire.decode(alternative, window, place);
         if (window.remaining() != 0) {
            throw new DecoderException("an alternative of an HLAextendableVariantRecord announces " + length
               + " octet(s) but its datatype uses " + (length - window.remaining()));
         }
         wrapper.advance(length);
      } else if (!known || length > 0) {
         uninterpreted = Wire.take(wrapper, length);
      }
   }

   /**
    * {@inheritDoc}
    *
    * <p>Two discriminants, or two variants, are the same when they have the same class and the same
    * encoding; a discriminant without a variant only equals another one without a variant. Two records of
    * this class that keep octets they could not interpret must keep the same ones.
    */
   @Override
   public boolean equals(Object o) {
      if (this == o) {
         return true;
      }
      if (!(o instanceof HLAextendableVariantRecord)) {
         return false;
      }
      HLAextendableVariantRecord<?> other = (HLAextendableVariantRecord<?>) o;
      if (!Variants.same(getDiscriminant(), other.getDiscriminant()) || !Variants.same(valueOf(this), valueOf(other))) {
         return false;
      }
      return !(o instanceof ExtendableVariantRecord)
         || Arrays.equals(uninterpreted, ((ExtendableVariantRecord<?>) o).uninterpreted);
   }

   private static DataElement valueOf(HLAextendableVariantRecord<?> record) {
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
      return "HLAextendableVariantRecord(" + variants + ")";
   }
}
