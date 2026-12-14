package com.researchspace.service.impl;

import static com.researchspace.core.testutil.CoreTestUtils.getRandomName;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.dao.FormDao;
import com.researchspace.dao.SampleDao;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.field.DateFieldForm;
import com.researchspace.model.field.Field;
import com.researchspace.model.field.FieldType;
import com.researchspace.model.inventory.Sample;
import com.researchspace.model.inventory.SampleTemplate;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.FormState;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.InitializedContent;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.apache.shiro.SecurityUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;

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

  /** The required templates plus the base Sample template. */
  private static final int TEMPLATE_COUNT = REQUIRED_TEMPLATES.size() + 1;

  private static final List<String> RUN_TEMPLATES =
      List.of("Complex Sample Template", "ComplexTemplate2");

  private FormDao formDaoBean;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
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
    startSharedBuiltIns();
    User user = createAndSaveUser(getRandomAlphabeticString("seed"));
    logoutAndLoginAs(user);
    ContentInitializerForDevRunManager initializer = newInitializer();
    doInTransaction(() -> initializer.init(user.getId()));
    return user;
  }

  private void startSharedBuiltIns() throws Exception {
    User admin = logoutAndLoginAsSysAdmin();
    ContentInitializerForDevRunManager initializer = newInitializer();
    doInTransaction(() -> initializer.initializeSharedBuiltIns(admin));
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

  private List<RSForm> currentForms(String name) {
    return formDaoBean.getAll().stream()
        .filter(f -> f.isCurrent() && name.equals(f.getName()))
        .collect(Collectors.toList());
  }

  private long currentFormCount(String name) throws Exception {
    return currentFormNames().stream().filter(name::equals).count();
  }

  /** Makes the current forms with this name non-current, as if the database never had them. */
  private List<Long> hideCurrentForms(String name) throws Exception {
    return doInTransaction(
        () -> {
          List<RSForm> forms = currentForms(name);
          forms.forEach(f -> f.setCurrent(false));
          forms.forEach(formDaoBean::save);
          return forms.stream().map(RSForm::getId).collect(Collectors.toList());
        });
  }

  /** Makes the hidden forms the only current ones again, as other tests in the database expect. */
  private void restoreForms(String name, List<Long> hidden) throws Exception {
    doInTransaction(
        () -> {
          currentForms(name)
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

  @Test
  public void startupCreatesFormMissingFromExistingDbWithoutSecondExperiment() throws Exception {
    initNewUser();
    // A database created under prod has no Selenium form, which run's examples need.
    List<Long> hidden = hideCurrentForms("Selenium");
    try {
      startSharedBuiltIns();
      assertEquals(1, currentFormCount("Selenium"));
      User user = initNewUser();

      assertAllRequiredContentExists(user);
      assertEquals(1, currentFormCount("Selenium"));
    } finally {
      restoreForms("Selenium", hidden);
    }
  }

  @Test
  public void userFormWithBuiltInNameNeitherBlocksNorReplacesSharedForm() throws Exception {
    initNewUser();
    // An existing database with no shared Selenium form, where a user has a private one.
    List<Long> hidden = hideCurrentForms("Selenium");
    try {
      User formOwner = createAndSaveUser(getRandomAlphabeticString("formOwner"));
      Long privateFormId =
          doInTransaction(
              () -> {
                RSForm form =
                    recordFactory.createFormForSeleniumTests("Selenium", "private", formOwner);
                formDaoBean.save(form);
                return form.getId();
              });
      User user = initNewUser();

      doInTransaction(
          () -> {
            RSForm used =
                folderDao.getChildren(folderDao.getRootRecordForUser(user)).stream()
                    .filter(
                        r ->
                            ContentInitializerForDevRunManager.EXAMPLE_SELENIUM_RECORD_NAME.equals(
                                r.getName()))
                    .map(r -> ((StructuredDocument) r).getForm())
                    .findFirst()
                    .orElseThrow();
            assertNotEquals(privateFormId, used.getId());
            assertEquals(PermissionType.READ, used.getAccessControl().getWorldPermissionType());
          });
    } finally {
      restoreForms("Selenium", hidden);
    }
  }

  @Test
  public void startupCreatesBasicDocumentBeforeConcurrentFirstUsersAreSeeded() throws Exception {
    initNewUser();
    // A fresh database that seeds no user at startup has no Basic Document form yet.
    List<Long> hidden = hideCurrentForms("Basic Document");
    try {
      startSharedBuiltIns();
      assertEquals(1, currentFormCount("Basic Document"));

      seedConcurrently(
          createAndSaveUser(getRandomAlphabeticString("seedFirst")),
          createAndSaveUser(getRandomAlphabeticString("seedSecond")));

      assertEquals(1, currentFormCount("Basic Document"));
    } finally {
      restoreForms("Basic Document", hidden);
    }
  }

  @Test
  public void dbWithoutExperimentGetsProductionExperimentAndFilledDemoTemplate() throws Exception {
    initNewUser();
    // Simulates a fresh DB: no Experiment form yet.
    List<Long> hidden = hideCurrentForms("Experiment");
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
      restoreForms("Experiment", hidden);
    }
  }

  @Test
  public void sharedExperimentFormWithoutTextFieldsStillGetsDemoTemplate() throws Exception {
    initNewUser();
    List<Long> hidden = hideCurrentForms("Experiment");
    try {
      User formOwner = createAndSaveUser(getRandomAlphabeticString("dateOnly"));
      doInTransaction(
          () -> {
            RSForm form = new RSForm("Experiment", "date only", formOwner);
            form.addFieldForm(new DateFieldForm("Date"));
            form.setPublishingState(FormState.PUBLISHED);
            form.setCurrent(true);
            form.getAccessControl().setWorldPermissionType(PermissionType.READ);
            formDaoBean.save(form);
          });
      User user = initNewUser();

      doInTransaction(
          () ->
              assertThat(
                      folderDao.getChildren(folderDao.getTemplateFolderForUser(user)).stream()
                          .map(BaseRecord::getName))
                  .contains("DemoTemplate"));
    } finally {
      restoreForms("Experiment", hidden);
    }
  }

  @Test
  public void inventoryExamplesUseSharedTemplateNotGroupMembersTemplate() throws Exception {
    initNewUser();
    User groupMember = createAndSaveUser(getRandomAlphabeticString("groupTemplate"));
    String defaultOwner = doInTransaction(() -> sampleTemplateDao.getDefaultTemplatesOwner());
    List<Long> replaced = new ArrayList<>();
    try {
      // The group member's template is older than the shared copy startup recreates below.
      doInTransaction(
          () ->
              sampleTemplateDao.persistSampleTemplate(
                  recordFactory.createSampleTemplate("Complex Sample Template", groupMember)));
      replaced.addAll(
          doInTransaction(
              () -> {
                List<SampleTemplate> shared =
                    liveRunTemplates().stream()
                        .filter(t -> "Complex Sample Template".equals(t.getName()))
                        .filter(t -> defaultOwner.equals(t.getOwner().getUsername()))
                        .collect(Collectors.toList());
                shared.forEach(t -> t.setRecordDeleted(true));
                shared.forEach(sampleTemplateDao::save);
                return shared.stream().map(SampleTemplate::getId).collect(Collectors.toList());
              }));
      startSharedBuiltIns();
      User user = createAndSaveUser(getRandomAlphabeticString("seedGroup"));
      createGroupWithoutSharedFolders(groupMember, user);
      logoutAndLoginAs(user);
      ContentInitializerForDevRunManager initializer = newInitializer();
      doInTransaction(() -> initializer.init(user.getId()));

      doInTransaction(
          () -> {
            List<Sample> samples =
                getBeanOfClass(SampleDao.class)
                    .findSamplesByName(
                        ContentInitializerForDevRunManager.EXAMPLE_COMPLEX_SAMPLE_NAME, user);
            assertThat(samples).hasSize(1);
            assertEquals(defaultOwner, samples.get(0).getSTemplate().getOwner().getUsername());
          });
    } finally {
      // Leave the shared test DB with the original shared template only.
      doInTransaction(
          () -> {
            for (SampleTemplate template : liveRunTemplates()) {
              if ("Complex Sample Template".equals(template.getName())) {
                template.setRecordDeleted(true);
                sampleTemplateDao.save(template);
              }
            }
            replaced.forEach(
                id -> {
                  SampleTemplate managed = sampleTemplateDao.get(id);
                  managed.setRecordDeleted(false);
                  sampleTemplateDao.save(managed);
                });
          });
    }
  }

  /** A lab group without its shared folders, so members needn't have been seeded yet. */
  private void createGroupWithoutSharedFolders(User... members) {
    openTransaction();
    Group grp = new Group(getRandomName(10), piUser);
    grp.setDisplayName(grp.getUniqueName());
    perFactory.createDefaultGlobalGroupPermissions(grp).forEach(grp::addPermission);
    permissionUtils.refreshCache();
    grp = grpMgr.saveGroup(grp, piUser);
    grpMgr.addMembersToGroup(grp.getId(), List.of(members), piUser.getUsername(), null, piUser);
    commitTransaction();
  }

  private List<SampleTemplate> liveRunTemplates() {
    return sampleTemplateDao.getAll().stream()
        .filter(t -> !t.isDeleted() && RUN_TEMPLATES.contains(t.getName()))
        .collect(Collectors.toList());
  }

  @Test
  public void startupDoesNotMistakeSysadminVisiblePersonalTemplateForSharedTemplate()
      throws Exception {
    initNewUser();
    User personalOwner = createAndSaveUser(getRandomAlphabeticString("personalTemplate"));
    String defaultOwner = doInTransaction(() -> sampleTemplateDao.getDefaultTemplatesOwner());
    Long originalId =
        doInTransaction(
            () -> {
              SampleTemplate template =
                  liveRunTemplates().stream()
                      .filter(t -> "ComplexTemplate2".equals(t.getName()))
                      .findFirst()
                      .orElseThrow();
              template.setOwner(personalOwner);
              sampleTemplateDao.save(template);
              return template.getId();
            });
    try {
      startSharedBuiltIns();
      doInTransaction(
          () -> {
            assertEquals(
                personalOwner.getId(), sampleTemplateDao.get(originalId).getOwner().getId());
            assertThat(
                    liveRunTemplates().stream()
                        .filter(t -> "ComplexTemplate2".equals(t.getName()))
                        .map(t -> t.getOwner().getUsername()))
                .containsExactlyInAnyOrder(defaultOwner, personalOwner.getUsername());
          });
      User newUser = initNewUser();
      assertEquals(TEMPLATE_COUNT, templateNames(newUser).size());
    } finally {
      doInTransaction(
          () -> {
            User owner = userMgr.getUserByUsername(defaultOwner);
            for (SampleTemplate template : liveRunTemplates()) {
              if ("ComplexTemplate2".equals(template.getName())) {
                if (template.getId().equals(originalId)) {
                  template.setOwner(owner);
                } else {
                  template.setRecordDeleted(true);
                }
                sampleTemplateDao.save(template);
              }
            }
          });
    }
  }

  @Test
  public void startupCompletesSharedBuiltInsBeforeConcurrentUsersAreSeeded() throws Exception {
    initNewUser();
    // A database created under prod has no Selenium form and no run templates.
    List<Long> hiddenSelenium = hideCurrentForms("Selenium");
    List<Long> hidden =
        doInTransaction(
            () -> {
              List<SampleTemplate> run = liveRunTemplates();
              run.forEach(t -> t.setRecordDeleted(true));
              run.forEach(sampleTemplateDao::save);
              return run.stream().map(SampleTemplate::getId).collect(Collectors.toList());
            });
    try {
      startSharedBuiltIns();
      User first = createAndSaveUser(getRandomAlphabeticString("seedFirst"));
      User second = createAndSaveUser(getRandomAlphabeticString("seedSecond"));
      assertEquals(TEMPLATE_COUNT, templateNames(first).size());
      List<String> formsBefore = currentFormNames();
      assertEquals(1, currentFormCount("Selenium"));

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
      startSharedBuiltIns();
      seedConcurrently(first, second);
      assertEquals(TEMPLATE_COUNT, templateNames(first).size());
      assertEquals(TEMPLATE_COUNT, templateNames(second).size());
      assertThat(currentFormNames()).containsExactlyInAnyOrderElementsOf(formsBefore);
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
      restoreForms("Selenium", hiddenSelenium);
    }
  }

  private void seedConcurrently(User... users) throws Exception {
    ContentInitializerForDevRunManager initializer = newInitializer();
    TransactionTemplate transaction = new TransactionTemplate(getTxMger());
    CountDownLatch ready = new CountDownLatch(users.length);
    CountDownLatch start = new CountDownLatch(1);
    var executor = Executors.newFixedThreadPool(users.length);
    try {
      List<Future<InitializedContent>> results = new ArrayList<>();
      for (User user : users) {
        results.add(
            executor.submit(
                SecurityUtils.getSubject()
                    .associateWith(
                        (Callable<InitializedContent>)
                            () -> {
                              ready.countDown();
                              assertTrue(start.await(10, TimeUnit.SECONDS));
                              return transaction.execute(status -> initializer.init(user.getId()));
                            })));
      }
      assertTrue(ready.await(10, TimeUnit.SECONDS));
      start.countDown();
      for (Future<InitializedContent> result : results) {
        assertTrue(result.get(60, TimeUnit.SECONDS).getUser().isContentInitialized());
      }
    } finally {
      start.countDown();
      executor.shutdownNow();
      assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
    }
  }
}
