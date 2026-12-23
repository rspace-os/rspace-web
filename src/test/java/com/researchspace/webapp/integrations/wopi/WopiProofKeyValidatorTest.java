package com.researchspace.webapp.integrations.wopi;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.researchspace.webapp.integrations.wopi.WopiDiscoveryServiceHandler.WopiPublicKeys;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

public class WopiProofKeyValidatorTest {

  /*
   * Signed requests and discovery keys from Microsoft's proof key sample tests
   * (github.com/microsoft/Office-Online-Test-Tools-and-Documentation,
   * samples/java/ProofKeyTester.java), used under the MIT License:
   *
   * Copyright (c) 2015 Microsoft
   *
   * Permission is hereby granted, free of charge, to any person obtaining a copy
   * of this software and associated documentation files (the "Software"), to deal
   * in the Software without restriction, including without limitation the rights
   * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
   * copies of the Software, and to permit persons to whom the Software is
   * furnished to do so, subject to the following conditions:
   *
   * The above copyright notice and this permission notice shall be included in all
   * copies or substantial portions of the Software.
   *
   * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
   * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
   * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
   * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
   * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
   * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
   * SOFTWARE.
   */
  private static final String MODULUS =
      "0HOWUPFFgmSYHbLZZzdWO/HUOr8YNfx5NAl7GUytooHZ7B9QxQKTJpj0NIJ4XEskQW8e4dLzRrPbNOOJ+KpWHttXz8HoQXkkZV/gYNxaNHJ8/pRXGMZzfVM5vchhx/2C7ULPTrpBsSpmfWQ6ShaVoQzfThFUd0MsBvIN7HVtqzPx9jbSV04wAqyNjcro7F3iu9w7AEsMejHbFlWoN+J05dP5ixryF7+2U5RVmjMt7/dYUdCoiXvCMt2CaVr0XEG6udHU4iDKVKZjmUBc7cTWRzhqEL7lZ1yQfylp38Nd2xxVJ0sSU7OkC1bBDlePcYGaF3JjJgsmp/H5BNnlW9gSxQ==";
  private static final String OLD_MODULUS =
      "u/ppb/da4jeKQ+XzKr69VJTqR7wgQp2jzDIaEPQVzfwod+pc1zvO7cwjNgfzF/KQGkltoOi9KdtMzR0qmX8C5wZI6wGpS8S4pTFAZPhXg5w4EpyR8fAagrnlOgaVLs0oX5UuBqKndCQyM7Vj5nFd+r53giS0ch7zDW0uB1G+ZWqTZ1TwbtV6dmlpVuJYeIPonOJgo2iuh455KuS2gvxZKOKR27Uq7W949oM8sqRjvfaVf4xDmyor++98XX0zadnf4pMWfPr3XE+bCXtB9jIPAxxMrALf5ncNRhnx0Wyf8zfM7Rfq+omp/HxCgusF5MC2/Ffnn7me/628zzioAMy5pQ==";
  private static final String EXPONENT = "AQAB";

  /** Signed with the current key, sent as X-WOPI-Proof. */
  private static final String TOKEN_1 =
      "yZhdN1qgywcOQWhyEMVpB6NE3pvBksvcLXsrFKXNtBeDTPW%2fu62g2t%2fOCWSlb3jUGaz1zc%2fzOzbNgAredLdhQI1Q7sPPqUv2owO78olmN74DV%2fv52OZIkBG%2b8jqjwmUobcjXVIC1BG9g%2fynMN0itZklL2x27Z2imCF6xELcQUuGdkoXBj%2bI%2bTlKM";

  private static final String URL_1 =
      "https://contoso.com/wopi/files/vHxYyRGM8VfmSGwGYDBMIQPzuE+sSC6kw+zWZw2Nyg?access_token="
          + TOKEN_1;
  private static final String TIMESTAMP_1 = "635655897610773532";
  private static final String PROOF_1 =
      "IflL8OWCOCmws5qnDD5kYMraMGI3o+T+hojoDREbjZSkxbbx7XIS1Av85lohPKjyksocpeVwqEYm9nVWfnq05uhDNGp2MsNyhPO9unZ6w25Rjs1hDFM0dmvYx8wlQBNZ/CFPaz3inCMaaP4PtU85YepaDccAjNc1gikdy3kSMeG1XZuaDixHvMKzF/60DMfLMBIu5xP4Nt8i8Gi2oZs4REuxi6yxOv2vQJQ5+8Wu2Olm8qZvT4FEIQT9oZAXebn/CxyvyQv+RVpoU2gb4BreXAdfKthWF67GpJyhr+ibEVDoIIolUvviycyEtjsaEBpOf6Ne/OLRNu98un7WNDzMTQ==";

