/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Which FOM modules and MIMs named by URL an {@link EmbeddedRti} reads.
 *
 * <ul>
 * <li>{@link #unrestricted()}, the default: every {@code file:} URL that names an absolute path the process
 * can read, and every {@code http:} and {@code https:} URL. A federate of the RTI then has it read any file
 * the process may read and any address its host may reach.</li>
 * <li>{@link #refused()}: none; every URL is refused with {@code CouldNotOpenFOM} ({@code CouldNotOpenMIM}
 * for a MIM).</li>
 * <li>{@link #directory(Path)}: only the regular files inside one directory, named by {@code file:} URLs; a
 * relative {@code file:} URL is relative to the directory, and {@code http:} and {@code https:} URLs are
 * refused. Nothing outside the directory is read, also through {@code ..} or a symbolic link.</li>
 * </ul>
 *
 * <p>The policy concerns the modules a federate names by a URL the RTI reads. The RTI ambassador of this
 * library reads the files of its own machine itself and sends their content: a path or a {@code file:}
 * designator given to Create or Join Federation Execution through it is not concerned.
 */
public final class FomUrlPolicy {
   private static final FomUrlPolicy UNRESTRICTED = new FomUrlPolicy(0, null);
   private static final FomUrlPolicy REFUSED = new FomUrlPolicy(1, null);

   private final int kind;
   private final Path directory;

   private FomUrlPolicy(int kind, Path directory) {
      this.kind = kind;
      this.directory = directory;
   }

   /** Every {@code file:}, {@code http:} and {@code https:} URL is read: the default. */
   public static FomUrlPolicy unrestricted() {
      return UNRESTRICTED;
   }

   /** No URL is read. */
   public static FomUrlPolicy refused() {
      return REFUSED;
   }

   /**
    * Only the regular files inside {@code directory}, named by {@code file:} URLs, are read.
    *
    * @param directory resolved now, every symbolic link followed, a relative one against the working
    *        directory
    * @throws IOException the directory does not exist, cannot be resolved or is not a directory
    */
   public static FomUrlPolicy directory(Path directory) throws IOException {
      Path resolved = Objects.requireNonNull(directory, "directory").toRealPath();
      if (!Files.isDirectory(resolved)) {
         throw new NotDirectoryException(resolved.toString());
      }
      return new FomUrlPolicy(2, resolved);
   }

   /** True for {@link #unrestricted()}. */
   public boolean isUnrestricted() {
      return kind == 0;
   }

   /** True for {@link #refused()}. */
   public boolean isRefused() {
      return kind == 1;
   }

   /** The directory of {@link #directory(Path)}, resolved; null for the other policies. */
   public Path directoryPath() {
      return directory;
   }

   @Override
   public boolean equals(Object other) {
      return other instanceof FomUrlPolicy && ((FomUrlPolicy) other).kind == kind
         && Objects.equals(((FomUrlPolicy) other).directory, directory);
   }

   @Override
   public int hashCode() {
      return 31 * kind + Objects.hashCode(directory);
   }

   /** {@code unrestricted}, {@code refused} or {@code directory <path>}. */
   @Override
   public String toString() {
      return kind == 0 ? "unrestricted" : kind == 1 ? "refused" : "directory " + directory;
   }
}
