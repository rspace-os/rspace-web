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
 * @param sourceChemElements the copied element's chemistry string ({@link Kind#COPY_LINKED} only)
 * @param sourceFormatLabel the copied element's format label ({@link Kind#COPY_LINKED} only)
 * @param convertedChem the chemistry string in the default format; null for {@link
 *     Kind#GALLERY_REUSE}
 * @param image the exported PNG ({@link Kind#NEW_CONVERSION} only)
 * @param smiles the SMILES string, or null if the conversion failed ({@link Kind#NEW_CONVERSION}
 *     only)
 * @param format the provider's default format ({@link Kind#NEW_CONVERSION} only)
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
    ChemElementsFormat format) {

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
