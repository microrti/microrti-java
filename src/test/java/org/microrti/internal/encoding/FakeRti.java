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
import hla.rti1516_2025.exceptions.CouldNotDecode;
import hla.rti1516_2025.exceptions.CouldNotEncode;
import hla.rti1516_2025.exceptions.FederateNotExecutionMember;
import hla.rti1516_2025.exceptions.NotConnected;
import hla.rti1516_2025.exceptions.RTIinternalError;
import hla.rti1516_2025.time.LogicalTime;
import hla.rti1516_2025.time.LogicalTimeFactory;
import hla.rti1516_2025.time.LogicalTimeInterval;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A stand-in for the RTI: an {@link RTIambassador} that answers the factory getters the handle and time
 * elements may use, and fails the test on any other call. It records the getters it was asked for.
 *
 * <p>Nothing here is an RTI: handles are opaque octets, and a time is a number of 64 bits.
 */
final class FakeRti {
   /** What the ambassador and its factories do when asked to decode. */
   enum Behaviour {
      /** The factory takes every octet from the offset as the handle. */
      DECODES,
      /** The factory takes four octets as the handle, whatever follows them. */
      DECODES_FOUR_OCTETS,
      /** The ambassador is not connected. */
      NOT_CONNECTED,
      /** The federate has not joined. */
      NOT_JOINED,
      /** The factory refuses the octets. */
      COULD_NOT_DECODE,
      /** The factory fails inside the RTI. */
      INTERNAL_ERROR,
      /** The factory throws something unchecked. */
      UNCHECKED,
      /** The factory returns nothing. */
      RETURNS_NULL
   }

   private final List<String> asked = new ArrayList<>();
   private final Behaviour behaviour;
   private final RTIambassador ambassador;

   FakeRti() {
      this(Behaviour.DECODES);
   }

   FakeRti(Behaviour behaviour) {
      this.behaviour = behaviour;
      this.ambassador = (RTIambassador) Proxy.newProxyInstance(FakeRti.class.getClassLoader(),
         new Class<?>[] {RTIambassador.class}, (proxy, method, arguments) -> answer(method));
   }

   RTIambassador ambassador() {
      return ambassador;
   }

   /** The getters the ambassador was asked for, in order. */
   List<String> asked() {
      return asked;
   }

   private Object answer(Method method) throws Exception {
      String name = method.getName();
      if (name.equals("toString")) {
         return "FakeRti";
      }
      boolean handleFactory = name.startsWith("get") && name.endsWith("HandleFactory");
      if (!handleFactory && !name.equals("getTimeFactory")) {
         throw new AssertionError("an encoding element called RTIambassador." + name);
      }
      asked.add(name);
      if (behaviour == Behaviour.NOT_CONNECTED) {
         throw new NotConnected("the fake is not connected");
      }
      if (behaviour == Behaviour.NOT_JOINED) {
         throw new FederateNotExecutionMember("the fake has not joined");
      }
      if (!handleFactory) {
         return new FakeTimeFactory(behaviour);
      }
      Class<?> factoryType = method.getReturnType();
      return Proxy.newProxyInstance(FakeRti.class.getClassLoader(), new Class<?>[] {factoryType},
         (proxy, factoryMethod, arguments) -> {
            if (!factoryMethod.getName().equals("decode")) {
               throw new AssertionError("an encoding element called " + factoryType.getSimpleName() + "."
                  + factoryMethod.getName());
            }
            return decodeHandle((byte[]) arguments[0], (Integer) arguments[1]);
         });
   }

   private Object decodeHandle(byte[] buffer, int offset) throws Exception {
      switch (behaviour) {
         case DECODES:
            return new FakeHandle(Arrays.copyOfRange(buffer, offset, buffer.length));
         case DECODES_FOUR_OCTETS:
            // Fewer than four octets: what a careless factory does.
            return new FakeHandle(new byte[] {buffer[offset], buffer[offset + 1], buffer[offset + 2], buffer[offset + 3]});
         case COULD_NOT_DECODE:
            throw new CouldNotDecode("the fake refuses these octets");
         case INTERNAL_ERROR:
            throw new RTIinternalError("the fake broke");
         case UNCHECKED:
            throw new IllegalStateException("the fake threw");
         case RETURNS_NULL:
            return null;
         default:
            throw new AssertionError(behaviour);
      }
   }

   /** A handle of any of the ten kinds: opaque octets. */
   static final class FakeHandle implements FederateHandle, ObjectClassHandle, InteractionClassHandle,
      ObjectInstanceHandle, AttributeHandle, ParameterHandle, DimensionHandle, MessageRetractionHandle, RegionHandle,
      TransportationTypeHandle {
      private static final long serialVersionUID = 1L;

      private final byte[] octets;
      private final int announcedLength;
      private final boolean failsToEncode;

      FakeHandle(byte[] octets) {
         this(octets, octets.length, false);
      }

      private FakeHandle(byte[] octets, int announcedLength, boolean failsToEncode) {
         this.octets = octets.clone();
         this.announcedLength = announcedLength;
         this.failsToEncode = failsToEncode;
      }

      /** A handle that announces a length no encoding can have. */
      static FakeHandle announcing(int length) {
         return new FakeHandle(new byte[0], length, false);
      }

      /** A handle whose {@code encode} throws. */
      static FakeHandle failingToEncode() {
         return new FakeHandle(new byte[4], 4, true);
      }

      @Override
      public int encodedLength() {
         return announcedLength;
      }

      @Override
      public void encode(byte[] buffer, int offset) {
         if (failsToEncode) {
            throw new IllegalStateException("the fake handle cannot be encoded");
         }
         System.arraycopy(octets, 0, buffer, offset, octets.length);
      }

      @Override
      public boolean equals(Object other) {
         return other instanceof FakeHandle && Arrays.equals(octets, ((FakeHandle) other).octets);
      }

      @Override
      public int hashCode() {
         return Arrays.hashCode(octets);
      }

      @Override
      public String toString() {
         return "FakeHandle(" + Checks.hex(octets) + ")";
      }
   }

