package org.microrti.internal;

import hla.rti1516_2025.DimensionHandle;
import hla.rti1516_2025.FederateHandleSaveStatusPair;
import hla.rti1516_2025.FederateRestoreStatus;
import hla.rti1516_2025.FederationExecutionInformation;
import hla.rti1516_2025.FederationExecutionMemberInformation;
import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.RangeBounds;
import hla.rti1516_2025.RegionHandle;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.microrti.internal.wire.ProtoReader;
import org.microrti.internal.wire.ProtoWriter;
import org.microrti.internal.wire.WireException;

/**
 * The values of a Federate Protocol message read by its schema alone ({@code proto/}, through
 * {@link ProtoFiles}), and the same text for the values the Java API hands out, so that a test compares a
 * callback with its message field by field without the code generated from that schema.
 *
 * <p>The text of a value: {@code S:} and the text of a string, {@code B:} and the hexadecimal octets of
 * bytes, of a handle or of a logical time (their encoded forms are the octets the message carries), {@code E:}
 * and the name of an enumerator, a number, {@code true} or {@code false}. A message with one field is the
 * value of that field; with several, the list of their values in the order of their numbers. A repeated field,
 * a set, a map or an array is the sorted list of its elements; a map entry is the list of its key and value.
 */
final class FieldValues {
   /** The enumerators of every enumeration of the protocol: name of the enumeration, then number to name. */
   private static final Map<String, Map<Integer, String>> ENUMERATORS = new HashMap<>();

