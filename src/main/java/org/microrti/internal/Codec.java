/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti.internal;

import hla.rti1516_2025.AttributeHandle;
import hla.rti1516_2025.AttributeHandleSet;
import hla.rti1516_2025.AttributeHandleValueMap;
import hla.rti1516_2025.AttributeRegionAssociation;
import hla.rti1516_2025.AttributeSetRegionSetPairList;
import hla.rti1516_2025.DimensionHandle;
import hla.rti1516_2025.DimensionHandleSet;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.FederateHandleSaveStatusPair;
import hla.rti1516_2025.FederateHandleSet;
import hla.rti1516_2025.FederateRestoreStatus;
import hla.rti1516_2025.FederationExecutionInformation;
import hla.rti1516_2025.FederationExecutionInformationSet;
import hla.rti1516_2025.FederationExecutionMemberInformation;
import hla.rti1516_2025.FederationExecutionMemberInformationSet;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.InteractionClassHandleSet;
import hla.rti1516_2025.MessageRetractionReturn;
import hla.rti1516_2025.ParameterHandle;
import hla.rti1516_2025.ParameterHandleValueMap;
import hla.rti1516_2025.RangeBounds;
import hla.rti1516_2025.RegionHandle;
import hla.rti1516_2025.RegionHandleSet;
import hla.rti1516_2025.RestoreStatus;
import hla.rti1516_2025.SaveStatus;
import hla.rti1516_2025.TimeQueryReturn;
import hla.rti1516_2025.exceptions.InvalidRangeBound;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.microrti.internal.wire.ProtoReader;
import org.microrti.internal.wire.ProtoWriter;
import org.microrti.internal.wire.WireException;

/**
 * The types of the standard API as fields of the Federate Protocol messages of {@code datatypes.proto},
 * and back. The generated services and callbacks are made of these.
 */
final class Codec {
   private static final byte[] NO_BYTES = new byte[0];

   private Codec() {
   }

   // ---- Writing ----

   /**
    * A user-supplied tag as it is sent. The standard has no tag without bytes other than the empty one;
    * null, which federates written for other libraries pass for "no tag", is taken as that.
    */
   static byte[] tag(byte[] tag) {
      return tag == null ? NO_BYTES : tag;
   }

   /** A handle, a logical time or an interval: a message with the encoded bytes as its field 1. */
   static void data(ProtoWriter w, int field, byte[] data) {
      int mark = w.begin(field);
      w.bytes(1, data);
      w.end(mark);
   }

   static void attributeHandleSet(ProtoWriter w, int field, AttributeHandleSet set) {
      int mark = w.begin(field);
      for (AttributeHandle handle : set) {
         data(w, 1, Handles.bytes(handle));
      }
      w.end(mark);
   }

   static void federateHandleSet(ProtoWriter w, int field, FederateHandleSet set) {
      int mark = w.begin(field);
      for (FederateHandle handle : set) {
         data(w, 1, Handles.bytes(handle));
      }
      w.end(mark);
   }

   static void dimensionHandleSet(ProtoWriter w, int field, DimensionHandleSet set) {
      int mark = w.begin(field);
      for (DimensionHandle handle : set) {
         data(w, 1, Handles.bytes(handle));
      }
      w.end(mark);
   }

   static void regionHandleSet(ProtoWriter w, int field, RegionHandleSet set) {
      int mark = w.begin(field);
      for (RegionHandle handle : set) {
         data(w, 1, Handles.bytes(handle));
      }
      w.end(mark);
   }

   static void interactionClassHandleSet(ProtoWriter w, int field, InteractionClassHandleSet set) {
      int mark = w.begin(field);
      for (InteractionClassHandle handle : set) {
         data(w, 1, Handles.bytes(handle));
      }
      w.end(mark);
   }

   static void attributeHandleValueMap(ProtoWriter w, int field, AttributeHandleValueMap map) {
      int mark = w.begin(field);
      for (Map.Entry<AttributeHandle, byte[]> entry : map.entrySet()) {
         int pair = w.begin(1);
         data(w, 1, Handles.bytes(entry.getKey()));
         w.bytes(2, value(entry.getValue()));
         w.end(pair);
      }
      w.end(mark);
   }

   static void parameterHandleValueMap(ProtoWriter w, int field, ParameterHandleValueMap map) {
      int mark = w.begin(field);
      for (Map.Entry<ParameterHandle, byte[]> entry : map.entrySet()) {
         int pair = w.begin(1);
         data(w, 1, Handles.bytes(entry.getKey()));
         w.bytes(2, value(entry.getValue()));
         w.end(pair);
      }
      w.end(mark);
   }

