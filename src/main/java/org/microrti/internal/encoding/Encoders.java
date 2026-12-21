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
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DataElementFactory;
import hla.rti1516_2025.encoding.EncoderFactory;
import hla.rti1516_2025.encoding.HLAASCIIchar;
import hla.rti1516_2025.encoding.HLAASCIIstring;
import hla.rti1516_2025.encoding.HLAattributeHandle;
import hla.rti1516_2025.encoding.HLAboolean;
import hla.rti1516_2025.encoding.HLAbyte;
import hla.rti1516_2025.encoding.HLAdimensionHandle;
import hla.rti1516_2025.encoding.HLAextendableVariantRecord;
import hla.rti1516_2025.encoding.HLAfederateHandle;
import hla.rti1516_2025.encoding.HLAfixedArray;
import hla.rti1516_2025.encoding.HLAfixedRecord;
import hla.rti1516_2025.encoding.HLAfloat32BE;
import hla.rti1516_2025.encoding.HLAfloat32LE;
import hla.rti1516_2025.encoding.HLAfloat64BE;
import hla.rti1516_2025.encoding.HLAfloat64LE;
import hla.rti1516_2025.encoding.HLAinteger16BE;
import hla.rti1516_2025.encoding.HLAinteger16LE;
import hla.rti1516_2025.encoding.HLAinteger32BE;
import hla.rti1516_2025.encoding.HLAinteger32LE;
import hla.rti1516_2025.encoding.HLAinteger64BE;
import hla.rti1516_2025.encoding.HLAinteger64LE;
import hla.rti1516_2025.encoding.HLAinteractionClassHandle;
import hla.rti1516_2025.encoding.HLAlogicalTime;
import hla.rti1516_2025.encoding.HLAlogicalTimeInterval;
import hla.rti1516_2025.encoding.HLAmessageRetractionHandle;
import hla.rti1516_2025.encoding.HLAobjectClassHandle;
import hla.rti1516_2025.encoding.HLAobjectInstanceHandle;
import hla.rti1516_2025.encoding.HLAoctet;
import hla.rti1516_2025.encoding.HLAoctetPairBE;
import hla.rti1516_2025.encoding.HLAoctetPairLE;
import hla.rti1516_2025.encoding.HLAopaqueData;
import hla.rti1516_2025.encoding.HLAparameterHandle;
import hla.rti1516_2025.encoding.HLAregionHandle;
import hla.rti1516_2025.encoding.HLAtransportationTypeHandle;
import hla.rti1516_2025.encoding.HLAunicodeChar;
import hla.rti1516_2025.encoding.HLAunicodeString;
import hla.rti1516_2025.encoding.HLAunsignedInteger16BE;
import hla.rti1516_2025.encoding.HLAunsignedInteger16LE;
import hla.rti1516_2025.encoding.HLAunsignedInteger32BE;
import hla.rti1516_2025.encoding.HLAunsignedInteger32LE;
import hla.rti1516_2025.encoding.HLAunsignedInteger64BE;
import hla.rti1516_2025.encoding.HLAunsignedInteger64LE;
import hla.rti1516_2025.encoding.HLAvariableArray;
import hla.rti1516_2025.encoding.HLAvariantRecord;
import hla.rti1516_2025.time.LogicalTime;
import hla.rti1516_2025.time.LogicalTimeInterval;

/**
 * The encoding helpers of the standard API (IEEE 1516.1-2025, 12.11.4.2): the {@link EncoderFactory} that
 * {@code RtiFactory.getEncoderFactory()} returns.
 *
 * <p>The elements encode and decode HLA data as IEEE 1516.2-2025, 4.14 defines it, octet for octet as the
 * Rust crate {@code microrti-encoding} does, in plain Java. Every element aligns itself on its octet
 * boundary, counted from the origin of the {@code ByteWrapper} (the start of the outermost value), writes
 * zeros as padding and ignores what the padding it reads holds.
 *
 * <p>Decoding never lets an {@code ArrayIndexOutOfBoundsException} out and never allocates on the word of
 * a count: input that is truncated or inconsistent is a {@code DecoderException}. After one, the element
 * holds an unspecified but valid value.
 *
 * <p>An element created without a value holds zero, {@code false}, an empty string or no octets; a handle
 * or logical time element holds no value ({@code null}), which is encoded as an empty array.
 *
 * <p>The factory has no state. Elements are not safe for use by several threads at once.
 */
public final class Encoders implements EncoderFactory {
   private static final byte[] NO_OCTETS = new byte[0];

   /** Creates the factory. */
   public Encoders() {
   }

   @Override
   public HLAASCIIchar createHLAASCIIchar() {
      return new Scalars.AsciiChar((byte) 0);
   }

