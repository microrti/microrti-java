package org.microrti.internal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.AttributeRegionAssociation;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The collections of the API against the contracts of {@code java.util} where 12.11.6.7, 12.11.6.16 and
 * 12.11.6.23 say nothing else: what does not belong is refused wherever it would get in, and comparing never
 * fails. {@code TypesTest} has the refusals the standard names.
 */
class ContainersTest {
   private static final byte[] DATA = {1, 2, 3};

   @Test
   @SuppressWarnings("unlikely-arg-type")
   void aSetIsNeverEqualToASetOfSomethingElseAndSaysSo() {
      Containers.AttributeSet attributes = new Containers.AttributeSet();
      attributes.add(new Handles.Attribute(DATA));
      Containers.FederateSet federates = new Containers.FederateSet();
      federates.add(new Handles.Federate(DATA));
      // Same size, other content: not equal, in both directions, and nothing is thrown.
      assertFalse(attributes.equals(federates));
      assertFalse(federates.equals(attributes));
      assertFalse(attributes.equals(Collections.singleton("x")));
      assertFalse(Collections.singleton("x").equals(attributes));
      assertFalse(attributes.equals(Collections.singleton(null)));
      assertFalse(attributes.equals(new HashSet<>(Arrays.asList(new Handles.Attribute(DATA), "x"))));
      assertNotEquals(attributes, null);
      // The same content in another set is equal, whatever its class.
      Containers.AttributeSet same = new Containers.AttributeSet();
      same.add(new Handles.Attribute(DATA.clone()));
      assertEquals(attributes, same);
      assertEquals(attributes, new HashSet<>(same));
      assertEquals(new HashSet<>(same), attributes);
      assertEquals(attributes.hashCode(), same.hashCode());
      // So a list of sets of different kinds can be searched.
      List<Set<?>> sets = new ArrayList<>(Arrays.asList(attributes, federates));
      assertEquals(1, sets.indexOf(federates));
      assertTrue(sets.contains(same));
      assertTrue(sets.remove(federates));
   }

   @Test
   @SuppressWarnings({"unchecked", "rawtypes"})
   void aValueGetsIntoAMapOnlyIfItBelongsThere() {
      Containers.AttributeValues map = new Containers.AttributeValues(1);
      Handles.Attribute attribute = new Handles.Attribute(DATA);
      map.put(attribute, new byte[] {1});
      Map.Entry<hla.rti1516_2025.AttributeHandle, byte[]> entry = map.entrySet().iterator().next();
      // 12.11.6.16: no mapping to null, values are arrays of octets, whichever way they come in.
      assertThrows(IllegalArgumentException.class, () -> entry.setValue(null));
      assertThrows(IllegalArgumentException.class, () -> ((Map.Entry) entry).setValue("text"));
      assertArrayEquals(new byte[] {1}, map.get(attribute));
      assertArrayEquals(new byte[] {1}, entry.setValue(new byte[] {2}));
      assertArrayEquals(new byte[] {2}, map.get(attribute));
      for (Map.Entry<hla.rti1516_2025.AttributeHandle, byte[]> each : map.entrySet()) {
         assertThrows(IllegalArgumentException.class, () -> each.setValue(null));
      }
      Object[] entries = map.entrySet().toArray();
      assertThrows(IllegalArgumentException.class, () -> ((Map.Entry) entries[0]).setValue(null));
      assertThrows(IllegalArgumentException.class, () -> ((Map) map).compute(attribute, (key, value) -> "text"));
      assertThrows(IllegalArgumentException.class,
         () -> ((Map) map).computeIfPresent(attribute, (key, value) -> "text"));
      assertThrows(IllegalArgumentException.class,
         () -> ((Map) map).computeIfAbsent(new Handles.Attribute(new byte[] {7}), key -> "text"));
      assertThrows(IllegalArgumentException.class, () -> ((Map) map).merge(attribute, new byte[0], (a, b) -> "text"));
      assertArrayEquals(new byte[] {2}, map.get(attribute));
      assertEquals(1, map.size());
      // A function that gives no value removes the mapping, as for any map.
      map.computeIfPresent(attribute, (key, value) -> null);
      assertTrue(map.isEmpty());
      // The views still work as views.
      map.put(attribute, new byte[] {3});
      assertTrue(map.entrySet().contains(new java.util.AbstractMap.SimpleEntry<>(attribute, map.get(attribute))));
      assertEquals(1, map.entrySet().size());
      map.entrySet().iterator().next();
      map.entrySet().removeIf(each -> true);
      assertTrue(map.isEmpty());
      map.put(attribute, new byte[] {4});
      Containers.AttributeValues copy = map.clone();
      assertEquals(map, copy);
      assertEquals(map.toString(), copy.toString());
   }

   @Test
   @SuppressWarnings({"unchecked", "rawtypes"})
   void aListRefusesWhatDoesNotBelongInItWhereverItComesIn() {
      Containers.RegionPairs list = new Containers.RegionPairs(2);
      AttributeRegionAssociation first =
         new AttributeRegionAssociation(new Containers.AttributeSet(), new Containers.RegionSet());
      AttributeRegionAssociation second =
         new AttributeRegionAssociation(new Containers.AttributeSet(), new Containers.RegionSet());
      list.add(first);
      list.add(second);
      List<AttributeRegionAssociation> view = list.subList(0, 1);
      assertThrows(IllegalArgumentException.class, () -> view.set(0, null));
      assertThrows(IllegalArgumentException.class, () -> ((List) view).set(0, "pair"));
      assertThrows(IllegalArgumentException.class, () -> view.add(null));
      assertThrows(IllegalArgumentException.class, () -> view.replaceAll(element -> null));
      assertThrows(IllegalArgumentException.class, () -> view.subList(0, 1).set(0, null));
      assertThrows(IllegalArgumentException.class, () -> list.listIterator().add(null));
      assertEquals(Arrays.asList(first, second), list);
      view.set(0, second);
      assertEquals(Arrays.asList(second, second), list);
      view.add(first);
      assertEquals(Arrays.asList(second, first, second), list);
      view.clear();
      assertEquals(Collections.singletonList(second), list);
      // 12.11.6.23: no operation accepts an incommensurate type.
      assertThrows(IllegalArgumentException.class, () -> list.contains("pair"));
      assertThrows(IllegalArgumentException.class, () -> list.indexOf(null));
      assertThrows(IllegalArgumentException.class, () -> list.lastIndexOf("pair"));
      assertThrows(IllegalArgumentException.class, () -> list.remove("pair"));
      assertThrows(IllegalArgumentException.class, () -> list.containsAll(Collections.singleton("pair")));
      assertThrows(IllegalArgumentException.class, () -> list.removeAll(Collections.singleton("pair")));
      assertThrows(IllegalArgumentException.class, () -> list.retainAll(Collections.singleton("pair")));
      assertEquals(0, list.indexOf(second));
      assertTrue(list.contains(second));
      // Comparing is no operation that accepts something: it never fails.
      assertFalse(list.equals(Collections.singletonList("pair")));
      assertFalse(list.equals(Collections.singletonList(null)));
      assertEquals(Collections.singletonList(second), list);
   }
}