   /** A logical time: a number of 64 bits, most significant octet first. */
   static final class FakeTime implements LogicalTime<FakeTime, FakeInterval> {
      private static final long serialVersionUID = 1L;

      final long value;
      private final boolean failsToEncode;

      FakeTime(long value) {
         this(value, false);
      }

      private FakeTime(long value, boolean failsToEncode) {
         this.value = value;
         this.failsToEncode = failsToEncode;
      }

      /** A time whose {@code encode} throws the exception of the interface. */
      static FakeTime failingToEncode() {
         return new FakeTime(0, true);
      }

      @Override
      public boolean isInitial() {
         return value == 0;
      }

      @Override
      public boolean isFinal() {
         return value == Long.MAX_VALUE;
      }

      @Override
      public FakeTime add(FakeInterval val) {
         return new FakeTime(value + val.value);
      }

      @Override
      public FakeTime subtract(FakeInterval val) {
         return new FakeTime(value - val.value);
      }

      @Override
      public FakeInterval distance(FakeTime val) {
         return new FakeInterval(Math.abs(value - val.value));
      }

      @Override
      public int compareTo(FakeTime other) {
         return Long.compare(value, other.value);
      }

      @Override
      public int encodedLength() {
         return 8;
      }

      @Override
      public void encode(byte[] buffer, int offset) throws CouldNotEncode {
         if (failsToEncode) {
            throw new CouldNotEncode("the fake time cannot be encoded");
         }
         put(value, buffer, offset);
      }

      @Override
      public boolean equals(Object other) {
         return other instanceof FakeTime && value == ((FakeTime) other).value;
      }

      @Override
      public int hashCode() {
         return Long.hashCode(value);
      }

      @Override
      public String toString() {
         return "FakeTime(" + value + ")";
      }
   }

   /** A logical time interval: a number of 64 bits, most significant octet first. */
   static final class FakeInterval implements LogicalTimeInterval<FakeInterval> {
      private static final long serialVersionUID = 1L;

      final long value;

      FakeInterval(long value) {
         this.value = value;
      }

      @Override
      public boolean isZero() {
         return value == 0;
      }

      @Override
      public boolean isEpsilon() {
         return value == 1;
      }

      @Override
      public FakeInterval add(FakeInterval addend) {
         return new FakeInterval(value + addend.value);
      }

      @Override
      public FakeInterval subtract(FakeInterval subtrahend) {
         return new FakeInterval(value - subtrahend.value);
      }

      @Override
      public int compareTo(FakeInterval other) {
         return Long.compare(value, other.value);
      }

      @Override
      public int encodedLength() {
         return 8;
      }

      @Override
      public void encode(byte[] buffer, int offset) {
         put(value, buffer, offset);
      }

      @Override
      public boolean equals(Object other) {
         return other instanceof FakeInterval && value == ((FakeInterval) other).value;
      }

      @Override
      public int hashCode() {
         return Long.hashCode(value);
      }

      @Override
      public String toString() {
         return "FakeInterval(" + value + ")";
      }
   }

   /** The time factory of the fake federation execution. */
   static final class FakeTimeFactory implements LogicalTimeFactory<FakeTime, FakeInterval> {
      private static final long serialVersionUID = 1L;

      private final Behaviour behaviour;

      FakeTimeFactory(Behaviour behaviour) {
         this.behaviour = behaviour;
      }

      private long decode(byte[] buffer, int offset) throws CouldNotDecode {
         switch (behaviour) {
            case COULD_NOT_DECODE:
               throw new CouldNotDecode("the fake refuses these octets");
            case UNCHECKED:
               throw new IllegalStateException("the fake threw");
            default:
               break;
         }
         if (buffer.length - offset < 8) {
            throw new CouldNotDecode("a fake time takes eight octets, " + (buffer.length - offset) + " given");
         }
         long value = 0;
         for (int i = 0; i < 8; i++) {
            value = value << 8 | (buffer[offset + i] & 0xFF);
         }
         return value;
      }

      @Override
      public FakeTime decodeTime(byte[] buffer, int offset) throws CouldNotDecode {
         long value = decode(buffer, offset);
         return behaviour == Behaviour.RETURNS_NULL ? null : new FakeTime(value);
      }

      @Override
      public FakeInterval decodeInterval(byte[] buffer, int offset) throws CouldNotDecode {
         long value = decode(buffer, offset);
         return behaviour == Behaviour.RETURNS_NULL ? null : new FakeInterval(value);
      }

      @Override
      public FakeTime makeInitial() {
         return new FakeTime(0);
      }

      @Override
      public FakeTime makeFinal() {
         return new FakeTime(Long.MAX_VALUE);
      }

      @Override
      public FakeInterval makeZero() {
         return new FakeInterval(0);
      }

      @Override
      public FakeInterval makeEpsilon() {
         return new FakeInterval(1);
      }

      @Override
      public String getName() {
         return "FakeTime";
      }
   }

   private static void put(long value, byte[] buffer, int offset) {
      for (int i = 0; i < 8; i++) {
         buffer[offset + i] = (byte) (value >>> (8 * (7 - i)));
      }
   }
}