   @Override
   public HLAASCIIchar createHLAASCIIchar(byte b) {
      return new Scalars.AsciiChar(b);
   }

   @Override
   public HLAASCIIstring createHLAASCIIstring() {
      return new Strings.Ascii("");
   }

   @Override
   public HLAASCIIstring createHLAASCIIstring(String s) {
      return new Strings.Ascii(s);
   }

   @Override
   public HLAboolean createHLAboolean() {
      return new Scalars.Bool(false);
   }

   @Override
   public HLAboolean createHLAboolean(boolean b) {
      return new Scalars.Bool(b);
   }

   @Override
   public HLAbyte createHLAbyte() {
      return new Scalars.PlainByte((byte) 0);
   }

   @Override
   public HLAbyte createHLAbyte(byte b) {
      return new Scalars.PlainByte(b);
   }

   @Override
   public <T extends DataElement> HLAvariantRecord<T> createHLAvariantRecord(T discriminant) {
      return new VariantRecord<>(discriminant);
   }

   @Override
   public <T extends DataElement> HLAextendableVariantRecord<T> createHLAextendableVariantRecord(T discriminant) {
      return new ExtendableVariantRecord<>(discriminant);
   }

   @Override
   public HLAfixedRecord createHLAfixedRecord() {
      return new FixedRecord();
   }

   @Override
   public <T extends DataElement> HLAfixedArray<T> createHLAfixedArray(DataElementFactory<T> factory, int size) {
      return new FixedArray<>(factory, size);
   }

   /** {@inheritDoc} The array of elements is only read: the elements are copied into the new array. */
   @Override
   @SafeVarargs
   @SuppressWarnings("varargs")
   public final <T extends DataElement> HLAfixedArray<T> createHLAfixedArray(T... elements) {
      return new FixedArray<>(elements);
   }

   @Override
   public HLAfloat32BE createHLAfloat32BE() {
      return new Scalars.Float32BE(0);
   }

   @Override
   public HLAfloat32BE createHLAfloat32BE(float f) {
      return new Scalars.Float32BE(f);
   }

   @Override
   public HLAfloat32LE createHLAfloat32LE() {
      return new Scalars.Float32LE(0);
   }

   @Override
   public HLAfloat32LE createHLAfloat32LE(float f) {
      return new Scalars.Float32LE(f);
   }

   @Override
   public HLAfloat64BE createHLAfloat64BE() {
      return new Scalars.Float64BE(0);
   }

   @Override
   public HLAfloat64BE createHLAfloat64BE(double d) {
      return new Scalars.Float64BE(d);
   }

   @Override
   public HLAfloat64LE createHLAfloat64LE() {
      return new Scalars.Float64LE(0);
   }

   @Override
   public HLAfloat64LE createHLAfloat64LE(double d) {
      return new Scalars.Float64LE(d);
   }

   @Override
   public HLAinteger16BE createHLAinteger16BE() {
      return new Scalars.Integer16BE((short) 0);
   }

   @Override
   public HLAinteger16BE createHLAinteger16BE(short s) {
      return new Scalars.Integer16BE(s);
   }

   @Override
   public HLAinteger16LE createHLAinteger16LE() {
      return new Scalars.Integer16LE((short) 0);
   }

   @Override
   public HLAinteger16LE createHLAinteger16LE(short s) {
      return new Scalars.Integer16LE(s);
   }

   @Override
   public HLAinteger32BE createHLAinteger32BE() {
      return new Scalars.Integer32BE(0);
   }

   @Override
   public HLAinteger32BE createHLAinteger32BE(int i) {
      return new Scalars.Integer32BE(i);
   }

   @Override
   public HLAinteger32LE createHLAinteger32LE() {
      return new Scalars.Integer32LE(0);
   }

   @Override
   public HLAinteger32LE createHLAinteger32LE(int i) {
      return new Scalars.Integer32LE(i);
   }

   @Override
   public HLAinteger64BE createHLAinteger64BE() {
      return new Scalars.Integer64BE(0);
   }

   @Override
   public HLAinteger64BE createHLAinteger64BE(long l) {
      return new Scalars.Integer64BE(l);
   }

   @Override
   public HLAinteger64LE createHLAinteger64LE() {
      return new Scalars.Integer64LE(0);
   }

   @Override
   public HLAinteger64LE createHLAinteger64LE(long l) {
      return new Scalars.Integer64LE(l);
   }

   @Override
   public HLAunsignedInteger16BE createHLAunsignedInteger16BE() {
      return new Scalars.UnsignedInteger16BE((short) 0);
   }