   static {
      for (String file : new String[] {"datatypes.proto", "RTIambassador.proto", "FederateAmbassador.proto"}) {
         String text;
         try {
            text = new String(Files.readAllBytes(ProtoFiles.PROJECT.resolve("proto").resolve(file)),
               StandardCharsets.UTF_8);
         } catch (IOException e) {
            throw new UncheckedIOException(e);
         }
         text = text.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\n]*", "");
         Matcher enumeration = Pattern.compile("(?s)enum\\s+(\\w+)\\s*\\{(.*?)\\}").matcher(text);
         while (enumeration.find()) {
            Map<Integer, String> names = new TreeMap<>();
            Matcher constant = Pattern.compile("(\\w+)\\s*=\\s*(\\d+)\\s*;").matcher(enumeration.group(2));
            while (constant.find()) {
               names.put(Integer.parseInt(constant.group(2)), constant.group(1));
            }
            ENUMERATORS.put(enumeration.group(1), names);
         }
      }
   }

   private FieldValues() {
   }

   /**
    * A sample of a message with every field present and every value different from the others; the
    * enumerators and the booleans vary from field to field. A range has its upper bound above its lower one.
    */
   static byte[] sample(String message) {
      ProtoWriter w = new ProtoWriter(256);
      sample(w, message, new int[1]);
      return w.toByteArray();
   }

   private static void sample(ProtoWriter w, String message, int[] counter) {
      for (ProtoFiles.Field field : ProtoFiles.MESSAGES.get(message)) {
         for (int i = 0; i < (field.repeated ? 2 : 1); i++) {
            int n = ++counter[0];
            switch (field.type) {
               case "string":
                  w.stringAlways(field.number, field.name + "-" + n);
                  break;
               case "bytes":
                  w.bytesAlways(field.number, new byte[] {(byte) field.number, (byte) n, 9});
                  break;
               case "bool":
                  w.bool(field.number, n % 2 == 1);
                  break;
               case "uint32":
                  w.uint32(field.number, 40 + field.number + n);
                  break;
               case "double":
                  w.float64(field.number, n + 0.5);
                  break;
               case "LogicalTime":
               case "LogicalTimeInterval": {
                  int mark = w.begin(field.number);
                  w.bytes(1, new byte[] {0x40, (byte) n, 0, 0, 0, 0, 0, (byte) field.number});
                  w.end(mark);
                  break;
               }
               default:
                  if (ENUMERATORS.containsKey(field.type)) {
                     List<Integer> numbers = new ArrayList<>(ENUMERATORS.get(field.type).keySet());
                     w.int32(field.number, numbers.get(n % numbers.size()));
                  } else {
                     int mark = w.begin(field.number);
                     sample(w, field.type, counter);
                     w.end(mark);
                  }
            }
         }
      }
   }

   /** The text of each field of a message, in the order of the field numbers. */
   static List<String> fields(String message, byte[] bytes) throws WireException {
      return fields(message, new ProtoReader(bytes));
   }

   private static List<String> fields(String message, ProtoReader r) throws WireException {
      List<ProtoFiles.Field> fields = new ArrayList<>(ProtoFiles.MESSAGES.get(message));
      fields.sort(Comparator.comparingInt(field -> field.number));
      Map<Integer, List<String>> found = new HashMap<>();
      for (int number; (number = r.next()) != 0; ) {
         ProtoFiles.Field field = null;
         for (ProtoFiles.Field candidate : fields) {
            if (candidate.number == number) {
               field = candidate;
            }
         }
         if (field == null) {
            r.skip();
            continue;
         }
         found.computeIfAbsent(number, key -> new ArrayList<>()).add(value(r, field.type));
      }
      List<String> texts = new ArrayList<>();
      for (ProtoFiles.Field field : fields) {
         List<String> values = found.getOrDefault(field.number, Collections.emptyList());
         if (field.repeated) {
            texts.add(list(values));
         } else if (values.isEmpty()) {
            texts.add(absent(field.type));
         } else {
            texts.add(values.get(values.size() - 1));
         }
      }
      return texts;
   }

   private static String value(ProtoReader r, String type) throws WireException {
      switch (type) {
         case "string":
            return "S:" + r.string();
         case "bytes":
            return "B:" + hex(r.bytes());
         case "bool":
            return Boolean.toString(r.bool());
         case "uint32":
            return Long.toString(r.uint32());
         case "double":
            return Double.toString(r.float64());
         default:
            if (ENUMERATORS.containsKey(type)) {
               return "E:" + ENUMERATORS.get(type).get(r.int32());
            }
            if (!ProtoFiles.MESSAGES.containsKey(type)) {
               throw new IllegalArgumentException("no type " + type);
            }
            List<String> values = fields(type, r.message());
            return values.size() == 1 ? values.get(0) : "[" + String.join(", ", values) + "]";
      }
   }

   private static String absent(String type) {
      switch (type) {
         case "string":
            return "S:";
         case "bytes":
            return "B:";
         case "bool":
            return "false";
         case "uint32":
            return "0";
         case "double":
            return "0.0";
         default:
            return ENUMERATORS.containsKey(type) ? "E:" + ENUMERATORS.get(type).get(0) : "null";
      }
   }

   private static String list(Collection<String> values) {
      List<String> sorted = new ArrayList<>(values);
      Collections.sort(sorted);
      return "[" + String.join(", ", sorted) + "]";
   }

   private static String hex(byte[] bytes) {
      StringBuilder text = new StringBuilder();
      for (byte b : bytes) {
         text.append(String.format("%02x", b & 0xFF));
      }
      return text.toString();
   }

   /** The text of a value of the Java API. {@code rti} answers for the ranges of a conveyed region. */
   static String of(RTIambassador rti, Object value) throws Exception {
      if (value == null) {
         return "null";
      }
      if (value instanceof String) {
         return "S:" + value;
      }
      if (value instanceof byte[]) {
         return "B:" + hex((byte[]) value);
      }
      if (value instanceof Boolean || value instanceof Long || value instanceof Integer || value instanceof Double) {
         return value.toString();
      }
      if (value instanceof Enum) {
         return "E:" + ((Enum<?>) value).name();
      }
      if (value instanceof RegionHandle) {
         List<String> ranges = new ArrayList<>();
         for (DimensionHandle dimension : rti.getDimensionHandleSet((RegionHandle) value)) {
            RangeBounds bounds = rti.getRangeBounds((RegionHandle) value, dimension);
            ranges.add("[" + of(rti, dimension) + ", [" + bounds.lower + ", " + bounds.upper + "]]");
         }
         return list(ranges);
      }
      if (value instanceof Map) {
         List<String> entries = new ArrayList<>();
         for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
            entries.add("[" + of(rti, entry.getKey()) + ", " + of(rti, entry.getValue()) + "]");
         }
         return list(entries);
      }
      if (value instanceof Collection || value instanceof Object[]) {
         List<String> elements = new ArrayList<>();
         for (Object element : value instanceof Collection ? (Collection<?>) value : java.util.Arrays.asList((Object[]) value)) {
            elements.add(of(rti, element));
         }
         return list(elements);
      }
      if (value instanceof FederationExecutionInformation) {
         FederationExecutionInformation information = (FederationExecutionInformation) value;
         return "[" + of(rti, information.federationExecutionName) + ", "
            + of(rti, information.logicalTimeImplementationName) + "]";
      }
      if (value instanceof FederationExecutionMemberInformation) {
         FederationExecutionMemberInformation information = (FederationExecutionMemberInformation) value;
         return "[" + of(rti, information.federateName) + ", " + of(rti, information.federateType) + "]";
      }
      if (value instanceof FederateHandleSaveStatusPair) {
         FederateHandleSaveStatusPair pair = (FederateHandleSaveStatusPair) value;
         return "[" + of(rti, pair.handle) + ", " + of(rti, pair.status) + "]";
      }
      if (value instanceof FederateRestoreStatus) {
         FederateRestoreStatus status = (FederateRestoreStatus) value;
         return "[" + of(rti, status.preRestoreHandle) + ", " + of(rti, status.postRestoreHandle) + ", "
            + of(rti, status.status) + "]";
      }
      // A handle or a logical time: its encoded form.
      Method length = value.getClass().getMethod("encodedLength");
      Method encode = value.getClass().getMethod("encode", byte[].class, int.class);
      length.setAccessible(true);
      encode.setAccessible(true);
      byte[] encoded = new byte[(Integer) length.invoke(value)];
      encode.invoke(value, encoded, 0);
      return "B:" + hex(encoded);
   }
}
