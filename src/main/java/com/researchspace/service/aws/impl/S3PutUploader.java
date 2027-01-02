package com.researchspace.service.aws.impl;

import com.researchspace.service.archive.export.ExportFailureException;
import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.Map;
import java.util.function.Function;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import software.amazon.awssdk.http.SdkHttpResponse;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.utils.Md5Utils;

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
      // verified by the store itself; the ETag is not the MD5 on SSE-KMS buckets
      putObjectRequestBuilder.contentMD5(Md5Utils.md5AsBase64(file));
      return s3Client
          .putObject(putObjectRequestBuilder.build(), file.getAbsoluteFile().toPath())
          .sdkHttpResponse();
    } catch (IOException e) {
      log.error("Encountered IO Error for file {} during export to S3", file.getName(), e);
      throw new ExportFailureException("IO Error for file " + file.getName(), e);
    } catch (RuntimeException e) {
      if (!refusedAsTaken(e)) {
        log.error("Failed to export file to S3: {}", file.getName(), e);
      }
      throw e;
    }
  }
}