   @Override
   public HLAunsignedInteger16BE createHLAunsignedInteger16BE(short s) {
      return new Scalars.UnsignedInteger16BE(s);
   }

   @Override
   public HLAunsignedInteger16LE createHLAunsignedInteger16LE() {
      return new Scalars.UnsignedInteger16LE((short) 0);
   }

   @Override
   public HLAunsignedInteger16LE createHLAunsignedInteger16LE(short s) {
      return new Scalars.UnsignedInteger16LE(s);
   }

   @Override
   public HLAunsignedInteger32BE createHLAunsignedInteger32BE() {
      return new Scalars.UnsignedInteger32BE(0);
   }

   @Override
   public HLAunsignedInteger32BE createHLAunsignedInteger32BE(int i) {
      return new Scalars.UnsignedInteger32BE(i);
   }

   @Override
   public HLAunsignedInteger32LE createHLAunsignedInteger32LE() {
      return new Scalars.UnsignedInteger32LE(0);
   }

   @Override
   public HLAunsignedInteger32LE createHLAunsignedInteger32LE(int i) {
      return new Scalars.UnsignedInteger32LE(i);
   }

   @Override
   public HLAunsignedInteger64BE createHLAunsignedInteger64BE() {
      return new Scalars.UnsignedInteger64BE(0);
   }

   @Override
   public HLAunsignedInteger64BE createHLAunsignedInteger64BE(long l) {
      return new Scalars.UnsignedInteger64BE(l);
   }

   @Override
   public HLAunsignedInteger64LE createHLAunsignedInteger64LE() {
      return new Scalars.UnsignedInteger64LE(0);
   }

   @Override
   public HLAunsignedInteger64LE createHLAunsignedInteger64LE(long l) {
      return new Scalars.UnsignedInteger64LE(l);
   }

   @Override
   public HLAoctet createHLAoctet() {
      return new Scalars.Octet((byte) 0);
   }

   @Override
   public HLAoctet createHLAoctet(byte b) {
      return new Scalars.Octet(b);
   }

   @Override
   public HLAoctetPairBE createHLAoctetPairBE() {
      return new Scalars.OctetPairBE((short) 0);
   }

   @Override
   public HLAoctetPairBE createHLAoctetPairBE(short s) {
      return new Scalars.OctetPairBE(s);
   }

   @Override
   public HLAoctetPairLE createHLAoctetPairLE() {
      return new Scalars.OctetPairLE((short) 0);
   }

   @Override
   public HLAoctetPairLE createHLAoctetPairLE(short s) {
      return new Scalars.OctetPairLE(s);
   }

   @Override
   public HLAopaqueData createHLAopaqueData() {
      return new Strings.Opaque(NO_OCTETS);
   }

   @Override
   public HLAopaqueData createHLAopaqueData(byte[] b) {
      return new Strings.Opaque(b);
   }

   @Override
   public HLAunicodeChar createHLAunicodeChar() {
      return new Scalars.UnicodeChar((short) 0);
   }

   @Override
   public HLAunicodeChar createHLAunicodeChar(short c) {
      return new Scalars.UnicodeChar(c);
   }

   @Override
   public HLAunicodeString createHLAunicodeString() {
      return new Strings.Unicode("");
   }

   @Override
   public HLAunicodeString createHLAunicodeString(String s) {
      return new Strings.Unicode(s);
   }

   /** {@inheritDoc} The array of elements is only read: the elements are copied into the new array. */
   @Override
   @SafeVarargs
   @SuppressWarnings("varargs")
   public final <T extends DataElement> HLAvariableArray<T> createHLAvariableArray(DataElementFactory<T> factory,
                                                                                   T... elements) {
      return new VariableArray<>(factory, elements);
   }

   @Override
   public HLAfederateHandle createHLAfederateHandle(RTIambassador rtiAmbassador) {
      return new Handles.Federate(rtiAmbassador, null);
   }

   @Override
   public HLAfederateHandle createHLAfederateHandle(RTIambassador rtiAmbassador, FederateHandle federateHandle) {
      return new Handles.Federate(rtiAmbassador, federateHandle);
   }

   @Override
   public HLAobjectClassHandle createHLAobjectClassHandle(RTIambassador rtiAmbassador) {
      return new Handles.ObjectClass(rtiAmbassador, null);
   }

   @Override
   public HLAobjectClassHandle createHLAobjectClassHandle(RTIambassador rtiAmbassador,
                                                          ObjectClassHandle objectClassHandle) {
      return new Handles.ObjectClass(rtiAmbassador, objectClassHandle);
   }

   @Override
   public HLAinteractionClassHandle createHLAinteractionClassHandle(RTIambassador rtiAmbassador) {
      return new Handles.InteractionClass(rtiAmbassador, null);
   }

