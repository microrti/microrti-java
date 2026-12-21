package org.microrti.internal.encoding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.microrti.internal.encoding.Checks.check;
import static org.microrti.internal.encoding.Checks.octets;
import static org.microrti.internal.encoding.Checks.refusal;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderException;
import hla.rti1516_2025.encoding.EncoderFactory;
import hla.rti1516_2025.encoding.HLAASCIIchar;
import hla.rti1516_2025.encoding.HLAboolean;
import hla.rti1516_2025.encoding.HLAbyte;
import hla.rti1516_2025.encoding.HLAfloat32BE;
import hla.rti1516_2025.encoding.HLAfloat32LE;
import hla.rti1516_2025.encoding.HLAfloat64BE;
import hla.rti1516_2025.encoding.HLAfloat64LE;
import hla.rti1516_2025.encoding.HLAinteger16BE;
import hla.rti1516_2025.encoding.HLAinteger16LE;
import hla.rti1516_2025.encoding.HLAinteger32BE;
import hla.rti1516_2025.encoding.HLAinteger32LE;
import hla.rti1516_2025.encoding.HLAinteger64BE;
import hla.rti1516_2025.encoding.HLAinteger64LE;
import hla.rti1516_2025.encoding.HLAoctet;
import hla.rti1516_2025.encoding.HLAoctetPairBE;
import hla.rti1516_2025.encoding.HLAoctetPairLE;
import hla.rti1516_2025.encoding.HLAunicodeChar;
import hla.rti1516_2025.encoding.HLAunsignedInteger16BE;
import hla.rti1516_2025.encoding.HLAunsignedInteger16LE;
import hla.rti1516_2025.encoding.HLAunsignedInteger32BE;
import hla.rti1516_2025.encoding.HLAunsignedInteger32LE;
import hla.rti1516_2025.encoding.HLAunsignedInteger64BE;
import hla.rti1516_2025.encoding.HLAunsignedInteger64LE;
import org.junit.jupiter.api.Test;

/**
 * The basic data representations of IEEE 1516.2-2025, 4.14.3 (table 29, octet boundaries of table 43) and
 * the simple datatypes of the standard MIM built on them.
 */
class SimpleElementsTest {
   private final EncoderFactory factory = new Encoders();

   @Test
   void octetsAndOctetPairs() throws DecoderException {
      check(factory.createHLAoctet((byte) 0xab), factory::createHLAoctet, 1, octets(0xab));
      check(factory.createHLAoctet(), () -> factory.createHLAoctet((byte) 9), 1, octets(0));
      check(factory.createHLAoctetPairBE((short) 0x1234), factory::createHLAoctetPairBE, 2, octets(0x12, 0x34));
      check(factory.createHLAoctetPairLE((short) 0x1234), factory::createHLAoctetPairLE, 2, octets(0x34, 0x12));
      check(factory.createHLAoctetPairBE(), () -> factory.createHLAoctetPairBE((short) 9), 2, octets(0, 0));
      check(factory.createHLAoctetPairLE(), () -> factory.createHLAoctetPairLE((short) 9), 2, octets(0, 0));

      HLAoctet octet = factory.createHLAoctet();
      assertSame(octet, octet.setValue((byte) 0x80));
      assertEquals((byte) 0x80, octet.getValue());
      assertEquals((byte) 0xff, octet.decode(octets(0xff)).getValue());

      HLAoctetPairBE big = factory.createHLAoctetPairBE();
      assertSame(big, big.setValue((short) 0xfffe));
      assertEquals((short) 0xfffe, big.getValue());
      assertEquals((short) 0x8001, big.decode(octets(0x80, 0x01)).getValue());

      HLAoctetPairLE little = factory.createHLAoctetPairLE();
      assertSame(little, little.setValue((short) 0xfffe));
      assertEquals((short) 0xfffe, little.getValue());
      assertEquals((short) 0x0180, little.decode(octets(0x80, 0x01)).getValue());
   }

