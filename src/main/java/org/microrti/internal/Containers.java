/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti.internal;

import hla.rti1516_2025.AttributeHandle;
import hla.rti1516_2025.AttributeSetRegionSetPairListFactory;
import hla.rti1516_2025.ParameterHandleValueMapFactory;
import hla.rti1516_2025.AttributeHandleValueMapFactory;
import hla.rti1516_2025.RegionHandleSetFactory;
import hla.rti1516_2025.InteractionClassHandleSetFactory;
import hla.rti1516_2025.FederateHandleSetFactory;
import hla.rti1516_2025.DimensionHandleSetFactory;
import hla.rti1516_2025.AttributeHandleSetFactory;
import hla.rti1516_2025.AttributeHandleSet;
import hla.rti1516_2025.AttributeHandleValueMap;
import hla.rti1516_2025.AttributeRegionAssociation;
import hla.rti1516_2025.AttributeSetRegionSetPairList;
import hla.rti1516_2025.DimensionHandle;
import hla.rti1516_2025.DimensionHandleSet;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.FederateHandleSet;
import hla.rti1516_2025.FederationExecutionInformation;
import hla.rti1516_2025.FederationExecutionInformationSet;
import hla.rti1516_2025.FederationExecutionMemberInformation;
import hla.rti1516_2025.FederationExecutionMemberInformationSet;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.InteractionClassHandleSet;
import hla.rti1516_2025.ParameterHandle;
import hla.rti1516_2025.ParameterHandleValueMap;
import hla.rti1516_2025.RegionHandle;
import hla.rti1516_2025.RegionHandleSet;
import hla.rti1516_2025.encoding.ByteWrapper;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * The sets, maps and lists of the standard API (12.11.6.7, 12.11.6.16, 12.11.6.17, 12.11.6.23): standard
 * collections that refuse what does not belong in them with {@code IllegalArgumentException}.
 */
final class Containers {
   /** The factories of the collections; they need no RTI ambassador. */
   static final AttributeHandleSetFactory ATTRIBUTE_SETS = AttributeSet::new;
   static final DimensionHandleSetFactory DIMENSION_SETS = DimensionSet::new;
   static final FederateHandleSetFactory FEDERATE_SETS = FederateSet::new;
   static final InteractionClassHandleSetFactory INTERACTION_CLASS_SETS = InteractionClassSet::new;
   static final RegionHandleSetFactory REGION_SETS = RegionSet::new;
   static final AttributeHandleValueMapFactory ATTRIBUTE_VALUES = AttributeValues::new;
   static final ParameterHandleValueMapFactory PARAMETER_VALUES = ParameterValues::new;
   static final AttributeSetRegionSetPairListFactory REGION_PAIRS = RegionPairs::new;

   private Containers() {
   }

   private static <E> E member(Class<E> type, Object element) {
      if (!type.isInstance(element)) {
         throw new IllegalArgumentException(
            (element == null ? "null" : "an instance of " + element.getClass().getName()) + " is no "
               + type.getSimpleName());
      }
      return type.cast(element);
   }

   private static void members(Class<?> type, Collection<?> elements) {
      for (Object element : elements) {
         member(type, element);
      }
   }

   /** A set whose members are all of one type. */
   abstract static class TypedSet<E> extends HashSet<E> {
      private static final long serialVersionUID = 1L;

      private final Class<E> type;

      TypedSet(Class<E> type) {
         this.type = type;
      }

      @Override
      public boolean add(E element) {
         return super.add(member(type, element));
      }

      @Override
      public boolean addAll(Collection<? extends E> elements) {
         members(type, elements);
         return super.addAll(elements);
      }

      @Override
      public boolean containsAll(Collection<?> elements) {
         members(type, elements);
         return super.containsAll(elements);
      }

      @Override
      public boolean removeAll(Collection<?> elements) {
         members(type, elements);
         return super.removeAll(elements);
      }

