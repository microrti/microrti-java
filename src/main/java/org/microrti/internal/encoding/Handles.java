package org.microrti.internal.encoding;

import hla.rti1516_2025.AttributeHandle;
import hla.rti1516_2025.DimensionHandle;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.MessageRetractionHandle;
import hla.rti1516_2025.ObjectClassHandle;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.ParameterHandle;
import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.RegionHandle;
import hla.rti1516_2025.TransportationTypeHandle;
import hla.rti1516_2025.encoding.HLAattributeHandle;
import hla.rti1516_2025.encoding.HLAdimensionHandle;
import hla.rti1516_2025.encoding.HLAfederateHandle;
import hla.rti1516_2025.encoding.HLAinteractionClassHandle;
import hla.rti1516_2025.encoding.HLAmessageRetractionHandle;
import hla.rti1516_2025.encoding.HLAobjectClassHandle;
import hla.rti1516_2025.encoding.HLAobjectInstanceHandle;
import hla.rti1516_2025.encoding.HLAparameterHandle;
import hla.rti1516_2025.encoding.HLAregionHandle;
import hla.rti1516_2025.encoding.HLAtransportationTypeHandle;

/**
 * The ten handle elements. See {@link Encoded} for the encoding; each class only names the methods of its
 * handle type and the factory of the {@link RTIambassador} that decodes it.
 */
final class Handles {
   private Handles() {
   }

   static final class Federate extends Encoded<FederateHandle, HLAfederateHandle> implements HLAfederateHandle {
      Federate(RTIambassador rtiAmbassador, FederateHandle value) {
         super("HLAfederateHandle", rtiAmbassador, value);
      }

      @Override
      int lengthOf(FederateHandle value) {
         return value.encodedLength();
      }

      @Override
      void encodeValue(FederateHandle value, byte[] buffer) {
         value.encode(buffer, 0);
      }

      @Override
      FederateHandle decodeValue(RTIambassador rtiAmbassador, byte[] octets) throws Exception {
         return rtiAmbassador.getFederateHandleFactory().decode(octets, 0);
      }
   }

   static final class ObjectClass extends Encoded<ObjectClassHandle, HLAobjectClassHandle> implements HLAobjectClassHandle {
      ObjectClass(RTIambassador rtiAmbassador, ObjectClassHandle value) {
         super("HLAobjectClassHandle", rtiAmbassador, value);
      }

      @Override
      int lengthOf(ObjectClassHandle value) {
         return value.encodedLength();
      }

      @Override
      void encodeValue(ObjectClassHandle value, byte[] buffer) {
         value.encode(buffer, 0);
      }

      @Override
      ObjectClassHandle decodeValue(RTIambassador rtiAmbassador, byte[] octets) throws Exception {
         return rtiAmbassador.getObjectClassHandleFactory().decode(octets, 0);
      }
   }

   static final class InteractionClass extends Encoded<InteractionClassHandle, HLAinteractionClassHandle>
      implements HLAinteractionClassHandle {
      InteractionClass(RTIambassador rtiAmbassador, InteractionClassHandle value) {
         super("HLAinteractionClassHandle", rtiAmbassador, value);
      }

      @Override
      int lengthOf(InteractionClassHandle value) {
         return value.encodedLength();
      }

      @Override
      void encodeValue(InteractionClassHandle value, byte[] buffer) {
         value.encode(buffer, 0);
      }

      @Override
      InteractionClassHandle decodeValue(RTIambassador rtiAmbassador, byte[] octets) throws Exception {
         return rtiAmbassador.getInteractionClassHandleFactory().decode(octets, 0);
      }
   }

   static final class ObjectInstance extends Encoded<ObjectInstanceHandle, HLAobjectInstanceHandle>
      implements HLAobjectInstanceHandle {
      ObjectInstance(RTIambassador rtiAmbassador, ObjectInstanceHandle value) {
         super("HLAobjectInstanceHandle", rtiAmbassador, value);
      }

      @Override
      int lengthOf(ObjectInstanceHandle value) {
         return value.encodedLength();
      }

      @Override
      void encodeValue(ObjectInstanceHandle value, byte[] buffer) {
         value.encode(buffer, 0);
      }

      @Override
      ObjectInstanceHandle decodeValue(RTIambassador rtiAmbassador, byte[] octets) throws Exception {
         return rtiAmbassador.getObjectInstanceHandleFactory().decode(octets, 0);
      }
   }

