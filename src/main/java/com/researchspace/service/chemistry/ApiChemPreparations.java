package com.researchspace.service.chemistry;

import com.researchspace.model.User;
import com.researchspace.service.PreparedChemData;
import com.researchspace.service.PreparedFieldContent;
import com.researchspace.service.PreparedFieldContent.PendingChemElement;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;

/**
 * The chemistry preparations of one API write, made outside any transaction. Each chemistry file is
 * prepared once, however many fields or markers reference it. Thread-safe, so markers can be
 * prepared on parallel threads.
 *
 * <p>The first reference of a file to be saved persists the prepared element; every later reference
 * copies that element. {@link #withRepeatCopies} prepares the conversion such a copy needs, so the
 * save transaction makes no chemistry-service call for it.
 */
@Slf4j
public class ApiChemPreparations {

  private final ApiChemElementPreparer preparer;
  private final User user;
  private final ConcurrentMap<Long, CompletableFuture<PreparedChemData>> byFile =
      new ConcurrentHashMap<>();

  public ApiChemPreparations(ApiChemElementPreparer preparer, User user) {
    this.preparer = preparer;
    this.user = user;
  }

  /**
   * Prepares {@code chemistryFileId}, or returns the preparation already made for it in this write.
   * A failed preparation is not kept, so a later reference tries again.
   */
  public PreparedChemData prepare(long chemistryFileId) {
    CompletableFuture<PreparedChemData> mine = new CompletableFuture<>();
    CompletableFuture<PreparedChemData> existing = byFile.putIfAbsent(chemistryFileId, mine);
    if (existing != null) {
      return existing.join();
    }
    try {
      mine.complete(preparer.prepare(chemistryFileId, user));
    } catch (RuntimeException e) {
      byFile.remove(chemistryFileId, mine);
      mine.completeExceptionally(e);
      throw e;
    }
    return mine.join();
  }

  /**
   * Adds the prepared repeat copy to every pending element of a file referenced more than once in
   * {@code contentByFieldId}. If the conversion fails, the pending elements are left as they are
   * and the save converts in its transaction, as before.
   *
   * @return the same field order, with updated pending elements
   */
  public Map<Long, PreparedFieldContent> withRepeatCopies(
      Map<Long, PreparedFieldContent> contentByFieldId) {
    Map<Long, Long> referencesByFile =
        contentByFieldId.values().stream()
            .flatMap(content -> content.pendingChem().stream())
            .collect(
                Collectors.groupingBy(PendingChemElement::chemistryFileId, Collectors.counting()));
    Map<Long, PreparedChemData> repeated = new HashMap<>();
    for (PendingChemElement pending : allPending(contentByFieldId)) {
      long fileId = pending.chemistryFileId();
      if (referencesByFile.get(fileId) > 1 && !repeated.containsKey(fileId)) {
        repeated.put(fileId, withRepeatCopy(pending.data()));
      }
    }
    if (repeated.isEmpty()) {
      return contentByFieldId;
    }
    Function<PendingChemElement, PendingChemElement> update =
        pending ->
            repeated.containsKey(pending.chemistryFileId())
                ? new PendingChemElement(
                    pending.token(),
                    pending.chemistryFileId(),
                    repeated.get(pending.chemistryFileId()))
                : pending;
    Map<Long, PreparedFieldContent> updated = new LinkedHashMap<>();
    contentByFieldId.forEach(
        (fieldId, content) ->
            updated.put(
                fieldId,
                new PreparedFieldContent(
                    content.content(), content.pendingChem().stream().map(update).toList())));
    return updated;
  }

  private static List<PendingChemElement> allPending(Map<Long, PreparedFieldContent> contents) {
    return contents.values().stream().flatMap(content -> content.pendingChem().stream()).toList();
  }

  private PreparedChemData withRepeatCopy(PreparedChemData data) {
    try {
      return preparer.withRepeatCopy(data);
    } catch (RuntimeException e) {
      log.warn(
          "Could not prepare the repeat copy of chemistry file {}; the save will convert it",
          data.chemistryFileId(),
          e);
      return data;
    }
  }
}