  /** Signed with the current key, sent as X-WOPI-ProofOld. */
  private static final String TOKEN_2 =
      "zo7pjAbo%2fyof%2bvtUJn5gXpYcSl7TSSx0TbQGJbWJSll9PTjRRsAbG%2fSNL7FM2n5Ei3jQ8UJsW4RidT5R4tl1lrCi1%2bhGjxfWAC9pRRl6J3M1wZk9uFkWEeGzbtGByTkaGJkBqgKV%2ffxg%2bvATAhVr6E3LHCBAN91Wi8UG";

  private static final String URL_2 =
      "https://contoso.com/wopi/files/RVQ29k8tf3h8cJ/Endy+aAMPy0iGhLatGNrhvKofPY9p2w?access_token="
          + TOKEN_2;
  private static final String TIMESTAMP_2 = "635655898374047766";
  private static final String PROOF_OLD_2 =
      "PjKR1BTNNnfOrUzfo27cLIhlrbSiOVZaANadDyHxKij/77ZYId+liyXoawvvQQPgnBH1dW6jqpr6fh5ZxZ9IOtaV+cTSUGnGdRSn7FyKs1ClpApKsZBO/iRBLXw3HDWOLc0jnA2bnxY8yqbEPmH5IBC9taYzxnf7aGjc6AWFHfs6AEQ8lMio6UoASNzjy3VVNzUX+CK+e5Z45coT0X60mjaJmidGfPdWIfyUw8sSuUwxQa1uNXAd8IceRUL7j5s9/kk7EwsihCw1Y3L+XJGG5zMsGhM9bTK5mvxj30UdmZORouNHdywOfdHaB1iOeKOk+yvWFMW3JsYShWbUhZUOEQ==";

  /** Signed with the old key, sent as X-WOPI-Proof. */
  private static final String TOKEN_3 =
      "pbocsujrb9BafFujWh%2fuh7Y6S5nBnonddEzDzV0zEFrBwhiu5lzjXRezXDC9N4acvJeGVB5CWAcxPz6cJ6FzJmwA4ZgGP6FaV%2b6CDkJYID3FJhHFrbw8f2kRfaceRjV1PzXEvFXulnz2K%2fwwv0rF2B4A1wGQrnmwxGIv9cL5PBC4";

  private static final String URL_3 =
      "https://contoso.com/wopi/files/DJNj59eQlM6BvwzAHkykiB1vNOWRuxT487+guv3v7HexfA?access_token="
          + TOKEN_3;
  private static final String TIMESTAMP_3 = "635655898062751632";
  private static final String PROOF_3 =
      "qF15pAAnOATqpUTLHIS/Z5K7OYFVjWcgKGbHPa0eHRayXsb6JKTelGQhvs74gEFgg1mIgcCORwAtMzLmEFmOHgrdvkGvRzT3jtVVtwkxEhQt8aQL20N0Nwn4wNah0HeBHskdvmA1G/qcaFp8uTgHpRYFoBaSHEP3AZVNFg5y2jyYR34nNj359gktc2ZyLel3J3j7XtyjpRPHvvYVQfh7RsArLQ0VGp8sL4/BDHdSsUyJ8FXe67TSrz6TMZPwhEUR8dYHYek9qbQjC+wxPpo3G/yusucm1gHo0BjW/l36cI8FRmNs1Fqaeppxqu31FhR8dEl7w5dwefa9wOUKcChF6A==";

  /** Seconds between 0001-01-01T00:00:00Z (the .NET tick epoch) and the Unix epoch. */
  private static final long TICK_EPOCH_OFFSET_SECONDS = 62_135_596_800L;

  /** The sample requests are from 2015, so signature tests skip the 20-minute timestamp rule. */
  private static WopiProofKeyValidator validatorIgnoringTimestamp(WopiPublicKeys keys) {
    WopiProofKeyValidator validator =
        new WopiProofKeyValidator() {
          @Override
          protected boolean verifyRequestTimestamp(String timestampHeader) {
            return true;
          }
        };
    validator.setPublicKeys(keys);
    return validator;
  }

  private static WopiPublicKeys keys(String modulus, String oldModulus) {
    return new WopiPublicKeys(null, modulus, EXPONENT, null, oldModulus, EXPONENT);
  }

  private static String ticksAgo(Duration age) {
    Instant then = Instant.now().minus(age);
    long ticks =
        (then.getEpochSecond() + TICK_EPOCH_OFFSET_SECONDS) * 10_000_000L + then.getNano() / 100;
    return Long.toString(ticks);
  }

  @Test
  public void acceptsProofSignedWithCurrentKey() {
    WopiProofKeyValidator validator = validatorIgnoringTimestamp(keys(MODULUS, OLD_MODULUS));
    assertTrue(validator.verifyWopiRequest(TOKEN_1, URL_1, PROOF_1, PROOF_3, TIMESTAMP_1));
  }

  @Test
  public void acceptsProofOldHeaderSignedWithCurrentKey() {
    WopiProofKeyValidator validator = validatorIgnoringTimestamp(keys(MODULUS, OLD_MODULUS));
    assertTrue(validator.verifyWopiRequest(TOKEN_2, URL_2, PROOF_1, PROOF_OLD_2, TIMESTAMP_2));
  }

