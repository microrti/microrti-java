package org.microrti.internal.time;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Proxy;

/** Helpers of the tests of this package. */
final class TestSupport {
   private TestSupport() {
   }

   /** The bytes written as lower-case hexadecimal digits, two per byte. */
   static byte[] bytes(String hex) {
      byte[] bytes = new byte[hex.length() / 2];
      for (int i = 0; i < bytes.length; i++) {
         bytes[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
      }
      return bytes;
   }

   static String hex(byte[] bytes) {
      StringBuilder hex = new StringBuilder();
      for (byte b : bytes) {
         hex.append(String.format("%02x", b & 0xFF));
      }
      return hex.toString();
   }

   /**
    * A value of another implementation of a standard time interface: {@code getValue()} answers
    * {@code value}, every other method of the interface fails.
    */
   static <T> T foreign(Class<T> type, Object value) {
      Object proxy = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (self, method, arguments) -> {
         switch (method.getName()) {
            case "getValue":
               return value;
            case "equals":
               return self == arguments[0];
            case "hashCode":
               return System.identityHashCode(self);
            case "toString":
               return "foreign " + value;
            default:
               throw new UnsupportedOperationException(method.getName());
         }
      });
      return type.cast(proxy);
   }

   /** The stream Java serialization writes for {@code object}. */
   static byte[] serialize(Object object) throws IOException {
      ByteArrayOutputStream stream = new ByteArrayOutputStream();
      try (ObjectOutputStream out = new ObjectOutputStream(stream)) {
         out.writeObject(object);
      }
      return stream.toByteArray();
   }

   static Object deserialize(byte[] stream) throws IOException, ClassNotFoundException {
      try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(stream))) {
         return in.readObject();
      }
   }
}
