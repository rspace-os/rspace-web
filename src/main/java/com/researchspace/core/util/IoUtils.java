package com.researchspace.core.util;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

public class IoUtils {

  private static Path secureTempDir;

  /**
   * Returns this JVM's private temp directory, creating it on first use or if it was removed.
   *
   * <p>A pre-existing directory with the same prefix is never adopted, since another local user
   * could have created it.
   *
   * @return the path of the secure directory
   */
  public static synchronized Path createOrGetSecureTempDirectory() throws IOException {
    if (secureTempDir == null || !Files.isDirectory(secureTempDir)) {
      secureTempDir = createSecureTempDirectory();
    }
    return secureTempDir;
  }

  private static Path createSecureTempDirectory() throws IOException {
    Path osTempDir = Path.of(System.getProperty("java.io.tmpdir"));
    String prefix = "rspaceTmp";
    Path tmpdir;
    if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
      tmpdir =
          Files.createTempDirectory(
              osTempDir,
              prefix,
              PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    } else {
      tmpdir = Files.createTempDirectory(osTempDir, prefix);
      File tmpDirAsFile = tmpdir.toFile();
      tmpDirAsFile.setReadable(true, true);
      tmpDirAsFile.setWritable(true, true);
      tmpDirAsFile.setExecutable(true, true);
    }
    tmpdir.toFile().deleteOnExit();
    return tmpdir;
  }
}