   @Test
   void signedIntegersOfSixteenBits() throws DecoderException {
      check(factory.createHLAinteger16BE((short) -2), factory::createHLAinteger16BE, 2, octets(0xff, 0xfe));
      check(factory.createHLAinteger16LE((short) -2), factory::createHLAinteger16LE, 2, octets(0xfe, 0xff));
      check(factory.createHLAinteger16BE((short) 0x0102), factory::createHLAinteger16BE, 2, octets(1, 2));
      check(factory.createHLAinteger16LE((short) 0x0102), factory::createHLAinteger16LE, 2, octets(2, 1));
      check(factory.createHLAinteger16BE(Short.MIN_VALUE), factory::createHLAinteger16BE, 2, octets(0x80, 0));
      check(factory.createHLAinteger16LE(Short.MIN_VALUE), factory::createHLAinteger16LE, 2, octets(0, 0x80));
      check(factory.createHLAinteger16BE(Short.MAX_VALUE), factory::createHLAinteger16BE, 2, octets(0x7f, 0xff));
      check(factory.createHLAinteger16LE(Short.MAX_VALUE), factory::createHLAinteger16LE, 2, octets(0xff, 0x7f));
      check(factory.createHLAinteger16BE(), () -> factory.createHLAinteger16BE((short) 9), 2, octets(0, 0));
      check(factory.createHLAinteger16LE(), () -> factory.createHLAinteger16LE((short) 9), 2, octets(0, 0));

      HLAinteger16BE big = factory.createHLAinteger16BE();
      assertSame(big, big.setValue((short) -300));
      assertEquals((short) -300, big.getValue());
      assertEquals(Short.MIN_VALUE, big.decode(octets(0x80, 0)).getValue());

      HLAinteger16LE little = factory.createHLAinteger16LE();
      assertSame(little, little.setValue((short) -300));
      assertEquals((short) -300, little.getValue());
      assertEquals((short) 0x0080, little.decode(octets(0x80, 0)).getValue());
   }

   @Test
   void signedIntegersOfThirtyTwoBits() throws DecoderException {
      check(factory.createHLAinteger32BE(0x01020304), factory::createHLAinteger32BE, 4, octets(1, 2, 3, 4));
      check(factory.createHLAinteger32LE(0x01020304), factory::createHLAinteger32LE, 4, octets(4, 3, 2, 1));
      check(factory.createHLAinteger32BE(-1), factory::createHLAinteger32BE, 4, octets(0xff, 0xff, 0xff, 0xff));
      check(factory.createHLAinteger32LE(-2), factory::createHLAinteger32LE, 4, octets(0xfe, 0xff, 0xff, 0xff));
      check(factory.createHLAinteger32BE(Integer.MIN_VALUE), factory::createHLAinteger32BE, 4, octets(0x80, 0, 0, 0));
      check(factory.createHLAinteger32LE(Integer.MIN_VALUE), factory::createHLAinteger32LE, 4, octets(0, 0, 0, 0x80));
      check(factory.createHLAinteger32BE(Integer.MAX_VALUE), factory::createHLAinteger32BE, 4,
         octets(0x7f, 0xff, 0xff, 0xff));
      check(factory.createHLAinteger32LE(Integer.MAX_VALUE), factory::createHLAinteger32LE, 4,
         octets(0xff, 0xff, 0xff, 0x7f));
      check(factory.createHLAinteger32BE(), () -> factory.createHLAinteger32BE(9), 4, octets(0, 0, 0, 0));
      check(factory.createHLAinteger32LE(), () -> factory.createHLAinteger32LE(9), 4, octets(0, 0, 0, 0));

      HLAinteger32BE big = factory.createHLAinteger32BE();
      assertSame(big, big.setValue(-70000));
      assertEquals(-70000, big.getValue());
      assertEquals(Integer.MIN_VALUE, big.decode(octets(0x80, 0, 0, 0)).getValue());

      HLAinteger32LE little = factory.createHLAinteger32LE();
      assertSame(little, little.setValue(-70000));
      assertEquals(-70000, little.getValue());
      assertEquals(0x80, little.decode(octets(0x80, 0, 0, 0)).getValue());
   }

