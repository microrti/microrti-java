package org.microrti.internal.wire;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The protobuf wire format, against bytes worked out by hand from its specification. */
class WireTest {
   private static byte[] bytes(int... values) {
      byte[] bytes = new byte[values.length];
      for (int i = 0; i < values.length; i++) {
         bytes[i] = (byte) values[i];
      }
      return bytes;
   }

   @Test
   void scalarsHaveTheBytesOfTheSpecification() {
      ProtoWriter w = new ProtoWriter(0);
      w.int32(1, 150);
      w.string(2, "testing");
      w.bool(3, true);
      w.uint32(4, 0xFFFFFFFFL);
      w.float64(5, 1.0);
      w.bytes(6, bytes(0, 255));
      w.int32(7, -1);
      assertArrayEquals(bytes(
         0x08, 0x96, 0x01,
         0x12, 0x07, 't', 'e', 's', 't', 'i', 'n', 'g',
         0x18, 0x01,
         0x20, 0xFF, 0xFF, 0xFF, 0xFF, 0x0F,
         0x29, 0, 0, 0, 0, 0, 0, 0xF0, 0x3F,
         0x32, 0x02, 0x00, 0xFF,
         0x38, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01), w.toByteArray());
   }

   @Test
   void defaultValuesAreLeftOutUnlessAsked() {
      ProtoWriter w = new ProtoWriter(0);
      w.int32(1, 0);
      w.string(2, "");
      w.bool(3, false);
      w.uint32(4, 0);
      w.float64(5, 0.0);
      w.bytes(6, new byte[0]);
      assertEquals(0, w.toByteArray().length);
      w.stringAlways(2, "");
      w.bytesAlways(6, new byte[0]);
      assertArrayEquals(bytes(0x12, 0x00, 0x32, 0x00), w.toByteArray());
   }

   @Test
   void nestedMessagesOfEverySizeOfLength() throws WireException {
      for (int size : new int[] {0, 1, 123, 124, 125, 127, 128, 129, 16379, 16380, 16383, 16384, 70000}) {
         byte[] payload = new byte[size];
         for (int i = 0; i < size; i++) {
            payload[i] = (byte) (i * 31);
         }
         ProtoWriter w = new ProtoWriter(0);
         int outer = w.begin(3);
         int inner = w.begin(1);
         w.bytesAlways(2, payload);
         w.end(inner);
         w.string(4, "after");
         w.end(outer);
         w.bool(9, true);

         ProtoReader r = new ProtoReader(w.toByteArray());
         assertEquals(3, r.next());
         ProtoReader outerReader = r.message();
         assertEquals(1, outerReader.next());
         ProtoReader innerReader = outerReader.message();
         assertEquals(2, innerReader.next());
         assertArrayEquals(payload, innerReader.bytes(), "size " + size);
         assertEquals(0, innerReader.next());
         assertEquals(4, outerReader.next());
         assertEquals("after", outerReader.string());
         assertEquals(0, outerReader.next());
         assertEquals(9, r.next());
         assertTrue(r.bool());
         assertEquals(0, r.next());
      }
   }

   @Test
   void theLengthOfANestedMessageIsAMinimalVarint() {
      ProtoWriter w = new ProtoWriter(0);
      int mark = w.begin(1);
      w.bytesAlways(1, new byte[200]);
      w.end(mark);
      byte[] message = w.toByteArray();
      // Tag, the length 203 on two bytes, then the inner field: tag, the length 200 on two bytes, the bytes.
      assertEquals(1 + 2 + 1 + 2 + 200, message.length);
      assertArrayEquals(bytes(0x0A, 0xCB, 0x01, 0x0A, 0xC8, 0x01), java.util.Arrays.copyOf(message, 6));
   }

   @Test
   void anEmptyNestedMessageIsPresent() throws WireException {
      ProtoWriter w = new ProtoWriter(0);
      w.end(w.begin(5));
      assertArrayEquals(bytes(0x2A, 0x00), w.toByteArray());
      ProtoReader r = new ProtoReader(w.toByteArray());
      assertEquals(5, r.next());
      assertEquals(0, r.message().next());
   }

   @Test
   void valuesAreReadBack() throws WireException {
      ProtoWriter w = new ProtoWriter(0);
      w.int32(1, -7);
      w.uint32(2, 4_000_000_000L);
      w.float64(3, -2.5);
      w.string(4, "hélène 🚀");
      w.bool(5, true);
      ProtoReader r = new ProtoReader(w.toByteArray());
      assertEquals(1, r.next());
      assertEquals(-7, r.int32());
      assertEquals(2, r.next());
      assertEquals(4_000_000_000L, r.uint32());
      assertEquals(3, r.next());
      assertEquals(-2.5, r.float64());
      assertEquals(4, r.next());
      assertEquals("hélène 🚀", r.string());
      assertEquals(5, r.next());
      assertTrue(r.bool());
      assertEquals(0, r.next());
   }

   @Test
   void aStringIsUtf8() {
      ProtoWriter w = new ProtoWriter(0);
      w.string(1, "é");
      assertArrayEquals(bytes(0x0A, 0x02, 0xC3, 0xA9), w.toByteArray());
   }

   @Test
   void unknownFieldsOfEveryWireTypeAreSkipped() throws WireException {
      byte[] message = bytes(
         0x08, 0x96, 0x01,                      // field 1, varint
         0x11, 1, 2, 3, 4, 5, 6, 7, 8,          // field 2, 64 bits
         0x1A, 0x03, 'a', 'b', 'c',             // field 3, length delimited
         0x25, 1, 2, 3, 4,                      // field 4, 32 bits
         0x28, 0x01);                           // field 5, varint
      ProtoReader r = new ProtoReader(message);
      for (int expected = 1; expected <= 4; expected++) {
         assertEquals(expected, r.next());
         r.skip();
      }
      assertEquals(5, r.next());
      assertTrue(r.bool());
      assertEquals(0, r.next());
   }

   private static ProtoReader atFirstField(int... message) throws WireException {
      ProtoReader r = new ProtoReader(bytes(message));
      r.next();
      return r;
   }

   @Test
   void malformedMessagesAreRefused() {
      // A length that runs past the end.
      assertThrows(WireException.class, () -> atFirstField(0x0A, 0x05, 'a').bytes());
      assertThrows(WireException.class, () -> atFirstField(0x0A, 0x05, 'a').skip());
      // A varint without an end, a truncated one.
      assertThrows(WireException.class,
         () -> new ProtoReader(bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80)).next());
      assertThrows(WireException.class, () -> atFirstField(0x08, 0x80).int32());
      // Field number zero.
      assertThrows(WireException.class, () -> new ProtoReader(bytes(0x00)).next());
      // A value of another wire type than the field has.
      assertThrows(WireException.class, () -> atFirstField(0x08, 0x01).string());
      assertThrows(WireException.class, () -> atFirstField(0x0A, 0x00).bool());
      assertThrows(WireException.class, () -> atFirstField(0x08, 0x01).message());
      // A truncated double, a group (not part of proto3).
      assertThrows(WireException.class, () -> atFirstField(0x09, 1, 2).float64());
      assertThrows(WireException.class, () -> atFirstField(0x0B).skip());
      // A length beyond the message, written on five and on ten bytes.
      assertThrows(WireException.class, () -> atFirstField(0x0A, 0xFF, 0xFF, 0xFF, 0xFF, 0x7F).message());
      assertThrows(WireException.class,
         () -> atFirstField(0x0A, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01).bytes());
   }
}
