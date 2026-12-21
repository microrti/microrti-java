/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti.internal;

import java.lang.ref.Cleaner;
import java.lang.ref.Reference;
import org.microrti.MicroRtiAmbassador;

/**
 * One RTI inside the process, as the native library holds it. The public class is
 * {@code org.microrti.EmbeddedRti}; this one is not part of the API.
 *
 * <p>Each method that hands {@link #handle} to the native library keeps this object reachable until the call
 * has returned ({@link Reference#reachabilityFence}): otherwise its release could run between the read of
 * the number and the native call, which would then find no RTI.
 */
public final class EmbeddedCore {
   private static final Cleaner CLEANER = Cleaner.create();

   private final long handle;
   private final Cleaner.Cleanable release;

   private static final class Release implements Runnable {
      private final long handle;

      Release(long handle) {
         this.handle = handle;
      }

      @Override
      public void run() {
         try {
            Native.embeddedFree(handle);
         } catch (RuntimeException e) {
            // Released already.
         }
      }
   }

   private EmbeddedCore(long handle) {
      this.handle = handle;
      this.release = CLEANER.register(this, new Release(handle));
   }

   /**
    * A new RTI.
    *
    * @param password the password federates must present at Connect, or null
    * @param tickPeriodSeconds the period of the wall-clock work of the RTI; 0 for the default
    */
   public static EmbeddedCore create(String password, double tickPeriodSeconds) {
      NativeLoader.load();
      return new EmbeddedCore(Native.embeddedNew(password, tickPeriodSeconds));
   }

   /** The RTI of the address {@code embedded:}; it lives as long as the process. */
   public static EmbeddedCore shared() {
      NativeLoader.load();
      return new EmbeddedCore(Native.embeddedShared());
   }

   /** A new RTI ambassador whose Connect reaches this RTI. */
   public MicroRtiAmbassador ambassador() {
      try {
         return MicroRtiFactory.embeddedAmbassador(handle);
      } catch (NativeException e) {
         throw gone(e);
      } finally {
         Reference.reachabilityFence(this);
      }
   }

   /** What the public class throws for a native failure: the RTI was closed, or an argument is refused. */
   private static IllegalStateException gone(NativeException e) {
      return new IllegalStateException(e.details(), e);
   }

   /** Registers the RTI for an address scheme, process-wide. */
   public void register(String scheme) {
      try {
         Native.embeddedRegister(handle, scheme);
      } catch (NativeException e) {
         throw gone(e);
      } finally {
         Reference.reachabilityFence(this);
      }
   }

   /** Removes the registration of the RTI for an address scheme; false when the scheme does not lead to it. */
   public boolean unregister(String scheme) {
      try {
         return Native.embeddedUnregister(handle, scheme);
      } catch (NativeException e) {
         throw gone(e);
      } finally {
         Reference.reachabilityFence(this);
      }
   }

   /** Sets which FOM modules named by URL the RTI reads: 0 all, 1 none, 2 the files of a directory. */
   public void setFomUrlPolicy(int kind, String directory) {
      try {
         Native.embeddedSetFomUrlPolicy(handle, kind, directory);
      } catch (NativeException e) {
         throw gone(e);
      } finally {
         Reference.reachabilityFence(this);
      }
   }

   /** {@code unrestricted}, {@code refused}, or {@code directory}, a line feed and the directory. */
   public String fomUrlPolicy() {
      try {
         return Native.embeddedFomUrlPolicy(handle);
      } catch (NativeException e) {
         throw gone(e);
      } finally {
         Reference.reachabilityFence(this);
      }
   }

   /** Sets the time limit of the modules named by URL of one service invocation, in seconds. */
   public void setFomUrlTimeout(double seconds) {
      try {
         Native.embeddedSetFomUrlTimeout(handle, seconds);
      } catch (NativeException e) {
         throw gone(e);
      } finally {
         Reference.reachabilityFence(this);
      }
   }

   /** The time limit of the modules named by URL of one service invocation, in seconds. */
   public double fomUrlTimeout() {
      try {
         return Native.embeddedFomUrlTimeout(handle);
      } catch (NativeException e) {
         throw gone(e);
      } finally {
         Reference.reachabilityFence(this);
      }
   }

   /** Releases the RTI now; it lives on while an ambassador or an address scheme uses it. */
   public void release() {
      release.clean();
   }

   /** How many RTI ambassadors and embedded RTIs the native library holds, for tests. */
   public static int[] live() {
      NativeLoader.load();
      return new int[] {Native.liveAmbassadors(), Native.liveEmbedded()};
   }
}
