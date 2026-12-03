package com.researchspace.i18n;

import java.nio.charset.StandardCharsets;
import org.apache.commons.codec.digest.DigestUtils;

/**
 * The effective language settings together with the version of what produced them.
 *
 * @param settings the normalised settings
 * @param etag an opaque strong validator (without quotes): a hash of the exact stored string and
 *     the shipped catalogs, since either can change what the settings mean
 */
public record StoredLanguageSettings(LanguageSettings settings, String etag) {

  /** Reads the stored value against the shipped catalogs. A missing row reads as empty. */
  public static StoredLanguageSettings from(String storedValue, ShippedLanguages shipped) {
    return new StoredLanguageSettings(
        LanguageSettings.from(storedValue, shipped), etag(storedValue, shipped));
  }

  static String etag(String storedValue, ShippedLanguages shipped) {
    String stored = storedValue == null ? "" : storedValue;
    // the stored value is length-prefixed so no stored string can mimic the separator
    String input = stored.length() + ":" + stored + "\n" + shipped.fingerprint();
    return DigestUtils.sha256Hex(input.getBytes(StandardCharsets.UTF_8));
  }
}
