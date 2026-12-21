package org.microrti.internal.encoding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.microrti.internal.encoding.Checks.check;
import static org.microrti.internal.encoding.Checks.join;
import static org.microrti.internal.encoding.Checks.octets;
import static org.microrti.internal.encoding.Checks.refusal;

import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderException;
import hla.rti1516_2025.encoding.EncoderFactory;
import hla.rti1516_2025.encoding.HLAASCIIstring;
import hla.rti1516_2025.encoding.HLAunicodeString;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * HLAASCIIstring and HLAunicodeString: variable arrays of characters (IEEE 1516.2-2025, 4.14.6 and
 * 4.14.10.5), a count on four octets and then one or two octets per character.
 */
class StringsTest {
   private final EncoderFactory factory = new Encoders();

   @Test
   void asciiStrings() throws DecoderException {
      check(factory.createHLAASCIIstring(""), () -> factory.createHLAASCIIstring("other"), 4, octets(0, 0, 0, 0));
      check(factory.createHLAASCIIstring(), () -> factory.createHLAASCIIstring("other"), 4, octets(0, 0, 0, 0));
      check(factory.createHLAASCIIstring("HLA"), factory::createHLAASCIIstring, 4, octets(0, 0, 0, 3, 'H', 'L', 'A'));
      // Every ASCII character, the control characters and DEL included.
      StringBuilder all = new StringBuilder();
      for (char c = 0; c < 0x80; c++) {
         all.append(c);
      }
      check(factory.createHLAASCIIstring(all.toString()), factory::createHLAASCIIstring, 4,
         join(octets(0, 0, 0, 0x80), all.toString().getBytes(StandardCharsets.ISO_8859_1)));

      HLAASCIIstring text = factory.createHLAASCIIstring();
      assertEquals("", text.getValue());
      assertSame(text, text.setValue("plain"));
      assertEquals("plain", text.getValue());
      assertEquals(9, text.getEncodedLength());
      assertEquals("a b", text.decode(octets(0, 0, 0, 3, 'a', ' ', 'b')).getValue());
      assertEquals("", text.decode(octets(0, 0, 0, 0)).getValue());
      assertEquals("HLAASCIIstring(x)", factory.createHLAASCIIstring("x").toString());
   }

   /**
    * The standard does not say what becomes of a character that is not ASCII: it is refused where the value
    * is given, so that a value an element holds can always be encoded.
    */
   @Test
   void aCharacterThatIsNotAsciiIsRefusedWhereItIsGiven() {
      EncoderException created = assertThrows(EncoderException.class, () -> factory.createHLAASCIIstring("caf\u00e9"));
      assertEquals(
         "invalid value for HLAASCIIstring: the character at index 3 (U+00E9) is not an ASCII character",
         created.getMessage());
      assertThrows(EncoderException.class, () -> factory.createHLAASCIIstring("\ud83d\ude00"));
      assertThrows(EncoderException.class, () -> factory.createHLAASCIIstring("\u0080"));

      HLAASCIIstring text = factory.createHLAASCIIstring("kept");
      assertThrows(EncoderException.class, () -> text.setValue("na\u00efve"));
      assertEquals("kept", text.getValue());
      Checks.assertOctets(octets(0, 0, 0, 4, 'k', 'e', 'p', 't'), text.toByteArray(), "the value before the refusal");

      assertThrows(NullPointerException.class, () -> factory.createHLAASCIIstring(null));
      assertThrows(NullPointerException.class, () -> text.setValue(null));
   }

   @Test
   void anOctetThatIsNotAsciiIsRefusedWhenDecoding() {
      HLAASCIIstring text = factory.createHLAASCIIstring("kept");
      assertEquals("invalid value for HLAASCIIstring: the octet at index 1 (0xe9) is not an ASCII character",
         refusal(text, octets(0, 0, 0, 2, 'a', 0xe9)));
      assertTrue(refusal(text, octets(0, 0, 0, 1, 0x80)).contains("0x80"));
      assertTrue(refusal(text, octets(0, 0, 0, 1, 0xff)).contains("0xff"));
      assertEquals("kept", text.getValue());
   }