      @Override
      public boolean retainAll(Collection<?> elements) {
         members(type, elements);
         return super.retainAll(elements);
      }
   }

   /** Set of attribute handles. */
   static final class AttributeSet extends TypedSet<AttributeHandle> implements AttributeHandleSet {
      private static final long serialVersionUID = 1L;

      AttributeSet() {
         super(AttributeHandle.class);
      }

      @Override
      public AttributeSet clone() {
         return (AttributeSet) super.clone();
      }
   }

   /** Set of dimension handles. */
   static final class DimensionSet extends TypedSet<DimensionHandle> implements DimensionHandleSet {
      private static final long serialVersionUID = 1L;

      DimensionSet() {
         super(DimensionHandle.class);
      }

      @Override
      public DimensionSet clone() {
         return (DimensionSet) super.clone();
      }
   }

   /** Set of federate handles. */
   static final class FederateSet extends TypedSet<FederateHandle> implements FederateHandleSet {
      private static final long serialVersionUID = 1L;

      FederateSet() {
         super(FederateHandle.class);
      }

      @Override
      public FederateSet clone() {
         return (FederateSet) super.clone();
      }
   }

   /** Set of interaction class handles. */
   static final class InteractionClassSet extends TypedSet<InteractionClassHandle>
      implements InteractionClassHandleSet {
      private static final long serialVersionUID = 1L;

      InteractionClassSet() {
         super(InteractionClassHandle.class);
      }

      @Override
      public InteractionClassSet clone() {
         return (InteractionClassSet) super.clone();
      }
   }

   /** Set of region handles. */
   static final class RegionSet extends TypedSet<RegionHandle> implements RegionHandleSet {
      private static final long serialVersionUID = 1L;

      RegionSet() {
         super(RegionHandle.class);
      }

      @Override
      public RegionSet clone() {
         return (RegionSet) super.clone();
      }
   }

   /** The federation executions of a Report Federation Executions callback (4.8). */
   static final class FederationExecutions extends TypedSet<FederationExecutionInformation>
      implements FederationExecutionInformationSet {
      private static final long serialVersionUID = 1L;

      FederationExecutions() {
         super(FederationExecutionInformation.class);
      }

      @Override
      public FederationExecutions clone() {
         return (FederationExecutions) super.clone();
      }
   }

   /** The members of a Report Federation Execution Members callback (4.10). */
   static final class FederationExecutionMembers extends TypedSet<FederationExecutionMemberInformation>
      implements FederationExecutionMemberInformationSet {
      private static final long serialVersionUID = 1L;

      FederationExecutionMembers() {
         super(FederationExecutionMemberInformation.class);
      }

      @Override
      public FederationExecutionMembers clone() {
         return (FederationExecutionMembers) super.clone();
      }
   }

   /** Values keyed by handles of one type; a value is never null. */
   abstract static class ValueMap<K> extends HashMap<K, byte[]> {
      private static final long serialVersionUID = 1L;

      private final Class<K> type;

      ValueMap(Class<K> type, int capacity) {
         super(Math.max(capacity, 0));
         this.type = type;
      }

      private static byte[] value(byte[] value) {
         if (value == null) {
            throw new IllegalArgumentException("a value cannot be null");
         }
         return value;
      }

      @Override
      public byte[] put(K key, byte[] value) {
         return super.put(member(type, key), value(value));
      }

      @Override
      public void putAll(Map<? extends K, ? extends byte[]> entries) {
         for (Map.Entry<? extends K, ? extends byte[]> entry : entries.entrySet()) {
            member(type, entry.getKey());
            value(entry.getValue());
         }
         super.putAll(entries);
      }

      @Override
      public byte[] putIfAbsent(K key, byte[] value) {
         return super.putIfAbsent(member(type, key), value(value));
      }

      @Override
      public byte[] replace(K key, byte[] value) {
         return super.replace(key, value(value));
      }

      @Override
      public boolean replace(K key, byte[] oldValue, byte[] newValue) {
         return super.replace(key, oldValue, value(newValue));
      }