   @Test
   void signedIntegersOfSixtyFourBits() throws DecoderException {
      check(factory.createHLAinteger64BE(0x0102030405060708L), factory::createHLAinteger64BE, 8,
         octets(1, 2, 3, 4, 5, 6, 7, 8));
      check(factory.createHLAinteger64LE(0x0102030405060708L), factory::createHLAinteger64LE, 8,
         octets(8, 7, 6, 5, 4, 3, 2, 1));
      check(factory.createHLAinteger64BE(-2), factory::createHLAinteger64BE, 8,
         octets(0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xfe));
      check(factory.createHLAinteger64LE(-2), factory::createHLAinteger64LE, 8,
         octets(0xfe, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff));
      check(factory.createHLAinteger64BE(Long.MIN_VALUE), factory::createHLAinteger64BE, 8,
         octets(0x80, 0, 0, 0, 0, 0, 0, 0));
      check(factory.createHLAinteger64LE(Long.MIN_VALUE), factory::createHLAinteger64LE, 8,
         octets(0, 0, 0, 0, 0, 0, 0, 0x80));
      check(factory.createHLAinteger64BE(Long.MAX_VALUE), factory::createHLAinteger64BE, 8,
         octets(0x7f, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff));
      check(factory.createHLAinteger64LE(Long.MAX_VALUE), factory::createHLAinteger64LE, 8,
         octets(0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x7f));
      check(factory.createHLAinteger64BE(), () -> factory.createHLAinteger64BE(9), 8, new byte[8]);
      check(factory.createHLAinteger64LE(), () -> factory.createHLAinteger64LE(9), 8, new byte[8]);

      HLAinteger64BE big = factory.createHLAinteger64BE();
      assertSame(big, big.setValue(-5_000_000_000L));
      assertEquals(-5_000_000_000L, big.getValue());
      assertEquals(Long.MIN_VALUE, big.decode(octets(0x80, 0, 0, 0, 0, 0, 0, 0)).getValue());

      HLAinteger64LE little = factory.createHLAinteger64LE();
      assertSame(little, little.setValue(-5_000_000_000L));
      assertEquals(-5_000_000_000L, little.getValue());
      assertEquals(0x80L, little.decode(octets(0x80, 0, 0, 0, 0, 0, 0, 0)).getValue());
   }

