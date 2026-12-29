package com.researchspace.core.util;

import static jakarta.xml.bind.DatatypeConverter.printBase64Binary;

import com.google.common.io.BaseEncoding;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import org.apache.shiro.crypto.RandomNumberGenerator;
import org.apache.shiro.crypto.SecureRandomNumberGenerator;
import org.apache.shiro.crypto.hash.Sha256Hash;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

public class CryptoUtils {
  private static RandomNumberGenerator randNumGen = new SecureRandomNumberGenerator();
  private static BCryptPasswordEncoder bCryptEncoder = new BCryptPasswordEncoder();
  private static final int KEY_LENGTH = 192;

  /** ASCII decimal form of each signed byte value, indexed by {@code b + 128}. */
  private static final byte[][] SIGNED_BYTE_DECIMALS = new byte[256][];

  private static final int DIGEST_BUFFER_SIZE = 8192;

  static {
    for (int b = Byte.MIN_VALUE; b <= Byte.MAX_VALUE; b++) {
      SIGNED_BYTE_DECIMALS[b - Byte.MIN_VALUE] =
          Integer.toString(b).getBytes(StandardCharsets.US_ASCII);
    }
  }

  /**
   * Hash data with SHA-256 and return the hash in hex
   *
   * @param plainText data to hash, equivalent to running `sha256sum` with -t meaning text mode
   * @return 64 character long hash
   */
  public static String hashWithSha256inHex(String plainText) {
    return new Sha256Hash(plainText).toHex();
  }

  /**
   * Hash the text {@code Arrays.toString(bytes)} with SHA-256 without building that string.
   *
   * <p>Must stay equal to {@code hashWithSha256inHex(Arrays.toString(bytes))}: stored Inventory
   * thumbnail {@code contentsHash} values were computed that way, and images are deduplicated by
   * them.
   *
   * @param bytes data to hash, not null
   * @return 64 character long lower-case hex hash
   */
  public static String sha256HexOfArraysToString(byte[] bytes) {
    Objects.requireNonNull(bytes, "bytes");
    MessageDigest digest;
    try {
      digest = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is not available", e);
    }
    byte[] buffer = new byte[DIGEST_BUFFER_SIZE];
    int length = 0;
    buffer[length++] = '[';
    for (int i = 0; i < bytes.length; i++) {
      // longest entry: ", -128" (6 bytes), plus room for the closing bracket
      if (length > DIGEST_BUFFER_SIZE - 7) {
        digest.update(buffer, 0, length);
        length = 0;
      }
      if (i > 0) {
        buffer[length++] = ',';
        buffer[length++] = ' ';
      }
      byte[] decimal = SIGNED_BYTE_DECIMALS[bytes[i] - Byte.MIN_VALUE];
      System.arraycopy(decimal, 0, buffer, length, decimal.length);
      length += decimal.length;
    }
    buffer[length++] = ']';
    digest.update(buffer, 0, length);
    return HexFormat.of().formatHex(digest.digest());
  }

  /**
   * @param numberOfBits ideally divisible by 8
   * @return array of random bytes containing AT LEAST numberOfBits bits
   */
  public static byte[] generateRandomKey(int numberOfBits) {
    return randNumGen.nextBytes((numberOfBits + 7) / 8).getBytes();
  }

  /**
   * Converts binary data to base64 and removes trailing = signs which serve as padding in base64 to
   * make the string length divisible by 4.
   *
   * @param data binary data to be encoded
   * @return the data encoded as base64 with minimal amount of characters
   */
  public static String toCompactBase64(byte[] data) {
    String base64 = printBase64Binary(data);
    return base64.split("=")[0];
  }

  /**
   * Converts binary data to base32 and removes trailing = signs which serve as padding in base32 *
   * to make the string length divisible by 4.
   *
   * @param data binary data to be encoded
   * @return the data encoded as base32 with minimal amount of characters
   */
  public static String toCompactBase32(byte[] data) {
    String base32 = BaseEncoding.base32().encode(data);
    return base32.split("=")[0];
  }

  /**
   * Generates base64 representation of a cryptographically secure <code>KEY_LENGTH</code> bit
   * string.
   */
  private static String base64ofSecureRandomKey() {
    return toCompactBase64(generateRandomKey(KEY_LENGTH));
  }

  public static String generateUnhashedToken() {
    return base64ofSecureRandomKey();
  }

  public static String generateUnhashedClientSecret() {
    return base64ofSecureRandomKey();
  }

  public static String generateHashedClientSecret() {
    return hashClientSecret(generateUnhashedClientSecret());
  }

  public static String hashClientSecret(String unhashedClientSecret) {
    return hashWithSha256inHex(unhashedClientSecret);
  }

  public static String hashToken(String unhashedToken) {
    return hashWithSha256inHex(unhashedToken);
  }

  public static String encodeBCrypt(String clearSecret) {
    return bCryptEncoder.encode(clearSecret);
  }

  public static boolean matchBCrypt(String clearSecret, String encodedSecret) {
    return bCryptEncoder.matches(clearSecret, encodedSecret);
  }

  public static String generateClientId() {
    // base32 because base64 can have forward slashes, clientId is used as a path variable
    return toCompactBase32(generateRandomKey(KEY_LENGTH));
  }
}
