/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti.internal.wire;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Reads one message in the protobuf wire format, field by field.
 *
 * <p>{@link #next} gives the number of the next field, 0 at the end of the message; the value is then
 * read with the method of its type, or left out with {@link #skip}. A field this library does not know is
 * skipped by its caller: a newer RTI may send more. Nothing here trusts the message: a length that runs
 * past the end, a value of another wire type or a varint without end is a {@link WireException}.
 */
public final class ProtoReader {
   private final byte[] data;
   private final int limit;
   private int position;
   private int wireType;

   /** A reader of a whole array. */
   public ProtoReader(byte[] data) {
      this(data, 0, data.length);
   }

   private ProtoReader(byte[] data, int offset, int length) {
      this.data = data;
      this.position = offset;
      this.limit = offset + length;
   }

   private long rawVarint() throws WireException {
      long value = 0;
      for (int shift = 0; shift < 64; shift += 7) {
         if (position >= limit) {
            throw new WireException("truncated varint");
         }
         byte b = data[position++];
         value |= (long) (b & 0x7F) << shift;
         if (b >= 0) {
            return value;
         }
      }
      throw new WireException("varint longer than ten bytes");
   }

   /** The number of the next field, or 0 at the end of the message. */
   public int next() throws WireException {
      if (position >= limit) {
         return 0;
      }
      long tag = rawVarint();
      wireType = (int) (tag & 7);
      long field = tag >>> 3;
      if (field == 0 || field > 0x1FFFFFFF) {
         throw new WireException("invalid field number " + field);
      }
      return (int) field;
   }

   private void expect(int expected, String what) throws WireException {
      if (wireType != expected) {
         throw new WireException("a " + what + " field has wire type " + wireType);
      }
   }

   private int length() throws WireException {
      long length = rawVarint();
      if (length < 0 || length > limit - position) {
         throw new WireException("a field of " + Long.toUnsignedString(length) + " bytes runs past the end");
      }
      return (int) length;
   }

   /** The value of a {@code bool} field. */
   public boolean bool() throws WireException {
      expect(ProtoWriter.VARINT, "bool");
      return rawVarint() != 0;
   }

   /** The value of an {@code int32} or enumeration field. */
   public int int32() throws WireException {
      expect(ProtoWriter.VARINT, "int32");
      return (int) rawVarint();
   }

   /** The value of a {@code uint32} field, between 0 and 2^32 - 1. */
   public long uint32() throws WireException {
      expect(ProtoWriter.VARINT, "uint32");
      return rawVarint() & 0xFFFFFFFFL;
   }

   /** The value of a {@code double} field. */
   public double float64() throws WireException {
      expect(ProtoWriter.FIXED64, "double");
      if (limit - position < 8) {
         throw new WireException("truncated double");
      }
      long bits = 0;
      for (int i = 0; i < 8; i++) {
         bits |= (long) (data[position++] & 0xFF) << (8 * i);
      }
      return Double.longBitsToDouble(bits);
   }

   /** The value of a {@code bytes} field. */
   public byte[] bytes() throws WireException {
      expect(ProtoWriter.LENGTH_DELIMITED, "bytes");
      int length = length();
      byte[] value = Arrays.copyOfRange(data, position, position + length);
      position += length;
      return value;
   }

   /** The value of a {@code string} field. */
   public String string() throws WireException {
      expect(ProtoWriter.LENGTH_DELIMITED, "string");
      int length = length();
      String value = new String(data, position, length, StandardCharsets.UTF_8);
      position += length;
      return value;
   }

   /** A reader of the nested message of a field. */
   public ProtoReader message() throws WireException {
      expect(ProtoWriter.LENGTH_DELIMITED, "message");
      int length = length();
      ProtoReader nested = new ProtoReader(data, position, length);
      position += length;
      return nested;
   }

   /** Leaves the current field out. */
   public void skip() throws WireException {
      switch (wireType) {
         case ProtoWriter.VARINT:
            rawVarint();
            break;
         case ProtoWriter.FIXED64:
            advance(8);
            break;
         case ProtoWriter.LENGTH_DELIMITED: {
            // The length is read first: it moves the position past itself.
            int length = length();
            position += length;
            break;
         }
         case ProtoWriter.FIXED32:
            advance(4);
            break;
         default:
            throw new WireException("unsupported wire type " + wireType);
      }
   }

   private void advance(int count) throws WireException {
      if (limit - position < count) {
         throw new WireException("truncated field");
      }
      position += count;
   }
}