  @Test
  public void acceptsProofSignedWithOldKeyDuringKeyRotation() {
    WopiProofKeyValidator validator = validatorIgnoringTimestamp(keys(MODULUS, OLD_MODULUS));
    assertTrue(validator.verifyWopiRequest(TOKEN_3, URL_3, PROOF_3, PROOF_1, TIMESTAMP_3));
  }

  @Test
  public void rejectsProofSignedByAKeyNotInDiscovery() {
    WopiProofKeyValidator validator = validatorIgnoringTimestamp(keys(MODULUS, MODULUS));
    assertFalse(validator.verifyWopiRequest(TOKEN_3, URL_3, PROOF_3, PROOF_1, TIMESTAMP_3));
  }

  @Test
  public void comparesRequestUrlCaseInsensitively() {
    WopiProofKeyValidator validator = validatorIgnoringTimestamp(keys(MODULUS, OLD_MODULUS));
    assertTrue(
        validator.verifyWopiRequest(
            TOKEN_1, URL_1.toLowerCase(Locale.ROOT), PROOF_1, PROOF_3, TIMESTAMP_1));
  }

  @Test
  public void acceptsValidProofWhateverTheServerLocale() {
    WopiProofKeyValidator validator = validatorIgnoringTimestamp(keys(MODULUS, OLD_MODULUS));
    Locale serverLocale = Locale.getDefault();
    try {
      // Turkish upper-cases "i" to a dotted capital I, which would change the signed URL bytes.
      Locale.setDefault(Locale.forLanguageTag("tr-TR"));
      assertTrue(validator.verifyWopiRequest(TOKEN_1, URL_1, PROOF_1, PROOF_3, TIMESTAMP_1));
    } finally {
      Locale.setDefault(serverLocale);
    }
  }

  @ParameterizedTest(name = "rejects a signed request with a changed {0}")
  @CsvSource({"access token", "url", "timestamp"})
  public void rejectsSignedRequestWithAnyPartChanged(String changedPart) {
    WopiProofKeyValidator validator = validatorIgnoringTimestamp(keys(MODULUS, OLD_MODULUS));
    String token = changedPart.equals("access token") ? TOKEN_1 + "x" : TOKEN_1;
    String url = changedPart.equals("url") ? URL_1.replace("/files/", "/folders/") : URL_1;
    String timestamp = changedPart.equals("timestamp") ? "635655897610773533" : TIMESTAMP_1;
    assertFalse(validator.verifyWopiRequest(token, url, PROOF_1, PROOF_3, timestamp));
  }

  @Test
  public void rejectsValidSignatureWithExpiredTimestamp() {
    WopiProofKeyValidator validator = new WopiProofKeyValidator();
    validator.setPublicKeys(keys(MODULUS, OLD_MODULUS));
    assertFalse(validator.verifyWopiRequest(TOKEN_1, URL_1, PROOF_1, PROOF_3, TIMESTAMP_1));
  }

  @Test
  public void rejectsEveryRequestWhenDiscoveryKeysAreUnavailable() {
    WopiProofKeyValidator validator = validatorIgnoringTimestamp(null);
    assertFalse(validator.verifyWopiRequest(TOKEN_1, URL_1, PROOF_1, PROOF_3, TIMESTAMP_1));
  }

  @ParameterizedTest(name = "rejects proof=''{0}'' proofOld=''{1}'' timestamp=''{2}''")
  @CsvSource(
      value = {
        "'', OLD, 635655897610773532",
        "PROOF, '', 635655897610773532",
        "PROOF, OLD, ''",
        "PROOF, OLD, not-a-number",
        "PROOF, OLD, -1"
      })
  public void rejectsMissingOrMalformedHeaders(String proof, String old, String timestamp) {
    // Both signatures are valid for request 1, and reaching the timestamp check fails the test, so
    // each row passes only if the header check itself rejects the request.
    WopiProofKeyValidator validator =
        new WopiProofKeyValidator() {
          @Override
          protected boolean verifyRequestTimestamp(String timestampHeader) {
            return fail("headers should be rejected before the timestamp check");
          }
        };
    validator.setPublicKeys(keys(MODULUS, OLD_MODULUS));
    String proofHeader = proof.equals("PROOF") ? PROOF_1 : proof;
    String oldHeader = old.equals("OLD") ? PROOF_1 : old;
    assertFalse(validator.verifyWopiRequest(TOKEN_1, URL_1, proofHeader, oldHeader, timestamp));
  }

  @Test
  public void acceptsTimestampYoungerThanTwentyMinutes() {
    assertTrue(
        new WopiProofKeyValidator().verifyRequestTimestamp(ticksAgo(Duration.ofMinutes(19))));
  }

  @Test
  public void rejectsTimestampOlderThanTwentyMinutes() {
    assertFalse(
        new WopiProofKeyValidator().verifyRequestTimestamp(ticksAgo(Duration.ofMinutes(21))));
  }
}
