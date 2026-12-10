package com.researchspace.service.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.Constants;
import com.researchspace.api.v1.model.ApiSample;
import com.researchspace.api.v1.model.ApiSampleInfo;
import com.researchspace.api.v1.model.ApiSampleSearchResult;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.inventory.Sample;
import com.researchspace.testutils.SpringTransactionalTest;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;

public class InventoryModifiedByFullNameTest extends SpringTransactionalTest {

  private static final String FULL_NAME_CACHE = "com.researchspace.model.User.fullName";
  private static final String FULL_NAME_QUERY =
      "select firstName, lastName from User where username = :username";

  private @Autowired CacheManager cacheManager;

  private User pi;
  private User member1;
  private User member2;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    pi = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    member1 = createAndSaveUserIfNotExists(getRandomAlphabeticString("m1"));
    member2 = createAndSaveUserIfNotExists(getRandomAlphabeticString("m2"));
    for (User user : List.of(pi, member1, member2)) {
      initialiseContentWithEmptyContent(user);
    }
    Group group = createGroup("group", pi);
    addUsersToGroup(pi, group, member1, member2);
  }

  @Test
  public void listingRunsOneNameQueryPerDistinctModifierWhenColdAndNoneWhenWarm() {
    createMultipleSamplesForUser("piSample", 7, pi);
    createMultipleSamplesForUser("m1Sample", 7, member1);
    createMultipleSamplesForUser("m2Sample", 6, member2);
    cacheManager.getCache(FULL_NAME_CACHE).clear();

    ApiSampleSearchResult[] cold = new ApiSampleSearchResult[1];
    entityStatisticsFor(User.class, () -> cold[0] = listAllSamplesAs(pi));
    assertEquals(3, fullNameQueryCount());

    assertThat(cold[0].getSamples()).hasSize(20);
    Map<String, String> expectedNames =
        List.of(pi, member1, member2).stream()
            .collect(Collectors.toMap(User::getUsername, User::getFullName));
    for (ApiSampleInfo sample : cold[0].getSamples()) {
      assertEquals(expectedNames.get(sample.getModifiedBy()), sample.getModifiedByFullName());
    }

    entityStatisticsFor(User.class, () -> listAllSamplesAs(pi));
    assertEquals(0, fullNameQueryCount());
  }

  @Test
  public void publicViewOfAnotherUsersSampleSkipsTheNameLookup() {
    User outsider = createAndSaveUserIfNotExists(getRandomAlphabeticString("out"));
    initialiseContentWithEmptyContent(outsider);
    ApiSampleWithFullSubSamples outsiderSample = createBasicSampleForUser(outsider);
    cacheManager.getCache(FULL_NAME_CACHE).clear();

    ApiSample[] seenByPi = new ApiSample[1];
    entityStatisticsFor(
        User.class, () -> seenByPi[0] = sampleApiMgr.getApiSampleById(outsiderSample.getId(), pi));

    assertTrue(seenByPi[0].isClearedForPublicView());
    assertNull(seenByPi[0].getModifiedBy());
    assertNull(seenByPi[0].getModifiedByFullName());
    assertEquals(0, fullNameQueryCount());
  }

  private ApiSampleSearchResult listAllSamplesAs(User user) {
    PaginationCriteria<Sample> pgCrit = PaginationCriteria.createDefaultForClass(Sample.class);
    pgCrit.setGetAllResults();
    return sampleApiMgr.getSamplesForUser(pgCrit, null, null, user);
  }

  private long fullNameQueryCount() {
    Statistics stats = sessionFactory.getStatistics();
    return stats.getQueryStatistics(FULL_NAME_QUERY).getExecutionCount();
  }
}
