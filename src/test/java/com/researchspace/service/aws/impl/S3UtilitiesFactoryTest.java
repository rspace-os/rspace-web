package com.researchspace.service.aws.impl;

import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;

import com.researchspace.model.netfiles.NfsClientType;
import com.researchspace.model.netfiles.NfsFileSystem;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedConstruction;

class S3UtilitiesFactoryTest {

  @ParameterizedTest
  @CsvSource({"'', true", "'S3_CONDITIONAL_WRITES_ENABLED=false', false"})
  void nfsConnectorUtilitiesFollowTheFileSystemsConditionalWritesSetting(
      String clientOptions, boolean expected) {
    NfsFileSystem fileSystem = new NfsFileSystem();
    fileSystem.setClientType(NfsClientType.S3);
    fileSystem.setUrl("https://s3.example.org");
    fileSystem.setClientOptions("S3_REGION=eu-west-2\nS3_BUCKET_NAME=bucket\n" + clientOptions);

    // mocking the construction also skips connecting to the bucket
    try (MockedConstruction<S3UtilitiesImpl> created = mockConstruction(S3UtilitiesImpl.class)) {
      new S3UtilitiesFactory().createS3UtilitiesForNfsConnector(fileSystem);

      verify(created.constructed().get(0)).setConditionalWritesEnabled(expected);
    }
  }
}
