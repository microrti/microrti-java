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

   // ---- RTI ambassadors ----

   /** A new RTI ambassador whose Connect opens its link by the RTI address. */
   static native long ambassadorNew();

   /** A new RTI ambassador whose Connect reaches one embedded RTI, whatever the RTI address. */
   static native long ambassadorNewEmbedded(long embedded);

   /** Releases an RTI ambassador; its connection ends as with {@link #close}. */
   static native void ambassadorFree(long ambassador);

   /**
    * Connect (4.2). {@code sink} receives the callbacks of the connection through its method
    * {@code String deliver(long connection, byte[] callbackRequest, String timeImplementation)}, the last
    * argument naming the logical time implementation the times of the callback are in (null before the first
    * Join of the connection); it is held weakly.
    *
    * @param configuration a serialized {@code RtiConfiguration}, or null
    * @param credentials a serialized {@code Credentials}, or null
    * @return a serialized {@code ConfigurationResult}
    */
   static native byte[] connect(long ambassador, Object sink, long connection, byte[] configuration,
      byte[] credentials);

   /** Disconnect (4.3). Takes and returns what {@link #close} does. */
   static native boolean disconnect(long ambassador, boolean turn);

   /**
    * Ends the connection without Disconnect, whatever the state of the federate. Never fails.
    *
    * @param turn whether the caller has the turn: {@link #takeTurn} refuses it in a circle
    * @return true once no callback of the connection is in progress; false when it could not wait for the one
    *         in progress, which is the caller's own or waits for the caller's, directly or through others. The
    *         connection is ended all the same, and no other callback will come.
    */
   static native boolean close(long ambassador, boolean turn);

   /** Whether the calling thread is delivering a callback of some RTI ambassador, whichever. */
   static native boolean delivering();

   /**
    * Waits until nobody else is inside Connect, Disconnect or {@link #close} of this ambassador, outside its
    * callbacks. {@link #leaveTurn} must follow, on any thread.
    *
    * @return false, without the turn, when who has it waits for a callback that waits for the calling thread,
    *         directly or through others
    */
   static native boolean takeTurn(long ambassador);

   /** The end of {@link #takeTurn}. */
   static native void leaveTurn(long ambassador);

   /**
    * Whether there is a connection for Connect to refuse. Unlike {@link #state}, to ask takes no note of a loss:
    * a Connect that succeeds after that would do away with its Connection Lost.
    */
   static native boolean hasConnection(long ambassador);

   /**
    * Closes every connection of the process to an RTI on the network, all at the same time, for the end of the
    * virtual machine. Waits for no callback, and no longer than {@code limit} seconds. No connection can be
    * made any more.
    */
   static native void endConnections(double limit);

   /**
    * Join Federation Execution (4.11), whatever the logical time implementation of the federation execution:
    * the caller finds a factory for it, or resigns.
    *
    * @param federateName the federate name, or null
    * @param modules a serialized {@code FomModuleSet}, or null
    * @return a serialized {@code JoinResult}
    */
   static native byte[] join(long ambassador, String federateName, String federateType, String federationName,
      byte[] modules);

   /** Resign Federation Execution (4.12); the action is its number in {@code datatypes.proto}. */
   static native void resign(long ambassador, int action);

   /** Evoke Callback (10.57): delivers at most one callback, on the calling thread. */
   static native boolean evokeCallback(long ambassador, double minimum);

   /** Evoke Multiple Callbacks (10.58): delivers callbacks on the calling thread. */
   static native boolean evokeMultipleCallbacks(long ambassador, double minimum, double maximum);

   /**
    * Delivers the callbacks of one connection on the calling thread, the only one that does, for {@code slice}
    * seconds.
    *
    * @return false, without a callback, once the connection is over: the thread has nothing left to do
    */
   static native boolean serve(long ambassador, long connection, double slice);

   /** Enable Callbacks (10.59). */
   static native void enableCallbacks(long ambassador);

   /** Disable Callbacks (10.60). */
   static native void disableCallbacks(long ambassador);

   /** 0 when not connected, 1 when connected, 2 when joined to a federation execution. */
   static native int state(long ambassador);

   /** True when the calling thread is delivering a callback of this ambassador. */
   static native boolean withinCallback(long ambassador);

   /**
    * Exchanges one service with the RTI.
    *
    * @param request a serialized {@code CallRequest}
    * @return a serialized {@code CallResponse}, which may be the {@code ExceptionData} alternative
    */
   static native byte[] call(long ambassador, byte[] request);

   // ---- Embedded RTIs ----

   /**
    * A new RTI inside the process.
    *
    * @param password the password federates must present at Connect, or null for none
    * @param tickPeriod period of the wall-clock work of the RTI in seconds; 0 for the default
    */
   static native long embeddedNew(String password, double tickPeriod);

   /** The RTI every federate of the process reaches with the RTI address {@code embedded:}. */
   static native long embeddedShared();

   /** Releases an embedded RTI; it lives on while an ambassador or an address scheme uses it. */
   static native void embeddedFree(long embedded);

   /** Registers an embedded RTI for an address scheme, process-wide. */
   static native void embeddedRegister(long embedded, String scheme);

   /** Removes the registration of an embedded RTI for an address scheme; false when it does not lead to it. */
   static native boolean embeddedUnregister(long embedded, String scheme);

   /** Sets which FOM modules named by URL the RTI reads: 0 all, 1 none, 2 the files of a directory. */
   static native void embeddedSetFomUrlPolicy(long embedded, int kind, String directory);

   /** {@code unrestricted}, {@code refused}, or {@code directory}, a line feed and the directory. */
   static native String embeddedFomUrlPolicy(long embedded);

   /** Sets the time limit, in seconds, of the modules named by URL of one service invocation. */
   static native void embeddedSetFomUrlTimeout(long embedded, double timeout);

   /** The time limit, in seconds, of the modules named by URL of one service invocation. */
   static native double embeddedFomUrlTimeout(long embedded);

   // ---- For the tests: an RTI ambassador on a scripted link ----

   /**
    * A new RTI ambassador whose Connect uses a scripted link: it answers every call with an empty success
    * response and records the requests. For the tests of this library; it serves one connection.
    */
   static native long mockNew();

   /** Gives the ambassador another scripted link, for its next connection. */
   static native void mockRenew(long ambassador);

   /** Scripts a serialized {@code CallResponse} as the response to the next call. */
   static native void mockPushReply(long ambassador, byte[] response);

   /** Scripts an exception as the response to the next call. */
   static native void mockPushException(long ambassador, String name, String details);

   /** The next request without a scripted answer gets none until the connection is closed or lost. */
   static native void mockPushNoReply(long ambassador);

   /** Queues a serialized {@code CallbackRequest} as if the RTI had sent it. */
   static native void mockPushCallback(long ambassador, byte[] request);

   /** Simulates a fault of the connection. */
   static native void mockLoseConnection(long ambassador, String fault);

   /** The names of the request messages received since the last time, one per line. */
   static native String mockTakeRequests(long ambassador);

   /** The callback responses received so far: each a {@code CallbackResponse} after its length on 4 bytes. */
   static native byte[] mockCallbackResponses(long ambassador);

   // ---- For the tests of release and of waits ----

   /** How many RTI ambassadors the library holds. */
   static native int liveAmbassadors();

   /** How many embedded RTIs the library holds. */
   static native int liveEmbedded();

   /**
    * How many waits there are, for a callback or for a turn, of threads that are inside a callback or have a
    * turn themselves.
    */
   static native int waits();
}
