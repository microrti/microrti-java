/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti.internal.wire;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Writes one message in the protobuf wire format, for the messages of the Federate Protocol (Annex D of
 * IEEE Std 1516.1-2025, proto3).
 *
 * <p>Scalar fields with the default value of their type are left out, as proto3 does; the methods whose
 * name ends in {@code Always} write them all the same, for the alternatives of a {@code oneof}. A nested
 * message is written between {@link #begin} and {@link #end} and is always present, even empty.
 */
public final class ProtoWriter {
   /** Wire type of a varint. */
   public static final int VARINT = 0;
   /** Wire type of a 64-bit value. */
   public static final int FIXED64 = 1;
   /** Wire type of a length-delimited value. */
   public static final int LENGTH_DELIMITED = 2;
   /** Wire type of a 32-bit value. */
   public static final int FIXED32 = 5;

   private byte[] buffer;
   private int size;

   /** A writer with room for {@code capacity} bytes; it grows as needed. */
   public ProtoWriter(int capacity) {
      buffer = new byte[Math.max(capacity, 16)];
   }

   private void reserve(int more) {
      if (size + more > buffer.length) {
         buffer = Arrays.copyOf(buffer, Math.max(buffer.length * 2, size + more));
      }
   }

   private void rawVarint(long value) {
      reserve(10);
      while ((value & ~0x7FL) != 0) {
         buffer[size++] = (byte) ((value & 0x7F) | 0x80);
         value >>>= 7;
      }
      buffer[size++] = (byte) value;
   }

   private void tag(int field, int wireType) {
      rawVarint(((long) field << 3) | wireType);
   }

   /** A {@code bool} field. */
   public void bool(int field, boolean value) {
      if (value) {
         tag(field, VARINT);
         rawVarint(1);
      }
   }

   /** An {@code int32} or enumeration field. */
   public void int32(int field, int value) {
      if (value != 0) {
         tag(field, VARINT);
         rawVarint(value);
      }
   }

   /** A {@code uint32} field; the value is taken modulo 2^32. */
   public void uint32(int field, long value) {
      long unsigned = value & 0xFFFFFFFFL;
      if (unsigned != 0) {
         tag(field, VARINT);
         rawVarint(unsigned);
      }
   }

   /** A {@code double} field. */
   public void float64(int field, double value) {
      long bits = Double.doubleToRawLongBits(value);
      if (bits != 0) {
         tag(field, FIXED64);
         reserve(8);
         for (int i = 0; i < 8; i++) {
            buffer[size++] = (byte) (bits >>> (8 * i));
         }
      }
   }

   /** A {@code string} field. */
   public void string(int field, String value) {
      if (!value.isEmpty()) {
         stringAlways(field, value);
      }
   }

   /** A {@code string} field, written even when empty. */
   public void stringAlways(int field, String value) {
      bytesAlways(field, value.getBytes(StandardCharsets.UTF_8));
   }

   /** A {@code bytes} field. */
   public void bytes(int field, byte[] value) {
      if (value.length != 0) {
         bytesAlways(field, value);
      }
   }

   /** A {@code bytes} field, written even when empty. */
   public void bytesAlways(int field, byte[] value) {
      tag(field, LENGTH_DELIMITED);
      rawVarint(value.length);
      reserve(value.length);
      System.arraycopy(value, 0, buffer, size, value.length);
      size += value.length;
   }

   /**
    * Starts a nested message.
    *
    * @return the mark to give to {@link #end}
    */
   public int begin(int field) {
      tag(field, LENGTH_DELIMITED);
      reserve(1);
      return size++;
   }

   /** Ends the nested message started at {@code mark}. */
   public void end(int mark) {
      int length = size - mark - 1;
      if (length < 0x80) {
         buffer[mark] = (byte) length;
         return;
      }
      int extra = 0;
      for (int rest = length >>> 7; rest != 0; rest >>>= 7) {
         extra++;
      }
      reserve(extra);
      System.arraycopy(buffer, mark + 1, buffer, mark + 1 + extra, length);
      size += extra;
      int position = mark;
      int value = length;
      while ((value & ~0x7F) != 0) {
         buffer[position++] = (byte) ((value & 0x7F) | 0x80);
         value >>>= 7;
      }
      buffer[position] = (byte) value;
   }

   /** The message written so far. */
   public byte[] toByteArray() {
      return Arrays.copyOf(buffer, size);
   }
}
