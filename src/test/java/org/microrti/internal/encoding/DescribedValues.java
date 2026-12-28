package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DataElementFactory;
import hla.rti1516_2025.encoding.EncoderFactory;
import hla.rti1516_2025.encoding.HLAextendableVariantRecord;
import hla.rti1516_2025.encoding.HLAfixedRecord;
import hla.rti1516_2025.encoding.HLAvariantRecord;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Datatypes and values drawn at random, for {@link DescribedElementsTest}: their octets by an encoder of its
 * own, written from IEEE 1516.2-2025, 4.14.10 and knowing the whole datatype, and the elements of the
 * library that hold them, which may describe less.
 */
final class DescribedValues {
   static final int ROUNDS = 10_000;

   /** Of the outermost datatype; one of depth 0 has no parts. */
   private static final int DEPTH = 4;

   private enum Kind { OCTET, INTEGER16, INTEGER32, INTEGER64, TEXT, RECORD, VARIANT, EXTENDABLE, VARIABLE, FIXED }

   /** A datatype: the fields of a record, the alternatives of a variant record, the element of an array. */
   static final class Type {
      private final Kind kind;
      private final List<Type> parts = new ArrayList<>();
      /** The alternatives by discriminant, null for none. */
      private final Map<Integer, Type> alternatives = new LinkedHashMap<>();
      private Type discriminant;
      private int size;

      private Type(Kind kind) {
         this.kind = kind;
      }

      private int boundary() {
         switch (kind) {
            case OCTET:
               return 1;
            case INTEGER16:
               return 2;
            case INTEGER32:
            case TEXT:
               return 4;
            case INTEGER64:
            case EXTENDABLE:
               return 8;
            case VARIABLE:
               return Math.max(4, parts.get(0).boundary());
            case VARIANT:
               return Math.max(discriminant.boundary(), alternativeBoundary());
            default:
               return parts.stream().mapToInt(Type::boundary).max().orElse(1);
         }
      }

      private int alternativeBoundary() {
         return alternatives.values().stream().mapToInt(type -> type == null ? 1 : type.boundary()).max().orElse(1);
      }

      @Override
      public String toString() {
         return kind + (discriminant == null ? "" : " " + discriminant + alternatives) + (parts.isEmpty() ? "" : parts.toString())
            + (kind == Kind.FIXED ? "*" + size : "");
      }
   }

   private static final class Choice {
      private final int discriminant;
      private final Object value;

      private Choice(int discriminant, Object value) {
         this.discriminant = discriminant;
         this.value = value;
      }
   }

   /** What an element says of its datatype. */
   private enum Says { ALL, WHAT_IT_HOLDS, NOTHING }

   private final EncoderFactory factory;
   private final Random random;
   private boolean leavesOut;
   private boolean undescribed;

   DescribedValues(EncoderFactory factory, int seed) {
      this.factory = factory;
      this.random = new Random(seed);
   }

   /** From now on, one description is enough: the others are left out, or all are. */
   void leaveOut() {
      leavesOut = true;
      undescribed = false;
   }

   /** True if the last element may miss a description that nothing replaces. */
   boolean undescribed() {
      return undescribed;
   }

   // --- Datatypes and values ---------------------------------------------------------------------------------

   Type type() {
      return type(DEPTH);
   }

   private Type type(int depth) {
      Kind[] kinds = Kind.values();
      Kind kind = kinds[random.nextInt(Kind.TEXT.ordinal() + 1)];
      if (depth == DEPTH) {
         // The outermost is a record, so that something is placed behind something else.
         kind = Kind.RECORD;
      } else if (depth > 0 && random.nextInt(3) > 0) {
         kind = kinds[Kind.RECORD.ordinal() + random.nextInt(kinds.length - Kind.RECORD.ordinal())];
      }
      Type type = new Type(kind);
      switch (kind) {
         case RECORD:
            for (int fields = 1 + random.nextInt(3); fields > 0; fields--) {
               type.parts.add(type(depth - 1));
            }
            break;
         case VARIANT:
         case EXTENDABLE:
            type.discriminant = new Type(random.nextBoolean() ? Kind.OCTET : Kind.INTEGER32);
            for (int key = 1 + random.nextInt(3); key > 0; key--) {
               // One has data: a datatype of which no enumerator has any is not told from one nobody described.
               type.alternatives.put(key, key > 1 && random.nextInt(4) == 0 ? null : type(depth - 1));
            }
            break;
         case FIXED:
            type.size = random.nextInt(4);
            type.parts.add(type(depth - 1));
            break;
         case VARIABLE:
            type.parts.add(type(depth - 1));
            break;
         default:
            break;
      }
      return type;
   }

