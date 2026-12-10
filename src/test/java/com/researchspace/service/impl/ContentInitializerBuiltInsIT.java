package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.researchspace.dao.FormDao;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.field.Field;
import com.researchspace.model.field.FieldType;
import com.researchspace.model.inventory.SampleTemplate;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Checks the run initialiser when rs.dev.seedData adds the production built-ins. */
public class ContentInitializerBuiltInsIT extends RealTransactionSpringTestBase {

  private static final List<String> REQUIRED_FORMS =
      List.of("Experiment", "Selenium", "Lab Protocol", "rtPCR", "ELISA");
  private static final List<String> REQUIRED_TEMPLATES =
      List.of(
          "Complex Sample Template",
          "ComplexTemplate2",
          "Antibody",
          "Bacteria",
          "FFPE tissue",
          "Synthetic Wax");
  private static final List<String> RUN_TEMPLATES =
      List.of("Complex Sample Template", "ComplexTemplate2");

  private FormDao formDaoBean;

  @BeforeEach
  public void lookUpBeans() {
    formDaoBean = getBeanOfClass(FormDao.class);
  }

  private ContentInitializerForDevRunManager newInitializer() {
    ContentInitializerForDevRunManager initializer = new ContentInitializerForDevRunManager();
    applicationContext.getAutowireCapableBeanFactory().autowireBean(initializer);
    initializer.setApplicationContext(applicationContext);
    initializer.setAddProductionBuiltIns(true);
    return initializer;
  }

  private User initNewUser() throws Exception {
    User user = createAndSaveUser(getRandomAlphabeticString("seed"));
    logoutAndLoginAs(user);
    ContentInitializerForDevRunManager initializer = newInitializer();
    doInTransaction(() -> initializer.init(user.getId()));
    return user;
  }

  private List<String> currentFormNames() throws Exception {
    return doInTransaction(
        () ->
            formDaoBean.getAll().stream()
                .filter(RSForm::isCurrent)
                .map(RSForm::getName)
                .collect(Collectors.toList()));
  }

  private List<String> templateNames(User user) throws Exception {
    return doInTransaction(
        () -> {
          PaginationCriteria<SampleTemplate> pg =
              PaginationCriteria.createDefaultForClass(SampleTemplate.class);
          pg.setGetAllResults();
          return sampleTemplateDao.getTemplatesForUser(pg, null, null, user).getResults().stream()
              .map(SampleTemplate::getName)
              .collect(Collectors.toList());
        });
  }

  private void assertAllRequiredContentExists(User user) throws Exception {
    List<String> forms = currentFormNames();
    assertThat(forms).containsAll(REQUIRED_FORMS);
    assertThat(templateNames(user)).containsAll(REQUIRED_TEMPLATES);
    assertThat(forms.stream().filter("Experiment"::equals)).hasSize(1);
  }

  @Test
  public void newUserGetsRunExamplesAndAllFormsAndTemplates() throws Exception {
    User user = initNewUser();

    assertAllRequiredContentExists(user);
    List<String> rootChildren =
        doInTransaction(
            () ->
                folderDao.getChildren(folderDao.getRootRecordForUser(user)).stream()
                    .map(BaseRecord::getName)
                    .collect(Collectors.toList()));
    assertThat(rootChildren)
        .contains(
            ContentInitializerForDevRunManager.EXAMPLE_EXPERIMENT_RECORD_NAME,
            ContentInitializerForDevRunManager.OTHER_DATA_FOLDER_NAME);
  }

  @Test
  public void secondUserCreatesNoDuplicateFormsOrTemplates() throws Exception {
    User first = initNewUser();
    List<String> formsBefore = currentFormNames();
    List<String> templatesBefore = templateNames(first);

    User second = initNewUser();

    assertThat(currentFormNames()).containsExactlyInAnyOrderElementsOf(formsBefore);
    assertThat(templateNames(second)).containsExactlyInAnyOrderElementsOf(templatesBefore);
    assertAllRequiredContentExists(second);
  }

  @Test
  public void formMissingFromExistingDbIsCreatedWithoutSecondExperiment() throws Exception {
    initNewUser();
    // Simulates a DB made under prod: no current Selenium form, which run's examples need.
    List<RSForm> hidden =
        doInTransaction(
            () -> {
              List<RSForm> selenium =
                  formDaoBean.getAll().stream()
                      .filter(f -> f.isCurrent() && "Selenium".equals(f.getName()))
                      .collect(Collectors.toList());
              selenium.forEach(f -> f.setCurrent(false));
              selenium.forEach(formDaoBean::save);
              return selenium;
            });
    try {
      User user = initNewUser();

      assertAllRequiredContentExists(user);
      assertThat(currentFormNames().stream().filter("Selenium"::equals)).hasSize(1);
    } finally {
      // Leave the shared test DB with one current Selenium form, as other tests expect.
      doInTransaction(
          () -> {
            formDaoBean.getAll().stream()
                .filter(f -> f.isCurrent() && "Selenium".equals(f.getName()))
                .forEach(
                    f -> {
                      f.setCurrent(false);
                      formDaoBean.save(f);
                    });
            hidden.forEach(
                f -> {
                  RSForm managed = formDaoBean.get(f.getId());
                  managed.setCurrent(true);
                  formDaoBean.save(managed);
                });
          });
    }
  }

