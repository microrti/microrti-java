/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti.internal;

import hla.rti1516_2025.DimensionHandle;
import hla.rti1516_2025.DimensionHandleSet;
import hla.rti1516_2025.RangeBounds;
import hla.rti1516_2025.RegionHandle;
import hla.rti1516_2025.exceptions.CouldNotDecode;
import hla.rti1516_2025.exceptions.RegionDoesNotContainSpecifiedDimension;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * A region conveyed with a reflected update or a received interaction (9.1.7).
 *
 * <p>The Federate Protocol does not pass conveyed regions as handles but as their ranges (12.13.3.3 c 1).
 * The library makes the handle itself: its bytes hold the ranges, so that the handle stays usable for Get
 * Dimension Handle Set and Get Range Bounds (10.26, 10.27) as long as the federate keeps it, also after
 * {@code encode} and {@code decode}. The RTI does not know such a handle: any other service refuses it.
 */
final class ConveyedRegion extends Handle implements RegionHandle {
   private static final long serialVersionUID = 1L;

   /** How the bytes of a conveyed region begin; no RTI is expected to make a region handle like it. */
   private static final byte[] MAGIC = "MicroRTI/conveyed-region/1:".getBytes(StandardCharsets.US_ASCII);

   private transient Map<Handles.Dimension, RangeBounds> ranges;

   private ConveyedRegion(byte[] data, Map<Handles.Dimension, RangeBounds> ranges) {
      super(data);
      this.ranges = ranges;
   }

   /** The handle of a region with these ranges. */
   static ConveyedRegion of(Map<Handles.Dimension, RangeBounds> ranges) {
      // Sorted by the bytes of the dimension: equal regions have equal bytes.
      TreeMap<byte[], RangeBounds> sorted = new TreeMap<>(Arrays::compare);
      for (Map.Entry<Handles.Dimension, RangeBounds> entry : ranges.entrySet()) {
         sorted.put(entry.getKey().data, entry.getValue());
      }
      ByteArrayOutputStream bytes = new ByteArrayOutputStream(MAGIC.length + 4 + 16 * sorted.size());
      bytes.write(MAGIC, 0, MAGIC.length);
      writeInt(bytes, sorted.size());
      for (Map.Entry<byte[], RangeBounds> entry : sorted.entrySet()) {
         writeInt(bytes, entry.getKey().length);
         bytes.write(entry.getKey(), 0, entry.getKey().length);
         writeInt(bytes, (int) entry.getValue().lower);
         writeInt(bytes, (int) entry.getValue().upper);
      }
      return new ConveyedRegion(bytes.toByteArray(), new LinkedHashMap<>(ranges));
   }

   private static void writeInt(ByteArrayOutputStream bytes, int value) {
      bytes.write(value >>> 24);
      bytes.write(value >>> 16);
      bytes.write(value >>> 8);
      bytes.write(value);
   }

   /** True for the bytes of a conveyed region. */
   static boolean isConveyed(byte[] data) {
      return data.length >= MAGIC.length && Arrays.equals(data, 0, MAGIC.length, MAGIC, 0, MAGIC.length);
   }

   /** The conveyed region with these bytes, as {@code encode} wrote them. */
   static ConveyedRegion decode(byte[] data) throws CouldNotDecode {
      return new ConveyedRegion(data, parse(data));
   }

   private static Map<Handles.Dimension, RangeBounds> parse(byte[] data) throws CouldNotDecode {
      try {
         ByteBuffer buffer = ByteBuffer.wrap(data, MAGIC.length, data.length - MAGIC.length);
         int count = buffer.getInt();
         if (count < 0 || count > buffer.remaining() / 12) {
            throw new CouldNotDecode("conveyed region with an impossible number of dimensions");
         }
         Map<Handles.Dimension, RangeBounds> ranges = new LinkedHashMap<>();
         for (int i = 0; i < count; i++) {
            int length = buffer.getInt();
            if (length < 0 || length > buffer.remaining()) {
               throw new CouldNotDecode("conveyed region with a truncated dimension");
            }
            byte[] dimension = new byte[length];
            buffer.get(dimension);
            long lower = buffer.getInt() & 0xFFFFFFFFL;
            long upper = buffer.getInt() & 0xFFFFFFFFL;
            ranges.put(new Handles.Dimension(dimension), new RangeBounds(lower, upper));
         }
         if (buffer.hasRemaining()) {
            throw new CouldNotDecode("conveyed region with bytes after its ranges");
         }
         return ranges;
      } catch (java.nio.BufferUnderflowException e) {
         throw new CouldNotDecode("truncated conveyed region");
      }
   }

   private Map<Handles.Dimension, RangeBounds> ranges() {
      Map<Handles.Dimension, RangeBounds> known = ranges;
      if (known == null) {
         // After deserialization: the bytes were made by this class.
         try {
            known = parse(data);
         } catch (CouldNotDecode e) {
            known = new LinkedHashMap<>();
         }
         ranges = known;
      }
      return known;
   }

   /** The dimensions of the region (10.26). */
   DimensionHandleSet dimensions() {
      Containers.DimensionSet dimensions = new Containers.DimensionSet();
      dimensions.addAll(ranges().keySet());
      return dimensions;
   }

   /** The range of the region on a dimension (10.27). */
   RangeBounds rangeBounds(DimensionHandle dimension) throws RegionDoesNotContainSpecifiedDimension {
      RangeBounds bounds = dimension instanceof Handles.Dimension ? ranges().get(dimension) : null;
      if (bounds == null) {
         throw new RegionDoesNotContainSpecifiedDimension("the conveyed region has no dimension " + dimension);
      }
      return bounds;
   }

   @Override
   String kind() {
      return "RegionHandle";
   }

   @Override
   public String toString() {
      StringBuilder text = new StringBuilder("RegionHandle(conveyed");
      for (Map.Entry<Handles.Dimension, RangeBounds> entry : ranges().entrySet()) {
         text.append(' ').append(entry.getKey()).append("=[").append(entry.getValue().lower).append(", ")
            .append(entry.getValue().upper).append(')');
      }
      return text.append(')').toString();
   }
}
