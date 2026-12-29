package com.researchspace.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class IoUtilsTest {

  @BeforeEach
  void resetCachedDirectory() {
    ReflectionTestUtils.setField(IoUtils.class, "secureTempDir", null);
  }

  @AfterEach
  void restoreFileKeyReader() {
    IoUtils.fileKeyOf = BasicFileAttributes::fileKey;
  }

  @Test
  void doesNotReuseDirectoryWhenFileKeyIsUnavailable() throws IOException {
    // OpenJDK on Windows reports no file key, so identity cannot be proven
    IoUtils.fileKeyOf = attrs -> null;

    Path first = IoUtils.createOrGetSecureTempDirectory();
    Path second = IoUtils.createOrGetSecureTempDirectory();

    assertNotEquals(first, second);
    assertTrue(Files.isDirectory(second, LinkOption.NOFOLLOW_LINKS));
  }

  @Test
  void replacesCachedPathRecreatedWithSameOwnerAndPermissions() throws IOException {
    assumeTrue(isPosix());
    // a real replacement may reuse the inode number, so simulate a new directory's file key
    AtomicInteger generation = new AtomicInteger();
    IoUtils.fileKeyOf = attrs -> generation.get();
    Path first = IoUtils.createOrGetSecureTempDirectory();
    Files.delete(first);
    Files.createDirectory(
        first, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    generation.incrementAndGet();
    try {
      Path second = IoUtils.createOrGetSecureTempDirectory();

      assertNotEquals(first, second);
      assertPrivateDirectory(second);
    } finally {
      Files.delete(first);
    }
  }

  @Test
  void returnsSameDirectoryOnRepeatedCalls() throws IOException {
    // without a file key (OpenJDK on Windows) every call allocates a fresh directory
    assumeTrue(tempDirHasFileKey());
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
    assumeTrue(isPosix());
    Path dir = IoUtils.createOrGetSecureTempDirectory();
    assertPrivateDirectory(dir);
  }

  @Test
  void replacesCachedPathRecreatedWithWrongPermissions() throws IOException {
    assumeTrue(isPosix());
    Path first = IoUtils.createOrGetSecureTempDirectory();
    Files.delete(first);
    Files.createDirectory(first);
    Files.setPosixFilePermissions(first, PosixFilePermissions.fromString("rwxrwxrwx"));
    try {
      Path second = IoUtils.createOrGetSecureTempDirectory();

      assertNotEquals(first, second);
      assertPrivateDirectory(second);
    } finally {
      Files.delete(first);
    }
  }

  @Test
  void replacesCachedPathRecreatedAsSymlink() throws IOException {
    assumeTrue(isPosix());
    Path first = IoUtils.createOrGetSecureTempDirectory();
    Files.delete(first);
    Path target =
        Files.createTempDirectory(
            Path.of(System.getProperty("java.io.tmpdir")),
            "symlinkTarget",
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    Files.createSymbolicLink(first, target);
    try {
      Path second = IoUtils.createOrGetSecureTempDirectory();

      assertNotEquals(first, second);
      assertPrivateDirectory(second);
    } finally {
      Files.delete(first);
      Files.delete(target);
    }
  }

  private static boolean tempDirHasFileKey() throws IOException {
    Path tmp = Path.of(System.getProperty("java.io.tmpdir"));
    return Files.readAttributes(tmp, BasicFileAttributes.class).fileKey() != null;
  }

  private static boolean isPosix() {
    return FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
  }

  private static void assertPrivateDirectory(Path dir) throws IOException {
    assertTrue(Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS));
    assertFalse(Files.isSymbolicLink(dir));
    assertEquals(
        PosixFilePermissions.fromString("rwx------"),
        Files.getPosixFilePermissions(dir, LinkOption.NOFOLLOW_LINKS));
  }
}
