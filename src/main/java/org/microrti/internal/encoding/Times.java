package org.microrti.internal.encoding;

import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.encoding.HLAlogicalTime;
import hla.rti1516_2025.encoding.HLAlogicalTimeInterval;
import hla.rti1516_2025.time.LogicalTime;
import hla.rti1516_2025.time.LogicalTimeInterval;

/**
 * The two logical time elements. See {@link Encoded} for the encoding. The value is decoded by the time
 * factory of the {@link RTIambassador}, that of the federation execution the federate has joined: the
 * encoded form does not say which time representation it uses.
 */
final class Times {
   private Times() {
   }

   static final class Time<T extends LogicalTime<T, U>, U extends LogicalTimeInterval<U>>
      extends Encoded<T, HLAlogicalTime<T, U>> implements HLAlogicalTime<T, U> {
      Time(RTIambassador rtiAmbassador, T value) {
         super("HLAlogicalTime", rtiAmbassador, value);
      }

      @Override
      int lengthOf(T value) {
         return value.encodedLength();
      }

      @Override
      void encodeValue(T value, byte[] buffer) throws Exception {
         value.encode(buffer, 0);
      }

      /** The caller's type parameters name the time type of the federation execution; nothing checks them. */
      @Override
      @SuppressWarnings("unchecked")
      T decodeValue(RTIambassador rtiAmbassador, byte[] octets) throws Exception {
         return (T) rtiAmbassador.getTimeFactory().decodeTime(octets, 0);
      }
   }

   static final class Interval<T extends LogicalTime<T, U>, U extends LogicalTimeInterval<U>>
      extends Encoded<U, HLAlogicalTimeInterval<T, U>> implements HLAlogicalTimeInterval<T, U> {
      Interval(RTIambassador rtiAmbassador, U value) {
         super("HLAlogicalTimeInterval", rtiAmbassador, value);
      }

      @Override
      int lengthOf(U value) {
         return value.encodedLength();
      }

      @Override
      void encodeValue(U value, byte[] buffer) throws Exception {
         value.encode(buffer, 0);
      }

      /** The caller's type parameters name the time type of the federation execution; nothing checks them. */
      @Override
      @SuppressWarnings("unchecked")
      U decodeValue(RTIambassador rtiAmbassador, byte[] octets) throws Exception {
         return (U) rtiAmbassador.getTimeFactory().decodeInterval(octets, 0);
      }
   }
}
