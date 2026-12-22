package com.researchspace.service.aws.impl;

import com.researchspace.service.aws.S3Utilities;
import java.io.File;
import org.apache.commons.lang3.StringUtils;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;

abstract class AbstractS3Uploader {
  S3Client s3Client;
  String s3BucketName;
  String s3ArchivePath;

  /** ask S3 to refuse the upload if an object already has the key */
  final boolean newOnly;

  AbstractS3Uploader(
      S3Client s3Client, String s3BucketName, String s3ArchivePath, boolean newOnly) {
    this.s3Client = s3Client;
    this.s3BucketName = s3BucketName;
    this.s3ArchivePath = s3ArchivePath;
    this.newOnly = newOnly;
  }

  /** S3 refused a new-only upload because the key is taken, which callers expect and handle. */
  boolean refusedAsTaken(Exception e) {
    return newOnly && e instanceof S3Exception s3e && S3Utilities.isConditionalWriteRefused(s3e);
  }

  String buildKeyFromFilePath(File file) {
    return StringUtils.isBlank(s3ArchivePath)
        ? file.getName()
        : s3ArchivePath + "/" + file.getName();
  }
}