  private List<RSForm> currentForms(String name) {
    return formDaoBean.getAll().stream()
        .filter(f -> f.isCurrent() && name.equals(f.getName()))
        .collect(Collectors.toList());
  }

  @Test
  public void dbWithoutExperimentGetsProductionExperimentAndFilledDemoTemplate() throws Exception {
    initNewUser();
    // Simulates a fresh DB: no Experiment form yet.
    List<Long> hidden =
        doInTransaction(
            () -> {
              List<RSForm> experiment = currentForms("Experiment");
              experiment.forEach(f -> f.setCurrent(false));
              experiment.forEach(formDaoBean::save);
              return experiment.stream().map(RSForm::getId).collect(Collectors.toList());
            });
    try {
      User user = initNewUser();

      doInTransaction(
          () -> {
            List<RSForm> experiment = currentForms("Experiment");
            assertThat(experiment).hasSize(1);
            assertThat(experiment.get(0).getFieldForms().stream().map(f -> f.getType()))
                .contains(FieldType.DATE);
            StructuredDocument demo =
                folderDao.getChildren(folderDao.getTemplateFolderForUser(user)).stream()
                    .filter(r -> "DemoTemplate".equals(r.getName()))
                    .map(r -> (StructuredDocument) r)
                    .findFirst()
                    .orElseThrow();
            assertThat(demo.getTextFields().stream().map(Field::getFieldData))
                .anyMatch(data -> data != null && !data.isBlank());
          });
    } finally {
      // Leave the shared test DB with only the original Experiment form current.
      doInTransaction(
          () -> {
            currentForms("Experiment")
                .forEach(
                    f -> {
                      f.setCurrent(false);
                      formDaoBean.save(f);
                    });
            hidden.forEach(
                id -> {
                  RSForm managed = formDaoBean.get(id);
                  managed.setCurrent(true);
                  formDaoBean.save(managed);
                });
          });
    }
  }

  private List<SampleTemplate> liveRunTemplates() {
    return sampleTemplateDao.getAll().stream()
        .filter(t -> !t.isDeleted() && RUN_TEMPLATES.contains(t.getName()))
        .collect(Collectors.toList());
  }

  @Test
  public void runTemplatesMissingFromExistingDbAreCreatedOnceForEveryone() throws Exception {
    initNewUser();
    // Simulates a DB made under prod: no run templates.
    List<Long> hidden =
        doInTransaction(
            () -> {
              List<SampleTemplate> run = liveRunTemplates();
              run.forEach(t -> t.setRecordDeleted(true));
              run.forEach(sampleTemplateDao::save);
              return run.stream().map(SampleTemplate::getId).collect(Collectors.toList());
            });
    try {
      User first = initNewUser();
      User second = initNewUser();

      List<String> owners =
          doInTransaction(
              () -> {
                List<SampleTemplate> created = liveRunTemplates();
                assertThat(created.stream().map(SampleTemplate::getName))
                    .containsExactlyInAnyOrderElementsOf(RUN_TEMPLATES);
                return created.stream()
                    .map(t -> t.getOwner().getUsername())
                    .distinct()
                    .collect(Collectors.toList());
              });
      String defaultOwner = doInTransaction(() -> sampleTemplateDao.getDefaultTemplatesOwner());
      assertThat(owners).containsExactly(defaultOwner);
      assertThat(templateNames(first)).containsAll(RUN_TEMPLATES);
      assertThat(templateNames(second)).containsAll(RUN_TEMPLATES);
    } finally {
      // Leave the shared test DB with the original run templates only.
      doInTransaction(
          () -> {
            liveRunTemplates().stream()
                .filter(t -> !hidden.contains(t.getId()))
                .forEach(
                    t -> {
                      t.setRecordDeleted(true);
                      sampleTemplateDao.save(t);
                    });
            hidden.forEach(
                id -> {
                  SampleTemplate managed = sampleTemplateDao.get(id);
                  managed.setRecordDeleted(false);
                  sampleTemplateDao.save(managed);
                });
          });
    }
  }
}
