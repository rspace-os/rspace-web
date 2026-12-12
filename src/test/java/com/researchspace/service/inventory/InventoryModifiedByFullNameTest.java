package com.researchspace.service.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.Constants;
import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.api.v1.model.ApiSample;
import com.researchspace.api.v1.model.ApiSampleInfo;
import com.researchspace.api.v1.model.ApiSampleSearchResult;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.api.v1.model.ApiSubSample;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.inventory.Sample;
import com.researchspace.testutils.SpringTransactionalTest;
import java.util.HashMap;
import java.util.Map;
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
  private Group group;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    pi = createNamedUser("pi", "Pia", "Ingram", Constants.PI_ROLE);
    member1 = createNamedUser("m1", "Milo", "Okafor", Constants.USER_ROLE);
    member2 = createNamedUser("m2", "Mara", "Tanaka", Constants.USER_ROLE);
    group = createGroup("group", pi);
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
    Map<String, String> expectedModifierByName = new HashMap<>();
    expectedModifierByName.put("piSample", pi.getUsername());
    expectedModifierByName.put("m1Sample", member1.getUsername());
    expectedModifierByName.put("m2Sample", member2.getUsername());
    Map<String, String> expectedFullNames =
        Map.of(
            pi.getUsername(), "Pia Ingram",
            member1.getUsername(), "Milo Okafor",
            member2.getUsername(), "Mara Tanaka");
    for (ApiSampleInfo sample : cold[0].getSamples()) {
      String expectedModifier =
          expectedModifierByName.get(sample.getName().replaceAll("-\\d+$", ""));
      assertEquals(expectedModifier, sample.getModifiedBy(), sample.getName());
      assertEquals(
          expectedFullNames.get(expectedModifier),
          sample.getModifiedByFullName(),
          sample.getName());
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
    assertNull(cacheManager.getCache(FULL_NAME_CACHE).get(outsider.getUsername()));
  }

  @Test
  public void limitedViewOfAnotherUsersSampleSkipsTheNameLookup() {
    User formerMember = createNamedUser("fm", "Fern", "Moss", Constants.USER_ROLE);
    addUsersToGroup(pi, group, formerMember);
    ApiContainer piContainer = createBasicContainerForUser(pi, "pi's container");
    ApiSampleWithFullSubSamples formerMemberSample = new ApiSampleWithFullSubSamples();
    ApiSubSample subSample = new ApiSubSample("former member's subsample");
    subSample.setParentContainer(piContainer);
    formerMemberSample.getSubSamples().add(subSample);
    Long sampleId = sampleApiMgr.createNewApiSample(formerMemberSample, formerMember).getId();
    logoutAndLoginAs(pi);
    grpMgr.removeUserFromGroup(formerMember.getUsername(), group.getId(), pi);
    cacheManager.getCache(FULL_NAME_CACHE).clear();

    ApiSample[] seenByPi = new ApiSample[1];
    entityStatisticsFor(
        User.class, () -> seenByPi[0] = sampleApiMgr.getApiSampleById(sampleId, pi));

    assertTrue(seenByPi[0].isClearedForLimitedView());
    assertNull(seenByPi[0].getModifiedBy());
    assertNull(seenByPi[0].getModifiedByFullName());
    assertEquals(0, fullNameQueryCount());
    assertNull(cacheManager.getCache(FULL_NAME_CACHE).get(formerMember.getUsername()));
  }

  private User createNamedUser(String prefix, String firstName, String lastName, String role) {
    User user = createAndSaveUserIfNotExists(getRandomAlphabeticString(prefix), role);
    user.setFirstName(firstName);
    user.setLastName(lastName);
    user = userMgr.save(user);
    initialiseContentWithEmptyContent(user);
    return user;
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
