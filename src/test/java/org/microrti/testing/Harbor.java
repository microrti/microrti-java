package org.microrti.testing;

import hla.rti1516_2025.AttributeHandle;
import hla.rti1516_2025.AttributeHandleSet;
import hla.rti1516_2025.AttributeHandleValueMap;
import hla.rti1516_2025.AttributeRegionAssociation;
import hla.rti1516_2025.AttributeSetRegionSetPairList;
import hla.rti1516_2025.DimensionHandle;
import hla.rti1516_2025.DimensionHandleSet;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.InteractionClassHandleSet;
import hla.rti1516_2025.ObjectClassHandle;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.ParameterHandle;
import hla.rti1516_2025.ParameterHandleValueMap;
import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.RangeBounds;
import hla.rti1516_2025.RegionHandle;
import hla.rti1516_2025.RegionHandleSet;
import hla.rti1516_2025.TransportationTypeHandle;
import hla.rti1516_2025.exceptions.RTIexception;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * The handles of the test FOM {@code Harbor.xml} as one federate reads them, the collections the tests
 * build with them, and handles that designate nothing.
 */
public final class Harbor {
   public final RTIambassador rti;

   /** Ship (dimension Lane, directed interaction Order) and its attributes. */
   public final ObjectClassHandle ship;
   public final AttributeHandle name;
   public final AttributeHandle position;
   public final AttributeHandle course;
   /** The privilege to delete an object instance, an attribute of every object class. */
   public final AttributeHandle privilege;
   /** Ship.Tanker (adds the dimension Depth and the directed interaction Order.Unload). */
   public final ObjectClassHandle tanker;
   public final AttributeHandle cargo;
   /** Buoy: no dimension, no directed interaction. */
   public final ObjectClassHandle buoy;
   public final AttributeHandle light;

   public final InteractionClassHandle order;
   public final ParameterHandle priority;
   public final InteractionClassHandle unload;
   public final ParameterHandle quay;
   /** Signal (dimension Lane) and Signal.Distress (adds Depth). */
   public final InteractionClassHandle signal;
   public final ParameterHandle text;
   public final InteractionClassHandle distress;
   public final ParameterHandle severity;
   /** Bell: best effort, no dimension. */
   public final InteractionClassHandle bell;
   public final ParameterHandle strokes;

   public final DimensionHandle lane;
   public final DimensionHandle depth;
   public final TransportationTypeHandle reliable;
   public final TransportationTypeHandle bestEffort;

   public Harbor(RTIambassador rti) throws RTIexception {
      this.rti = rti;
      ship = rti.getObjectClassHandle("Ship");
      name = rti.getAttributeHandle(ship, "Name");
      position = rti.getAttributeHandle(ship, "Position");
      course = rti.getAttributeHandle(ship, "Course");
      privilege = rti.getAttributeHandle(ship, "HLAprivilegeToDeleteObject");
      tanker = rti.getObjectClassHandle("Ship.Tanker");
      cargo = rti.getAttributeHandle(tanker, "Cargo");
      buoy = rti.getObjectClassHandle("Buoy");
      light = rti.getAttributeHandle(buoy, "Light");
      order = rti.getInteractionClassHandle("Order");
      priority = rti.getParameterHandle(order, "Priority");
      unload = rti.getInteractionClassHandle("Order.Unload");
      quay = rti.getParameterHandle(unload, "Quay");
      signal = rti.getInteractionClassHandle("Signal");
      text = rti.getParameterHandle(signal, "Text");
      distress = rti.getInteractionClassHandle("Signal.Distress");
      severity = rti.getParameterHandle(distress, "Severity");
      bell = rti.getInteractionClassHandle("Bell");
      strokes = rti.getParameterHandle(bell, "Strokes");
      lane = rti.getDimensionHandle("Lane");
      depth = rti.getDimensionHandle("Depth");
      reliable = rti.getTransportationTypeHandle("HLAreliable");
      bestEffort = rti.getTransportationTypeHandle("HLAbestEffort");
   }

   /** The path of the FOM module. */
   public static String fom() {
      return Foms.path("Harbor.xml").toString();
   }

   /** A value or a tag: the bytes of a text. The RTI does not look inside. */
   public static byte[] bytes(String text) {
      return text.getBytes(StandardCharsets.UTF_8);
   }

   public static String text(byte[] value) {
      return new String(value, StandardCharsets.UTF_8);
   }

   /** The values of a callback as texts, by handle. */
   public static <H> Map<H, String> texts(Map<H, byte[]> values) {
      Map<H, String> texts = new HashMap<>();
      values.forEach((handle, value) -> texts.put(handle, text(value)));
      return texts;
   }

   // ---- Collections ----

   public AttributeHandleSet attributes(AttributeHandle... handles) throws RTIexception {
      AttributeHandleSet set = rti.getAttributeHandleSetFactory().create();
      set.addAll(Arrays.asList(handles));
      return set;
   }

