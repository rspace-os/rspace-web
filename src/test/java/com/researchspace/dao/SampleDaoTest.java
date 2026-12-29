package com.researchspace.dao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.api.v1.model.ApiSampleTemplate;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.model.User;
import com.researchspace.model.inventory.Container;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.inventory.Sample;
import com.researchspace.model.inventory.SubSample;
import com.researchspace.testutils.SpringTransactionalTest;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class SampleDaoTest extends SpringTransactionalTest {

  private @Autowired ContainerDao containerDao;
  private @Autowired SampleDao sampleDao;

  @Test
  public void createReadUpdateDeleteNewSample() {
    int initialCount = sampleDao.getAllDistinct().size();

    User user = createAndSaveRandomUser();
    Container workbench = containerDao.getWorkbenchForUser(user);
    Sample sample = recordFactory.createSample("dao test sample", user);
    sample.getSubSamples().get(0).moveToNewParent(workbench);
    SubSample newSubSample = recordFactory.createSubSample("test subSample 2", user, sample);
    newSubSample.moveToNewParent(workbench);
    sample.getSubSamples().add(newSubSample);
    Sample createdSample = sampleDao.persistNewSample(sample);
    assertThat(sampleDao.getAllDistinct()).hasSize(initialCount + 1);

    Sample retrievedSample = sampleDao.get(createdSample.getId());
    assertEquals(createdSample, retrievedSample);
    assertNotNull(retrievedSample.getSubSamples());
    assertThat(retrievedSample.getSubSamples()).hasSize(2);

    retrievedSample.setDescription("updated");
    Sample updatedSample = sampleDao.save(retrievedSample);
    assertEquals(createdSample, updatedSample);

    assertThat(sampleDao.getAllDistinct()).hasSize(initialCount + 1);
    // the workbench still holds the subsamples, so take them out before the hard delete
    updatedSample.getSubSamples().forEach(SubSample::removeFromCurrentParent);
    sampleDao.remove(updatedSample.getId());
    assertThat(sampleDao.getAllDistinct()).hasSize(initialCount);
  }

  @Test
  public void entityNameExistsForUserIgnoresDeletedSamples() {
    User user = createAndSaveRandomUser();
    Container workbench = containerDao.getWorkbenchForUser(user);
    String name = "unique name for deletion test";
    Sample sample = recordFactory.createSample(name, user);
    sample.getSubSamples().get(0).moveToNewParent(workbench);
    Sample created = sampleDao.persistNewSample(sample);

    assertTrue(sampleDao.entityNameExistsForUser(name, user));

    sampleApiMgr.markSampleAsDeleted(created.getId(), false, user);
    assertFalse(sampleDao.entityNameExistsForUser(name, user));
  }

  @Test
  public void countOfSamplesOnOlderTemplateVersionMatchesTheList() {
    User user = createAndSaveRandomUser();
    User otherUser = createAndSaveRandomUser();
    ApiSampleTemplate template = createBasicSampleTemplate(user);
    Long templateId = template.getId();
    createSampleFromTemplate(templateId, user);
    createSampleFromTemplate(templateId, user);
    Long deletedId = createSampleFromTemplate(templateId, user);
    sampleApiMgr.markSampleAsDeleted(deletedId, false, user);

    ApiSampleTemplate rename = new ApiSampleTemplate();
    rename.setId(templateId);
    rename.setName("junit test template v2");
    Long newVersion = sampleApiMgr.updateApiSampleTemplate(rename, user).getVersion();
    Long oldVersion = template.getVersion();

    assertEquals(
        2, sampleDao.countSamplesLinkingOlderTemplateVersionForUser(templateId, newVersion, user));
    assertEquals(
        sampleDao.getSamplesLinkingOlderTemplateVersionForUser(templateId, newVersion, user).size(),
        sampleDao.countSamplesLinkingOlderTemplateVersionForUser(templateId, newVersion, user));
    assertEquals(
        0,
        sampleDao.countSamplesLinkingOlderTemplateVersionForUser(
            templateId, newVersion, otherUser));
    assertEquals(
        0, sampleDao.countSamplesLinkingOlderTemplateVersionForUser(templateId, oldVersion, user));
  }

  private Long createSampleFromTemplate(Long templateId, User user) {
    ApiSampleWithFullSubSamples sample = new ApiSampleWithFullSubSamples("from template");
    sample.setTemplateId(templateId);
    return sampleApiMgr.createNewApiSample(sample, user).getId();
  }

  @Test
  public void everyInventoryDescriptionColumnHoldsTheCap() {
    List<String> tables =
        Stream.of("Sample", "SubSample", "Container", "InstrumentEntity")
            .flatMap(table -> Stream.of(table, table + "_AUD"))
            .toList();
    List<Object[]> columns =
        sessionFactory
            .getCurrentSession()
            .createNativeQuery(
                "select table_name, character_maximum_length from information_schema.columns"
                    + " where table_schema = database() and column_name = 'description'"
                    + " and table_name in (:tables)",
                Object[].class)
            .setParameterList("tables", tables)
            .getResultList();

    assertThat(columns)
        .extracting(column -> column[0] + "=" + column[1])
        .containsExactlyInAnyOrderElementsOf(
            tables.stream()
                .map(table -> table + "=" + InventoryRecord.DESCRIPTION_LENGTH)
                .toList());
  }
}
