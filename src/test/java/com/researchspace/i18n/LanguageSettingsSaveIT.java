package com.researchspace.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import com.researchspace.dao.SystemPropertyDao;
import com.researchspace.i18n.LanguageSettingsException.Reason;
import com.researchspace.model.User;
import com.researchspace.model.system.SystemPropertyValue;
import com.researchspace.service.UserLocaleService;
import com.researchspace.service.impl.LanguageSettingsStoreImpl;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A save holds the holder's lock from its compare to its publish, and publishes only once its
 * transaction has committed. The DAO pauses a save after its write and before its commit, so the
 * tests can look at the settings while that save is in flight.
 */
class LanguageSettingsSaveIT extends RealTransactionSpringTestBase {

  private static final long TIMEOUT_SECONDS = 30;
  private static final String ORIGINAL =
      "{\"enabled\":[\"en-US\",\"de-DE\"],\"default\":\"en-US\",\"userChoice\":true,"
          + "\"browserDetection\":false}";
  private static final LanguageSettingsPatch GERMAN_DEFAULT =
      new LanguageSettingsPatch(null, "de-DE", null, null);
  private static final LanguageSettingsPatch NO_CHOICE =
      new LanguageSettingsPatch(null, null, false, null);

  @Autowired private SystemPropertyDao systemPropertyDao;

  private final ShippedLanguages shipped = new ShippedLanguages(List.of("en-US", "de-DE"));
  private final CountDownLatch written = new CountDownLatch(1);
  private final CountDownLatch release = new CountDownLatch(1);
  private final AtomicBoolean pauseNextSave = new AtomicBoolean(true);
  private final AtomicBoolean failAfterPause = new AtomicBoolean(false);
  private final ExecutorService threads = Executors.newCachedThreadPool();
  private String originalRow;
  private User sysadmin;
  private LanguageSettingsStoreImpl manager;

