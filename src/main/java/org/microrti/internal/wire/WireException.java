/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti.internal.wire;

/** A Federate Protocol message that cannot be read: truncated, or a field of an unexpected kind. */
public final class WireException extends Exception {
   private static final long serialVersionUID = 1L;

   /** A failure with its description. */
   public WireException(String message) {
      super(message);
   }
}
