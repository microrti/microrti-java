/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti.internal;

import hla.rti1516_2025.FederateAmbassador;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Lets one thread at a time into a federate ambassador instance, whatever the number of RTI ambassadors it
 * was given to (12.8). There is one gate per instance, told apart by identity.
 *
 * <p>The callbacks of one connection never overlap anyway, so a gate only makes a thread wait when several
 * connections share the instance. That wait never closes a circle inside the library: a thread at a gate
 * holds no gate, and one that is through never waits for a callback. The operations that wait for a callback
 * of another connection (Connect, Disconnect, Close, the two Evoke services, Disable Callbacks) leave the
 * gate while they last when a callback invokes them ({@link #stepOut}), as {@code Object.wait} leaves a
 * monitor. No other service waits for a callback. Two callbacks that wait for each other's connection are
 * another matter, with or without a shared instance: the native library sees that circle, and one of the
 * operations then returns without waiting.
 */
final class FederateGate {
   private static final Map<Key, FederateGate> GATES = new HashMap<>();

   private static final ReferenceQueue<FederateAmbassador> GONE = new ReferenceQueue<>();

   /** The gate the thread is through: that of the callback it is delivering. */
   private static final ThreadLocal<FederateGate> THROUGH = new ThreadLocal<>();

   private final ReentrantLock turn = new ReentrantLock(true);

   /** A federate ambassador by identity, without keeping it alive. */
   private static final class Key extends WeakReference<FederateAmbassador> {
      private final int hash;

      Key(FederateAmbassador federate) {
         super(federate, GONE);
         hash = System.identityHashCode(federate);
      }

      @Override
      public int hashCode() {
         return hash;
      }

      @Override
      public boolean equals(Object other) {
         if (this == other) {
            return true;
         }
         FederateAmbassador federate = get();
         return federate != null && other instanceof Key && ((Key) other).get() == federate;
      }
   }

   private FederateGate() {
   }

   /** The gate of this federate ambassador. */
   static FederateGate of(FederateAmbassador federate) {
      synchronized (GATES) {
         for (Object gone; (gone = GONE.poll()) != null; ) {
            GATES.remove(gone);
         }
         return GATES.computeIfAbsent(new Key(federate), key -> new FederateGate());
      }
   }

   /** Waits until no other thread is in the federate ambassador; {@link #exit} must follow. */
   void enter() {
      turn.lock();
      THROUGH.set(this);
   }

   void exit() {
      THROUGH.remove();
      turn.unlock();
   }

   /**
    * Leaves the gate the thread is through, if any, before an operation that may wait for a callback.
    *
    * @return what {@link #stepIn} must be given once the operation is over
    */
   static FederateGate stepOut() {
      FederateGate gate = THROUGH.get();
      if (gate != null) {
         gate.exit();
      }
      return gate;
   }

   static void stepIn(FederateGate gate) {
      if (gate != null) {
         gate.enter();
      }
   }
}
