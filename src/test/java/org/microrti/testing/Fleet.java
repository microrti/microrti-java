package org.microrti.testing;

import hla.rti1516_2025.AttributeHandle;
import hla.rti1516_2025.AttributeHandleSet;
import hla.rti1516_2025.AttributeHandleValueMap;
import hla.rti1516_2025.DimensionHandle;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.ObjectClassHandle;
import hla.rti1516_2025.ParameterHandle;
import hla.rti1516_2025.ParameterHandleValueMap;
import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.RangeBounds;
import hla.rti1516_2025.RegionHandle;
import hla.rti1516_2025.RegionHandleSet;
import hla.rti1516_2025.exceptions.RTIexception;
import java.nio.charset.StandardCharsets;

/** The handles of the test FOM {@code Fleet.xml}, and the collections the tests build with them. */
public final class Fleet {
   public final RTIambassador rti;
   public final ObjectClassHandle vehicle;
   public final ObjectClassHandle truck;
   public final AttributeHandle name;
   public final AttributeHandle position;
   public final AttributeHandle load;
   public final InteractionClassHandle hail;
   public final ParameterHandle sender;
   public final ParameterHandle text;
   public final InteractionClassHandle tick;
   public final ParameterHandle count;
   public final DimensionHandle sector;

   public Fleet(RTIambassador rti) throws RTIexception {
      this.rti = rti;
      vehicle = rti.getObjectClassHandle("Vehicle");
      truck = rti.getObjectClassHandle("Vehicle.Truck");
      name = rti.getAttributeHandle(vehicle, "Name");
      position = rti.getAttributeHandle(vehicle, "Position");
      load = rti.getAttributeHandle(truck, "Load");
      hail = rti.getInteractionClassHandle("Hail");
      sender = rti.getParameterHandle(hail, "Sender");
      text = rti.getParameterHandle(hail, "Text");
      tick = rti.getInteractionClassHandle("Tick");
      count = rti.getParameterHandle(tick, "Count");
      sector = rti.getDimensionHandle("Sector");
   }

   /** A value: the bytes of a text. The RTI does not look inside values. */
   public static byte[] bytes(String text) {
      return text.getBytes(StandardCharsets.UTF_8);
   }

   public static String text(byte[] value) {
      return new String(value, StandardCharsets.UTF_8);
   }

   public AttributeHandleSet attributes(AttributeHandle... handles) throws RTIexception {
      AttributeHandleSet set = rti.getAttributeHandleSetFactory().create();
      for (AttributeHandle handle : handles) {
         set.add(handle);
      }
      return set;
   }

   public AttributeHandleValueMap values(AttributeHandle attribute, String value) throws RTIexception {
      AttributeHandleValueMap map = rti.getAttributeHandleValueMapFactory().create(1);
      map.put(attribute, bytes(value));
      return map;
   }

   public ParameterHandleValueMap parameters(ParameterHandle parameter, String value) throws RTIexception {
      ParameterHandleValueMap map = rti.getParameterHandleValueMapFactory().create(1);
      map.put(parameter, bytes(value));
      return map;
   }

   public RegionHandleSet regions(RegionHandle... handles) throws RTIexception {
      RegionHandleSet set = rti.getRegionHandleSetFactory().create();
      for (RegionHandle handle : handles) {
         set.add(handle);
      }
      return set;
   }

   /** A committed region on the dimension Sector. */
   public RegionHandle region(long lower, long upper) throws RTIexception {
      hla.rti1516_2025.DimensionHandleSet dimensions = rti.getDimensionHandleSetFactory().create();
      dimensions.add(sector);
      RegionHandle region = rti.createRegion(dimensions);
      rti.setRangeBounds(region, sector, new RangeBounds(lower, upper));
      rti.commitRegionModifications(regions(region));
      return region;
   }
}
