/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti;

import java.io.IOException;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Objects;
import org.microrti.internal.EmbeddedCore;

/**
 * An RTI inside this process, shared by any number of RTI ambassadors: for tests, demonstrations and
 * simulation campaigns that need no server. Not part of the standard API.
 *
 * <p>No network is involved: a service invocation is a function call. The federates of one process share
 * federation executions through the RTI exactly as they would through a server.
 *
 * <pre>{@code
 * EmbeddedRti rti = new EmbeddedRti();
 * RTIambassador ambassador = rti.ambassador();
 * ambassador.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED);
 * }</pre>
 *
 * <p>A federate written against the standard API alone reaches an embedded RTI by RTI address: the
 * address {@code embedded:} names {@link #shared()}, the RTI every federate of the process finds without
 * creating it, and {@link #register} gives any other RTI a scheme of its own.
 *
 * <pre>{@code
 * RTIambassador ambassador = RtiFactoryFactory.getRtiFactory("MicroRTI").getRtiAmbassador();
 * RtiConfiguration configuration = RtiConfiguration.createConfiguration().withRtiAddress("embedded:");
 * ambassador.connect(federateAmbassador, CallbackModel.HLA_EVOKED, configuration);
 * }</pre>
 *
 * <p>The RTI ends when this object is closed or no longer reachable, and no ambassador and no address
 * scheme uses it any more.
 */
public final class EmbeddedRti implements AutoCloseable {
   /** The address scheme of {@link #shared()}: the RTI address {@code embedded:}. */
   public static final String SHARED_SCHEME = "embedded";

   private final EmbeddedCore core;

   private EmbeddedRti(EmbeddedCore core) {
      this.core = core;
   }

   /** A new RTI without a password, with the default period of its wall-clock work. */
   public EmbeddedRti() {
      this(EmbeddedCore.create(null, 0.0));
   }

   /** The settings of a new RTI. */
   public static final class Builder {
      private String password;
      private Duration tickPeriod;

      private Builder() {
      }

      /**
       * Makes the RTI require the credentials {@code HLAplainTextPassword} with this password at Connect
       * (12.6 of IEEE Std 1516.1-2025).
       */
      public Builder password(String password) {
         this.password = Objects.requireNonNull(password, "password");
         return this;
      }

      /** Sets the period of the wall-clock driven work of the RTI; at least a millisecond. */
      public Builder tickPeriod(Duration tickPeriod) {
         if (Objects.requireNonNull(tickPeriod, "tickPeriod").isNegative() || tickPeriod.isZero()) {
            throw new IllegalArgumentException("the tick period must be positive");
         }
         this.tickPeriod = tickPeriod;
         return this;
      }

      /** The new RTI. */
      public EmbeddedRti build() {
         return new EmbeddedRti(EmbeddedCore.create(password, tickPeriod == null ? 0.0 : seconds(tickPeriod)));
      }
   }

   /** Starts the settings of a new RTI. */
   public static Builder builder() {
      return new Builder();
   }

   /**
    * The RTI of the RTI address {@code embedded:}, created the first time it is asked for, here or by a
    * Connect with that address. It has no password and lives as long as the process. While the federate has
    * registered another RTI for the scheme {@code embedded}, the address leads to that one.
    */
   public static EmbeddedRti shared() {
      return new EmbeddedRti(EmbeddedCore.shared());
   }

   /** A new RTI ambassador whose Connect reaches this RTI, whatever RTI address it is given. */
   public MicroRtiAmbassador ambassador() {
      return core.ambassador();
   }

   /**
    * Registers this RTI for an address scheme, process-wide: afterwards an RTI ambassador of the factory
    * reaches it with an RTI address such as {@code lab:} when {@code scheme} is {@code lab}. The
    * registration keeps the RTI alive until {@link #unregister} removes it, and replaces whatever the scheme
    * reached before.
    *
    * @throws IllegalArgumentException the text has not the form of a scheme (a letter, then letters, digits,
    *         {@code +}, {@code -} or {@code .})
    */
   public void register(String scheme) {
      if (!Objects.requireNonNull(scheme, "scheme").matches("[A-Za-z][A-Za-z0-9+.-]*")) {
         throw new IllegalArgumentException("not an address scheme: " + scheme);
      }
      core.register(scheme);
   }

   /**
    * Removes the registration of this RTI for an address scheme (in any case): afterwards the scheme no
    * longer reaches it and no longer keeps it alive. A scheme registered since for another RTI stays as it
    * is. The ambassadors connected through the scheme keep their connection.
    *
    * @return whether the scheme led to this RTI
    */
   public boolean unregister(String scheme) {
      return core.unregister(Objects.requireNonNull(scheme, "scheme"));
   }

   /**
    * Sets which FOM modules and MIMs that federates name by URL the RTI reads. Applies to the service
    * invocations that begin afterwards.
    */
   public void setFomUrlPolicy(FomUrlPolicy policy) {
      Objects.requireNonNull(policy, "policy");
      core.setFomUrlPolicy(policy.isUnrestricted() ? 0 : policy.isRefused() ? 1 : 2,
         policy.directoryPath() == null ? "" : policy.directoryPath().toString());
   }

   /** Which FOM modules and MIMs that federates name by URL the RTI reads. */
   public FomUrlPolicy fomUrlPolicy() {
      String policy = core.fomUrlPolicy();
      if (policy.equals("unrestricted")) {
         return FomUrlPolicy.unrestricted();
      }
      if (policy.equals("refused")) {
         return FomUrlPolicy.refused();
      }
      try {
         return FomUrlPolicy.directory(Paths.get(policy.substring(policy.indexOf('\n') + 1)));
      } catch (IOException | RuntimeException e) {
         throw new IllegalStateException("the directory of the FOM modules is gone: " + e.getMessage(), e);
      }
   }

   /**
    * Sets the time limit for the modules named by URL of one service invocation, all of them together.
    * A limit under a millisecond is taken as one millisecond, one over an hour as an hour.
    */
   public void setFomUrlTimeout(Duration timeout) {
      if (Objects.requireNonNull(timeout, "timeout").isNegative()) {
         throw new IllegalArgumentException("the time limit is negative");
      }
      core.setFomUrlTimeout(seconds(timeout));
   }

   /** The time limit for the modules named by URL of one service invocation. */
   public Duration fomUrlTimeout() {
      return Duration.ofNanos(Math.round(core.fomUrlTimeout() * 1e9));
   }

   /**
    * Lets go of the RTI. It ends once no ambassador and no address scheme uses it ({@link #unregister}
    * removes a scheme); the ambassadors made from it stay usable until then. {@link #shared()} is not
    * affected.
    */
   @Override
   public void close() {
      core.release();
   }

   private static double seconds(Duration duration) {
      return duration.getSeconds() + duration.getNano() / 1e9;
   }
}