   @Override
   public HLAinteractionClassHandle createHLAinteractionClassHandle(RTIambassador rtiAmbassador,
                                                                    InteractionClassHandle interactionClassHandle) {
      return new Handles.InteractionClass(rtiAmbassador, interactionClassHandle);
   }

   @Override
   public HLAobjectInstanceHandle createHLAobjectInstanceHandle(RTIambassador rtiAmbassador) {
      return new Handles.ObjectInstance(rtiAmbassador, null);
   }

   @Override
   public HLAobjectInstanceHandle createHLAobjectInstanceHandle(RTIambassador rtiAmbassador,
                                                                ObjectInstanceHandle objectInstanceHandle) {
      return new Handles.ObjectInstance(rtiAmbassador, objectInstanceHandle);
   }

   @Override
   public HLAattributeHandle createHLAattributeHandle(RTIambassador rtiAmbassador) {
      return new Handles.Attribute(rtiAmbassador, null);
   }

   @Override
   public HLAattributeHandle createHLAattributeHandle(RTIambassador rtiAmbassador, AttributeHandle attributeHandle) {
      return new Handles.Attribute(rtiAmbassador, attributeHandle);
   }

   @Override
   public HLAparameterHandle createHLAparameterHandle(RTIambassador rtiAmbassador) {
      return new Handles.Parameter(rtiAmbassador, null);
   }

   @Override
   public HLAparameterHandle createHLAparameterHandle(RTIambassador rtiAmbassador, ParameterHandle parameterHandle) {
      return new Handles.Parameter(rtiAmbassador, parameterHandle);
   }

   @Override
   public HLAdimensionHandle createHLAdimensionHandle(RTIambassador rtiAmbassador) {
      return new Handles.Dimension(rtiAmbassador, null);
   }

   @Override
   public HLAdimensionHandle createHLAdimensionHandle(RTIambassador rtiAmbassador, DimensionHandle dimensionHandle) {
      return new Handles.Dimension(rtiAmbassador, dimensionHandle);
   }

   @Override
   public HLAmessageRetractionHandle createHLAmessageRetractionHandle(RTIambassador rtiAmbassador) {
      return new Handles.MessageRetraction(rtiAmbassador, null);
   }

   @Override
   public HLAmessageRetractionHandle createHLAmessageRetractionHandle(RTIambassador rtiAmbassador,
                                                                      MessageRetractionHandle messageRetractionHandle) {
      return new Handles.MessageRetraction(rtiAmbassador, messageRetractionHandle);
   }

   @Override
   public HLAregionHandle createHLAregionHandle(RTIambassador rtiAmbassador) {
      return new Handles.Region(rtiAmbassador, null);
   }

   @Override
   public HLAregionHandle createHLAregionHandle(RTIambassador rtiAmbassador, RegionHandle regionHandle) {
      return new Handles.Region(rtiAmbassador, regionHandle);
   }

   @Override
   public HLAtransportationTypeHandle createHLAtransportationTypeHandle(RTIambassador rtiAmbassador) {
      return new Handles.TransportationType(rtiAmbassador, null);
   }

   @Override
   public HLAtransportationTypeHandle createHLAtransportationTypeHandle(RTIambassador rtiAmbassador,
                                                                        TransportationTypeHandle transportationTypeHandle) {
      return new Handles.TransportationType(rtiAmbassador, transportationTypeHandle);
   }

   @Override
   public <T extends LogicalTime<T, U>, U extends LogicalTimeInterval<U>> HLAlogicalTime<T, U> createHLAlogicalTime(
      RTIambassador rtiAmbassador) {
      return new Times.Time<>(rtiAmbassador, null);
   }

   @Override
   public <T extends LogicalTime<T, U>, U extends LogicalTimeInterval<U>> HLAlogicalTime<T, U> createHLAlogicalTime(
      RTIambassador rtiAmbassador, T logicalTime) {
      return new Times.Time<>(rtiAmbassador, logicalTime);
   }

   @Override
   public <T extends LogicalTime<T, U>, U extends LogicalTimeInterval<U>> HLAlogicalTimeInterval<T, U> createHLAlogicalTimeInterval(
      RTIambassador rtiAmbassador) {
      return new Times.Interval<>(rtiAmbassador, null);
   }

   @Override
   public <T extends LogicalTime<T, U>, U extends LogicalTimeInterval<U>> HLAlogicalTimeInterval<T, U> createHLAlogicalTimeInterval(
      RTIambassador rtiAmbassador, U logicalTimeInterval) {
      return new Times.Interval<>(rtiAmbassador, logicalTimeInterval);
   }
}