  @BeforeEach
  void setUpPausingManager() {
    sysadmin = getSysAdminUser();
    originalRow = writeRow(ORIGINAL);
    SystemPropertyDao pausingDao = mock(SystemPropertyDao.class, delegatesTo(systemPropertyDao));
    doAnswer(
            invocation -> {
              SystemPropertyValue saved = systemPropertyDao.save(invocation.getArgument(0));
              if (pauseNextSave.getAndSet(false)) {
                written.countDown();
                assertTrue(release.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                if (failAfterPause.get()) {
                  throw new IllegalStateException("simulated failure before commit");
                }
              }
              return saved;
            })
        .when(pausingDao)
        .save(any());
    manager = new LanguageSettingsStoreImpl(pausingDao, shipped, getTxMger());
  }

  @AfterEach
  void restore() {
    release.countDown();
    threads.shutdownNow();
    writeRow(originalRow);
  }

  @Test
  void aCommittedSaveIsPublishedAfterCommitAndACompetingSaveThenFindsItStale() throws Exception {
    LanguageSettingsHolder holder = new LanguageSettingsHolder(manager);
    UserLocaleService reader = new UserLocaleService(holder, null);
    String originalEtag = holder.stored().etag();

    Future<StoredLanguageSettings> first = saveInBackground(holder, originalEtag, GERMAN_DEFAULT);
    assertTrue(written.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
    assertEquals(Locale.forLanguageTag("en-US"), reader.getDefaultLocale());
    List<Thread> started = new ArrayList<>();
    Future<StoredLanguageSettings> competitor = saveOnNewThread(started, holder, originalEtag);
    awaitWaiting(started.get(0));
    assertFalse(competitor.isDone());

    release.countDown();
    StoredLanguageSettings saved = first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    assertEquals(Locale.forLanguageTag("de-DE"), reader.getDefaultLocale());
    assertEquals(saved, holder.stored());
    ExecutionException stale =
        assertThrows(
            ExecutionException.class, () -> competitor.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
    assertInstanceOf(LanguageSettingsException.class, stale.getCause());
    assertEquals(Reason.STALE, ((LanguageSettingsException) stale.getCause()).reason());
    assertEquals(StoredLanguageSettings.from(readRow(), shipped), saved);
  }

  @Test
  void aRolledBackSaveKeepsTheOldSettingsAndACompetingSaveSucceeds() throws Exception {
    failAfterPause.set(true);
    LanguageSettingsHolder holder = new LanguageSettingsHolder(manager);
    UserLocaleService reader = new UserLocaleService(holder, null);
    String originalEtag = holder.stored().etag();

    Future<StoredLanguageSettings> first = saveInBackground(holder, originalEtag, GERMAN_DEFAULT);
    assertTrue(written.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
    List<Thread> started = new ArrayList<>();
    Future<StoredLanguageSettings> competitor = saveOnNewThread(started, holder, originalEtag);
    awaitWaiting(started.get(0));

    release.countDown();
    assertThrows(ExecutionException.class, () -> first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
    StoredLanguageSettings saved = competitor.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    assertEquals(Locale.forLanguageTag("en-US"), reader.getDefaultLocale());
    assertFalse(saved.settings().userChoice());
    assertEquals(StoredLanguageSettings.from(readRow(), shipped), holder.stored());
  }

  @Test
  void aColdLoadRacingASaveEndsWithTheCommittedValue() throws Exception {
    LanguageSettingsHolder coldHolder = new LanguageSettingsHolder(manager);
    String originalEtag = StoredLanguageSettings.from(ORIGINAL, shipped).etag();

    Future<StoredLanguageSettings> save =
        saveInBackground(coldHolder, originalEtag, GERMAN_DEFAULT);
    assertTrue(written.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
    List<Thread> started = new ArrayList<>();
    Future<StoredLanguageSettings> load =
        startThread(
            started,
            () -> {
              assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
              return coldHolder.stored();
            });
    awaitWaiting(started.get(0));

    release.countDown();
    StoredLanguageSettings saved = save.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    assertEquals(saved, load.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
    assertEquals("de-DE", coldHolder.settings().defaultLanguage());
    assertEquals(StoredLanguageSettings.from(readRow(), shipped), saved);
  }

  @Test
  void onlyASysadminCanSave() {
    pauseNextSave.set(false);
    LanguageSettingsHolder holder = new LanguageSettingsHolder(manager);
    String etag = holder.stored().etag();
    User user = createAndSaveUser(getRandomAlphabeticString("lang"));

    assertThrows(AuthorizationException.class, () -> holder.save(etag, NO_CHOICE, user));
    assertEquals(ORIGINAL, readRow());
  }

  private Future<StoredLanguageSettings> saveInBackground(
      LanguageSettingsHolder holder, String etag, LanguageSettingsPatch patch) {
    return threads.submit(() -> holder.save(etag, patch, sysadmin));
  }

  private Future<StoredLanguageSettings> saveOnNewThread(
      List<Thread> started, LanguageSettingsHolder holder, String etag) {
    return startThread(started, () -> holder.save(etag, NO_CHOICE, sysadmin));
  }

  /** Runs {@code task} on a new thread, added to {@code started}, so a test can watch it wait. */
  private static <T> Future<T> startThread(List<Thread> started, Callable<T> task) {
    FutureTask<T> future = new FutureTask<>(task);
    Thread thread = new Thread(future);
    thread.setDaemon(true);
    started.add(thread);
    thread.start();
    return future;
  }

  /** Waits until {@code thread} is parked, here on the holder's lock. */
  private static void awaitWaiting(Thread thread) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
    while (thread.getState() != Thread.State.WAITING) {
      assertTrue(System.nanoTime() < deadline, "the thread never waited for the lock");
      Thread.sleep(10);
    }
  }

  private String readRow() {
    return new TransactionTemplate(getTxMger())
        .execute(
            status ->
                systemPropertyDao.findByPropertyNameAndCommunity("ui.languages", null).getValue());
  }

  /** Writes and commits the global row, returning its previous value. */
  private String writeRow(String value) {
    return new TransactionTemplate(getTxMger())
        .execute(
            status -> {
              SystemPropertyValue row =
                  systemPropertyDao.findByPropertyNameAndCommunity("ui.languages", null);
              String previous = row.getValue();
              row.setValue(value);
              systemPropertyDao.save(row);
              return previous;
            });
  }
}
