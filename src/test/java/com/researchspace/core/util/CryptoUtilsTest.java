package com.researchspace.core.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

public class CryptoUtilsTest {

  @Test
  public void randomKeyIsUnique() {
    for (int i = 20; i < 200; ++i) {
      byte[] key1 = CryptoUtils.generateRandomKey(i);
      byte[] key2 = CryptoUtils.generateRandomKey(i);
      assertThat(key1.length * 8).isGreaterThanOrEqualTo(i);
      assertThat(key2.length * 8).isGreaterThanOrEqualTo(i);
      assertFalse(Arrays.equals(key1, key2));
    }
  }

  @Test
  public void sha256Works() {
    assertEquals(
        "090b235e9eb8f197f2dd927937222c570396d971222d9009a9189e2b6cc0a2c1",
        CryptoUtils.hashWithSha256inHex("haha"));
    assertEquals(
        "5f1e48b4aa1da45b2498c8056b7f2c90bcabbcc7c233731f6d23ecfdef3ab741",
        CryptoUtils.hashWithSha256inHex(
            "f1zKVsaaRwudB6+0PnjXtU/JGpweYS5PfWYM50pbVXz2ANU37BNXYx+0k+CsEtLM"));
  }

  @Test
  public void sha256HexOfArraysToStringMatchesHashOfArraysToString() {
    byte[] allValues = new byte[256];
    for (int i = 0; i < 256; i++) {
      allValues[i] = (byte) (i - 128);
    }
    byte[] largerThanBuffer = new byte[20_000];
    Arrays.fill(largerThanBuffer, Byte.MIN_VALUE);
    assertSameAsHashOfArraysToString(new byte[0]);
    assertSameAsHashOfArraysToString(allValues);
    assertSameAsHashOfArraysToString(largerThanBuffer);

    Random random = new Random(2069);
    for (int i = 0; i < 50; i++) {
      byte[] bytes = new byte[random.nextInt(64 * 1024 + 1)];
      random.nextBytes(bytes);
      assertSameAsHashOfArraysToString(bytes);
    }
  }

  private void assertSameAsHashOfArraysToString(byte[] bytes) {
    assertEquals(
        CryptoUtils.hashWithSha256inHex(Arrays.toString(bytes)),
        CryptoUtils.sha256HexOfArraysToString(bytes));
  }
}