   @Test
   void unicodeStrings() throws DecoderException {
      check(factory.createHLAunicodeString(""), () -> factory.createHLAunicodeString("other"), 4, octets(0, 0, 0, 0));
      check(factory.createHLAunicodeString(), () -> factory.createHLAunicodeString("other"), 4, octets(0, 0, 0, 0));
      check(factory.createHLAunicodeString("H\u00e9"), factory::createHLAunicodeString, 4,
         octets(0, 0, 0, 2, 0, 0x48, 0, 0xe9));
      check(factory.createHLAunicodeString("\u20ac"), factory::createHLAunicodeString, 4, octets(0, 0, 0, 1, 0x20, 0xac));
      // A character outside the Basic Multilingual Plane is a surrogate pair; the count is in code units.
      check(factory.createHLAunicodeString("a\ud83d\ude00"), factory::createHLAunicodeString, 4,
         octets(0, 0, 0, 3, 0, 0x61, 0xd8, 0x3d, 0xde, 0x00));
      check(factory.createHLAunicodeString("\ud800\udc00\udbff\udfff"), factory::createHLAunicodeString, 4,
         octets(0, 0, 0, 4, 0xd8, 0x00, 0xdc, 0x00, 0xdb, 0xff, 0xdf, 0xff));
      // A byte order mark is an ordinary character, kept where it is.
      check(factory.createHLAunicodeString("\ufeffx"), factory::createHLAunicodeString, 4,
         octets(0, 0, 0, 2, 0xfe, 0xff, 0, 0x78));
      // U+FFFE and U+FFFF are not surrogates.
      check(factory.createHLAunicodeString("\ufffe\uffff\u0000"), factory::createHLAunicodeString, 4,
         octets(0, 0, 0, 3, 0xff, 0xfe, 0xff, 0xff, 0, 0));

      HLAunicodeString text = factory.createHLAunicodeString();
      assertEquals("", text.getValue());
      assertSame(text, text.setValue("\u00e9t\u00e9"));
      assertEquals("\u00e9t\u00e9", text.getValue());
      assertEquals(10, text.getEncodedLength());
      assertEquals("a\ud83d\ude00", text.decode(octets(0, 0, 0, 3, 0, 0x61, 0xd8, 0x3d, 0xde, 0x00)).getValue());
      assertEquals(1, text.getValue().codePointCount(1, 3));
      assertEquals("", text.decode(octets(0, 0, 0, 0)).getValue());
      assertEquals("HLAunicodeString(x)", factory.createHLAunicodeString("x").toString());
   }

   /**
    * The standard does not say what a receiver does with half of a surrogate pair. It is refused, and so is
    * a Java string that holds one: what one side can send, the other can read.
    */
   @Test
   void halfASurrogatePairIsRefusedBothWays() {
      HLAunicodeString text = factory.createHLAunicodeString("kept");
      // High surrogate followed by an ordinary character, low surrogate alone, high surrogate at the end,
      // two high surrogates, a pair the wrong way round.
      assertEquals("invalid value for HLAunicodeString: unpaired surrogate 0xd83d at index 0",
         refusal(text, octets(0, 0, 0, 2, 0xd8, 0x3d, 0, 0x61)));
      assertEquals("invalid value for HLAunicodeString: unpaired surrogate 0xde00 at index 0",
         refusal(text, octets(0, 0, 0, 1, 0xde, 0x00)));
      assertEquals("invalid value for HLAunicodeString: unpaired surrogate 0xd83d at index 1",
         refusal(text, octets(0, 0, 0, 2, 0, 0x61, 0xd8, 0x3d)));
      assertEquals("invalid value for HLAunicodeString: unpaired surrogate 0xd83d at index 0",
         refusal(text, octets(0, 0, 0, 3, 0xd8, 0x3d, 0xd8, 0x3d, 0xde, 0x00)));
      assertEquals("invalid value for HLAunicodeString: unpaired surrogate 0xde00 at index 0",
         refusal(text, octets(0, 0, 0, 2, 0xde, 0x00, 0xd8, 0x3d)));
      assertEquals("kept", text.getValue());

      EncoderException created = assertThrows(EncoderException.class, () -> factory.createHLAunicodeString("a\ud83d"));
      assertEquals("invalid value for HLAunicodeString: unpaired surrogate 0xd83d at index 1", created.getMessage());
      assertThrows(EncoderException.class, () -> factory.createHLAunicodeString("\ude00"));
      assertThrows(EncoderException.class, () -> text.setValue("\ude00\ud83d"));
      assertThrows(EncoderException.class, () -> text.setValue("\ud83dx\ude00"));
      assertEquals("kept", text.getValue());

      assertThrows(NullPointerException.class, () -> factory.createHLAunicodeString(null));
      assertThrows(NullPointerException.class, () -> text.setValue(null));
   }

   /** The count of an HLAunicodeString is in code units of two octets, not in octets. */
   @Test
   void aCountThatFitsInOctetsButNotInCodeUnitsIsRefused() {
      assertEquals("truncated input: 6 octet(s) needed at offset 4, 4 remaining",
         refusal(factory.createHLAunicodeString(), octets(0, 0, 0, 3, 0, 0x61, 0, 0x62)));
      // Half a code unit.
      assertEquals("truncated input: 2 octet(s) needed at offset 4, 1 remaining",
         refusal(factory.createHLAunicodeString(), octets(0, 0, 0, 1, 0x61)));
   }

   @Test
   void countsThatCannotBeHonestAreRefusedBeforeAnythingIsAllocated() {
      byte[] huge = octets(0x7f, 0xff, 0xff, 0xff, 0, 0, 0, 0, 0, 0, 0, 0);
      assertEquals("element count 2147483647 exceeds the 8 remaining octet(s)",
         refusal(factory.createHLAASCIIstring(), huge));
      assertEquals("element count 2147483647 exceeds the 8 remaining octet(s)",
         refusal(factory.createHLAunicodeString(), huge));
      // One more than what is there.
      assertEquals("element count 4 exceeds the 3 remaining octet(s)",
         refusal(factory.createHLAASCIIstring(), octets(0, 0, 0, 4, 'a', 'b', 'c')));

      byte[] negative = octets(0xff, 0xff, 0xff, 0xff, 0, 0, 0, 0);
      assertEquals("invalid element count -1", refusal(factory.createHLAASCIIstring(), negative));
      assertEquals("invalid element count -1", refusal(factory.createHLAunicodeString(), negative));
      assertEquals("invalid element count -2147483648",
         refusal(factory.createHLAunicodeString(), octets(0x80, 0, 0, 0)));
   }
}