   private static byte[] value(byte[] value) {
      if (value == null) {
         throw new IllegalArgumentException("a value of a handle value map is null");
      }
      return value;
   }

   static void attributeSetRegionSetPairList(ProtoWriter w, int field, AttributeSetRegionSetPairList list) {
      int mark = w.begin(field);
      for (AttributeRegionAssociation association : list) {
         if (association == null || association.ahset == null || association.rhset == null) {
            throw new IllegalArgumentException("a pair of an attribute set and a region set lacks a set");
         }
         int pair = w.begin(1);
         attributeHandleSet(w, 1, association.ahset);
         regionHandleSet(w, 2, association.rhset);
         w.end(pair);
      }
      w.end(mark);
   }

   static void strings(ProtoWriter w, int field, Set<String> strings) {
      for (String string : strings) {
         if (string == null) {
            throw new IllegalArgumentException("a set of names holds null");
         }
         w.stringAlways(field, string);
      }
   }

   /**
    * Range bounds are 32-bit unsigned numbers on the wire (Annex D). Bounds with a value outside are invalid
    * for any dimension, but every other exception of Set Range Bounds has precedence (10.28.5, 1.6): they are
    * sent as a range that is invalid for any dimension as well, its lower bound above its upper bound, for
    * the RTI to refuse in its turn ({@link #invalidRangeBound} then says what the federate gave).
    */
   static void rangeBounds(ProtoWriter w, int field, RangeBounds bounds) {
      boolean sendable = sendable(bounds);
      int mark = w.begin(field);
      w.uint32(1, sendable ? bounds.lower : 0xFFFFFFFFL);
      w.uint32(2, sendable ? bounds.upper : 0);
      w.end(mark);
   }

   private static boolean sendable(RangeBounds bounds) {
      return bounds.lower >= 0 && bounds.lower <= 0xFFFFFFFFL && bounds.upper >= 0 && bounds.upper <= 0xFFFFFFFFL;
   }

   /** Fails for bounds that were not sent as they are, had an RTI taken the invalid range sent instead. */
   static void requireSendable(RangeBounds bounds) throws InvalidRangeBound {
      if (!sendable(bounds)) {
         throw invalidRangeBound(bounds, "");
      }
   }

   /** The refusal of these bounds by the RTI, in terms of what the federate gave. */
   static InvalidRangeBound invalidRangeBound(RangeBounds bounds, String details) {
      return new InvalidRangeBound(sendable(bounds) ? details
         : "range bounds [" + bounds.lower + ", " + bounds.upper + ") are outside 0 to 4294967295");
   }

   // ---- Reading ----

   /** The bytes of a handle, a logical time or an interval. */
   static byte[] data(ProtoReader message) throws WireException {
      byte[] data = NO_BYTES;
      for (int field; (field = message.next()) != 0; ) {
         if (field == 1) {
            data = message.bytes();
         } else {
            message.skip();
         }
      }
      return data;
   }

   /** The message that is the result of a response, or null when the response has none. */
   static ProtoReader resultMessage(ProtoReader response) throws WireException {
      ProtoReader result = null;
      for (int field; (field = response.next()) != 0; ) {
         if (field == 1) {
            result = response.message();
         } else {
            response.skip();
         }
      }
      return result;
   }

   /** The bytes of the handle, the time or the interval that is the result of a response. */
   static byte[] resultData(ProtoReader response) throws WireException {
      ProtoReader result = resultMessage(response);
      if (result == null) {
         throw new WireException("the response of the RTI lacks its result");
      }
      return data(result);
   }

   static String resultString(ProtoReader response) throws WireException {
      String result = "";
      for (int field; (field = response.next()) != 0; ) {
         if (field == 1) {
            result = response.string();
         } else {
            response.skip();
         }
      }
      return result;
   }

   static boolean resultBool(ProtoReader response) throws WireException {
      boolean result = false;
      for (int field; (field = response.next()) != 0; ) {
         if (field == 1) {
            result = response.bool();
         } else {
            response.skip();
         }
      }
      return result;
   }

   static double resultDouble(ProtoReader response) throws WireException {
      double result = 0.0;
      for (int field; (field = response.next()) != 0; ) {
         if (field == 1) {
            result = response.float64();
         } else {
            response.skip();
         }
      }
      return result;
   }

   static long resultUint32(ProtoReader response) throws WireException {
      long result = 0;
      for (int field; (field = response.next()) != 0; ) {
         if (field == 1) {
            result = response.uint32();
         } else {
            response.skip();
         }
      }
      return result;
   }

