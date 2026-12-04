package com.researchspace.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class IoUtilsTest {

  @BeforeEach
  void resetCachedDirectory() {
    ReflectionTestUtils.setField(IoUtils.class, "secureTempDir", null);
  }

  @Test
  void returnsSameDirectoryOnRepeatedCalls() throws IOException {
    Path first = IoUtils.createOrGetSecureTempDirectory();
    Path second = IoUtils.createOrGetSecureTempDirectory();
    assertEquals(first, second);
  }

  @Test
  void recreatesDirectoryIfRemoved() throws IOException {
    // an OS temp cleaner can remove the directory on a long-running server
    Path first = IoUtils.createOrGetSecureTempDirectory();
    Files.delete(first);

    Path second = IoUtils.createOrGetSecureTempDirectory();

    assertTrue(Files.isDirectory(second));
  }

  @Test
  void doesNotReuseForeignPrefixedDirectory() throws IOException {
    // another local user could pre-create a directory with the same prefix
    Path tmp = Path.of(System.getProperty("java.io.tmpdir"));
    Path foreign = Files.createTempDirectory(tmp, "rspaceTmp");
    try {
      assertNotEquals(foreign, IoUtils.createOrGetSecureTempDirectory());
    } finally {
      Files.delete(foreign);
    }
  }

  @Test
  void directoryIsOwnerOnly() throws IOException {
    assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
    Path dir = IoUtils.createOrGetSecureTempDirectory();
    assertEquals(
        PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(dir));
  }
}
