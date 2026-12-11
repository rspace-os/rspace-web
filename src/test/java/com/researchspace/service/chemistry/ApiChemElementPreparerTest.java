package com.researchspace.service.chemistry;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.model.ChemElementsFormat;
import com.researchspace.model.User;
import com.researchspace.service.ChemSource;
import com.researchspace.service.PreparedChemData;
import com.researchspace.service.PreparedChemData.Kind;
import com.researchspace.service.PreparedChemData.RepeatCopy;
import com.researchspace.service.RSChemElementManager;
import com.researchspace.testutils.TestFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ApiChemElementPreparerTest {

  @Mock private RSChemElementManager rsChemElementManager;
  @Mock private ChemistryProvider chemistryProvider;
  @InjectMocks private ApiChemElementPreparer preparer;

  private final User user = TestFactory.createAnyUser("any");

  @Test
  void galleryReuseCallsNoProvider() {
    when(rsChemElementManager.loadChemSource(7L, user))
        .thenReturn(new ChemSource(Kind.GALLERY_REUSE, 7L, 3L, 11L, null, null, null, null));

    PreparedChemData prepared = preparer.prepare(7L, user);

    assertEquals(Kind.GALLERY_REUSE, prepared.kind());
    assertEquals(3L, prepared.chemistryFileVersion());
    assertEquals(11L, prepared.sourceElementId());
    verifyNoInteractions(chemistryProvider);
  }

  @Test
  void copyLinkedMakesOneConversion() {
    when(rsChemElementManager.loadChemSource(7L, user))
        .thenReturn(new ChemSource(Kind.COPY_LINKED, 7L, 1L, 12L, "linked", "mol", null, null));
    when(chemistryProvider.convertToDefaultFormat("linked", "mol")).thenReturn("converted");

    PreparedChemData prepared = preparer.prepare(7L, user);

    assertEquals(Kind.COPY_LINKED, prepared.kind());
    assertEquals(12L, prepared.sourceElementId());
    assertEquals("linked", prepared.sourceChemElements());
    assertEquals("mol", prepared.sourceFormatLabel());
    assertEquals("converted", prepared.convertedChem());
    verify(chemistryProvider).convertToDefaultFormat("linked", "mol");
    verifyNoMoreInteractions(chemistryProvider);
  }

  @Test
  void newConversionConvertsExportsImageAndSmiles() {
    when(rsChemElementManager.loadChemSource(7L, user))
        .thenReturn(
            new ChemSource(Kind.NEW_CONVERSION, 7L, 1L, null, null, null, "chemString", "cdx"));
    when(chemistryProvider.convertToDefaultFormat("chemString", "cdx")).thenReturn("converted");
    byte[] image = {1, 2, 3};
    when(chemistryProvider.exportToImage(
            eq("chemString"),
            eq("cdx"),
            argThat(format -> format.getWidth() == 1000 && format.getHeight() == 1000)))
        .thenReturn(image);
    when(chemistryProvider.convert("chemString", "cdx", "smiles")).thenReturn("C");
    when(chemistryProvider.defaultFormat()).thenReturn(ChemElementsFormat.MOL);

    PreparedChemData prepared = preparer.prepare(7L, user);

    assertEquals(Kind.NEW_CONVERSION, prepared.kind());
    assertEquals("converted", prepared.convertedChem());
    assertArrayEquals(image, prepared.image());
    assertEquals("C", prepared.smiles());
    assertEquals(ChemElementsFormat.MOL, prepared.format());
    assertNull(prepared.sourceElementId());
  }

  @Test
  void failedSmilesConversionLeavesSmilesNull() {
    when(rsChemElementManager.loadChemSource(7L, user))
        .thenReturn(
            new ChemSource(Kind.NEW_CONVERSION, 7L, 1L, null, null, null, "chemString", "cdx"));
    when(chemistryProvider.convert("chemString", "cdx", "smiles"))
        .thenThrow(new IllegalStateException("no smiles"));

    assertNull(preparer.prepare(7L, user).smiles());
  }

  @Test
  void repeatCopyConvertsTheElementTheFirstReferencePersists() {
    when(chemistryProvider.convertToDefaultFormat("gallery", "mol")).thenReturn("galleryCopy");
    when(chemistryProvider.convertToDefaultFormat("converted", "mol")).thenReturn("newCopy");
    PreparedChemData galleryReuse =
        new PreparedChemData(
            Kind.GALLERY_REUSE, 7L, 1L, 11L, "gallery", "mol", null, null, null, null);
    PreparedChemData newConversion =
        new PreparedChemData(
            Kind.NEW_CONVERSION,
            8L,
            1L,
            null,
            null,
            null,
            "converted",
            new byte[] {1},
            "C",
            ChemElementsFormat.MOL);

    assertEquals(
        new RepeatCopy("gallery", "mol", "galleryCopy"),
        preparer.withRepeatCopy(galleryReuse).repeatCopy());
    assertEquals(
        new RepeatCopy("converted", "mol", "newCopy"),
        preparer.withRepeatCopy(newConversion).repeatCopy());
  }

  @Test
  void aCopiedLinkedElementNeedsNoRepeatCopy() {
    PreparedChemData copyLinked =
        new PreparedChemData(
            Kind.COPY_LINKED, 7L, 1L, 12L, "linked", "mol", "converted", null, null, null);

    assertSame(copyLinked, preparer.withRepeatCopy(copyLinked));
    verifyNoInteractions(chemistryProvider);
  }
}