   static int resultEnum(ProtoReader response) throws WireException {
      int result = 0;
      for (int field; (field = response.next()) != 0; ) {
         if (field == 1) {
            result = response.int32();
         } else {
            response.skip();
         }
      }
      return result;
   }

   /** The members of a set of handles: each a message at field 1. A set that is absent is empty. */
   private static List<byte[]> members(ProtoReader set) throws WireException {
      List<byte[]> members = new ArrayList<>();
      if (set != null) {
         for (int field; (field = set.next()) != 0; ) {
            if (field == 1) {
               members.add(data(set.message()));
            } else {
               set.skip();
            }
         }
      }
      return members;
   }

   static AttributeHandleSet attributeHandleSet(ProtoReader set) throws WireException {
      Containers.AttributeSet handles = new Containers.AttributeSet();
      for (byte[] member : members(set)) {
         handles.add(new Handles.Attribute(member));
      }
      return handles;
   }

   static DimensionHandleSet dimensionHandleSet(ProtoReader set) throws WireException {
      Containers.DimensionSet handles = new Containers.DimensionSet();
      for (byte[] member : members(set)) {
         handles.add(new Handles.Dimension(member));
      }
      return handles;
   }

   static FederateHandleSet federateHandleSet(ProtoReader set) throws WireException {
      Containers.FederateSet handles = new Containers.FederateSet();
      for (byte[] member : members(set)) {
         handles.add(new Handles.Federate(member));
      }
      return handles;
   }

   static AttributeHandleValueMap attributeHandleValueMap(ProtoReader map) throws WireException {
      Containers.AttributeValues values = new Containers.AttributeValues(8);
      for (int field; (field = map.next()) != 0; ) {
         if (field == 1) {
            ProtoReader pair = map.message();
            byte[] handle = NO_BYTES;
            byte[] value = NO_BYTES;
            for (int part; (part = pair.next()) != 0; ) {
               if (part == 1) {
                  handle = data(pair.message());
               } else if (part == 2) {
                  value = pair.bytes();
               } else {
                  pair.skip();
               }
            }
            values.put(new Handles.Attribute(handle), value);
         } else {
            map.skip();
         }
      }
      return values;
   }

   static ParameterHandleValueMap parameterHandleValueMap(ProtoReader map) throws WireException {
      Containers.ParameterValues values = new Containers.ParameterValues(8);
      for (int field; (field = map.next()) != 0; ) {
         if (field == 1) {
            ProtoReader pair = map.message();
            byte[] handle = NO_BYTES;
            byte[] value = NO_BYTES;
            for (int part; (part = pair.next()) != 0; ) {
               if (part == 1) {
                  handle = data(pair.message());
               } else if (part == 2) {
                  value = pair.bytes();
               } else {
                  pair.skip();
               }
            }
            values.put(new Handles.Parameter(handle), value);
         } else {
            map.skip();
         }
      }
      return values;
   }

   static MessageRetractionReturn messageRetractionReturn(ProtoReader result) throws WireException {
      boolean valid = false;
      byte[] handle = null;
      if (result != null) {
         for (int field; (field = result.next()) != 0; ) {
            if (field == 1) {
               valid = result.bool();
            } else if (field == 2) {
               handle = data(result.message());
            } else {
               result.skip();
            }
         }
      }
      if (valid && handle == null) {
         throw new WireException("a valid message retraction return lacks its handle");
      }
      return new MessageRetractionReturn(valid, valid ? new Handles.MessageRetraction(handle) : null);
   }

   static TimeQueryReturn timeQueryReturn(ProtoReader result, AmbassadorBase ambassador) throws WireException {
      boolean valid = false;
      byte[] time = null;
      if (result != null) {
         for (int field; (field = result.next()) != 0; ) {
            if (field == 1) {
               valid = result.bool();
            } else if (field == 2) {
               time = data(result.message());
            } else {
               result.skip();
            }
         }
      }
      if (valid && time == null) {
         throw new WireException("a valid time query return lacks its logical time");
      }
      return new TimeQueryReturn(valid, valid ? ambassador.time(time) : null);
   }

   static RangeBounds rangeBounds(ProtoReader result) throws WireException {
      long lower = 0;
      long upper = 0;
      if (result != null) {
         for (int field; (field = result.next()) != 0; ) {
            if (field == 1) {
               lower = result.uint32();
            } else if (field == 2) {
               upper = result.uint32();
            } else {
               result.skip();
            }
         }
      }
      return new RangeBounds(lower, upper);
   }