   /** The unsigned representations carry their bits in the signed Java type of the same width. */
   @Test
   void unsignedIntegers() throws DecoderException {
      check(factory.createHLAunsignedInteger16BE((short) 0xfffe), factory::createHLAunsignedInteger16BE, 2,
         octets(0xff, 0xfe));
      check(factory.createHLAunsignedInteger16LE((short) 0xfffe), factory::createHLAunsignedInteger16LE, 2,
         octets(0xfe, 0xff));
      check(factory.createHLAunsignedInteger32BE(0xdeadbeef), factory::createHLAunsignedInteger32BE, 4,
         octets(0xde, 0xad, 0xbe, 0xef));
      check(factory.createHLAunsignedInteger32LE(0xdeadbeef), factory::createHLAunsignedInteger32LE, 4,
         octets(0xef, 0xbe, 0xad, 0xde));
      check(factory.createHLAunsignedInteger64BE(0xfedcba9876543210L), factory::createHLAunsignedInteger64BE, 8,
         octets(0xfe, 0xdc, 0xba, 0x98, 0x76, 0x54, 0x32, 0x10));
      check(factory.createHLAunsignedInteger64LE(0xfedcba9876543210L), factory::createHLAunsignedInteger64LE, 8,
         octets(0x10, 0x32, 0x54, 0x76, 0x98, 0xba, 0xdc, 0xfe));
      check(factory.createHLAunsignedInteger64BE(-1), factory::createHLAunsignedInteger64BE, 8,
         octets(0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff));
      check(factory.createHLAunsignedInteger16BE(), () -> factory.createHLAunsignedInteger16BE((short) 9), 2, new byte[2]);
      check(factory.createHLAunsignedInteger16LE(), () -> factory.createHLAunsignedInteger16LE((short) 9), 2, new byte[2]);
      check(factory.createHLAunsignedInteger32BE(), () -> factory.createHLAunsignedInteger32BE(9), 4, new byte[4]);
      check(factory.createHLAunsignedInteger32LE(), () -> factory.createHLAunsignedInteger32LE(9), 4, new byte[4]);
      check(factory.createHLAunsignedInteger64BE(), () -> factory.createHLAunsignedInteger64BE(9), 8, new byte[8]);
      check(factory.createHLAunsignedInteger64LE(), () -> factory.createHLAunsignedInteger64LE(9), 8, new byte[8]);

      HLAunsignedInteger16BE u16be = factory.createHLAunsignedInteger16BE();
      assertSame(u16be, u16be.setValue((short) 0xfffe));
      assertEquals(0xfffe, Short.toUnsignedInt(u16be.getValue()));
      assertEquals(0x8001, Short.toUnsignedInt(u16be.decode(octets(0x80, 0x01)).getValue()));

      HLAunsignedInteger16LE u16le = factory.createHLAunsignedInteger16LE();
      assertSame(u16le, u16le.setValue((short) 0xfffe));
      assertEquals(0xfffe, Short.toUnsignedInt(u16le.getValue()));
      assertEquals(0x0180, Short.toUnsignedInt(u16le.decode(octets(0x80, 0x01)).getValue()));

      HLAunsignedInteger32BE u32be = factory.createHLAunsignedInteger32BE();
      assertSame(u32be, u32be.setValue(0xdeadbeef));
      assertEquals(0xdeadbeefL, Integer.toUnsignedLong(u32be.getValue()));
      assertEquals(4_000_000_000L, Integer.toUnsignedLong(u32be.decode(octets(0xee, 0x6b, 0x28, 0x00)).getValue()));

      HLAunsignedInteger32LE u32le = factory.createHLAunsignedInteger32LE();
      assertSame(u32le, u32le.setValue(0xdeadbeef));
      assertEquals(0xdeadbeefL, Integer.toUnsignedLong(u32le.getValue()));
      assertEquals(4_000_000_000L, Integer.toUnsignedLong(u32le.decode(octets(0x00, 0x28, 0x6b, 0xee)).getValue()));

      HLAunsignedInteger64BE u64be = factory.createHLAunsignedInteger64BE();
      assertSame(u64be, u64be.setValue(-1));
      assertEquals("18446744073709551615", Long.toUnsignedString(u64be.getValue()));
      assertEquals("9223372036854775809",
         Long.toUnsignedString(u64be.decode(octets(0x80, 0, 0, 0, 0, 0, 0, 1)).getValue()));

      HLAunsignedInteger64LE u64le = factory.createHLAunsignedInteger64LE();
      assertSame(u64le, u64le.setValue(-1));
      assertEquals("18446744073709551615", Long.toUnsignedString(u64le.getValue()));
      assertEquals("9223372036854775809",
         Long.toUnsignedString(u64le.decode(octets(1, 0, 0, 0, 0, 0, 0, 0x80)).getValue()));
   }

   @Test
   void floatsOfThirtyTwoBits() throws DecoderException {
      check(factory.createHLAfloat32BE(1.0f), factory::createHLAfloat32BE, 4, octets(0x3f, 0x80, 0, 0));
      check(factory.createHLAfloat32LE(1.0f), factory::createHLAfloat32LE, 4, octets(0, 0, 0x80, 0x3f));
      check(factory.createHLAfloat32BE(-2.5f), factory::createHLAfloat32BE, 4, octets(0xc0, 0x20, 0, 0));
      check(factory.createHLAfloat32LE(-2.5f), factory::createHLAfloat32LE, 4, octets(0, 0, 0x20, 0xc0));
      check(factory.createHLAfloat32BE(Float.NEGATIVE_INFINITY), factory::createHLAfloat32BE, 4, octets(0xff, 0x80, 0, 0));
      check(factory.createHLAfloat32BE(-0.0f), factory::createHLAfloat32BE, 4, octets(0x80, 0, 0, 0));
      check(factory.createHLAfloat32BE(Float.MIN_VALUE), factory::createHLAfloat32BE, 4, octets(0, 0, 0, 1));
      check(factory.createHLAfloat32LE(Float.MAX_VALUE), factory::createHLAfloat32LE, 4, octets(0xff, 0xff, 0x7f, 0x7f));
      check(factory.createHLAfloat32BE(), () -> factory.createHLAfloat32BE(9), 4, new byte[4]);
      check(factory.createHLAfloat32LE(), () -> factory.createHLAfloat32LE(9), 4, new byte[4]);

      HLAfloat32BE big = factory.createHLAfloat32BE();
      assertSame(big, big.setValue(0.1f));
      assertEquals(0.1f, big.getValue());
      assertEquals(-2.5f, big.decode(octets(0xc0, 0x20, 0, 0)).getValue());

      HLAfloat32LE little = factory.createHLAfloat32LE();
      assertSame(little, little.setValue(0.1f));
      assertEquals(0.1f, little.getValue());
      assertEquals(-2.5f, little.decode(octets(0, 0, 0x20, 0xc0)).getValue());

      // A NaN keeps its bit pattern, payload included.
      byte[] nan = octets(0x7f, 0xc0, 0x00, 0x2a);
      assertTrue(Float.isNaN(big.decode(nan).getValue()));
      Checks.assertOctets(nan, big.toByteArray(), "a NaN with a payload");
      assertEquals(0x7fc0002a, Float.floatToRawIntBits(big.getValue()));
      check(factory.createHLAfloat32LE(Float.intBitsToFloat(0x7fc0002a)), factory::createHLAfloat32LE, 4,
         octets(0x2a, 0x00, 0xc0, 0x7f));
   }