   /** Attribute values from pairs of an attribute handle and the text of its value. */
   public AttributeHandleValueMap values(Object... attributesAndTexts) throws RTIexception {
      AttributeHandleValueMap map = rti.getAttributeHandleValueMapFactory().create(attributesAndTexts.length / 2);
      for (int index = 0; index < attributesAndTexts.length; index += 2) {
         map.put((AttributeHandle) attributesAndTexts[index], bytes((String) attributesAndTexts[index + 1]));
      }
      return map;
   }

   /**
    * Parameter values from pairs of a parameter handle and the text of its value; none at all is allowed, a
    * federate need not send every parameter.
    */
   public ParameterHandleValueMap parameters(Object... parametersAndTexts) throws RTIexception {
      ParameterHandleValueMap map = rti.getParameterHandleValueMapFactory().create(parametersAndTexts.length / 2);
      for (int index = 0; index < parametersAndTexts.length; index += 2) {
         map.put((ParameterHandle) parametersAndTexts[index], bytes((String) parametersAndTexts[index + 1]));
      }
      return map;
   }

   public InteractionClassHandleSet interactions(InteractionClassHandle... handles) throws RTIexception {
      InteractionClassHandleSet set = rti.getInteractionClassHandleSetFactory().create();
      set.addAll(Arrays.asList(handles));
      return set;
   }

   public DimensionHandleSet dimensions(DimensionHandle... handles) throws RTIexception {
      DimensionHandleSet set = rti.getDimensionHandleSetFactory().create();
      set.addAll(Arrays.asList(handles));
      return set;
   }

   public RegionHandleSet regions(RegionHandle... handles) throws RTIexception {
      RegionHandleSet set = rti.getRegionHandleSetFactory().create();
      set.addAll(Arrays.asList(handles));
      return set;
   }

   /** One pair of an attribute set and a region set. */
   public AttributeSetRegionSetPairList pairs(AttributeHandleSet attributes, RegionHandleSet regions)
      throws RTIexception {
      AttributeSetRegionSetPairList list = rti.getAttributeSetRegionSetPairListFactory().create(1);
      list.add(new AttributeRegionAssociation(attributes, regions));
      return list;
   }

   /** A committed region with one dimension. */
   public RegionHandle region(DimensionHandle dimension, long lower, long upper) throws RTIexception {
      RegionHandle region = rti.createRegion(dimensions(dimension));
      rti.setRangeBounds(region, dimension, new RangeBounds(lower, upper));
      rti.commitRegionModifications(regions(region));
      return region;
   }

   /** A committed region on the dimension Lane. */
   public RegionHandle lanes(long lower, long upper) throws RTIexception {
      return region(lane, lower, upper);
   }

   /** Moves a region on one dimension and commits the change. */
   public void move(RegionHandle region, DimensionHandle dimension, long lower, long upper) throws RTIexception {
      rti.setRangeBounds(region, dimension, new RangeBounds(lower, upper));
      rti.commitRegionModifications(regions(region));
   }

   // ---- Handles the RTI never gave: as long as a real one, with other bytes ----

   private static byte[] other(int length) {
      byte[] bytes = new byte[length];
      Arrays.fill(bytes, (byte) 0x7F);
      return bytes;
   }

   public ObjectClassHandle noObjectClass() throws RTIexception {
      return rti.getObjectClassHandleFactory().decode(other(ship.encodedLength()), 0);
   }

   public AttributeHandle noAttribute() throws RTIexception {
      return rti.getAttributeHandleFactory().decode(other(name.encodedLength()), 0);
   }

   public InteractionClassHandle noInteractionClass() throws RTIexception {
      return rti.getInteractionClassHandleFactory().decode(other(order.encodedLength()), 0);
   }

   public ParameterHandle noParameter() throws RTIexception {
      return rti.getParameterHandleFactory().decode(other(priority.encodedLength()), 0);
   }

   public DimensionHandle noDimension() throws RTIexception {
      return rti.getDimensionHandleFactory().decode(other(lane.encodedLength()), 0);
   }

   public TransportationTypeHandle noTransportationType() throws RTIexception {
      return rti.getTransportationTypeHandleFactory().decode(other(reliable.encodedLength()), 0);
   }

   /** An object instance handle as long as {@code like} that designates no object instance. */
   public ObjectInstanceHandle noObjectInstance(ObjectInstanceHandle like) throws RTIexception {
      return rti.getObjectInstanceHandleFactory().decode(other(like.encodedLength()), 0);
   }

   /** A region handle as long as {@code like} that designates no region. */
   public RegionHandle noRegion(RegionHandle like) throws RTIexception {
      return rti.getRegionHandleFactory().decode(other(like.encodedLength()), 0);
   }

   /** A federate handle as long as {@code like} that designates no joined federate. */
   public FederateHandle noFederate(FederateHandle like) throws RTIexception {
      return rti.getFederateHandleFactory().decode(other(like.encodedLength()), 0);
   }
}