      @Override
      public void replaceAll(BiFunction<? super K, ? super byte[], ? extends byte[]> function) {
         super.replaceAll((key, old) -> value(function.apply(key, old)));
      }

      @Override
      public byte[] computeIfAbsent(K key, Function<? super K, ? extends byte[]> function) {
         return super.computeIfAbsent(member(type, key), function);
      }

      @Override
      public byte[] compute(K key, BiFunction<? super K, ? super byte[], ? extends byte[]> function) {
         return super.compute(member(type, key), function);
      }

      @Override
      public byte[] merge(K key, byte[] value, BiFunction<? super byte[], ? super byte[], ? extends byte[]> function) {
         return super.merge(member(type, key), value(value), function);
      }

      final ByteWrapper reference(Object key) {
         byte[] value = get(key);
         return value == null ? null : new ByteWrapper(value);
      }

      final ByteWrapper reference(Object key, ByteWrapper wrapper) {
         byte[] value = get(key);
         if (value == null) {
            return null;
         }
         wrapper.reassign(value, 0, value.length);
         return wrapper;
      }
   }

   /** Attribute values keyed by attribute handle. */
   static final class AttributeValues extends ValueMap<AttributeHandle> implements AttributeHandleValueMap {
      private static final long serialVersionUID = 1L;

      AttributeValues(int capacity) {
         super(AttributeHandle.class, capacity);
      }

      @Override
      public ByteWrapper getValueReference(AttributeHandle key) {
         return reference(key);
      }

      @Override
      public ByteWrapper getValueReference(AttributeHandle key, ByteWrapper byteWrapper) {
         return reference(key, byteWrapper);
      }

      @Override
      public AttributeValues clone() {
         return (AttributeValues) super.clone();
      }
   }

   /** Parameter values keyed by parameter handle. */
   static final class ParameterValues extends ValueMap<ParameterHandle> implements ParameterHandleValueMap {
      private static final long serialVersionUID = 1L;

      ParameterValues(int capacity) {
         super(ParameterHandle.class, capacity);
      }

      @Override
      public ByteWrapper getValueReference(ParameterHandle key) {
         return reference(key);
      }

      @Override
      public ByteWrapper getValueReference(ParameterHandle key, ByteWrapper byteWrapper) {
         return reference(key, byteWrapper);
      }

      @Override
      public ParameterValues clone() {
         return (ParameterValues) super.clone();
      }
   }

   /** Pairs of an attribute set and a region set, for the services of clause 9. */
   static final class RegionPairs extends ArrayList<AttributeRegionAssociation>
      implements AttributeSetRegionSetPairList {
      private static final long serialVersionUID = 1L;

      RegionPairs(int capacity) {
         super(Math.max(capacity, 0));
      }

      private static AttributeRegionAssociation pair(Object element) {
         return member(AttributeRegionAssociation.class, element);
      }

      @Override
      public boolean add(AttributeRegionAssociation element) {
         return super.add(pair(element));
      }

      @Override
      public void add(int index, AttributeRegionAssociation element) {
         super.add(index, pair(element));
      }

      @Override
      public boolean addAll(Collection<? extends AttributeRegionAssociation> elements) {
         members(AttributeRegionAssociation.class, elements);
         return super.addAll(elements);
      }

      @Override
      public boolean addAll(int index, Collection<? extends AttributeRegionAssociation> elements) {
         members(AttributeRegionAssociation.class, elements);
         return super.addAll(index, elements);
      }

      @Override
      public AttributeRegionAssociation set(int index, AttributeRegionAssociation element) {
         return super.set(index, pair(element));
      }

      @Override
      public void replaceAll(UnaryOperator<AttributeRegionAssociation> operator) {
         super.replaceAll(element -> pair(operator.apply(element)));
      }

      @Override
      public RegionPairs clone() {
         return (RegionPairs) super.clone();
      }
   }
}