   @Test
   void floatsOfSixtyFourBits() throws DecoderException {
      check(factory.createHLAfloat64BE(1.0), factory::createHLAfloat64BE, 8, octets(0x3f, 0xf0, 0, 0, 0, 0, 0, 0));
      check(factory.createHLAfloat64LE(1.0), factory::createHLAfloat64LE, 8, octets(0, 0, 0, 0, 0, 0, 0xf0, 0x3f));
      check(factory.createHLAfloat64BE(-2.5), factory::createHLAfloat64BE, 8, octets(0xc0, 0x04, 0, 0, 0, 0, 0, 0));
      check(factory.createHLAfloat64LE(-2.5), factory::createHLAfloat64LE, 8, octets(0, 0, 0, 0, 0, 0, 0x04, 0xc0));
      check(factory.createHLAfloat64BE(Double.POSITIVE_INFINITY), factory::createHLAfloat64BE, 8,
         octets(0x7f, 0xf0, 0, 0, 0, 0, 0, 0));
      check(factory.createHLAfloat64BE(-0.0), factory::createHLAfloat64BE, 8, octets(0x80, 0, 0, 0, 0, 0, 0, 0));
      check(factory.createHLAfloat64BE(Double.MIN_VALUE), factory::createHLAfloat64BE, 8, octets(0, 0, 0, 0, 0, 0, 0, 1));
      check(factory.createHLAfloat64LE(Double.MAX_VALUE), factory::createHLAfloat64LE, 8,
         octets(0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xef, 0x7f));
      check(factory.createHLAfloat64BE(), () -> factory.createHLAfloat64BE(9), 8, new byte[8]);
      check(factory.createHLAfloat64LE(), () -> factory.createHLAfloat64LE(9), 8, new byte[8]);

      HLAfloat64BE big = factory.createHLAfloat64BE();
      assertSame(big, big.setValue(0.1));
      assertEquals(0.1, big.getValue());
      assertEquals(-2.5, big.decode(octets(0xc0, 0x04, 0, 0, 0, 0, 0, 0)).getValue());

      HLAfloat64LE little = factory.createHLAfloat64LE();
      assertSame(little, little.setValue(0.1));
      assertEquals(0.1, little.getValue());
      assertEquals(-2.5, little.decode(octets(0, 0, 0, 0, 0, 0, 0x04, 0xc0)).getValue());

      // A NaN keeps its bit pattern, payload included.
      byte[] nan = octets(0x7f, 0xf8, 0, 0, 0, 0, 0, 0x2a);
      assertTrue(Double.isNaN(big.decode(nan).getValue()));
      Checks.assertOctets(nan, big.toByteArray(), "a NaN with a payload");
      assertEquals(0x7ff800000000002aL, Double.doubleToRawLongBits(big.getValue()));
      check(factory.createHLAfloat64LE(Double.longBitsToDouble(0x7ff800000000002aL)), factory::createHLAfloat64LE, 8,
         octets(0x2a, 0, 0, 0, 0, 0, 0xf8, 0x7f));
   }