   Object value(Type type) {
      List<Object> values = new ArrayList<>();
      switch (type.kind) {
         case TEXT:
            return "abc".substring(random.nextInt(4));
         case RECORD:
            type.parts.forEach(part -> values.add(value(part)));
            return values;
         case VARIANT:
         case EXTENDABLE:
            List<Integer> keys = new ArrayList<>(type.alternatives.keySet());
            int key = keys.get(random.nextInt(keys.size()));
            Type alternative = type.alternatives.get(key);
            return new Choice(key, alternative == null ? null : value(alternative));
         case VARIABLE:
         case FIXED:
            for (int left = type.kind == Kind.FIXED ? type.size : random.nextInt(4); left > 0; left--) {
               values.add(value(type.parts.get(0)));
            }
            return values;
         default:
            return random.nextLong();
      }
   }

   // --- The encoder of its own -------------------------------------------------------------------------------

   static byte[] octets(Type type, Object value) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      put(type, value, out);
      return out.toByteArray();
   }

   private static void pad(ByteArrayOutputStream out, int boundary) {
      while (out.size() % boundary != 0) {
         out.write(0);
      }
   }

   private static void number(ByteArrayOutputStream out, long value, int size) {
      for (int shift = 8 * (size - 1); shift >= 0; shift -= 8) {
         out.write((int) (value >>> shift));
      }
   }

   private static void put(Type type, Object value, ByteArrayOutputStream out) {
      pad(out, type.boundary());
      switch (type.kind) {
         case TEXT:
            byte[] units = ((String) value).getBytes(StandardCharsets.UTF_16BE);
            number(out, units.length / 2, 4);
            out.write(units, 0, units.length);
            break;
         case RECORD:
            for (int field = 0; field < type.parts.size(); field++) {
               put(type.parts.get(field), ((List<?>) value).get(field), out);
            }
            break;
         case VARIANT:
         case EXTENDABLE:
            Choice choice = (Choice) value;
            Type alternative = type.alternatives.get(choice.discriminant);
            put(type.discriminant, (long) choice.discriminant, out);
            if (type.kind == Kind.EXTENDABLE) {
               byte[] content = alternative == null ? new byte[0] : octets(alternative, choice.value);
               pad(out, 4);
               number(out, content.length, 4);
               pad(out, 8);
               out.write(content, 0, content.length);
            } else if (alternative != null) {
               pad(out, type.alternativeBoundary());
               put(alternative, choice.value, out);
            }
            break;
         case VARIABLE:
         case FIXED:
            if (type.kind == Kind.VARIABLE) {
               number(out, ((List<?>) value).size(), 4);
            }
            ((List<?>) value).forEach(element -> put(type.parts.get(0), element, out));
            break;
         default:
            number(out, (Long) value, type.boundary());
            break;
      }
   }

   // --- The elements of the library --------------------------------------------------------------------------

   /** An element that holds the value. */
   DataElement element(Type type, Object value) {
      return element(type, value, Says.ALL);
   }

   private DataElement element(Type type, Object value, Says says) {
      switch (type.kind) {
         case OCTET:
            return factory.createHLAoctet(((Long) value).byteValue());
         case INTEGER16:
            return factory.createHLAinteger16BE(((Long) value).shortValue());
         case INTEGER32:
            return factory.createHLAinteger32BE(((Long) value).intValue());
         case INTEGER64:
            return factory.createHLAinteger64BE((Long) value);
         case TEXT:
            return factory.createHLAunicodeString((String) value);
         case RECORD:
            HLAfixedRecord record = factory.createHLAfixedRecord();
            for (int field = 0; field < type.parts.size(); field++) {
               record.add(element(type.parts.get(field), ((List<?>) value).get(field), says));
            }
            return record;
         case VARIANT:
            return variant(type, (Choice) value, says);
         case EXTENDABLE:
            return extendable(type, (Choice) value, says);
         case VARIABLE:
            return variable(type.parts.get(0), (List<?>) value, says);
         default:
            return fixed(type.parts.get(0), (List<?>) value, says);
      }
   }

   private DataElement variant(Type type, Choice choice, Says says) {
      HLAvariantRecord<DataElement> record = factory.createHLAvariantRecord(discriminant(type, choice.discriminant));
      alternatives(type, choice, says).forEach((key, alternative) -> record.setVariant(discriminant(type, key), alternative));
      return record;
   }

   private DataElement extendable(Type type, Choice choice, Says says) {
      HLAextendableVariantRecord<DataElement> record =
         factory.createHLAextendableVariantRecord(discriminant(type, choice.discriminant));
      alternatives(type, choice, says).forEach((key, alternative) -> record.setVariant(discriminant(type, key), alternative));
      return record;
   }

   private DataElement discriminant(Type type, int key) {
      return element(type.discriminant, (long) key, Says.ALL);
   }

   private Map<Integer, DataElement> alternatives(Type type, Choice choice, Says says) {
      Map<Integer, DataElement> alternatives = new LinkedHashMap<>();
      type.alternatives.forEach((key, alternative) -> {
         boolean held = key == choice.discriminant;
         if (says == Says.ALL || says == Says.WHAT_IT_HOLDS && held) {
            alternatives.put(key,
               alternative == null ? null : element(alternative, held ? choice.value : value(alternative), says));
         } else if (says == Says.WHAT_IT_HOLDS && random.nextInt(4) == 0) {
            // A federate may well fill what it does not use with null.
            alternatives.put(key, null);
         }
      });
      return alternatives;
   }

   /** A factory that says all leaves nothing out, whenever the library calls it, and draws from numbers of its own. */
   private DataElementFactory<DataElement> factory(Type type, Says says) {
      int seed = random.nextInt();
      return index -> new DescribedValues(factory, seed + index).made(type, says);
   }

   private DataElement made(Type type, Says says) {
      return element(type, value(type), says);
   }

   /**
    * Any number of elements that say what they hold, and one, drawn at random, that says all: if it left
    * something out, the others would be all there is, and what they do not say could not be seen.
    */
   private DataElement[] elements(Type type, List<?> values, boolean one) {
      DataElement[] elements = new DataElement[values.size()];
      int all = one && elements.length > 0 ? random.nextInt(elements.length) : -1;
      for (int i = 0; i < elements.length; i++) {
         boolean before = leavesOut;
         leavesOut &= elements.length == 1;
         elements[i] = element(type, values.get(i), i == all ? Says.ALL : Says.WHAT_IT_HOLDS);
         leavesOut = before;
      }
      return elements;
   }

   private DataElement variable(Type type, List<?> values, Says says) {
      if (says == Says.NOTHING) {
         return factory.createHLAvariableArray(factory(type, Says.NOTHING));
      }
      if (says == Says.WHAT_IT_HOLDS) {
         // Somebody else says the rest.
         return factory.createHLAvariableArray(random.nextBoolean() ? null : factory(type, Says.NOTHING),
            elements(type, values, false));
      }
      if (!leavesOut) {
         DataElement[] elements = new DataElement[values.size()];
         for (int i = 0; i < elements.length; i++) {
            elements[i] = element(type, values.get(i), Says.ALL);
         }
         return factory.createHLAvariableArray(factory(type, Says.ALL), elements);
      }
      switch (random.nextInt(3)) {
         case 0:
            return factory.createHLAvariableArray(factory(type, Says.ALL), elements(type, values, false));
         case 1:
            undescribed |= values.isEmpty();
            return factory.createHLAvariableArray(factory(type, Says.NOTHING), elements(type, values, true));
         default:
            return factory.createHLAvariableArray(values.isEmpty() ? factory(type, Says.ALL) : null,
               elements(type, values, true));
      }
   }

   private DataElement fixed(Type type, List<?> values, Says says) {
      if (values.isEmpty() && says != Says.WHAT_IT_HOLDS) {
         boolean told = says == Says.ALL && !(leavesOut && random.nextBoolean());
         undescribed |= !told;
         return factory.createHLAfixedArray(factory(type, told ? Says.ALL : Says.NOTHING), 0);
      }
      if (says == Says.NOTHING) {
         return factory.createHLAfixedArray(factory(type, Says.NOTHING), values.size());
      }
      if (says == Says.ALL && !leavesOut) {
         return factory.createHLAfixedArray(index -> element(type, values.get(index), Says.ALL), values.size());
      }
      return factory.createHLAfixedArray(elements(type, values, says == Says.ALL));
   }

   /** An element of the datatype to decode into. */
   DataElement blank(Type type) {
      // Elements that were given one variant cannot take another value: that is a refusal too.
      Object value = value(type);
      DataElement element = element(type, value, Says.ALL);
      undescribed |= leavesOut;
      return element;
   }
}