   /**
    * The regions conveyed with a callback (9.1.7) as region handles the library makes (12.13.3.3 c 1), for
    * Get Dimension Handle Set and Get Range Bounds.
    */
   static RegionHandleSet conveyedRegions(ProtoReader set) throws WireException {
      Containers.RegionSet regions = new Containers.RegionSet();
      for (int field; (field = set.next()) != 0; ) {
         if (field == 1) {
            ProtoReader region = set.message();
            Map<Handles.Dimension, RangeBounds> ranges = new LinkedHashMap<>();
            for (int part; (part = region.next()) != 0; ) {
               if (part == 1) {
                  ProtoReader range = region.message();
                  byte[] dimension = NO_BYTES;
                  RangeBounds bounds = new RangeBounds(0, 0);
                  for (int item; (item = range.next()) != 0; ) {
                     if (item == 1) {
                        dimension = data(range.message());
                     } else if (item == 2) {
                        bounds = rangeBounds(range.message());
                     } else {
                        range.skip();
                     }
                  }
                  ranges.put(new Handles.Dimension(dimension), bounds);
               } else {
                  region.skip();
               }
            }
            regions.add(ConveyedRegion.of(ranges));
         } else {
            set.skip();
         }
      }
      return regions;
   }

   static FederationExecutionInformationSet federationExecutions(ProtoReader set) throws WireException {
      Containers.FederationExecutions executions = new Containers.FederationExecutions();
      for (int field; (field = set.next()) != 0; ) {
         if (field == 1) {
            ProtoReader entry = set.message();
            String name = "";
            String time = "";
            for (int part; (part = entry.next()) != 0; ) {
               if (part == 1) {
                  name = entry.string();
               } else if (part == 2) {
                  time = entry.string();
               } else {
                  entry.skip();
               }
            }
            executions.add(new FederationExecutionInformation(name, time));
         } else {
            set.skip();
         }
      }
      return executions;
   }

   static FederationExecutionMemberInformationSet federationExecutionMembers(ProtoReader set)
      throws WireException {
      Containers.FederationExecutionMembers members = new Containers.FederationExecutionMembers();
      for (int field; (field = set.next()) != 0; ) {
         if (field == 1) {
            ProtoReader entry = set.message();
            String name = "";
            String type = "";
            for (int part; (part = entry.next()) != 0; ) {
               if (part == 1) {
                  name = entry.string();
               } else if (part == 2) {
                  type = entry.string();
               } else {
                  entry.skip();
               }
            }
            members.add(new FederationExecutionMemberInformation(name, type));
         } else {
            set.skip();
         }
      }
      return members;
   }

   static FederateHandleSaveStatusPair[] saveStatusPairs(ProtoReader array) throws WireException {
      List<FederateHandleSaveStatusPair> pairs = new ArrayList<>();
      for (int field; (field = array.next()) != 0; ) {
         if (field == 1) {
            ProtoReader entry = array.message();
            byte[] federate = NO_BYTES;
            SaveStatus status = Enums.saveStatus(0);
            for (int part; (part = entry.next()) != 0; ) {
               if (part == 1) {
                  federate = data(entry.message());
               } else if (part == 2) {
                  status = Enums.saveStatus(entry.int32());
               } else {
                  entry.skip();
               }
            }
            pairs.add(new FederateHandleSaveStatusPair(new Handles.Federate(federate), status));
         } else {
            array.skip();
         }
      }
      return pairs.toArray(new FederateHandleSaveStatusPair[0]);
   }

   /** The post-restore handle is null for a federate that takes no part in the restore (4.35). */
   static FederateRestoreStatus[] restoreStatuses(ProtoReader array) throws WireException {
      List<FederateRestoreStatus> statuses = new ArrayList<>();
      for (int field; (field = array.next()) != 0; ) {
         if (field == 1) {
            ProtoReader entry = array.message();
            byte[] before = NO_BYTES;
            byte[] after = null;
            RestoreStatus status = Enums.restoreStatus(0);
            for (int part; (part = entry.next()) != 0; ) {
               if (part == 1) {
                  before = data(entry.message());
               } else if (part == 2) {
                  after = data(entry.message());
               } else if (part == 3) {
                  status = Enums.restoreStatus(entry.int32());
               } else {
                  entry.skip();
               }
            }
            statuses.add(new FederateRestoreStatus(new Handles.Federate(before),
               after == null ? null : new Handles.Federate(after), status));
         } else {
            array.skip();
         }
      }
      return statuses.toArray(new FederateRestoreStatus[0]);
   }
}
