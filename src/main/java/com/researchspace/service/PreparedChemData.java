package com.researchspace.service;

import com.researchspace.model.ChemElementsFormat;

/**
 * The result of preparing a chemistry element for an API field write outside any transaction: the
 * slow chemistry-service calls are already made, and nothing is persisted yet. Holds plain values
 * only, no entities, so it can cross the transaction boundary.
 *
 * @param kind which of today's three lookup outcomes the preparation saw
 * @param chemistryFileId the chemistry file the element is made from
 * @param chemistryFileVersion the file's {@code version} when the source was loaded
 * @param sourceElementId the gallery element ({@link Kind#GALLERY_REUSE}) or the copied element
 *     ({@link Kind#COPY_LINKED}); null for {@link Kind#NEW_CONVERSION}
 * @param sourceChemElements the gallery or copied element's chemistry string; null for {@link
 *     Kind#NEW_CONVERSION}
 * @param sourceFormatLabel the gallery or copied element's format label; null for {@link
 *     Kind#NEW_CONVERSION}
 * @param convertedChem the chemistry string in the default format; null for {@link
 *     Kind#GALLERY_REUSE}
 * @param image the exported PNG ({@link Kind#NEW_CONVERSION} only)
 * @param smiles the SMILES string, or null if the conversion failed ({@link Kind#NEW_CONVERSION}
 *     only)
 * @param format the provider's default format ({@link Kind#NEW_CONVERSION} only)
 * @param repeatCopy the copy a later reference of the same file in the same write makes of the
 *     element this preparation persists; null when the file is referenced once
 */
public record PreparedChemData(
    Kind kind,
    long chemistryFileId,
    long chemistryFileVersion,
    Long sourceElementId,
    String sourceChemElements,
    String sourceFormatLabel,
    String convertedChem,
    byte[] image,
    String smiles,
    ChemElementsFormat format,
    RepeatCopy repeatCopy) {

  /** A preparation with no repeat copy. */
  public PreparedChemData(
      Kind kind,
      long chemistryFileId,
      long chemistryFileVersion,
      Long sourceElementId,
      String sourceChemElements,
      String sourceFormatLabel,
      String convertedChem,
      byte[] image,
      String smiles,
      ChemElementsFormat format) {
    this(
        kind,
        chemistryFileId,
        chemistryFileVersion,
        sourceElementId,
        sourceChemElements,
        sourceFormatLabel,
        convertedChem,
        image,
        smiles,
        format,
        null);
  }

  /** This preparation with {@code copy} as its repeat copy. */
  public PreparedChemData withRepeatCopy(RepeatCopy copy) {
    return new PreparedChemData(
        kind,
        chemistryFileId,
        chemistryFileVersion,
        sourceElementId,
        sourceChemElements,
        sourceFormatLabel,
        convertedChem,
        image,
        smiles,
        format,
        copy);
  }

  /**
   * The values a copy of an element persisted earlier in the same save needs, converted outside the
   * transaction.
   *
   * @param sourceChemElements the earlier element's chemistry string
   * @param sourceFormatLabel the earlier element's format label
   * @param convertedChem {@code sourceChemElements} converted to the default format
   */
  public record RepeatCopy(
      String sourceChemElements, String sourceFormatLabel, String convertedChem) {}

  /** Today's three outcomes of looking up an existing chemistry element for a chemistry file. */
  public enum Kind {
    /** The element created on gallery upload is reused; no chemistry-service call. */
    GALLERY_REUSE,
    /** A new element is copied from the first element linked to the file; one conversion. */
    COPY_LINKED,
    /** No element exists: conversion, image export and SMILES conversion. */
    NEW_CONVERSION
  }
}