   @Test
   void charactersAndBytes() throws DecoderException {
      check(factory.createHLAASCIIchar((byte) 'A'), factory::createHLAASCIIchar, 1, octets(0x41));
      check(factory.createHLAASCIIchar(), () -> factory.createHLAASCIIchar((byte) 9), 1, octets(0));
      check(factory.createHLAunicodeChar((short) 0x20ac), factory::createHLAunicodeChar, 2, octets(0x20, 0xac));
      check(factory.createHLAunicodeChar(), () -> factory.createHLAunicodeChar((short) 9), 2, octets(0, 0));
      check(factory.createHLAbyte((byte) 7), factory::createHLAbyte, 1, octets(7));
      check(factory.createHLAbyte(), () -> factory.createHLAbyte((byte) 9), 1, octets(0));

      HLAASCIIchar character = factory.createHLAASCIIchar();
      assertSame(character, character.setValue((byte) 'z'));
      assertEquals((byte) 'z', character.getValue());
      assertEquals((byte) '0', character.decode(octets(0x30)).getValue());
      // The octet is carried as it is: nothing checks that it is one of the 128 ASCII characters.
      check(factory.createHLAASCIIchar((byte) 0xe9), factory::createHLAASCIIchar, 1, octets(0xe9));
      assertEquals((byte) 0xe9, character.decode(octets(0xe9)).getValue());

      HLAunicodeChar unit = factory.createHLAunicodeChar();
      assertSame(unit, unit.setValue((short) 0xd83d));
      assertEquals((short) 0xd83d, unit.getValue());
      assertEquals('\u00e9', (char) unit.decode(octets(0x00, 0xe9)).getValue());

      HLAbyte plain = factory.createHLAbyte();
      assertSame(plain, plain.setValue((byte) -1));
      assertEquals((byte) -1, plain.getValue());
      assertEquals((byte) 0x80, plain.decode(octets(0x80)).getValue());
   }

   @Test
   void booleans() throws DecoderException {
      check(factory.createHLAboolean(false), () -> factory.createHLAboolean(true), 4, octets(0, 0, 0, 0));
      check(factory.createHLAboolean(true), factory::createHLAboolean, 4, octets(0, 0, 0, 1));
      check(factory.createHLAboolean(), () -> factory.createHLAboolean(true), 4, octets(0, 0, 0, 0));

      HLAboolean flag = factory.createHLAboolean();
      assertFalse(flag.getValue());
      assertSame(flag, flag.setValue(true));
      assertTrue(flag.getValue());
      assertFalse(flag.decode(octets(0, 0, 0, 0)).getValue());
      assertTrue(flag.decode(octets(0, 0, 0, 1)).getValue());
   }

   /** HLAboolean has two enumerators; any other number is refused, and the element keeps its value. */
   @Test
   void aNumberThatIsNoBooleanIsRefused() throws DecoderException {
      HLAboolean flag = factory.createHLAboolean(true);
      assertEquals("invalid value for HLAboolean: 2 is neither HLAfalse (0) nor HLAtrue (1)",
         refusal(flag, octets(0, 0, 0, 2)));
      assertTrue(refusal(flag, octets(1, 0, 0, 0)).contains("16777216"));
      assertTrue(refusal(flag, octets(0xff, 0xff, 0xff, 0xff)).contains("-1"));
      assertTrue(refusal(flag, octets(0, 0, 1, 1)).contains("257"));
      assertTrue(flag.getValue());
      assertFalse(flag.decode(octets(0, 0, 0, 0)).getValue());
   }

   @Test
   void truncatedInputIsRefusedWithItsOffset() {
      assertEquals("truncated input: 4 octet(s) needed at offset 0, 3 remaining",
         refusal(factory.createHLAinteger32BE(), octets(1, 2, 3)));
      assertEquals("truncated input: 8 octet(s) needed at offset 0, 0 remaining",
         refusal(factory.createHLAfloat64LE(), octets()));
      assertEquals("truncated input: 1 octet(s) needed at offset 0, 0 remaining",
         refusal(factory.createHLAoctet(), octets()));

      // Behind padding: the padding itself is missing, then the value.
      ByteWrapper onePastStart = new ByteWrapper(octets(9, 0, 0));
      onePastStart.advance(1);
      DecoderException padding =
         assertThrows(DecoderException.class, () -> factory.createHLAinteger32BE().decode(onePastStart));
      assertEquals("truncated input: 3 octet(s) needed at offset 1, 2 remaining", padding.getMessage());

      ByteWrapper paddingOnly = new ByteWrapper(octets(9, 0, 0, 0, 1, 2));
      paddingOnly.advance(1);
      DecoderException value =
         assertThrows(DecoderException.class, () -> factory.createHLAinteger32BE().decode(paddingOnly));
      assertEquals("truncated input: 4 octet(s) needed at offset 4, 2 remaining", value.getMessage());
   }

