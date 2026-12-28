package org.microrti.internal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.AttributeHandle;
import hla.rti1516_2025.AttributeHandleSet;
import hla.rti1516_2025.AttributeHandleValueMap;
import hla.rti1516_2025.AttributeRegionAssociation;
import hla.rti1516_2025.AttributeSetRegionSetPairList;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.DimensionHandle;
import hla.rti1516_2025.ObjectClassHandle;
import hla.rti1516_2025.ObjectClassHandleFactory;
import hla.rti1516_2025.RangeBounds;
import hla.rti1516_2025.RegionHandle;
import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.exceptions.CouldNotDecode;
import hla.rti1516_2025.exceptions.CouldNotOpenFOM;
import hla.rti1516_2025.exceptions.InvalidRangeBound;
import hla.rti1516_2025.exceptions.RegionDoesNotContainSpecifiedDimension;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.microrti.internal.wire.WireException;

/** The types of the standard API the library implements: handles, sets, maps, lists, enumerations. */
class TypesTest {
   private static final byte[] DATA = {0, 7, (byte) 0xFE};

   private static List<Handle> everyKind(byte[] data) {
      return Arrays.asList(new Handles.Federate(data), new Handles.ObjectClass(data), new Handles.Attribute(data),
         new Handles.InteractionClass(data), new Handles.Parameter(data), new Handles.ObjectInstance(data),
         new Handles.Dimension(data), new Handles.Region(data), new Handles.TransportationType(data),
         new Handles.MessageRetraction(data));
   }

