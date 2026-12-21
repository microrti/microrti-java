/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti;

import hla.rti1516_2025.RTIambassador;

/**
 * The RTI ambassador of MicroRTI for Java: the standard interface, and what this library adds to it.
 *
 * <p>Every RTI ambassador of this library is one: the ambassador {@code RtiFactory.getRtiAmbassador()}
 * returns can be cast to this interface. A federate that uses only the standard interface needs none of
 * it.
 *
 * <p>An ambassador that is no longer reachable is closed as by {@link #close}, except while it is connected
 * in the callback model HLA_IMMEDIATE, where its callback thread keeps it. Keep a reference to the
 * ambassador for as long as the federate must stay joined.
 */
public interface MicroRtiAmbassador extends RTIambassador, AutoCloseable {
   /**
    * Ends the connection without the Disconnect service, whatever the state of the federate. Not a service
    * of the standard.
    *
    * <p>The RTI sees the connection end as it would see it lost: a federate still joined is resigned by the
    * RTI with its Automatic Resign Directive (4.1.6 and 4.12 of IEEE Std 1516.1-2025). The federate
    * ambassador does not receive Connection Lost. The method never fails and does nothing when the
    * ambassador is not connected. Unlike Disconnect it may be invoked from within a callback: no other
    * callback is delivered then. The ambassador may connect again afterwards.
    */
   @Override
   void close();

   /**
    * True while the ambassador is connected to an RTI. Also notices a fault of the connection, which the
    * federate ambassador is then told with Connection Lost. Not a service of the standard.
    */
   boolean isConnected();
}