   @Test
   void nothingToDecodeFromOrToEncodeIntoIsRefused() {
      HLAinteger32BE element = factory.createHLAinteger32BE(5);
      assertThrows(DecoderException.class, () -> element.decode((byte[]) null));
      assertThrows(DecoderException.class, () -> element.decode((ByteWrapper) null));
      assertThrows(EncoderException.class, () -> element.encode(null));
      assertEquals(5, element.getValue());
   }

   /** The origin of the alignment is the origin of the ByteWrapper, not the start of its array. */
   @Test
   void alignmentCountsFromTheOriginOfTheWrapper() throws DecoderException {
      byte[] buffer = new byte[16];
      java.util.Arrays.fill(buffer, Checks.FILLER);
      // A wrapper that starts at index 3 of its array: offset 0 is index 3.
      ByteWrapper wrapper = new ByteWrapper(buffer, 3);
      factory.createHLAoctet((byte) 1).encode(wrapper);
      factory.createHLAinteger32BE(0x0a0b0c0d).encode(wrapper);
      factory.createHLAinteger16LE((short) 0x0102).encode(wrapper);
      assertEquals(3 + 10, wrapper.getPos());
      Checks.assertOctets(
         octets(0xee, 0xee, 0xee, 1, 0, 0, 0, 0x0a, 0x0b, 0x0c, 0x0d, 2, 1, 0xee, 0xee, 0xee), buffer,
         "an octet, an HLAinteger32BE and an HLAinteger16LE from index 3");

      wrapper.reset();
      assertEquals((byte) 1, factory.createHLAoctet().decode(wrapper).getValue());
      assertEquals(0x0a0b0c0d, factory.createHLAinteger32BE().decode(wrapper).getValue());
      assertEquals((short) 0x0102, factory.createHLAinteger16LE().decode(wrapper).getValue());
      assertEquals(3 + 10, wrapper.getPos());

      // A slice starts a new outermost value where it is cut.
      ByteWrapper outer = new ByteWrapper(new byte[12]);
      outer.advance(1);
      ByteWrapper slice = outer.slice();
      factory.createHLAinteger64BE(1).encode(slice);
      assertEquals(1 + 8, slice.getPos());
   }

   @Test
   void elementsDescribeThemselves() {
      assertEquals("HLAinteger32BE(-5)", factory.createHLAinteger32BE(-5).toString());
      assertEquals("HLAfloat64LE(1.5)", factory.createHLAfloat64LE(1.5).toString());
      assertEquals("HLAboolean(HLAtrue)", factory.createHLAboolean(true).toString());
      assertEquals("HLAoctet(7)", factory.createHLAoctet((byte) 7).toString());
   }

   @Test
   void theSameBytesInBothByteOrdersAreDifferentValues() throws DecoderException {
      byte[] bytes = octets(0x01, 0x02, 0x03, 0x04);
      HLAinteger32BE big = factory.createHLAinteger32BE().decode(bytes);
      HLAinteger32LE little = factory.createHLAinteger32LE().decode(bytes);
      assertEquals(0x01020304, big.getValue());
      assertEquals(0x04030201, little.getValue());

      byte[] wide = octets(1, 2, 3, 4, 5, 6, 7, 8);
      HLAinteger64BE bigWide = factory.createHLAinteger64BE().decode(wide);
      HLAinteger64LE littleWide = factory.createHLAinteger64LE().decode(wide);
      assertEquals(0x0102030405060708L, bigWide.getValue());
      assertEquals(0x0807060504030201L, littleWide.getValue());
   }
}
