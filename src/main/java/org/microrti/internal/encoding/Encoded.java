package org.microrti.internal.encoding;

import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderException;

/**
 * An element that carries a handle or a logical time: in the standard MIM (IEEE 1516.1-2025, clause 11)
 * each of these datatypes is a variable array of HLAbyte holding the encoded form of the value, that is an
 * element count on four octets followed by those octets, with an octet boundary of 4.
 *
 * <p>The value is encoded by itself ({@code encodedLength}, {@code encode}) and decoded by the factory of
 * the {@link RTIambassador} the element was made with; nothing else of the RTI is used.
 *
 * <p>An element without a value ({@code null}) is the empty array, both ways: the MIM states that an empty
 * array is a time that is not defined, and 11.4.1 d) 1) encodes any undefined array value so.
 *
 * <p>Decoding hands the factory exactly the announced octets. Whatever the ambassador or the factory
 * throws becomes a {@link DecoderException}, and so does a value whose encoded length is not the announced
 * count: its octets would not encode back to what was received.
 *
 * @param <V> the handle or time
 * @param <S> the interface of the standard API the element implements
 */
abstract class Encoded<V, S extends DataElement> extends Element<S> {
   private static final byte[] NO_OCTETS = new byte[0];

   private final String name;
   private final RTIambassador rtiAmbassador;
   private V value;

   Encoded(String name, RTIambassador rtiAmbassador, V value) {
      this.name = name;
      this.rtiAmbassador = rtiAmbassador;
      this.value = value;
   }

   /** The encoded length the value announces. */
   abstract int lengthOf(V value);

   /** Writes the encoded form of the value at the start of {@code buffer}. */
   abstract void encodeValue(V value, byte[] buffer) throws Exception;

   /** The value whose encoded form starts {@code octets}. */
   abstract V decodeValue(RTIambassador rtiAmbassador, byte[] octets) throws Exception;

   public final V getValue() {
      return value;
   }

   public final S setValue(V value) {
      this.value = value;
      return self();
   }

   @Override
   public final int getOctetBoundary() {
      return Wire.COUNT_BOUNDARY;
   }

   private int length() {
      if (value == null) {
         return 0;
      }
      int length;
      try {
         length = lengthOf(value);
      } catch (RuntimeException e) {
         throw new EncoderException(name + ": the value does not tell its encoded length", e);
      }
      if (length < 0) {
         throw new EncoderException(name + ": the value announces an encoded length of " + length);
      }
      return length;
   }

   @Override
   final long endFrom(long start) {
      return start + Wire.COUNT_SIZE + length();
   }

   @Override
   final void write(ByteWrapper wrapper) {
      byte[] octets = NO_OCTETS;
      if (value != null) {
         octets = new byte[length()];
         try {
            encodeValue(value, octets);
         } catch (Exception e) {
            throw new EncoderException(name + ": the value could not be encoded: " + e, e);
         }
      }
      Wire.putCount(wrapper, octets.length);
      Wire.put(wrapper, octets);
   }

   @Override
   final void read(ByteWrapper wrapper) throws DecoderException {
      int count = Wire.getCount(wrapper);
      if (count == 0) {
         value = null;
         return;
      }
      byte[] octets = Wire.take(wrapper, count);
      if (rtiAmbassador == null) {
         throw new DecoderException(name + ": the element was made without an RTIambassador to decode with");
      }
      V decoded;
      try {
         decoded = decodeValue(rtiAmbassador, octets);
      } catch (Exception e) {
         throw new DecoderException(name + ": the value could not be decoded: " + e, e);
      }
      if (decoded == null) {
         throw new DecoderException(name + ": the factory decoded no value");
      }
      int length;
      try {
         length = lengthOf(decoded);
      } catch (RuntimeException e) {
         throw new DecoderException(name + ": the decoded value does not tell its encoded length", e);
      }
      if (length != count) {
         throw new DecoderException(name + ": " + count + " octet(s) announced, but the encoded form of the"
            + " decoded value takes " + length);
      }
      value = decoded;
   }

   @Override
   public final String toString() {
      return name + "(" + value + ")";
   }
}
