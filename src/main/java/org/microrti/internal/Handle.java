/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti.internal;

import hla.rti1516_2025.exceptions.CouldNotDecode;
import hla.rti1516_2025.exceptions.FederateNotExecutionMember;
import hla.rti1516_2025.exceptions.NotConnected;
import java.io.Serializable;
import java.util.Arrays;

/**
 * What the ten kinds of handles have in common: the opaque bytes an RTI produced for a designator (12.2,
 * 12.13.3.3 c of IEEE Std 1516.1-2025).
 *
 * <p>The library never looks inside the bytes, so it works with the handles of any HLA 4 RTI. Two handles
 * are equal when they are of the same kind and have the same bytes; handles of different kinds are never
 * equal (12.11.6.4). The kinds are the classes of {@link Handles}.
 */
abstract class Handle implements Serializable {
   private static final long serialVersionUID = 1L;

   private static final char[] HEX = "0123456789abcdef".toCharArray();

   /** The encoded form, exactly as the RTI produced it. Never modified. */
   final byte[] data;
   private final int hash;

   Handle(byte[] data) {
      this.data = data;
      this.hash = 31 * getClass().getName().hashCode() + Arrays.hashCode(data);
   }

   /** The name of the interface of the standard API: {@code ObjectClassHandle} for example. */
   abstract String kind();

   @Override
   public final boolean equals(Object other) {
      return other == this
         || (other != null && other.getClass() == getClass() && Arrays.equals(data, ((Handle) other).data));
   }

   @Override
   public final int hashCode() {
      return hash;
   }

   /** Number of bytes of the encoded form. */
   public final int encodedLength() {
      return data.length;
   }

   /** Writes the encoded form, to be sent as a value to other federates. */
   public final void encode(byte[] buffer, int offset) {
      System.arraycopy(data, 0, buffer, offset, data.length);
   }

   /** The kind and the bytes in hexadecimal; not the name of what the handle designates. */
   @Override
   public String toString() {
      StringBuilder text = new StringBuilder(kind().length() + 2 + 2 * data.length);
      text.append(kind()).append('(');
      for (byte b : data) {
         text.append(HEX[(b >> 4) & 0xF]).append(HEX[b & 0xF]);
      }
      return text.append(')').toString();
   }

   /**
    * The bytes of a handle received as a value: everything from {@code offset} to the end of the buffer.
    * A handle has no length of its own; the encoding helpers of the standard give it one.
    *
    * @param ambassador the ambassador of the factory, or null for a factory that was deserialized
    */
   static byte[] decode(AmbassadorBase ambassador, byte[] buffer, int offset)
      throws CouldNotDecode, FederateNotExecutionMember, NotConnected {
      if (ambassador != null) {
         ambassador.requireJoined();
      }
      if (buffer == null || offset < 0 || offset >= buffer.length) {
         throw new CouldNotDecode("no bytes of a handle at offset " + offset);
      }
      return Arrays.copyOfRange(buffer, offset, buffer.length);
   }
}
