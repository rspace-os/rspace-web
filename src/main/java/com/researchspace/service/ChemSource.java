package com.researchspace.service;

import com.researchspace.service.PreparedChemData.Kind;

/**
 * What an API chemistry preparation reads before calling the chemistry service, loaded in one short
 * transaction by {@link RSChemElementManager#loadChemSource}.
 *
 * @param kind today's lookup outcome for the file
 * @param chemistryFileId the chemistry file
 * @param chemistryFileVersion the file's {@code version}
 * @param sourceElementId the gallery element or the element to copy; null for a new conversion
 * @param sourceChemElements the gallery element's or the element to copy's chemistry string; null
 *     for a new conversion
 * @param sourceFormatLabel the gallery element's or the element to copy's format label; null for a
 *     new conversion
 * @param chemString the file's chemistry string ({@link Kind#NEW_CONVERSION})
 * @param extension the file's extension ({@link Kind#NEW_CONVERSION})
 */
public record ChemSource(
    Kind kind,
    long chemistryFileId,
    long chemistryFileVersion,
    Long sourceElementId,
    String sourceChemElements,
    String sourceFormatLabel,
    String chemString,
    String extension) {}
