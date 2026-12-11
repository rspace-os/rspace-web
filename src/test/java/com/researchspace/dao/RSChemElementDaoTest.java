package com.researchspace.dao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.model.ChemElementsFormat;
import com.researchspace.model.EcatChemistryFile;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.User;
import com.researchspace.testutils.SpringTransactionalTest;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class RSChemElementDaoTest extends SpringTransactionalTest {

  private @Autowired RSChemElementDao chemDao;

  private RSChemElement save(ChemElementsFormat format, Long chemFileId, Long parentId) {
    return chemDao.save(
        RSChemElement.builder()
            .chemElementsFormat(format)
            .chemElements("chem")
            .dataImage(new byte[] {1})
            .ecatChemFileId(chemFileId)
            .parentId(parentId)
            .build());
  }

  /** A chemistry file whose upload element is now linked to a field, so it has a parent. */
  private RSChemElement fileWithLinkedFirstElement() throws Exception {
    User user = createInitAndLoginAnyUser();
    EcatChemistryFile file = addChemistryFileToGallery("Aminoglutethimide.mol", user);
    RSChemElement first = chemDao.getChemElementFromChemistryGalleryFile(file.getId());
    first.setParentId(11L);
    return chemDao.save(first);
  }

  @Test
  public void imageElementPrefersGalleryElementOverLinkedElements() throws Exception {
    RSChemElement linked = fileWithLinkedFirstElement();
    Long fileId = linked.getEcatChemFileId();
    save(ChemElementsFormat.MOL, fileId, 12L);
    RSChemElement gallery = save(ChemElementsFormat.MOL, fileId, null);
    save(ChemElementsFormat.MOL, fileId, 13L);

    assertEquals(Optional.of(gallery), chemDao.getImageElementForChemFile(fileId));
  }

  @Test
  public void imageElementFallsBackToLowestIdThenEmpty() throws Exception {
    RSChemElement lowest = fileWithLinkedFirstElement();
    Long fileId = lowest.getEcatChemFileId();
    save(ChemElementsFormat.MOL, fileId, 12L);

    assertEquals(Optional.of(lowest), chemDao.getImageElementForChemFile(fileId));
    assertTrue(chemDao.getImageElementForChemFile(-1L).isEmpty());
  }

  @Test
  public void idPageIsAscendingAfterCursorLimitedAndFilteredByFormat() {
    RSChemElement k1 = save(ChemElementsFormat.KET, null, null);
    save(ChemElementsFormat.MOL, null, null);
    RSChemElement k2 = save(ChemElementsFormat.KET, null, null);
    RSChemElement k3 = save(ChemElementsFormat.KET, null, null);
    long beforeFixture = k1.getId() - 1;

    assertEquals(
        List.of(k1.getId(), k2.getId()),
        chemDao.getIdPageWithFormat(ChemElementsFormat.KET, beforeFixture, 2));
    assertEquals(
        List.of(k2.getId(), k3.getId()),
        chemDao.getIdPageWithFormat(ChemElementsFormat.KET, k1.getId(), 5));
  }

  @Test
  public void getByIdsReturnsManagedEntities() {
    assertThat(chemDao.getByIds(List.of())).isEmpty();
    RSChemElement chem = save(ChemElementsFormat.KET, null, null);
    flushDatabaseState();
    clearSessionAndEvictAll();

    List<RSChemElement> loaded = chemDao.getByIds(List.of(chem.getId()));
    assertThat(loaded).hasSize(1);
    loaded.get(0).setDataImage(new byte[] {9});
    flushDatabaseState();
    clearSessionAndEvictAll();

    assertArrayEquals(new byte[] {9}, chemDao.get(chem.getId()).getDataImage());
  }
}
