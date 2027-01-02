package com.researchspace.model.netfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

public class NfsFileSystemTest {

  @Test
  public void parsingClientOptions() {

    String testClientOptionsString = "SAMBA_DOMAIN=testDomain\nSAMBA_SHARE_NAME=testShare";

    NfsFileSystem fileSystem = new NfsFileSystem();
    fileSystem.setClientOptions(testClientOptionsString);
    assertEquals("testDomain", fileSystem.getClientOption(NfsFileSystemOption.SAMBA_DOMAIN));
    assertEquals("testShare", fileSystem.getClientOption(NfsFileSystemOption.SAMBA_SHARE_NAME));

    fileSystem.setClientOption(NfsFileSystemOption.SFTP_SERVER_PUBLIC_KEY, "test2");
    assertEquals("test2", fileSystem.getClientOption(NfsFileSystemOption.SFTP_SERVER_PUBLIC_KEY));

    assertEquals(
        "SAMBA_DOMAIN=testDomain\nSAMBA_SHARE_NAME=testShare\nSFTP_SERVER_PUBLIC_KEY=test2\n",
        fileSystem.getClientOptions());
  }

  @Test
  public void testFileSystemRequiresUserRootDirs() {

    String testClientOptionsString = "USER_DIRS_REQUIRED=true";
    NfsFileSystem fileSystem = new NfsFileSystem();
    fileSystem.setClientOptions(testClientOptionsString);
    assertEquals(true, fileSystem.fileSystemRequiresUserRootDirs());
    fileSystem = new NfsFileSystem();
    assertEquals(false, fileSystem.fileSystemRequiresUserRootDirs());
    testClientOptionsString = "USER_DIRS_REQUIRED=false";
    fileSystem.setClientOptions(testClientOptionsString);
    assertEquals(false, fileSystem.fileSystemRequiresUserRootDirs());
  }

  @Test
  public void conversionToFileSystemInfo() {

    String testClientDetailsString = "SAMBA_DOMAIN=testDomain\nSAMBA_SHARE_NAME=testShare";

    NfsFileSystem sambaFileSystem = new NfsFileSystem();
    sambaFileSystem.setClientType(NfsClientType.SAMBA);
    sambaFileSystem.setAuthType(NfsAuthenticationType.PASSWORD);
    sambaFileSystem.setClientOptions(testClientDetailsString);

    NfsFileSystemInfo sambaInfo = sambaFileSystem.toFileSystemInfo();
    assertEquals("SAMBA", sambaInfo.getClientType());
    assertThat(sambaInfo.getOptions()).isEmpty();

    sambaFileSystem.setClientType(NfsClientType.SMBJ);
    NfsFileSystemInfo smbjInfo = sambaFileSystem.toFileSystemInfo();
    assertEquals("SMBJ", smbjInfo.getClientType());
    assertThat(smbjInfo.getOptions()).hasSize(1);
    assertEquals(
        "testShare", smbjInfo.getOptions().get(NfsFileSystemOption.SAMBA_SHARE_NAME.toString()));
  }

  @ParameterizedTest
  @CsvSource({
    "IRODS, 'IRODS_HOME_DIR=/z/home/a\nIRODS_CONNECTOR=HTTP\n', true",
    // rows saved before the connector existed, and Jargon rows saved after it
    "IRODS, 'IRODS_ZONE=z\n"
        + "IRODS_HOME_DIR=/z/home/a\n"
        + "IRODS_PORT=1247\n"
        + "IRODS_CSNEG=\n"
        + "IRODS_AUTH=NATIVE\n"
        + "', false",
    "IRODS, 'IRODS_CONNECTOR=JARGON', false",
    // the option means nothing on another client type
    "SFTP, 'IRODS_CONNECTOR=HTTP', false"
  })
  void onlyAnIrodsFileSystemWithTheHttpConnectorUsesTheHttpApi(
      NfsClientType clientType, String clientOptions, boolean expected) {
    NfsFileSystem fileSystem = new NfsFileSystem();
    fileSystem.setClientType(clientType);
    fileSystem.setClientOptions(clientOptions);

    assertEquals(expected, fileSystem.usesIrodsHttpApi());
  }

  @ParameterizedTest
  @CsvSource({
    "aws::eu-west-2, '', true",
    // AWS always honours conditional writes, so its option is ignored
    "aws::eu-west-2, 'S3_CONDITIONAL_WRITES_ENABLED=false', true",
    "https://s3.example.org, '', true",
    "https://s3.example.org, 'S3_CONDITIONAL_WRITES_ENABLED=true', true",
    "https://s3.example.org, 'S3_CONDITIONAL_WRITES_ENABLED=false', false"
  })
  void conditionalWritesAreOnUnlessAGenericS3FileSystemTurnsThemOff(
      String url, String clientOptions, boolean expected) {
    NfsFileSystem fileSystem = new NfsFileSystem();
    fileSystem.setClientType(NfsClientType.S3);
    fileSystem.setUrl(url);
    fileSystem.setClientOptions(clientOptions);

    assertEquals(expected, fileSystem.s3ConditionalWritesEnabled());
  }
}