   static final class Attribute extends Encoded<AttributeHandle, HLAattributeHandle> implements HLAattributeHandle {
      Attribute(RTIambassador rtiAmbassador, AttributeHandle value) {
         super("HLAattributeHandle", rtiAmbassador, value);
      }

      @Override
      int lengthOf(AttributeHandle value) {
         return value.encodedLength();
      }

      @Override
      void encodeValue(AttributeHandle value, byte[] buffer) {
         value.encode(buffer, 0);
      }

      @Override
      AttributeHandle decodeValue(RTIambassador rtiAmbassador, byte[] octets) throws Exception {
         return rtiAmbassador.getAttributeHandleFactory().decode(octets, 0);
      }
   }

   static final class Parameter extends Encoded<ParameterHandle, HLAparameterHandle> implements HLAparameterHandle {
      Parameter(RTIambassador rtiAmbassador, ParameterHandle value) {
         super("HLAparameterHandle", rtiAmbassador, value);
      }

      @Override
      int lengthOf(ParameterHandle value) {
         return value.encodedLength();
      }

      @Override
      void encodeValue(ParameterHandle value, byte[] buffer) {
         value.encode(buffer, 0);
      }

      @Override
      ParameterHandle decodeValue(RTIambassador rtiAmbassador, byte[] octets) throws Exception {
         return rtiAmbassador.getParameterHandleFactory().decode(octets, 0);
      }
   }

   static final class Dimension extends Encoded<DimensionHandle, HLAdimensionHandle> implements HLAdimensionHandle {
      Dimension(RTIambassador rtiAmbassador, DimensionHandle value) {
         super("HLAdimensionHandle", rtiAmbassador, value);
      }

      @Override
      int lengthOf(DimensionHandle value) {
         return value.encodedLength();
      }

      @Override
      void encodeValue(DimensionHandle value, byte[] buffer) {
         value.encode(buffer, 0);
      }

      @Override
      DimensionHandle decodeValue(RTIambassador rtiAmbassador, byte[] octets) throws Exception {
         return rtiAmbassador.getDimensionHandleFactory().decode(octets, 0);
      }
   }

   static final class MessageRetraction extends Encoded<MessageRetractionHandle, HLAmessageRetractionHandle>
      implements HLAmessageRetractionHandle {
      MessageRetraction(RTIambassador rtiAmbassador, MessageRetractionHandle value) {
         super("HLAmessageRetractionHandle", rtiAmbassador, value);
      }

      @Override
      int lengthOf(MessageRetractionHandle value) {
         return value.encodedLength();
      }

      @Override
      void encodeValue(MessageRetractionHandle value, byte[] buffer) {
         value.encode(buffer, 0);
      }

      @Override
      MessageRetractionHandle decodeValue(RTIambassador rtiAmbassador, byte[] octets) throws Exception {
         return rtiAmbassador.getMessageRetractionHandleFactory().decode(octets, 0);
      }
   }

   static final class Region extends Encoded<RegionHandle, HLAregionHandle> implements HLAregionHandle {
      Region(RTIambassador rtiAmbassador, RegionHandle value) {
         super("HLAregionHandle", rtiAmbassador, value);
      }

      @Override
      int lengthOf(RegionHandle value) {
         return value.encodedLength();
      }

      @Override
      void encodeValue(RegionHandle value, byte[] buffer) {
         value.encode(buffer, 0);
      }

      @Override
      RegionHandle decodeValue(RTIambassador rtiAmbassador, byte[] octets) throws Exception {
         return rtiAmbassador.getRegionHandleFactory().decode(octets, 0);
      }
   }

   static final class TransportationType extends Encoded<TransportationTypeHandle, HLAtransportationTypeHandle>
      implements HLAtransportationTypeHandle {
      TransportationType(RTIambassador rtiAmbassador, TransportationTypeHandle value) {
         super("HLAtransportationTypeHandle", rtiAmbassador, value);
      }

      @Override
      int lengthOf(TransportationTypeHandle value) {
         return value.encodedLength();
      }

      @Override
      void encodeValue(TransportationTypeHandle value, byte[] buffer) {
         value.encode(buffer, 0);
      }

      @Override
      TransportationTypeHandle decodeValue(RTIambassador rtiAmbassador, byte[] octets) throws Exception {
         return rtiAmbassador.getTransportationTypeHandleFactory().decode(octets, 0);
      }
   }
}