   @SuppressWarnings("unchecked")
   private static <T> T throughSerialization(T value) throws Exception {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
         out.writeObject(value);
      }
      try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
         return (T) in.readObject();
      }
   }

   @Test
   void handlesAreOpaqueValuesOfTheirKind() throws Exception {
      List<Handle> handles = everyKind(DATA);
      List<Handle> same = everyKind(DATA.clone());
      Set<Object> distinct = new HashSet<>();
      for (int i = 0; i < handles.size(); i++) {
         Handle handle = handles.get(i);
         assertEquals(same.get(i), handle);
         assertEquals(same.get(i).hashCode(), handle.hashCode());
         assertNotEquals(null, handle);
         assertNotEquals("0007fe", handle);
         assertEquals(3, handle.encodedLength());
         byte[] buffer = new byte[5];
         handle.encode(buffer, 1);
         assertArrayEquals(new byte[] {0, 0, 7, (byte) 0xFE, 0}, buffer);
         assertEquals(handle.kind() + "(0007fe)", handle.toString());
         assertTrue(handle.kind().endsWith("Handle"));
         distinct.add(handle);
         Handle copy = throughSerialization(handle);
         assertNotSame(handle, copy);
         assertEquals(handle, copy);
         assertEquals(handle.hashCode(), copy.hashCode());
      }
      // Handles of different kinds are never equal, whatever their bytes (12.11.6.4).
      assertEquals(10, distinct.size());
      assertNotEquals(new Handles.Attribute(DATA), new Handles.Attribute(new byte[] {0, 7}));
   }

   @Test
   void aFactoryThatWasSerializedStillDecodes() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED).join("HLAfloat64Time");
      ObjectClassHandleFactory factory = throughSerialization(mock.rti.getObjectClassHandleFactory());
      assertEquals(new Handles.ObjectClass(new byte[] {7, (byte) 0xFE}), factory.decode(DATA, 1));
      assertThrows(CouldNotDecode.class, () -> factory.decode(DATA, 3));
      assertThrows(CouldNotDecode.class, () -> factory.decode(DATA, -1));
      AttributeHandleSet set = throughSerialization(mock.rti.getAttributeHandleSetFactory()).create();
      set.add(new Handles.Attribute(DATA));
      assertEquals(set, throughSerialization(set));
      AttributeHandleValueMap map = throughSerialization(mock.rti.getAttributeHandleValueMapFactory()).create(4);
      map.put(new Handles.Attribute(DATA), new byte[] {9});
      assertArrayEquals(new byte[] {9}, throughSerialization(map).get(new Handles.Attribute(DATA)));
      AttributeSetRegionSetPairList list = mock.rti.getAttributeSetRegionSetPairListFactory().create(1);
      list.add(new AttributeRegionAssociation(set, mock.rti.getRegionHandleSetFactory().create()));
      assertEquals(set, throughSerialization(list).get(0).ahset);
   }

   @Test
   @SuppressWarnings({"unchecked", "rawtypes"})
   void collectionsRefuseWhatDoesNotBelongInThem() {
      Containers.AttributeSet set = new Containers.AttributeSet();
      Handles.Attribute attribute = new Handles.Attribute(DATA);
      assertTrue(set.add(attribute));
      assertFalse(set.add(new Handles.Attribute(DATA.clone())));
      assertThrows(IllegalArgumentException.class, () -> ((Set) set).add(new Handles.Parameter(DATA)));
      assertThrows(IllegalArgumentException.class, () -> ((Set) set).add("Name"));
      assertThrows(IllegalArgumentException.class, () -> set.add(null));
      Collection foreign = Collections.singleton(new Handles.Dimension(DATA));
      assertThrows(IllegalArgumentException.class, () -> set.addAll(foreign));
      assertThrows(IllegalArgumentException.class, () -> set.containsAll(foreign));
      assertThrows(IllegalArgumentException.class, () -> set.removeAll(foreign));
      assertThrows(IllegalArgumentException.class, () -> set.retainAll(foreign));
      assertEquals(Collections.singleton(attribute), set);
      Containers.AttributeSet clone = set.clone();
      clone.clear();
      assertEquals(1, set.size());

      Containers.AttributeValues map = new Containers.AttributeValues(-5);
      assertNull(map.put(attribute, new byte[] {1, 2}));
      assertThrows(IllegalArgumentException.class, () -> map.put(attribute, null));
      assertThrows(IllegalArgumentException.class, () -> ((Map) map).put(new Handles.Parameter(DATA), new byte[0]));
      assertThrows(IllegalArgumentException.class, () -> ((Map) map).put(null, new byte[0]));
      assertThrows(IllegalArgumentException.class, () -> ((Map) map).put(attribute, "text"));
      assertThrows(IllegalArgumentException.class, () -> map.putAll(Collections.singletonMap(attribute, null)));
      assertThrows(IllegalArgumentException.class, () -> map.putIfAbsent(new Handles.Attribute(new byte[] {1}), null));
      assertThrows(IllegalArgumentException.class, () -> map.replace(attribute, null));
      assertThrows(IllegalArgumentException.class, () -> map.replaceAll((key, value) -> null));
      assertThrows(IllegalArgumentException.class, () -> map.merge(attribute, null, (a, b) -> a));
      assertArrayEquals(new byte[] {1, 2}, map.get(attribute));
      // A reference to a value is a wrapper positioned at its start; no value, no reference.
      ByteWrapper reference = map.getValueReference(attribute);
      assertEquals(2, reference.remaining());
      assertEquals(1, reference.get());
      ByteWrapper reused = new ByteWrapper(8);
      assertSame(reused, map.getValueReference(attribute, reused));
      assertEquals(2, reused.remaining());
      assertNull(map.getValueReference(new Handles.Attribute(new byte[] {1})));
      assertNull(map.getValueReference(new Handles.Attribute(new byte[] {1}), reused));
      assertEquals(1, map.clone().size());

      Containers.RegionPairs list = new Containers.RegionPairs(-1);
      AttributeRegionAssociation pair = new AttributeRegionAssociation(set, new Containers.RegionSet());
      list.add(pair);
      assertThrows(IllegalArgumentException.class, () -> list.add(null));
      assertThrows(IllegalArgumentException.class, () -> list.add(0, null));
      assertThrows(IllegalArgumentException.class, () -> list.set(0, null));
      assertThrows(IllegalArgumentException.class, () -> ((List) list).add("pair"));
      assertThrows(IllegalArgumentException.class, () -> list.addAll(Collections.singleton(null)));
      assertThrows(IllegalArgumentException.class, () -> list.replaceAll(element -> null));
      assertEquals(Collections.singletonList(pair), list);
      assertEquals(1, list.clone().size());
   }

   @Test
   void enumerationsHaveTheNumbersOfTheProtocol() throws Exception {
      String text = new String(Files.readAllBytes(ProtoFiles.PROJECT.resolve("proto").resolve("datatypes.proto")),
         StandardCharsets.UTF_8);
      Matcher enumeration = Pattern.compile("enum\\s+(\\w+)\\s*\\{(.*?)\\}", Pattern.DOTALL).matcher(text);
      int checked = 0;
      while (enumeration.find()) {
         String name = enumeration.group(1);
         if (name.equals("CallbackModel")) {
            // Not part of any message (12.13.3.2); the Java constants have other names.
            continue;
         }
         Class<? extends Enum> type = Class.forName("hla.rti1516_2025." + name).asSubclass(Enum.class);
         String method = Character.toLowerCase(name.charAt(0)) + name.substring(1);
         Method toNumber = Enums.class.getDeclaredMethod(method, type);
         Method fromNumber = Enums.class.getDeclaredMethod(method, int.class);
         Matcher constant = Pattern.compile("(\\w+)\\s*=\\s*(\\d+)\\s*;").matcher(enumeration.group(2));
         int constants = 0;
         while (constant.find()) {
            @SuppressWarnings("unchecked")
            Object value = Enum.valueOf(type, constant.group(1));
            int number = Integer.parseInt(constant.group(2));
            assertEquals(number, toNumber.invoke(null, value), name + "." + constant.group(1));
            assertSame(value, fromNumber.invoke(null, number), name + "." + constant.group(1));
            constants++;
         }
         assertEquals(type.getEnumConstants().length, constants, name);
         int beyond = constants;
         assertThrows(WireException.class, () -> {
            try {
               fromNumber.invoke(null, beyond);
            } catch (java.lang.reflect.InvocationTargetException e) {
               throw e.getCause();
            }
         }, name);
         checked++;
      }
      assertEquals(9, checked);
   }

   /** A handle of another implementation of the interface. */
   private static final class ForeignHandle implements ObjectClassHandle {
      private static final long serialVersionUID = 1L;

      @Override
      public int encodedLength() {
         return 2;
      }

      @Override
      public void encode(byte[] buffer, int offset) {
         buffer[offset] = 4;
         buffer[offset + 1] = 2;
      }
   }

   @Test
   void aHandleOfAnotherImplementationIsSentAsItsEncoding() throws Exception {
      assertArrayEquals(new byte[] {4, 2}, Handles.bytes(new ForeignHandle()));
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED);
      mock.rti.getObjectClassName(new ForeignHandle());
      assertEquals(Collections.singletonList("GetObjectClassNameRequest"), mock.takeRequests());
      assertThrows(NullPointerException.class, () -> mock.rti.getObjectClassName(null));
      // No tag at all is the empty tag.
      mock.rti.deleteObjectInstance(new Handles.ObjectInstance(DATA), null);
      assertEquals(Collections.singletonList("DeleteObjectInstanceRequest"), mock.takeRequests());
   }

   @Test
   void aConveyedRegionIsItsRanges() throws Exception {
      Map<Handles.Dimension, RangeBounds> ranges = new LinkedHashMap<>();
      ranges.put(new Handles.Dimension(new byte[] {2}), new RangeBounds(5, 4_000_000_000L));
      ranges.put(new Handles.Dimension(new byte[] {1}), new RangeBounds(0, 1));
      ConveyedRegion region = ConveyedRegion.of(ranges);
      Map<Handles.Dimension, RangeBounds> reversed = new LinkedHashMap<>();
      reversed.put(new Handles.Dimension(new byte[] {1}), new RangeBounds(0, 1));
      reversed.put(new Handles.Dimension(new byte[] {2}), new RangeBounds(5, 4_000_000_000L));
      assertEquals(ConveyedRegion.of(reversed), region, "the order of the dimensions does not matter");
      assertNotEquals(new Handles.Region(region.data), region, "a region of the RTI is another kind of object");
      assertEquals(2, region.dimensions().size());
      assertEquals(new RangeBounds(5, 4_000_000_000L), region.rangeBounds(new Handles.Dimension(new byte[] {2})));
      assertTrue(region.toString().startsWith("RegionHandle(conveyed"), region.toString());

      ConveyedRegion copy = throughSerialization(region);
      assertEquals(region, copy);
      assertEquals(new RangeBounds(0, 1), copy.rangeBounds(new Handles.Dimension(new byte[] {1})));
      assertTrue(ConveyedRegion.isConveyed(region.data));
      assertFalse(ConveyedRegion.isConveyed(DATA));
      // Bytes that begin like a conveyed region and are none.
      for (int length = region.data.length - 1; ConveyedRegion.isConveyed(Arrays.copyOf(region.data, length)); length--) {
         byte[] truncated = Arrays.copyOf(region.data, length);
         assertThrows(CouldNotDecode.class, () -> ConveyedRegion.decode(truncated), "length " + length);
      }
      byte[] longer = Arrays.copyOf(region.data, region.data.length + 1);
      assertThrows(CouldNotDecode.class, () -> ConveyedRegion.decode(longer));
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED).join("HLAfloat64Time");
      RegionHandle decoded = mock.rti.getRegionHandleFactory().decode(region.data, 0);
      assertEquals(region, decoded);
      assertThrows(CouldNotDecode.class, () -> mock.rti.getRegionHandleFactory().decode(longer, 0));
   }

   /**
    * A handle received as a value holds what another federate wrote (12.2): here a conveyed region whose
    * dimension is a conveyed region, four thousand times. The bytes of a dimension are not looked into, so that
    * the depth costs nothing: the thread has a small stack.
    */
   @Test
   void aConveyedRegionNestedByAnotherFederateIsNotFollowed() throws Exception {
      byte[] nested = {1};
      for (int level = 0; level < 4000; level++) {
         nested = ConveyedRegion.of(Collections.singletonMap(new Handles.Dimension(nested), new RangeBounds(0, 1))).data;
      }
      byte[] received = nested;
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED).join("HLAfloat64Time");
      AtomicReference<Throwable> failure = new AtomicReference<>();
      Thread thread = new Thread(null, () -> {
         try {
            RegionHandle region = mock.rti.getRegionHandleFactory().decode(received, 0);
            DimensionHandle dimension = ((ConveyedRegion) region).dimensions().iterator().next();
            assertEquals("RegionHandle(conveyed " + dimension + "=[0, 1))", region.toString());
            assertTrue(dimension.toString().startsWith("DimensionHandle(4d6963726f525449"), "the bytes in hexadecimal");
            assertEquals(region, throughSerialization(region));
         } catch (Throwable e) {
            failure.set(e);
         }
      }, "small stack", 128 * 1024);
      thread.start();
      thread.join();
      assertNull(failure.get(), () -> "a nested region: " + failure.get());
   }

   /**
    * Bounds the Federate Protocol cannot carry are refused in the order of 10.28.5 (1.6): the RTI is asked, and
    * what it refuses first wins. Its own refusal of the bounds names those of the federate, and an RTI that
    * would take what was sent instead does not make them valid.
    */
   @Test
   void rangeBoundsAreUnsigned32BitNumbers() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED);
      Handles.Region region = new Handles.Region(DATA);
      Handles.Dimension dimension = new Handles.Dimension(DATA);
      mock.rti.setRangeBounds(region, dimension, new RangeBounds(0, 0xFFFFFFFFL));
      assertEquals(Collections.singletonList("SetRangeBoundsRequest"), mock.takeRequests());
      for (RangeBounds bounds : Arrays.asList(new RangeBounds(0, 0x100000000L), new RangeBounds(-1, 5),
         new RangeBounds(0x100000000L, 0x100000001L), new RangeBounds(-2, -1))) {
         String text = "range bounds [" + bounds.lower + ", " + bounds.upper + ") are outside 0 to 4294967295";
         assertEquals(text,
            assertThrows(InvalidRangeBound.class, () -> mock.rti.setRangeBounds(region, dimension, bounds)).getMessage());
         mock.pushException("InvalidRangeBound", "of the RTI");
         assertEquals(text,
            assertThrows(InvalidRangeBound.class, () -> mock.rti.setRangeBounds(region, dimension, bounds)).getMessage());
         mock.pushException("RegionDoesNotContainSpecifiedDimension", "of the RTI");
         assertThrows(RegionDoesNotContainSpecifiedDimension.class,
            () -> mock.rti.setRangeBounds(region, dimension, bounds));
         assertEquals(Collections.nCopies(3, "SetRangeBoundsRequest"), mock.takeRequests());
      }
      mock.pushException("InvalidRangeBound", "of the RTI");
      assertEquals("of the RTI", assertThrows(InvalidRangeBound.class,
         () -> mock.rti.setRangeBounds(region, dimension, new RangeBounds(5, 5))).getMessage());
   }

   @Test
   void aDesignatorWithAOneLetterSchemeIsAPathAndAUrlIsLeftToTheRti() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED);
      List<String> paths = new ArrayList<>(Arrays.asList("C:\\no such directory\\Chat.xml", "c:/no such directory/Chat.xml",
         "\\\\server\\share\\Chat.xml", "no such directory/a:b.xml", "file:no-such-file.xml", "FILE:///no/such/file.xml",
         "file:///no%20such/file.xml", ""));
      for (String path : paths) {
         CouldNotOpenFOM error =
            assertThrows(CouldNotOpenFOM.class, () -> mock.rti.createFederationExecution("Scripted", path), path);
         assertTrue(error.getMessage().startsWith(path), error.getMessage());
      }
      assertEquals(Collections.emptyList(), mock.takeRequests(), "nothing was sent");
      // A URL of any other scheme is not opened by the library: the RTI gets it as it is.
      for (String url : new String[] {"http://rti.example/Chat.xml", "https://rti.example/Chat.xml", "ftp://x/y.xml"}) {
         mock.rti.createFederationExecution("Scripted", url);
      }
      assertEquals(Collections.nCopies(3, "CreateFederationExecutionRequest"), mock.takeRequests());
   }
}
