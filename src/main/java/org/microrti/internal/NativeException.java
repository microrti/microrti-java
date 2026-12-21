/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti.internal;

/**
 * The one exception the native library throws: the name of a standard exception and its details.
 *
 * <p>It also carries the exception of an {@code ExceptionData} response. The RTI ambassador turns it into
 * the class of {@code hla.rti1516_2025.exceptions} with that name, when the signature of the service
 * allows it, and into {@code RTIinternalError} otherwise. It never reaches a federate.
 */
public final class NativeException extends RuntimeException {
   private static final long serialVersionUID = 1L;

   private final String name;
   private final String details;

   /** Used by the native library: the name, a line feed, the details. */
   NativeException(String nameAndDetails) {
      this(nameOf(nameAndDetails), detailsOf(nameAndDetails));
   }

   /** An exception with the name of a standard exception. */
   public NativeException(String name, String details) {
      super(details.isEmpty() ? name : name + ": " + details, null, false, false);
      this.name = name;
      this.details = details;
   }

   private static String nameOf(String text) {
      int end = text.indexOf('\n');
      return end < 0 ? text : text.substring(0, end);
   }

   private static String detailsOf(String text) {
      int end = text.indexOf('\n');
      return end < 0 ? "" : text.substring(end + 1);
   }

   /** The name of the standard exception: {@code NotConnected} for example. */
   public String name() {
      return name;
   }

   /** The details given with the exception, possibly empty. */
   public String details() {
      return details;
   }
}
