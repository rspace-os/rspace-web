package com.researchspace.i18n;

/**
 * A UI language whose message catalog ships with this build.
 *
 * @param tag the BCP 47 tag, as {@link java.util.Locale#toLanguageTag()} writes it
 * @param englishName the language's name in English
 * @param nativeName the language's name in itself
 */
public record ShippedLanguage(String tag, String englishName, String nativeName) {}
