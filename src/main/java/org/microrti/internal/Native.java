/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti.internal;

/**
 * The native library: every function the Java side calls, and nothing else.
 *
 * <p>What crosses is a scalar, a string or a serialized Federate Protocol message. A handle ({@code long})
 * is a number of a registry of the library, never an address: an unknown or released number raises an
 * exception. Every function may throw {@link NativeException}.
 */
final class Native {
   static {
      NativeLoader.load();
   }

   private Native() {
   }

   /** The version of the native library. */
   static native String version();

   /** The version of the standard the client implements. */
   static native String hlaVersion();
}
