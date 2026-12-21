/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti.internal;

import hla.rti1516_2025.RtiFactory;
import hla.rti1516_2025.encoding.EncoderFactory;
import hla.rti1516_2025.exceptions.RTIinternalError;
import org.microrti.MicroRtiAmbassador;

/**
 * The {@code RtiFactory} of MicroRTI for Java, found by {@code RtiFactoryFactory} through the service
 * loader (12.11.2.1 of IEEE Std 1516.1-2025). Its name is {@code MicroRTI}.
 */
public final class MicroRtiFactory implements RtiFactory {
   /** The name {@link #rtiName()} returns. */
   public static final String NAME = "MicroRTI";

   private static final String ENCODERS = "org.microrti.internal.encoding.Encoders";

   /** Used by the service loader. */
   public MicroRtiFactory() {
   }

   /**
    * A new RTI ambassador. Its Connect reaches the RTI named by the RTI address of the configuration:
    * {@code tcp://host:port}, {@code tls://}, {@code ws://host:port/path}, {@code wss://}, a bare
    * {@code host[:port]}, or {@code embedded:} for the RTI inside this process.
    */
   @Override
   public MicroRtiAmbassador getRtiAmbassador() throws RTIinternalError {
      try {
         NativeLoader.load();
         return new RtiAmbassadorImpl(Native.ambassadorNew());
      } catch (NativeException | LinkageError e) {
         throw new RTIinternalError("cannot create an RTI ambassador: " + e.getMessage(), e);
      }
   }

   /** An RTI ambassador whose Connect reaches one embedded RTI, whatever the RTI address. */
   static MicroRtiAmbassador embeddedAmbassador(long embedded) {
      return new RtiAmbassadorImpl(Native.ambassadorNewEmbedded(embedded));
   }

   @Override
   public EncoderFactory getEncoderFactory() throws RTIinternalError {
      try {
         Class<?> encoders = Class.forName(ENCODERS, true, MicroRtiFactory.class.getClassLoader());
         return (EncoderFactory) encoders.getDeclaredConstructor().newInstance();
      } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
         throw new RTIinternalError("this build of MicroRTI for Java has no encoder factory (" + ENCODERS + "): " + e,
            e);
      }
   }

   @Override
   public String rtiName() {
      return NAME;
   }

   /** The version of the library. */
   @Override
   public String rtiVersion() {
      try {
         // Loaded here and not by Native, so that a failure is not hidden behind a class not initialized.
         NativeLoader.load();
      } catch (LinkageError e) {
         // No native library for this platform: the factory still answers, getRtiAmbassador tells why.
         return "unknown";
      }
      return Native.version();
   }
}
