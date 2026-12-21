package org.microrti.internal;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.microrti.internal.wire.ProtoWriter;

/**
 * The Federate Protocol files of {@code proto/}, read by the tests independently of the generator: the
 * messages with their fields, the alternatives of the {@code oneof}s, the enumerations, and a sample of
 * any message with every field present.
 */
final class ProtoFiles {
   static final Path PROJECT = Paths.get(System.getProperty("microrti.project.directory", "."));

   /** One field of a message. */
   static final class Field {
      final boolean repeated;
      final String type;
      final String name;
      final int number;

      Field(boolean repeated, String type, String name, int number) {
         this.repeated = repeated;
         this.type = type;
         this.name = name;
         this.number = number;
      }
   }

   /** The fields of every message outside a {@code oneof}, by message name. */
   static final Map<String, List<Field>> MESSAGES = new LinkedHashMap<>();
   /** The alternatives of the {@code oneof} of a message, by message name. */
   static final Map<String, List<Field>> ONEOFS = new LinkedHashMap<>();
   /** The names of the enumerations. */
   static final List<String> ENUMS = new ArrayList<>();

   static {
      for (String file : new String[] {"datatypes.proto", "RTIambassador.proto", "FederateAmbassador.proto"}) {
         String text;
         try {
            text = new String(Files.readAllBytes(PROJECT.resolve("proto").resolve(file)), StandardCharsets.UTF_8);
         } catch (IOException e) {
            throw new UncheckedIOException(e);
         }
         text = text.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\n]*", "");
         Matcher enumeration = Pattern.compile("enum\\s+(\\w+)\\s*\\{").matcher(text);
         while (enumeration.find()) {
            ENUMS.add(enumeration.group(1));
         }
         Matcher message = Pattern.compile("message\\s+(\\w+)\\s*\\{").matcher(text);
         Pattern field = Pattern.compile("(repeated\\s+)?(\\w+)\\s+(\\w+)\\s*=\\s*(\\d+)\\s*;");
         while (message.find()) {
            int depth = 1;
            int end = message.end();
            while (depth > 0) {
               char c = text.charAt(end++);
               depth += c == '{' ? 1 : c == '}' ? -1 : 0;
            }
            String body = text.substring(message.end(), end - 1);
            Matcher oneof = Pattern.compile("(?s)oneof\\s+\\w+\\s*\\{(.*?)\\}").matcher(body);
            if (oneof.find()) {
               ONEOFS.put(message.group(1), fields(field.matcher(oneof.group(1))));
               body = body.substring(0, oneof.start()) + body.substring(oneof.end());
            }
            MESSAGES.put(message.group(1), fields(field.matcher(body)));
         }
      }
   }

   private ProtoFiles() {
   }

   private static List<Field> fields(Matcher matcher) {
      List<Field> fields = new ArrayList<>();
      while (matcher.find()) {
         fields.add(new Field(matcher.group(1) != null, matcher.group(2), matcher.group(3),
            Integer.parseInt(matcher.group(4))));
      }
      return fields;
   }

   /** The number of the alternative with this message type in the {@code oneof} of a message. */
   static int alternative(String message, String type) {
      for (Field field : ONEOFS.get(message)) {
         if (field.type.equals(type)) {
            return field.number;
         }
      }
      throw new IllegalArgumentException(type + " is no alternative of " + message);
   }

   /** The eight bytes of a float64 logical time. */
   static byte[] time(double value) {
      return java.nio.ByteBuffer.allocate(8).putDouble(value).array();
   }

   /**
    * Writes a sample of a message with every field present. Every value is different from the others: a
    * text names its field and carries the next number of {@code counter}, bytes (also those of a handle)
    * are the number of their field, the next number of the counter and 9, a repeated field has two
    * elements, a logical time is the eight bytes of 2.5 plus the number of its field.
    */
   static void sample(ProtoWriter w, String message, int[] counter) {
      for (Field field : MESSAGES.get(message)) {
         int count = field.repeated ? 2 : 1;
         for (int i = 0; i < count; i++) {
            value(w, field, counter);
         }
      }
   }

   private static void value(ProtoWriter w, Field field, int[] counter) {
      switch (field.type) {
         case "string":
            w.stringAlways(field.number, field.name + "-" + ++counter[0]);
            return;
         case "bytes":
            w.bytesAlways(field.number, new byte[] {(byte) field.number, (byte) ++counter[0], 9});
            return;
         case "bool":
            w.bool(field.number, true);
            return;
         case "uint32":
            w.uint32(field.number, 40 + field.number + ++counter[0]);
            return;
         case "double":
            w.float64(field.number, 1.5);
            return;
         case "LogicalTime":
         case "LogicalTimeInterval": {
            int mark = w.begin(field.number);
            w.bytes(1, time(2.5 + field.number));
            w.end(mark);
            return;
         }
         default:
            if (ENUMS.contains(field.type)) {
               w.int32(field.number, 1);
               return;
            }
            int mark = w.begin(field.number);
            sample(w, field.type, counter);
            w.end(mark);
      }
   }
}
