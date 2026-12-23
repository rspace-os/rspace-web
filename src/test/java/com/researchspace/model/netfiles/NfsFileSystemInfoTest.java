package com.researchspace.model.netfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

public class NfsFileSystemInfoTest {

  @Test
  public void testCopyConstructorUserRequiresRootDirs() {

    String testClientOptionsString = "USER_DIRS_REQUIRED=true";
    NfsFileSystem fileSystem = new NfsFileSystem();
    fileSystem.setClientOptions(testClientOptionsString);
    fileSystem.setClientType(NfsClientType.SFTP);
    fileSystem.setId(1L);
    fileSystem.setUrl("url");
    fileSystem.setName("name");
    fileSystem.setAuthType(NfsAuthenticationType.PASSWORD);
    NfsFileSystemInfo testee = new NfsFileSystemInfo(fileSystem);
    assertEquals("true", testee.getOptions().get("USER_DIRS_REQUIRED"));
    assertEquals("SFTP", testee.getClientType());
    assertEquals("PASSWORD", testee.getAuthType());
    assertTrue(1L == testee.getId());
    assertEquals("url", testee.getUrl());
    assertEquals("name", testee.getName());
  }

  @Test
  public void testCopyConstructorS3IncludesBucketName() {
    String testClientOptionsString = "S3_BUCKET_NAME=my-test-bucket";
    NfsFileSystem fileSystem = new NfsFileSystem();
    fileSystem.setClientOptions(testClientOptionsString);
    fileSystem.setClientType(NfsClientType.S3);
    fileSystem.setAuthType(NfsAuthenticationType.PASSWORD);
    NfsFileSystemInfo testee = new NfsFileSystemInfo(fileSystem);
    assertEquals("my-test-bucket", testee.getOptions().get("S3_BUCKET_NAME"));
    assertEquals("S3", testee.getClientType());
  }

  @ParameterizedTest
  @CsvSource({
    "S3, true, false, true",
    "S3, false, false, false",
    "S3, , false, false",
    "S3, true, true, false",
    "SFTP, true, false, false"
  })
  public void directUploadEnabledOnlyForAnEnabledS3FileSystemWithTheOptionTrue(
      NfsClientType type, String option, boolean disabled, boolean expected) {
    NfsFileSystem fileSystem = new NfsFileSystem();
    fileSystem.setClientOptions(option == null ? "" : "S3_DIRECT_UPLOAD_ENABLED=" + option);
    fileSystem.setClientType(type);
    fileSystem.setAuthType(NfsAuthenticationType.NONE);
    fileSystem.setDisabled(disabled);
    NfsFileSystemInfo testee = new NfsFileSystemInfo(fileSystem);
    assertEquals(expected, testee.isDirectUploadEnabled());
    assertFalse(testee.getOptions().containsKey("S3_DIRECT_UPLOAD_ENABLED"));
  }

  @Test
  public void testCopyConstructorUserDoesNotRequiresRootDirs() {

    NfsFileSystem fileSystem = new NfsFileSystem();
    fileSystem.setClientType(NfsClientType.SFTP);
    fileSystem.setAuthType(NfsAuthenticationType.PASSWORD);
    NfsFileSystemInfo testee = new NfsFileSystemInfo(fileSystem);
    assertEquals(null, testee.getOptions().get("USER_DIRS_REQUIRED"));
    String testClientOptionsString = "USER_DIRS_REQUIRED=false";
    fileSystem.setClientOptions(testClientOptionsString);
    testee = new NfsFileSystemInfo(fileSystem);
    assertEquals(null, testee.getOptions().get("USER_DIRS_REQUIRED"));
  }
}
