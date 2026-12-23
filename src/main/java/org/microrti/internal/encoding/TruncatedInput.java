package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.DecoderException;

/** The octets end before the value does. */
final class TruncatedInput extends DecoderException {
   private static final long serialVersionUID = 1L;

   TruncatedInput(String message) {
      super(message);
   }
}
