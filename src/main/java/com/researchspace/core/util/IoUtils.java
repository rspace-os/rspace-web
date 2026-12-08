package com.researchspace.core.util;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.Objects;
import java.util.Set;

public class IoUtils {

  private static final Set<PosixFilePermission> OWNER_ONLY =
      PosixFilePermissions.fromString("rwx------");

  private static Path secureTempDir;
  private static Object secureTempDirKey;
  private static UserPrincipal secureTempDirOwner;

  /**
   * Returns this JVM's private temp directory, creating it on first use or when the cached one can
   * no longer be trusted.
   *
   * <p>A directory is never adopted by name. The cached directory is reused only while it is still
   * the same real directory (not a symbolic link) this JVM created, with the same owner and, where
   * POSIX is supported, owner-only permissions. If an OS temp cleaner removed it, or anything else
   * now sits at its path, a fresh private directory is created instead.
   *
   * @return the path of the secure directory
   */
  public static synchronized Path createOrGetSecureTempDirectory() throws IOException {
    if (secureTempDir == null || !isCachedDirectoryTrusted()) {
      createSecureTempDirectory();
    }
    return secureTempDir;
  }

  private static boolean isCachedDirectoryTrusted() {
    try {
      if (isPosix()) {
        PosixFileAttributes attrs =
            Files.readAttributes(
                secureTempDir, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        return attrs.isDirectory()
            && Objects.equals(attrs.fileKey(), secureTempDirKey)
            && attrs.owner().equals(secureTempDirOwner)
            && attrs.permissions().equals(OWNER_ONLY);
      }
      BasicFileAttributes attrs =
          Files.readAttributes(secureTempDir, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
      return attrs.isDirectory()
          && Objects.equals(attrs.fileKey(), secureTempDirKey)
          && Files.getOwner(secureTempDir, LinkOption.NOFOLLOW_LINKS).equals(secureTempDirOwner);
    } catch (IOException | UnsupportedOperationException e) {
      // missing or unreadable: allocate a fresh directory
      return false;
    }
  }

  private static void createSecureTempDirectory() throws IOException {
    Path osTempDir = Path.of(System.getProperty("java.io.tmpdir"));
    String prefix = "rspaceTmp";
    Path tmpdir;
    if (isPosix()) {
      tmpdir =
          Files.createTempDirectory(
              osTempDir, prefix, PosixFilePermissions.asFileAttribute(OWNER_ONLY));
    } else {
      tmpdir = Files.createTempDirectory(osTempDir, prefix);
      File tmpDirAsFile = tmpdir.toFile();
      tmpDirAsFile.setReadable(true, true);
      tmpDirAsFile.setWritable(true, true);
      tmpDirAsFile.setExecutable(true, true);
    }
    tmpdir.toFile().deleteOnExit();
    BasicFileAttributes attrs =
        Files.readAttributes(tmpdir, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    secureTempDirKey = attrs.fileKey();
    secureTempDirOwner = Files.getOwner(tmpdir, LinkOption.NOFOLLOW_LINKS);
    secureTempDir = tmpdir;
  }

  private static boolean isPosix() {
    return FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
  }
}
