package com.researchspace.service.aws.impl;

import java.io.File;
import java.util.Collections;
import java.util.Map;
import java.util.function.Function;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import software.amazon.awssdk.http.SdkHttpResponse;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

@Slf4j
public class S3PutUploader extends AbstractS3Uploader implements Function<File, SdkHttpResponse> {

  @Getter private final Map<String, String> objectMetadata;

  S3PutUploader(S3Client s3Client, String s3BucketName, String s3ArchivePath) {
    this(s3Client, s3BucketName, s3ArchivePath, Collections.emptyMap(), false);
  }

  S3PutUploader(
      S3Client s3Client,
      String s3BucketName,
      String s3ArchivePath,
      Map<String, String> objectMetadata,
      boolean newOnly) {
    super(s3Client, s3BucketName, s3ArchivePath, newOnly);
    this.objectMetadata = ObjectUtils.defaultIfNull(objectMetadata, Collections.emptyMap());
  }

  @Override
  public SdkHttpResponse apply(File file) {
    try {
      PutObjectRequest.Builder putObjectRequestBuilder =
          PutObjectRequest.builder().bucket(s3BucketName).key(buildKeyFromFilePath(file));
      if (!objectMetadata.isEmpty()) {
        putObjectRequestBuilder.metadata(objectMetadata);
      }
      if (newOnly) {
        putObjectRequestBuilder.ifNoneMatch("*");
      }
      // integrity is checked by S3 against the CRC32 checksum the SDK sends; comparing the ETag
      // with the file's MD5 afterwards fails on SSE-KMS buckets, where the ETag is not the MD5
      return s3Client
          .putObject(putObjectRequestBuilder.build(), file.getAbsoluteFile().toPath())
          .sdkHttpResponse();
    } catch (RuntimeException e) {
      if (!refusedAsTaken(e)) {
        log.error("Failed to export file to S3: {}", file.getName(), e);
      }
      throw e;
    }
  }
}
