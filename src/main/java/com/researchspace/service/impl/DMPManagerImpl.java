package com.researchspace.service.impl;

import com.researchspace.dao.DMPDao;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.User;
import com.researchspace.model.dmps.DMPSource;
import com.researchspace.model.dmps.DMPUser;
import com.researchspace.model.dmps.DmpDto;
import com.researchspace.service.DMPManager;
import com.researchspace.service.dmp.DmpSourceDetector;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** For CRUD methods on saved DMP Plans */
@Service("dmpManager")
public class DMPManagerImpl extends GenericManagerImpl<DMPUser, Long> implements DMPManager {
  private DMPDao dmpDao;
  private DmpSourceDetector sourceDetector;
  private TransactionTemplate newTransaction;

  public DMPManagerImpl(@Autowired DMPDao dmpDao) {
    super(dmpDao);
    this.dmpDao = dmpDao;
  }

  @Autowired
  void setSourceDetector(DmpSourceDetector sourceDetector) {
    this.sourceDetector = sourceDetector;
  }

  @Autowired
  void setTransactionManager(PlatformTransactionManager transactionManager) {
    this.newTransaction = new TransactionTemplate(transactionManager);
    // its own transaction, so a failed save cannot fail the caller's read
    this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  @Override
  public List<DMPUser> findDMPsForUser(User subject) {
    return dmpDao.findDMPsForUser(subject);
  }

  @Override
  public List<DMPUser> detectMissingSources(User subject) {
    List<DMPUser> plans = dmpDao.findDMPsForUser(subject);
    for (DMPUser plan : plans) {
      if (!plan.hasKnownSource()) {
        adoptDetectedSource(plan);
      }
    }
    return plans;
  }

  private void adoptDetectedSource(DMPUser plan) {
    DMPSource detected = sourceDetector.detect(plan);
    if (detected == DMPSource.UNKNOWN) {
      return;
    }
    try {
      // the read's own transaction must not write the row as well
      dmpDao.detach(plan);
      newTransaction.executeWithoutResult(
          status -> dmpDao.get(plan.getId()).adoptSourceIfUnknown(detected));
      // only once saved, so the export screen promises what write-back will read
      plan.adoptSourceIfUnknown(detected);
    } catch (RuntimeException e) {
      log.warn("Couldn't save the detected source {} of plan {}", detected, plan.getId(), e);
    }
  }

  @Override
  public boolean hasPlanAdoptingConfirmedSource(String dmpId, User user, DMPSource platform) {
    Optional<PlanMatch> match = findPlanFrom(dmpId, user, platform);
    match
        .filter(found -> found.confirmed() && !found.plan().hasKnownSource())
        .ifPresent(
            found -> {
              found.plan().adoptSourceIfUnknown(platform);
              dmpDao.save(found.plan());
            });
    return match.isPresent();
  }

  /**
   * The newest plan from {@code platform}; failing that, the newest plan with no recorded source
   * whose stored file does not show it came from another platform.
   */
  private Optional<PlanMatch> findPlanFrom(String dmpId, User user, DMPSource platform) {
    List<DMPUser> plans = dmpDao.findAllByDmpId(dmpId, user);
    Optional<PlanMatch> fromPlatform =
        plans.stream()
            .filter(plan -> plan.getSource() == platform)
            .findFirst()
            .map(plan -> new PlanMatch(plan, true));
    if (fromPlatform.isPresent()) {
      return fromPlatform;
    }
    for (DMPUser plan : plans) {
      if (plan.hasKnownSource()) {
        continue;
      }
      DMPSource detected = sourceDetector.detect(plan);
      if (detected == platform || detected == DMPSource.UNKNOWN) {
        return Optional.of(new PlanMatch(plan, detected == platform));
      }
    }
    return Optional.empty();
  }

  /** A plan found for an import, and whether its platform is recorded or shown by its file. */
  private record PlanMatch(DMPUser plan, boolean confirmed) {}

  @Override
  public DMPUser saveImportedPlan(User user, DmpDto imported, EcatDocumentFile file) {
    return saveImportedPlan(user, imported, file, List.of(), plan -> {});
  }

  @Override
  public DMPUser saveImportedPlan(
      User user,
      DmpDto imported,
      EcatDocumentFile file,
      List<String> formerIds,
      Consumer<DMPUser> updateExisting) {
    DMPSource platform = imported.getSource();
    dmpDao.lockPlansOf(user);
    Optional<DMPUser> existing =
        Stream.concat(Stream.of(imported.getDmpId()), formerIds.stream())
            .map(id -> findPlanFrom(id, user, platform))
            .flatMap(Optional::stream)
            .findFirst()
            .map(PlanMatch::plan);
    DMPUser plan;
    if (existing.isPresent()) {
      plan = existing.get();
      plan.setDmpId(imported.getDmpId());
      plan.adoptSourceIfUnknown(platform);
      updateExisting.accept(plan);
    } else {
      plan = new DMPUser(user, imported);
    }
    if (file != null) {
      plan.setDmpDownloadFile(file);
    }
    return dmpDao.save(plan);
  }

  @Override
  public List<DMPUser> findDMPsByFile(User subject, Long ecatDocument_id) {
    return dmpDao.findDMPsByFile(subject, ecatDocument_id);
  }
}
