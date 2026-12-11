package com.researchspace.service.inventory;

import static com.researchspace.core.testutil.CoreTestUtils.getRandomName;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.axiope.search.InventorySearchConfig.InventorySearchDeletedOption;
import com.axiope.search.InventorySearchConfig.InventorySearchType;
import com.axiope.search.SearchUtils;
import com.researchspace.Constants;
import com.researchspace.api.v1.auth.ApiRuntimeException;
import com.researchspace.api.v1.model.ApiBarcode;
import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.api.v1.model.ApiContainerInfo;
import com.researchspace.api.v1.model.ApiContainerInfo.ApiContainerGridLayoutConfig;
import com.researchspace.api.v1.model.ApiContainerLocation;
import com.researchspace.api.v1.model.ApiContainerLocationWithContent;
import com.researchspace.api.v1.model.ApiExtraField;
import com.researchspace.api.v1.model.ApiExtraField.ExtraFieldTypeEnum;
import com.researchspace.api.v1.model.ApiInstrument;
import com.researchspace.api.v1.model.ApiInventoryEditLock;
import com.researchspace.api.v1.model.ApiInventoryEditLock.ApiInventoryEditLockStatus;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo.ApiGroupInfoWithSharedFlag;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo.ApiInventorySharingMode;
import com.researchspace.api.v1.model.ApiInventorySearchResult;
import com.researchspace.api.v1.model.ApiSample;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.api.v1.model.ApiSubSample;
import com.researchspace.api.v1.model.ApiUser;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SortOrder;
import com.researchspace.core.util.imageutils.ImageUtils;
import com.researchspace.model.FileProperty;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.events.InventoryAccessEvent;
import com.researchspace.model.events.InventoryCreationEvent;
import com.researchspace.model.events.InventoryDeleteEvent;
import com.researchspace.model.events.InventoryEditingEvent;
import com.researchspace.model.events.InventoryMoveEvent;
import com.researchspace.model.events.InventoryRestoreEvent;
import com.researchspace.model.events.InventoryTransferEvent;
import com.researchspace.model.inventory.Container;
import com.researchspace.model.inventory.Container.ContainerType;
import com.researchspace.model.inventory.Container.GridLayoutAxisLabelEnum;
import com.researchspace.model.inventory.ContainerLocation;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.inventory.InventoryRecord.InventoryRecordType;
import com.researchspace.model.inventory.SubSample;
import com.researchspace.service.impl.ContentInitializerForDevRunManager;
import com.researchspace.service.inventory.impl.InventoryEditLockTracker;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.SpringTransactionalTest;
import jakarta.ws.rs.NotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;

public class ContainerApiManagerTest extends SpringTransactionalTest {

  private @Autowired InventoryEditLockTracker invLockTracker;
  private ApplicationEventPublisher mockPublisher;
  User testUser;

  @BeforeEach
  public void setUp() {
    testUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithExampleContent(testUser);

    // publisher setup must be last in setUp() so that no events are already detected
    mockPublisher = Mockito.mock(ApplicationEventPublisher.class);
    containerApiMgr.setPublisher(mockPublisher);
  }

  @Test
  public void defaultDevProfileContainerRetrieval() {

    // get top containers, with default pagination criteria (name desc ordering)
    PaginationCriteria<Container> pgCrit =
        PaginationCriteria.createDefaultForClass(Container.class);
    ISearchResults<ApiContainerInfo> defaultContainerResult =
        containerApiMgr.getTopContainersForUser(pgCrit, null, null, testUser);
    assertEquals(2, defaultContainerResult.getTotalHits().intValue());
    assertThat(defaultContainerResult.getResults()).hasSize(2);
    assertEquals(
        ContentInitializerForDevRunManager.EXAMPLE_TOP_LIST_CONTAINER_NAME,
        defaultContainerResult.getResults().get(0).getName());
    assertEquals(
        ContentInitializerForDevRunManager.EXAMPLE_TOP_IMAGE_CONTAINER_NAME,
        defaultContainerResult.getResults().get(1).getName());
    assertEquals(0, defaultContainerResult.getPageNumber().intValue());

    // top-containers query is filling additional fields
    ApiContainerInfo listContainerInfo = defaultContainerResult.getResults().get(0);
    assertEquals(null, listContainerInfo.getParentLocation()); // no direct parent for top container
    assertEquals(
        null, listContainerInfo.getParentContainer()); // no direct parent for top container
    assertEquals(testUser.getFullName(), listContainerInfo.getModifiedByFullName());
    assertEquals(3, listContainerInfo.getContentSummary().getTotalCount());
    assertEquals(0, listContainerInfo.getContentSummary().getSubSampleCount());
    assertEquals(3, listContainerInfo.getContentSummary().getContainerCount());
    assertNull(listContainerInfo.getLocationsCount());

    Long listContainerId = listContainerInfo.getId();
    Container topListContainer = containerApiMgr.getContainerById(listContainerId, testUser);
    assertEquals(
        ContentInitializerForDevRunManager.EXAMPLE_TOP_LIST_CONTAINER_NAME,
        topListContainer.getName());
    assertTrue(topListContainer.isListLayoutContainer());
    assertEquals(3, topListContainer.getContentCount());
    Long imageContainerId = defaultContainerResult.getResults().get(1).getId();
    Container topImageContainer = containerApiMgr.getContainerById(imageContainerId, testUser);
    assertEquals(
        ContentInitializerForDevRunManager.EXAMPLE_TOP_IMAGE_CONTAINER_NAME,
        topImageContainer.getName());
    assertNotNull(topImageContainer.getId());
    assertEquals(0, topImageContainer.getContentCount());
    assertNotNull(topImageContainer.getImageFileProperty());
    assertNotNull(topImageContainer.getThumbnailFileProperty());
    assertTrue(topImageContainer.isImageLayoutContainer());
    assertThat(topImageContainer.getAttachedFiles()).hasSize(1);
    assertEquals(
        ContentInitializerForDevRunManager.EXAMPLE_TOP_IMAGE_CONTAINER_ATTACHMENT_NAME,
        topImageContainer.getAttachedFiles().get(0).getFileName());

    // that's somehow still reacheable through spring transactional test, even with lazy
    // initialization
    assertThat(topListContainer.getLocations()).hasSize(3);
    assertThat(topListContainer.getStoredContainers()).hasSize(3);
    Container subcontainer1A = topListContainer.getStoredContainers().get(0);
    assertThat(subcontainer1A.getStoredContainers()).hasSize(3);
    Container subcontainer1B = topListContainer.getStoredContainers().get(1);
    assertThat(subcontainer1B.getStoredContainers()).isEmpty();
    assertTrue(subcontainer1B.isGridLayoutContainer());
    Container subcontainer1C = topListContainer.getStoredContainers().get(2);
    assertThat(subcontainer1C.getStoredContainers()).isEmpty();
    assertTrue(subcontainer1B.isGridLayoutContainer());

    // get top containers ordered by global id desc
    pgCrit.setOrderBy(SearchUtils.ORDER_BY_GLOBAL_ID);
    defaultContainerResult = containerApiMgr.getTopContainersForUser(pgCrit, null, null, testUser);
    assertEquals(2, defaultContainerResult.getTotalHits().intValue());
    assertThat(defaultContainerResult.getResults()).hasSize(2);
    assertEquals(
        "4-drawer storage unit (image container)",
        defaultContainerResult.getResults().get(0).getName());
    assertEquals(
        "storage shelf #1 (list container)", defaultContainerResult.getResults().get(1).getName());
    assertEquals(0, defaultContainerResult.getPageNumber().intValue());

    clearSessionAndEvictAll();

    // get specific container by id
    ApiContainer retrievedSubContainer =
        containerApiMgr.getApiContainerById(subcontainer1A.getId(), testUser);
    assertNotNull(retrievedSubContainer);
    assertNotNull(retrievedSubContainer.getId());
    assertEquals("box #1 (list container)", retrievedSubContainer.getName());
    assertEquals(4, retrievedSubContainer.getContentSummary().getTotalCount());
    assertThat(retrievedSubContainer.getLocations()).hasSize(4);

    // stored items should be initialized
    ApiInventoryRecordInfo subSubcontainer =
        retrievedSubContainer.getLocations().get(0).getContent();
    assertNotNull(subSubcontainer);
    assertNotNull(subSubcontainer.getId());
    assertEquals("box A (list container)", subSubcontainer.getName());

    // last item is a subsample
    ApiInventoryRecordInfo subsample = retrievedSubContainer.getLocations().get(3).getContent();
    assertNotNull(subsample);
    assertNotNull(subsample.getId());
    assertEquals("Basic Sample.01", subsample.getName());

    // check subsubcontainer parents
    ApiContainer retrievedSubSubContainer =
        containerApiMgr.getApiContainerById(subSubcontainer.getId(), testUser);
    assertNotNull(retrievedSubSubContainer);
    assertThat(retrievedSubSubContainer.getParentContainers()).hasSize(2);
    assertEquals(
        subcontainer1A.getId(), retrievedSubSubContainer.getParentContainers().get(0).getId());
    assertEquals(
        topListContainer.getId(), retrievedSubSubContainer.getParentContainers().get(1).getId());
  }

  @Test
  public void containerVisibilityWithinGroup() {

    // create new users, and containers
    User pi = createAndSaveUserIfNotExists("pi" + getRandomName(8), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(pi);
    ApiContainer piContainer = createBasicContainerForUser(pi, "pi's cont");
    moveContainerToTopLevel(piContainer, pi);

    // create subsample within pi's container
    ApiSampleWithFullSubSamples piApiSample = new ApiSampleWithFullSubSamples();
    ApiSubSample piSubSample = new ApiSubSample("pi's subsample");
    piSubSample.setParentContainer(piContainer);
    piApiSample.getSubSamples().add(piSubSample);
    sampleApiMgr.createNewApiSample(piApiSample, pi);

    // check visibility within a group
    Group group = createGroup(getRandomName(8), pi);
    addUsersToGroup(pi, group, testUser);

    // create user's subsample within pi's container
    ApiSampleWithFullSubSamples userApiSample = new ApiSampleWithFullSubSamples();
    ApiSubSample userSubSample = new ApiSubSample("user's subsample");
    userSubSample.setParentContainer(piContainer);
    userApiSample.getSubSamples().add(userSubSample);
    sampleApiMgr.createNewApiSample(userApiSample, testUser);

    ISearchResults<ApiContainerInfo> userContainersResult =
        containerApiMgr.getTopContainersForUser(
            PaginationCriteria.createDefaultForClass(Container.class), null, null, testUser);
    assertEquals(3, userContainersResult.getTotalHits());
    assertEquals(
        ContentInitializerForDevRunManager.EXAMPLE_TOP_LIST_CONTAINER_NAME,
        userContainersResult.getResults().get(0).getName());
    ApiContainerInfo piContainerInfo = userContainersResult.getResults().get(1);
    assertEquals("pi's cont", piContainerInfo.getName());
    assertEquals(2, piContainerInfo.getContentSummary().getTotalCount());
    assertEquals(
        ContentInitializerForDevRunManager.EXAMPLE_TOP_IMAGE_CONTAINER_NAME,
        userContainersResult.getResults().get(2).getName());
    assertThat(piContainerInfo.getPermittedActions()).hasSize(2);

    // can limit to just pi's containers
    userContainersResult =
        containerApiMgr.getTopContainersForUser(
            PaginationCriteria.createDefaultForClass(Container.class),
            pi.getUsername(),
            null,
            testUser);
    assertEquals(1, userContainersResult.getTotalHits());
    assertEquals("pi's cont", userContainersResult.getResults().get(0).getName());

    // user can also search content of pi's container
    ApiInventorySearchResult containerContent =
        containerApiMgr.searchForContentOfContainer(
            piContainer.getId(),
            null,
            null,
            PaginationCriteria.createDefaultForClass(InventoryRecord.class),
            testUser);
    assertThat(containerContent.getRecords()).hasSize(2);
    // ... and limit the search to particular owner
    containerContent =
        containerApiMgr.searchForContentOfContainer(
            piContainer.getId(),
            testUser.getUsername(),
            null,
            PaginationCriteria.createDefaultForClass(InventoryRecord.class),
            testUser);
    assertThat(containerContent.getRecords()).hasSize(1);
    assertEquals("user's subsample", containerContent.getRecords().get(0).getName());

    // check visibility as a pi
    ISearchResults<ApiContainerInfo> piContainersResult =
        containerApiMgr.getTopContainersForUser(
            PaginationCriteria.createDefaultForClass(Container.class), null, null, pi);
    assertEquals(3, piContainersResult.getTotalHits());
    assertEquals(
        ContentInitializerForDevRunManager.EXAMPLE_TOP_LIST_CONTAINER_NAME,
        piContainersResult.getResults().get(0).getName());
    assertEquals("pi's cont", piContainersResult.getResults().get(1).getName());
    assertThat(piContainersResult.getResults().get(1).getPermittedActions()).hasSize(3);
    assertEquals(
        ContentInitializerForDevRunManager.EXAMPLE_TOP_IMAGE_CONTAINER_NAME,
        piContainersResult.getResults().get(2).getName());
  }

  @Test
  public void topContainerVisibilityInWhitelistedGroup() {
    // create users and two groups
    User pi1 = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    User pi2 = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi2"), Constants.PI_ROLE);
    User user1 = createAndSaveUserIfNotExists(getRandomAlphabeticString("user1"));
    User user2 = createAndSaveUserIfNotExists(getRandomAlphabeticString("user2"));
    User user3 = createAndSaveUserIfNotExists(getRandomAlphabeticString("user3"));
    User user4 = createAndSaveUserIfNotExists(getRandomAlphabeticString("user4"));
    initialiseContentWithEmptyContent(pi1, pi2, user1, user2, user3, user4);

    Group groupA = createGroup("groupA", pi1);
    addUsersToGroup(pi1, groupA, user1, user2);
    Group groupB = createGroup("groupB", pi2);
    addUsersToGroup(pi2, groupB, user3, user4);

    // create top-level containers owned by user1, whitelisted just for groupB
    ApiContainer user1Container = createBasicContainerForUser(user1, "user1 cont", List.of(groupB));
    assertNotNull(user1Container.getGlobalId());
    assertEquals(ApiInventorySharingMode.WHITELIST, user1Container.getSharingMode());
    moveContainerToTopLevel(user1Container, user1);
    // create top-level container owned by user3, group-shared by default
    ApiContainer user3Container = createBasicContainerForUser(user3, "user3 cont");
    assertNotNull(user3Container.getGlobalId());
    assertEquals(ApiInventorySharingMode.OWNER_GROUPS, user3Container.getSharingMode());
    moveContainerToTopLevel(user3Container, user3);
    // create top-level container owned by user4, whitelisted as private
    ApiContainer user4Container =
        createBasicContainerForUser(user4, "user4 private cont", List.of());
    assertNotNull(user4Container.getGlobalId());
    assertEquals(ApiInventorySharingMode.WHITELIST, user4Container.getSharingMode());
    moveContainerToTopLevel(user4Container, user4);

    // user1 should find own container
    ISearchResults<ApiContainerInfo> topContainerResults =
        containerApiMgr.getTopContainersForUser(
            PaginationCriteria.createDefaultForClass(Container.class), null, null, user1);
    assertEquals(1, topContainerResults.getTotalHits());
    assertEquals(
        user1Container.getGlobalId(), topContainerResults.getResults().get(0).getGlobalId());

    // user2 is in groupA, should see no containers
    topContainerResults =
        containerApiMgr.getTopContainersForUser(
            PaginationCriteria.createDefaultForClass(Container.class), null, null, user2);
    assertEquals(0, topContainerResults.getTotalHits());

    // user3 is in groupB, should see own container and user1's which is whitelisted for groupB
    topContainerResults =
        containerApiMgr.getTopContainersForUser(
            PaginationCriteria.createDefaultForClass(Container.class), null, null, user3);
    assertEquals(2, topContainerResults.getTotalHits());
    assertEquals(
        user3Container.getGlobalId(), topContainerResults.getResults().get(0).getGlobalId());
    assertEquals(
        user1Container.getGlobalId(), topContainerResults.getResults().get(1).getGlobalId());

    // user4 is in groupB, should see own private container, user3's which is group-shared, and
    // user1's which is whitelisted for groupB
    topContainerResults =
        containerApiMgr.getTopContainersForUser(
            PaginationCriteria.createDefaultForClass(Container.class), null, null, user4);
    assertEquals(3, topContainerResults.getTotalHits());
    assertEquals(
        user4Container.getGlobalId(), topContainerResults.getResults().get(0).getGlobalId());
    assertEquals(
        user3Container.getGlobalId(), topContainerResults.getResults().get(1).getGlobalId());
    assertEquals(
        user1Container.getGlobalId(), topContainerResults.getResults().get(2).getGlobalId());

    // pi1 should see user1's container, because they are the user1's PI
    topContainerResults =
        containerApiMgr.getTopContainersForUser(
            PaginationCriteria.createDefaultForClass(Container.class), null, null, pi1);
    assertEquals(1, topContainerResults.getTotalHits());
    assertEquals(
        user1Container.getGlobalId(), topContainerResults.getResults().get(0).getGlobalId());

    // pi2 should see user3's and user4's container, because they are PI of their group, and user1's
    // container, as it's whitelisted
    topContainerResults =
        containerApiMgr.getTopContainersForUser(
            PaginationCriteria.createDefaultForClass(Container.class), null, null, pi2);
    assertEquals(3, topContainerResults.getTotalHits());
    assertEquals(
        user4Container.getGlobalId(), topContainerResults.getResults().get(0).getGlobalId());
    assertEquals(
        user3Container.getGlobalId(), topContainerResults.getResults().get(1).getGlobalId());
    assertEquals(
        user1Container.getGlobalId(), topContainerResults.getResults().get(2).getGlobalId());
  }

  @Test
  public void containerDuplicationWithinGroup() {
    // create pi with a container, and a group with test user
    User pi = createAndSaveUserIfNotExists("pi" + getRandomName(8), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(pi);
    ApiContainer piContainer = createBasicContainerForUser(pi, "pi's cont");
    moveContainerToTopLevel(piContainer, pi);
    Group group = createGroup("group", pi);
    addUsersToGroup(pi, group, testUser);

    // user can duplicate pi's container, copy will be placed at user's workbench
    ApiContainer testUserWorkbench = getWorkbenchForUser(testUser);
    ApiContainer copiedPiContainer = containerApiMgr.duplicate(piContainer.getId(), testUser);
    assertEquals(
        testUserWorkbench.getGlobalId(), copiedPiContainer.getParentContainer().getGlobalId());
    assertEquals("pi's cont_COPY", copiedPiContainer.getName());
    assertEquals(testUser.getUsername(), copiedPiContainer.getCreatedBy());
    assertEquals(testUser.getUsername(), copiedPiContainer.getModifiedBy());
    assertEquals(
        testUser.getUsername(), copiedPiContainer.getOwner().getUsername()); // user owns the copy
  }

  @Test
  public void containerVisibilityOutsideGroup() {

    // create a pi
    User pi = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(pi);

    // create user who'll be moved outside group, with subsample inside pi's container
    User otherUser = createAndSaveUserIfNotExists("other");
    initialiseContentWithEmptyContent(otherUser);

    // create a group
    Group group = createGroup("group", pi);
    addUsersToGroup(pi, group, testUser, otherUser);

    // create two containers, and user's subsample inside one of them
    ApiContainer piContainer1 = createBasicContainerForUser(pi, "pi's cont 1");
    ApiContainer piContainer2 = createBasicContainerForUser(pi, "pi's cont 2");

    ApiSampleWithFullSubSamples userApiSample = new ApiSampleWithFullSubSamples();
    ApiSubSample userSubSample = new ApiSubSample("user's subsample");
    userSubSample.setParentContainer(piContainer1);
    userApiSample.getSubSamples().add(userSubSample);
    sampleApiMgr.createNewApiSample(userApiSample, testUser);

    // create other user's subsample in one of pi's containers
    ApiSampleWithFullSubSamples otherApiSample = new ApiSampleWithFullSubSamples();
    ApiSubSample otherSubSample = new ApiSubSample("other user's subsample");
    otherSubSample.setParentContainer(piContainer1);
    otherApiSample.getSubSamples().add(otherSubSample);
    sampleApiMgr.createNewApiSample(otherApiSample, otherUser);

    // remove other user from group
    logoutAndLoginAs(pi);
    grpMgr.removeUserFromGroup(otherUser.getUsername(), group.getId(), pi);

    /*
     *  check visibility for "pi" user
     */

    // pi can see both subsamples when querying the container content
    ApiInventorySearchResult containerContent =
        containerApiMgr.searchForContentOfContainer(
            piContainer1.getId(),
            null,
            null,
            PaginationCriteria.createDefaultForClass(InventoryRecord.class),
            pi);
    assertEquals(2, containerContent.getTotalHits());
    assertEquals("user's subsample", containerContent.getRecords().get(0).getName());
    assertEquals("other user's subsample", containerContent.getRecords().get(1).getName());
    // pi can query for full details of either subsample
    ApiSubSample retrievedTestUserSubSample =
        subSampleApiMgr.getApiSubSampleById(containerContent.getRecords().get(0).getId(), pi);
    assertEquals("user's subsample", retrievedTestUserSubSample.getName());
    ApiSubSample retrievedOtherUserSubSample =
        subSampleApiMgr.getApiSubSampleById(containerContent.getRecords().get(1).getId(), pi);
    assertEquals("other user's subsample", retrievedOtherUserSubSample.getName());
    // pi can also query details of testUser's sample
    ApiSample retrievedTestUserSample =
        sampleApiMgr.getApiSampleById(retrievedTestUserSubSample.getSampleInfo().getId(), pi);
    assertEquals("Generic Sample", retrievedTestUserSample.getName());
    assertFalse(retrievedTestUserSample.isClearedForLimitedView());
    // but for other user's sample they'll just get limited view details
    ApiSample retrievedOtherUserSample =
        sampleApiMgr.getApiSampleById(retrievedOtherUserSubSample.getSampleInfo().getId(), pi);
    assertTrue(retrievedOtherUserSample.isClearedForLimitedView());

    /*
     *  check visibility for "other user"
     */

    // other user can access the container that stores their subsample
    ApiContainer retrievedPiContainer =
        containerApiMgr.getApiContainerById(piContainer1.getId(), otherUser);
    assertEquals("pi's cont 1", retrievedPiContainer.getName());
    assertThat(retrievedPiContainer.getPermittedActions()).hasSize(1);
    // can query that container's content, but just get limited view
    ApiInventorySearchResult containerContentSeenByOtherUser =
        containerApiMgr.searchForContentOfContainer(
            piContainer1.getId(),
            null,
            null,
            PaginationCriteria.createDefaultForClass(InventoryRecord.class),
            otherUser);
    assertEquals(2, containerContentSeenByOtherUser.getTotalHits());
    assertEquals("user's subsample", containerContentSeenByOtherUser.getRecords().get(0).getName());
    assertTrue(containerContentSeenByOtherUser.getRecords().get(0).isClearedForLimitedView());
    assertEquals(
        "other user's subsample", containerContentSeenByOtherUser.getRecords().get(1).getName());
    assertFalse(containerContentSeenByOtherUser.getRecords().get(1).isClearedForLimitedView());

    // other user also can access only public details of container belonging to pi
    ApiContainer containerAsSeenByOtherUser =
        containerApiMgr.getApiContainerById(piContainer2.getId(), otherUser);
    assertTrue(containerAsSeenByOtherUser.isClearedForPublicView());
    // copy action is also blocked
    Long piContainerId = piContainer2.getId();
    NotFoundException nfe =
        assertThrows(
            NotFoundException.class, () -> containerApiMgr.duplicate(piContainerId, otherUser));
    assertThat(nfe.getMessage())
        .contains("does not exist, or you do not have permission to access it");
  }

  @Test
  public void saveNewApiContainersAndContent() throws IOException {

    ISearchResults<ApiContainerInfo> userContainersResult =
        containerApiMgr.getTopContainersForUser(
            PaginationCriteria.createDefaultForClass(Container.class), null, null, testUser);
    final int intitalCount = userContainersResult.getHits().intValue();

    // create new default container
    ApiContainer toCreate = new ApiContainer();
    final String containerName = getRandomAlphabeticString("cont");
    toCreate.setName(containerName);
    toCreate.setRemoveFromParentContainerRequest(true);
    ApiContainer savedContainer = containerApiMgr.createNewApiContainer(toCreate, testUser);
    verifyCreationEventPublished();

    // create custom sub container inside default container
    ApiContainer newCustomContainer = new ApiContainer();
    newCustomContainer.setName("test name");
    newCustomContainer.setDescription("test description");
    newCustomContainer.setApiTagInfo("test tags");
    List<ApiExtraField> extraFields = new ArrayList<>();
    ApiExtraField extraField = new ApiExtraField();
    extraField.setContent("test extra field content");
    extraFields.add(extraField);
    newCustomContainer.setExtraFields(extraFields);
    newCustomContainer.setParentContainer(savedContainer);
    ApiContainer savedCustomContainer =
        containerApiMgr.createNewApiContainer(newCustomContainer, testUser);
    Mockito.verify(mockPublisher, Mockito.times(2))
        .publishEvent(Mockito.any(InventoryCreationEvent.class));
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(InventoryMoveEvent.class));

    // create subcontainer inside specific locations of a custom container
    ApiContainer newApiSubContainer = new ApiContainer();
    newApiSubContainer.setName("subcontainer");
    newApiSubContainer.setParentContainer(savedCustomContainer);
    containerApiMgr.createNewApiContainer(newApiSubContainer, testUser);
    Mockito.verify(mockPublisher, Mockito.times(3))
        .publishEvent(Mockito.any(InventoryCreationEvent.class));
    Mockito.verify(mockPublisher, Mockito.times(2))
        .publishEvent(Mockito.any(InventoryMoveEvent.class));

    // create (sub)sample inside specific locations of a custom container
    ApiSampleWithFullSubSamples newApiSample = new ApiSampleWithFullSubSamples();
    ApiSubSample newSubSample = new ApiSubSample();
    newSubSample.setParentContainer(savedCustomContainer);
    newApiSample.getSubSamples().add(newSubSample);
    sampleApiMgr.createNewApiSample(newApiSample, testUser);

    // verify created hierarchy
    userContainersResult =
        containerApiMgr.getTopContainersForUser(
            PaginationCriteria.createDefaultForClass(Container.class), null, null, testUser);
    assertEquals(intitalCount + 1, userContainersResult.getHits().intValue());

    Long defaultContainerId =
        userContainersResult.getResults().stream()
            .filter(c -> c.getName().equals(savedContainer.getName()))
            .findFirst()
            .get()
            .getId();
    Container retrievedDefaultContainer =
        containerApiMgr.getContainerById(defaultContainerId, testUser);
    Long retrievedContainerId = retrievedDefaultContainer.getId();
    assertEquals(savedContainer.getId(), retrievedContainerId);
    assertEquals(containerName, retrievedDefaultContainer.getName());
    assertNull(retrievedDefaultContainer.getImageFileProperty());
    assertNull(retrievedDefaultContainer.getThumbnailFileProperty());
    assertEquals(1, retrievedDefaultContainer.getContentCount());
    assertThat(retrievedDefaultContainer.getLocations()).hasSize(1); // auto-created one
    assertThat(retrievedDefaultContainer.getStoredContainers()).hasSize(1);

    Container retrievedCustomContainer = retrievedDefaultContainer.getStoredContainers().get(0);
    Long retrievedCustomContainerId = retrievedCustomContainer.getId();
    assertEquals(savedCustomContainer.getId(), retrievedCustomContainerId);
    assertEquals(newCustomContainer.getName(), retrievedCustomContainer.getName());
    assertEquals(newCustomContainer.getDescription(), retrievedCustomContainer.getDescription());
    assertEquals(newCustomContainer.getDBStringFromTags(), retrievedCustomContainer.getTags());
    assertThat(retrievedCustomContainer.getActiveExtraFields()).hasSize(1);
    assertThat(retrievedCustomContainer.getLocations()).hasSize(2);
    assertEquals(2, retrievedCustomContainer.getContentCount());

    Container retrievedSubContainer = retrievedCustomContainer.getStoredContainers().get(0);
    assertEquals("subcontainer", retrievedSubContainer.getName());
    assertTrue(retrievedSubContainer.isCanStoreSamples());
    assertTrue(retrievedSubContainer.isCanStoreContainers());
    SubSample retrievedSubSample = retrievedCustomContainer.getStoredSubSamples().get(0);
    assertEquals("Generic Sample.01", retrievedSubSample.getName());

    Mockito.verifyNoMoreInteractions(mockPublisher);
  }

  @Test
  public void updateContainer() throws IOException, InterruptedException {

    // create new default container
    ApiContainer savedContainer =
        containerApiMgr.createNewApiContainer(new ApiContainer(), testUser);
    verifyCreationEventPublished();

    ApiContainer retrievedLocationsContainer =
        containerApiMgr.getApiContainerById(savedContainer.getId(), testUser);
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(InventoryAccessEvent.class));

    // basic fields
    ApiContainer containerUpdates = new ApiContainer();
    containerUpdates.setId(savedContainer.getId());
    containerUpdates.setName("updated name");
    containerUpdates.setDescription("updated description");
    containerUpdates.setApiTagInfo("updated tags");

    // add extra numeric field
    ApiExtraField extraNumeric = new ApiExtraField();
    extraNumeric.setType(ExtraFieldTypeEnum.NUMBER);
    extraNumeric.setContent("3.14");
    extraNumeric.setNewFieldRequest(true);
    containerUpdates.setExtraFields(List.of(extraNumeric));

    // add barcode
    ApiBarcode newBarcode = new ApiBarcode();
    newBarcode.setData("B123");
    newBarcode.setNewBarcodeRequest(true);
    containerUpdates.setBarcodes(List.of(newBarcode));

    Thread.sleep(10); // ensure it's later
    containerApiMgr.updateApiContainer(containerUpdates, testUser);
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(InventoryEditingEvent.class));

    ApiContainer updatedContainer =
        containerApiMgr.getApiContainerById(savedContainer.getId(), testUser);
    assertNotNull(updatedContainer);
    assertEquals(retrievedLocationsContainer.getGlobalId(), updatedContainer.getGlobalId());
    assertEquals("updated name", updatedContainer.getName());
    assertEquals("updated description", updatedContainer.getDescription());
    assertEquals("updated tags", updatedContainer.getDBStringFromTags());
    assertTrue(updatedContainer.isListContainer());
    assertTrue(updatedContainer.getCanStoreContainers());
    assertTrue(
        updatedContainer.getLastModifiedMillis()
            > retrievedLocationsContainer.getLastModifiedMillis());
    assertEquals(testUser.getFullName(), updatedContainer.getModifiedByFullName());
    assertThat(updatedContainer.getExtraFields()).hasSize(1);
    assertThat(updatedContainer.getBarcodes()).hasSize(1);
    assertThat(updatedContainer.getLocations()).isEmpty();
    // the content update bumps the user-facing version
    assertEquals(2L, updatedContainer.getVersion());
    Mockito.verify(mockPublisher, Mockito.times(2))
        .publishEvent(Mockito.any(InventoryAccessEvent.class));

    // change into grid container, with non-default axis labels
    containerUpdates = new ApiContainer();
    containerUpdates.setId(updatedContainer.getId());
    containerUpdates.setGridLayout(
        new ApiContainerGridLayoutConfig(
            12, 24, GridLayoutAxisLabelEnum.ABC, GridLayoutAxisLabelEnum.N123));
    containerApiMgr.updateApiContainer(containerUpdates, testUser);
    Mockito.verify(mockPublisher, Mockito.times(2))
        .publishEvent(Mockito.any(InventoryEditingEvent.class));

    updatedContainer = containerApiMgr.getApiContainerById(savedContainer.getId(), testUser);
    assertThat(updatedContainer.getLocations()).isEmpty();
    assertTrue(updatedContainer.isGridContainer());
    assertTrue(updatedContainer.getCanStoreContainers());
    assertEquals(12, updatedContainer.getGridLayout().getColumnsNumber());
    assertEquals(24, updatedContainer.getGridLayout().getRowsNumber());
    assertEquals(
        GridLayoutAxisLabelEnum.ABC, updatedContainer.getGridLayout().getColumnsLabelType());
    assertEquals(GridLayoutAxisLabelEnum.N123, updatedContainer.getGridLayout().getRowsLabelType());
    Mockito.verify(mockPublisher, Mockito.times(3))
        .publishEvent(Mockito.any(InventoryAccessEvent.class));

    Mockito.verifyNoMoreInteractions(mockPublisher);
  }

  @Test
  public void twoContainerUpdatesInOneTransactionBumpVersionOnce() {
    // RSDEV-1319: Envers writes one revision per entity per transaction, so a second update in
    // the same transaction must not advance the version past the single revision carrying it
    ApiContainer newContainer = createBasicContainerForUser(testUser);

    ApiContainer firstUpdate = new ApiContainer();
    firstUpdate.setId(newContainer.getId());
    firstUpdate.setName("first rename");
    containerApiMgr.updateApiContainer(firstUpdate, testUser);

    ApiContainer secondUpdate = new ApiContainer();
    secondUpdate.setId(newContainer.getId());
    secondUpdate.setName("second rename");
    ApiContainer updatedContainer = containerApiMgr.updateApiContainer(secondUpdate, testUser);

    assertEquals("second rename", updatedContainer.getName());
    assertEquals(2L, updatedContainer.getVersion());
  }

  @Test
  public void updateImageContainerLocations() throws IOException, InterruptedException {

    // create new image container to check location modifications
    ApiContainer newImageContainer = createBasicImageContainerForUser(testUser);
    verifyCreationEventPublished();

    // save image container
    Container savedLocationsContainer =
        containerApiMgr.getContainerById(newImageContainer.getId(), testUser);
    assertTrue(savedLocationsContainer.isImageLayoutContainer());
    assertThat(savedLocationsContainer.getLocations()).hasSize(2);
    assertEquals(2, savedLocationsContainer.getLocationsCount());
    ApiContainer retrievedLocationsContainer =
        containerApiMgr.getApiContainerById(savedLocationsContainer.getId(), testUser);
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(InventoryAccessEvent.class));

    // check saved locations
    ApiContainerLocationWithContent createdLocation1 =
        retrievedLocationsContainer.getLocations().get(0);
    assertEquals(15, createdLocation1.getCoordX());
    assertEquals(25, createdLocation1.getCoordY());
    ApiContainerLocationWithContent createdLocation2 =
        retrievedLocationsContainer.getLocations().get(1);
    assertEquals(25, createdLocation2.getCoordX());
    assertEquals(35, createdLocation2.getCoordY());

    // update locations
    ApiContainer containerUpdates = new ApiContainer();

    // modify first location, delete second one
    containerUpdates.setId(retrievedLocationsContainer.getId());
    final int UPDATED_COORD_X = 11;
    final int UPDATED_COORD_Y = 21;
    createdLocation1.setCoordX(UPDATED_COORD_X);
    createdLocation1.setCoordY(UPDATED_COORD_Y);
    createdLocation2.setDeleteLocationRequest(true);
    containerUpdates.setLocations(Arrays.asList(createdLocation1, createdLocation2));
    containerApiMgr.updateApiContainer(containerUpdates, testUser);
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(InventoryEditingEvent.class));

    ApiContainer updatedContainer =
        containerApiMgr.getApiContainerById(savedLocationsContainer.getId(), testUser);
    assertThat(updatedContainer.getLocations()).hasSize(1);
    assertEquals(1, savedLocationsContainer.getLocationsCount());
    ApiContainerLocationWithContent updatedLocation = updatedContainer.getLocations().get(0);
    assertEquals(UPDATED_COORD_X, updatedLocation.getCoordX());
    assertEquals(UPDATED_COORD_Y, updatedLocation.getCoordY());
    Mockito.verify(mockPublisher, Mockito.times(2))
        .publishEvent(Mockito.any(InventoryAccessEvent.class));

    ApiInventorySearchResult containerChildren =
        containerApiMgr.searchForContentOfContainer(
            savedLocationsContainer.getId(),
            null,
            null,
            PaginationCriteria.createDefaultForClass(InventoryRecord.class),
            testUser);
    assertEquals(0, containerChildren.getTotalHits());

    Mockito.verifyNoMoreInteractions(mockPublisher);
  }

  @Test
  public void verifyUpdateErrors() {

    // create new image container to check location modifications
    ApiContainer newImageContainer = createBasicImageContainerForUser(testUser);
    assertTrue(newImageContainer.getCanStoreSamples());
    assertTrue(newImageContainer.getCanStoreContainers());
    Container savedImageContainer =
        containerApiMgr.getContainerById(newImageContainer.getId(), testUser);

    /*
     *  verify incomplete location update request is rejected
     */
    ApiContainer incorrectUpdate = new ApiContainer();
    ApiContainerLocationWithContent incompleteLocation =
        new ApiContainerLocationWithContent(5, null);
    incompleteLocation.setNewLocationRequest(true);
    incorrectUpdate.setId(savedImageContainer.getId());
    incorrectUpdate.getLocations().add(incompleteLocation);
    NullPointerException npe =
        assertThrows(
            NullPointerException.class,
            () -> containerApiMgr.updateApiContainer(incorrectUpdate, testUser));
    assertEquals("The validated object is null", npe.getMessage());

    ApiContainer updatedImageContainer =
        containerApiMgr.getApiContainerById(savedImageContainer.getId(), testUser);
    assertThat(updatedImageContainer.getLocations()).hasSize(2);

    /*
     * change content flag of a container that already has given content
     */
    // place a subcontainer inside image container
    ApiContainer movingContainer = createBasicContainerForUser(testUser);
    ApiContainer moveUpdate = new ApiContainer();
    moveUpdate.setId(movingContainer.getId());
    moveUpdate.setParentLocation(updatedImageContainer.getLocations().get(0));
    movingContainer = containerApiMgr.updateApiContainer(moveUpdate, testUser);
    assertEquals(
        updatedImageContainer.getGlobalId(), movingContainer.getParentContainer().getGlobalId());

    // place a subsample in another location
    ApiSampleWithFullSubSamples newApiSample = new ApiSampleWithFullSubSamples();
    ApiSubSample newSubSample = new ApiSubSample();
    newSubSample.setParentLocation(updatedImageContainer.getLocations().get(1));
    newApiSample.getSubSamples().add(newSubSample);
    sampleApiMgr.createNewApiSample(newApiSample, testUser);

    // try updating parent container so it can't hold subsamples/subscontainers
    ApiContainer storedContentUpdate = new ApiContainer();
    storedContentUpdate.setId(updatedImageContainer.getId());
    storedContentUpdate.setCanStoreContainers(false);
    IllegalArgumentException iae =
        assertThrows(
            IllegalArgumentException.class,
            () -> containerApiMgr.updateApiContainer(storedContentUpdate, testUser));
    assertEquals(
        "Cannot set canStoreContainers to false, as this container is already storing"
            + " containers",
        iae.getMessage());
    storedContentUpdate.setCanStoreContainers(true);
    storedContentUpdate.setCanStoreSamples(false);
    iae =
        assertThrows(
            IllegalArgumentException.class,
            () -> containerApiMgr.updateApiContainer(storedContentUpdate, testUser));
    assertEquals(
        "Cannot set canStoreSamples to false, as this container is already storing subsamples",
        iae.getMessage());
  }

  @Test
  public void saveNewContainerWithImage() throws IOException {
    // create new default container
    ApiContainer savedContainer =
        containerApiMgr.createNewApiContainer(new ApiContainer(), testUser);
    Long containerId = savedContainer.getId();
    verifyCreationEventPublished();

    // update the container with main image (jpg)
    InputStream imageIS = getClass().getResourceAsStream("/StartUpData/inventory/storage_unit.jpg");
    String jpgBase64 =
        ImageUtils.getBase64DataImageFromImageBytes(IOUtils.toByteArray(imageIS), "jpg");

    ApiContainer mainImageUpdateReq = new ApiContainer();
    mainImageUpdateReq.setId(containerId);
    mainImageUpdateReq.setNewBase64Image(jpgBase64);
    containerApiMgr.updateApiContainer(mainImageUpdateReq, testUser);
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(InventoryEditingEvent.class));

    // update the container with locations image (png)
    InputStream locationsImageIS =
        getClass().getResourceAsStream("/StartUpData/inventory/storage_unit_locations.png");
    String pngBase64 =
        ImageUtils.getBase64DataImageFromImageBytes(IOUtils.toByteArray(locationsImageIS), "png");

    ApiContainer locationsImageUpdateReq = new ApiContainer();
    locationsImageUpdateReq.setId(containerId);
    locationsImageUpdateReq.setNewBase64LocationsImage(pngBase64);
    containerApiMgr.updateApiContainer(locationsImageUpdateReq, testUser);
    Mockito.verify(mockPublisher, Mockito.times(2))
        .publishEvent(Mockito.any(InventoryEditingEvent.class));

    // images are named as a hash of their contents
    String mainImageHash = "71a151b243f0231777a010b31d431f092f5f4b92f00830fb1c6531ff3cdd5124";
    String thumbnailHash = "7249356ee824f863e509a114e444bcda70b86159d67897f4e99f3a42d2eb9ee1";
    String locationsHash = "b5eade9c89d35e2a6fd48d017c8fbf750642bbd40e13beaba2979bd39f3ecc12";

    // verify both images saved
    Container updatedContainer = containerApiMgr.getContainerById(containerId, testUser);
    FileProperty jpgImageFP = updatedContainer.getImageFileProperty();
    assertNotNull(jpgImageFP);
    assertEquals("87958", jpgImageFP.getFileSize());
    assertEquals(mainImageHash + ".jpg", jpgImageFP.getFileName());
    FileProperty jpgThumbnailFP = updatedContainer.getThumbnailFileProperty();
    assertNotNull(jpgThumbnailFP);
    assertEquals("3177", jpgThumbnailFP.getFileSize());
    assertEquals(thumbnailHash + ".jpg", jpgThumbnailFP.getFileName());
    FileProperty pngLocationsFP = updatedContainer.getLocationsImageFileProperty();
    assertNotNull(pngLocationsFP);
    assertEquals("124580", pngLocationsFP.getFileSize());
    assertEquals(locationsHash + ".png", pngLocationsFP.getFileName());

    // update main image again
    // save the container with jpeg image
    byte[] updatedJpgBytes = RSpaceTestUtils.getResourceAsByteArray("smartscotland3.jpg");
    String updatedJpgBase64 = ImageUtils.getBase64DataImageFromImageBytes(updatedJpgBytes, "jpg");
    ApiContainer mainImageUpdateReq2 = new ApiContainer();
    mainImageUpdateReq2.setId(containerId);
    mainImageUpdateReq2.setNewBase64Image(updatedJpgBase64);
    containerApiMgr.updateApiContainer(mainImageUpdateReq2, testUser);
    Mockito.verify(mockPublisher, Mockito.times(3))
        .publishEvent(Mockito.any(InventoryEditingEvent.class));

    // verify image updated
    updatedContainer = containerApiMgr.getContainerById(containerId, testUser);

    FileProperty jpgUpdatedImageFP = updatedContainer.getImageFileProperty();
    String updatedMainImageHash =
        "1218c6872dd4277e2d2df776d90f5d12d235b5f782afeccce4e65f0adff5ab13";
    assertNotNull(jpgUpdatedImageFP);
    assertEquals("663", jpgUpdatedImageFP.getFileSize());
    assertEquals(updatedMainImageHash + ".jpg", jpgUpdatedImageFP.getFileName());
    assertEquals(updatedMainImageHash, jpgUpdatedImageFP.getContentsHash());

    FileProperty jpgUpdatedThumbnailFP = updatedContainer.getThumbnailFileProperty();
    String updatedThumbnailHash =
        "f45db523f4ee512482a4255907666f0ab7b2e395ac44f1deb5c28cdcd366d0db";
    assertNotNull(jpgUpdatedThumbnailFP);
    assertEquals("971", jpgUpdatedThumbnailFP.getFileSize());
    assertEquals(updatedThumbnailHash + ".jpg", jpgUpdatedThumbnailFP.getFileName());
    // locations image should stay the same
    assertEquals(pngLocationsFP, updatedContainer.getLocationsImageFileProperty());

    Mockito.verifyNoMoreInteractions(mockPublisher);
  }

  @Test
  public void saveIntoContainerErrors() throws Exception {

    // cannot save into the occupied location
    ApiContainer savedContainer = createBasicImageContainerForUser(testUser);
    ApiContainerLocation imageLocation = savedContainer.getLocations().get(0);

    // subcontainer can be created fine
    ApiContainer newSubContainer = new ApiContainer();
    newSubContainer.setParentLocation(imageLocation);
    containerApiMgr.createNewApiContainer(newSubContainer, testUser);

    // ... but not the second one with the same location
    ApiContainer otherSubContainer = new ApiContainer();
    otherSubContainer.setParentLocation(imageLocation);
    try {
      containerApiMgr.createNewApiContainer(otherSubContainer, testUser);
      fail("was able to save into occupied location");
    } catch (IllegalArgumentException iae) {
      assertEquals("errors.inventory.location.occupied", iae.getMessage());
    }
  }

  @Test
  public void moveContainerIntoAnotherContainer() throws Exception {

    int expectedCreatedEventsCount = 0;
    int expectedMovedEventsCount = 0;
    int expectedAccessedEventsCount = 0;
    int expectedDeletedEventsCount = 0;

    Mockito.verify(mockPublisher, Mockito.times(expectedCreatedEventsCount))
        .publishEvent(Mockito.any(InventoryCreationEvent.class));
    Mockito.verify(mockPublisher, Mockito.times(expectedMovedEventsCount))
        .publishEvent(Mockito.any(InventoryMoveEvent.class));
    Mockito.verify(mockPublisher, Mockito.times(expectedAccessedEventsCount))
        .publishEvent(Mockito.any(InventoryAccessEvent.class));
    Mockito.verify(mockPublisher, Mockito.times(expectedDeletedEventsCount))
        .publishEvent(Mockito.any(InventoryDeleteEvent.class));

    ApiContainer listContainer = createBasicContainerForUser(testUser);
    expectedCreatedEventsCount++;
    ApiContainer imageContainer = createBasicImageContainerForUser(testUser);
    expectedCreatedEventsCount++;

    // subcontainer to move around
    ApiContainer subContainer = createBasicContainerForUser(testUser, "test subcontainer");
    assertTrue(subContainer.getParentContainer().isWorkbench());
    expectedCreatedEventsCount++;
    Mockito.verify(mockPublisher, Mockito.times(expectedCreatedEventsCount))
        .publishEvent(Mockito.any(InventoryCreationEvent.class));

    // move to list container
    ApiContainer updatedSubContainer =
        moveContainerIntoListContainer(subContainer.getId(), listContainer.getId(), testUser);
    expectedMovedEventsCount++;
    assertEquals(listContainer.getId(), updatedSubContainer.getParentContainer().getId());
    // a move-only update does not bump the user-facing version
    assertEquals(1L, updatedSubContainer.getVersion());
    Mockito.verify(mockPublisher, Mockito.times(expectedMovedEventsCount))
        .publishEvent(Mockito.any(InventoryMoveEvent.class));

    // verify target container updated
    listContainer = containerApiMgr.getApiContainerById(listContainer.getId(), testUser);
    expectedAccessedEventsCount++;
    assertEquals(1, listContainer.getContentSummary().getTotalCount());
    Mockito.verify(mockPublisher, Mockito.times(expectedAccessedEventsCount))
        .publishEvent(Mockito.any(InventoryAccessEvent.class));

    // remove from parent container
    ApiContainer updateRequest = new ApiContainer();
    updateRequest.setId(subContainer.getId());
    updateRequest.setRemoveFromParentContainerRequest(true);
    updatedSubContainer = containerApiMgr.updateApiContainer(updateRequest, testUser);
    expectedMovedEventsCount++;
    assertNull(updatedSubContainer.getParentContainer());
    Mockito.verify(mockPublisher, Mockito.times(expectedMovedEventsCount))
        .publishEvent(Mockito.any(InventoryMoveEvent.class));

    // verify target container updated
    listContainer = containerApiMgr.getApiContainerById(listContainer.getId(), testUser);
    expectedAccessedEventsCount++;
    assertEquals(0, listContainer.getContentSummary().getTotalCount());
    Mockito.verify(mockPublisher, Mockito.times(expectedAccessedEventsCount))
        .publishEvent(Mockito.any(InventoryAccessEvent.class));

    // move to image container
    updateRequest.setRemoveFromParentContainerRequest(false);
    updateRequest.setParentContainer(imageContainer);
    updateRequest.setParentLocation(imageContainer.getLocations().get(0));
    updatedSubContainer = containerApiMgr.updateApiContainer(updateRequest, testUser);
    expectedMovedEventsCount++;
    assertEquals(imageContainer.getId(), updatedSubContainer.getParentContainer().getId());
    Mockito.verify(mockPublisher, Mockito.times(expectedMovedEventsCount))
        .publishEvent(Mockito.any(InventoryMoveEvent.class));

    // verify target containers updated
    imageContainer = containerApiMgr.getApiContainerById(imageContainer.getId(), testUser);
    expectedAccessedEventsCount++;
    assertEquals(1, imageContainer.getContentSummary().getTotalCount());
    Mockito.verify(mockPublisher, Mockito.times(expectedAccessedEventsCount))
        .publishEvent(Mockito.any(InventoryAccessEvent.class));

    // move back to list container
    updateRequest.setParentContainer(listContainer);
    updateRequest.setParentLocation(null);
    updatedSubContainer = containerApiMgr.updateApiContainer(updateRequest, testUser);
    expectedMovedEventsCount++;
    assertEquals(listContainer.getId(), updatedSubContainer.getParentContainer().getId());
    Mockito.verify(mockPublisher, Mockito.times(expectedMovedEventsCount))
        .publishEvent(Mockito.any(InventoryMoveEvent.class));

    // verify source and target containers updated
    listContainer = containerApiMgr.getApiContainerById(listContainer.getId(), testUser);
    expectedAccessedEventsCount++;
    assertEquals(1, listContainer.getContentSummary().getTotalCount());
    imageContainer = containerApiMgr.getApiContainerById(imageContainer.getId(), testUser);
    expectedAccessedEventsCount++;
    assertEquals(0, imageContainer.getContentSummary().getTotalCount());
    Mockito.verify(mockPublisher, Mockito.times(expectedAccessedEventsCount))
        .publishEvent(Mockito.any(InventoryAccessEvent.class));

    // delete subcontainer
    subContainer = containerApiMgr.markContainerAsDeleted(subContainer.getId(), testUser);
    assertNull(subContainer.getParentContainer());
    listContainer = containerApiMgr.getApiContainerById(listContainer.getId(), testUser);
    expectedAccessedEventsCount++;
    assertEquals(0, listContainer.getContentSummary().getTotalCount());
    Mockito.verify(mockPublisher, Mockito.times(1))
        .publishEvent(Mockito.any(InventoryDeleteEvent.class));
    Mockito.verify(mockPublisher, Mockito.times(expectedAccessedEventsCount))
        .publishEvent(Mockito.any(InventoryAccessEvent.class));

    Mockito.verifyNoMoreInteractions(mockPublisher);
  }

  @Test
  public void moveValidationErrors() throws Exception {

    ApiContainer workbench = getWorkbenchForUser(testUser);

    // create container with 2 subcontainers
    ApiContainer topLevelContainer =
        containerApiMgr.createNewApiContainer(new ApiContainer(), testUser);
    ApiContainer newSubContainer = new ApiContainer();
    newSubContainer.setParentContainer(topLevelContainer);
    ApiContainer subContainer = containerApiMgr.createNewApiContainer(newSubContainer, testUser);
    ApiContainer subContainer2 = containerApiMgr.createNewApiContainer(newSubContainer, testUser);
    assertEquals(topLevelContainer.getId(), subContainer.getParentContainer().getId());
    assertEquals(topLevelContainer.getId(), subContainer2.getParentContainer().getId());
    Mockito.verify(mockPublisher, Mockito.times(3))
        .publishEvent(Mockito.any(InventoryCreationEvent.class));
    Mockito.verify(mockPublisher, Mockito.times(2))
        .publishEvent(Mockito.any(InventoryMoveEvent.class));

    // assert move action not triggered when setting the same parent
    ApiContainer updateRequest = new ApiContainer();
    updateRequest.setId(subContainer.getId());
    updateRequest.setParentContainer(topLevelContainer);
    containerApiMgr.updateApiContainer(updateRequest, testUser);
    Mockito.verify(mockPublisher, Mockito.never())
        .publishEvent(Mockito.any(InventoryEditingEvent.class));

    // moving to itself is rejected
    updateRequest.setParentContainer(subContainer);
    IllegalArgumentException iae =
        assertThrows(
            IllegalArgumentException.class,
            () -> containerApiMgr.updateApiContainer(updateRequest, testUser));
    assertEquals("errors.inventory.move.containerIntoItself", iae.getMessage());

    // moving parent to its child is rejected
    updateRequest.setId(topLevelContainer.getId());
    updateRequest.setParentContainer(subContainer);
    iae =
        assertThrows(
            IllegalArgumentException.class,
            () -> containerApiMgr.updateApiContainer(updateRequest, testUser));
    assertEquals("errors.inventory.move.containerIntoSubcontainer", iae.getMessage());

    // cannot move into deleted container
    ApiContainer deletedContainer =
        containerApiMgr.createNewApiContainer(newSubContainer, testUser);
    containerApiMgr.markContainerAsDeleted(deletedContainer.getId(), testUser);
    Mockito.verify(mockPublisher, Mockito.times(4))
        .publishEvent(Mockito.any(InventoryCreationEvent.class));
    Mockito.verify(mockPublisher, Mockito.times(3))
        .publishEvent(Mockito.any(InventoryMoveEvent.class));
    Mockito.verify(mockPublisher, Mockito.times(1))
        .publishEvent(Mockito.any(InventoryDeleteEvent.class));

    updateRequest.setId(subContainer.getId());
    updateRequest.setParentContainer(deletedContainer);
    iae =
        assertThrows(
            IllegalArgumentException.class,
            () -> containerApiMgr.updateApiContainer(updateRequest, testUser));
    assertEquals("errors.inventory.move.containerDeleted", iae.getMessage());

    // cannot move into other user's container
    User otherUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(otherUser);
    ApiContainer otherUserWorkbench = getWorkbenchForUser(otherUser);

    updateRequest.setId(topLevelContainer.getId());
    updateRequest.setParentContainer(otherUserWorkbench);
    ApiRuntimeException are =
        assertThrows(
            ApiRuntimeException.class,
            () -> containerApiMgr.updateApiContainer(updateRequest, testUser));
    assertEquals("errors.inventory.move.targetContainer.unavailable", are.getMessage());

    // sanity check - can move to another subcontainer
    updateRequest.setId(subContainer.getId());
    updateRequest.setParentContainer(subContainer2);
    containerApiMgr.updateApiContainer(updateRequest, testUser);
    Mockito.verify(mockPublisher, Mockito.times(4))
        .publishEvent(Mockito.any(InventoryMoveEvent.class));

    subContainer = containerApiMgr.getApiContainerById(subContainer.getId(), testUser);
    assertThat(subContainer.getParentContainers()).hasSize(3);
    assertEquals(subContainer2.getId(), subContainer.getParentContainers().get(0).getId());
    assertEquals(topLevelContainer.getId(), subContainer.getParentContainers().get(1).getId());
    assertEquals(workbench.getId(), subContainer.getParentContainers().get(2).getId());
    Mockito.verify(mockPublisher, Mockito.times(1))
        .publishEvent(Mockito.any(InventoryAccessEvent.class));

    Mockito.verifyNoMoreInteractions(mockPublisher);
  }

  @Test
  public void deleteContainer() {

    ISearchResults<ApiContainerInfo> userContainersResult =
        containerApiMgr.getTopContainersForUser(
            PaginationCriteria.createDefaultForClass(Container.class), null, null, testUser);
    final int intitalCount = userContainersResult.getHits().intValue();
    ApiContainer testContainer = createBasicContainerForUser(testUser);
    moveContainerToTopLevel(testContainer, testUser);
    assertNotNull(testContainer);
    assertFalse(testContainer.isDeleted());
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(InventoryCreationEvent.class));

    // add a subcontainer
    ApiContainer subContainer = createBasicContainerForUser(testUser);
    Mockito.verify(mockPublisher, Mockito.times(2))
        .publishEvent(Mockito.any(InventoryCreationEvent.class));
    ApiContainer updatedSubContainer =
        moveContainerIntoListContainer(subContainer.getId(), testContainer.getId(), testUser);
    assertEquals(testContainer.getId(), updatedSubContainer.getParentContainer().getId());
    Mockito.verify(mockPublisher, Mockito.times(2))
        .publishEvent(Mockito.any(InventoryMoveEvent.class));

    // check containers listing
    ISearchResults<ApiContainerInfo> defaultContainerResult =
        containerApiMgr.getTopContainersForUser(
            PaginationCriteria.createDefaultForClass(Container.class), null, null, testUser);
    assertEquals(intitalCount + 1, defaultContainerResult.getTotalHits());

    // try deleting main container
    Long containerId = testContainer.getId();
    ApiRuntimeException are =
        assertThrows(
            ApiRuntimeException.class,
            () -> containerApiMgr.markContainerAsDeleted(containerId, testUser));
    assertEquals("errors.inventory.container.deletion.notEmpty", are.getMessage());
    assertEquals(testContainer.getGlobalId(), are.getArgs()[0]);
    Mockito.verify(mockPublisher, Mockito.never())
        .publishEvent(Mockito.any(InventoryDeleteEvent.class));

    // delete subcontainer, than main container
    containerApiMgr.markContainerAsDeleted(subContainer.getId(), testUser);
    containerApiMgr.markContainerAsDeleted(testContainer.getId(), testUser);
    Mockito.verify(mockPublisher, Mockito.times(2))
        .publishEvent(Mockito.any(InventoryDeleteEvent.class));

    // check deleted container can be accessed
    ApiContainer deletedContainer =
        containerApiMgr.getApiContainerById(testContainer.getId(), testUser);
    assertTrue(deletedContainer.isDeleted());
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(InventoryAccessEvent.class));

    // but no longer present in default listing
    defaultContainerResult =
        containerApiMgr.getTopContainersForUser(
            PaginationCriteria.createDefaultForClass(Container.class), null, null, testUser);
    assertEquals(intitalCount, defaultContainerResult.getTotalHits());

    // still both deleted containers are seen with 'include deleted' option
    defaultContainerResult =
        containerApiMgr.getTopContainersForUser(
            PaginationCriteria.createDefaultForClass(Container.class),
            null,
            InventorySearchDeletedOption.INCLUDE,
            testUser);
    assertEquals(intitalCount + 2, defaultContainerResult.getTotalHits());

    // restore the main container
    ApiContainer restoredContainer =
        containerApiMgr.restoreDeletedContainer(testContainer.getId(), testUser);
    assertFalse(restoredContainer.isDeleted());
    // restored container moved to workbench
    assertTrue(restoredContainer.getParentContainer().isWorkbench());
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(InventoryRestoreEvent.class));

    Mockito.verifyNoMoreInteractions(mockPublisher);
  }

  private void verifyCreationEventPublished() {
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(InventoryCreationEvent.class));
  }

  @Test
  public void duplicateContainer() throws Exception {
    ApiContainer newContainer = createBasicGridContainerForUser(testUser, 17, 7);
    ApiContainer duplicate = containerApiMgr.duplicate(newContainer.getId(), testUser);
    // all extra fields are created ok
    assertEquals(17, duplicate.getGridLayout().getColumnsNumber());
    assertFalse(duplicate.getId().equals(newContainer.getId()));
    assertTrue(duplicate.getParentContainer().isWorkbench());

    // workbench cannot be duplicated
    ApiContainer workbench = getWorkbenchForUser(testUser);
    Long workbenchId = workbench.getId();
    IllegalArgumentException iae =
        assertThrows(
            IllegalArgumentException.class, () -> containerApiMgr.duplicate(workbenchId, testUser));
    assertThat(iae.getMessage()).endsWith("is a workbench");
  }

  @Test
  public void transferContainerToAnotherUser() {
    ApiContainer testUserWorkbench = getWorkbenchForUser(testUser);

    // create test container
    ApiContainer testContainer = createBasicContainerForUser(testUser);
    assertEquals(testUser.getUsername(), testContainer.getOwner().getUsername());
    assertEquals(testUserWorkbench.getId(), testContainer.getParentContainer().getId());
    Mockito.verify(mockPublisher, Mockito.times(1))
        .publishEvent(Mockito.any(InventoryCreationEvent.class));

    containerApiMgr.getApiContainerById(testContainer.getId(), testUser);
    assertEquals(testUser.getUsername(), testContainer.getModifiedBy());
    Long initialLastModifiedMillis = testContainer.getLastModifiedMillis();
    Mockito.verify(mockPublisher, Mockito.times(1))
        .publishEvent(Mockito.any(InventoryAccessEvent.class));

    // create another user
    User otherUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(otherUser);
    ApiContainer otherUserWorkbench = getWorkbenchForUser(otherUser);

    // create change owner request
    ApiContainer containerUpdate = new ApiContainer();
    containerUpdate.setId(testContainer.getId());
    containerUpdate.setOwner(new ApiUser());

    // check error message for unexisting user
    containerUpdate.getOwner().setUsername("incorrectUname");
    IllegalArgumentException iae =
        assertThrows(
            IllegalArgumentException.class,
            () -> containerApiMgr.changeApiContainerOwner(containerUpdate, testUser));
    assertEquals("Target user [incorrectUname] not found", iae.getMessage());

    // run change owner request as test user
    containerUpdate.getOwner().setUsername(otherUser.getUsername());
    ApiContainer updatedContainer =
        containerApiMgr.changeApiContainerOwner(containerUpdate, testUser);

    // verify that owner updated
    assertEquals(otherUser.getUsername(), updatedContainer.getOwner().getUsername());
    // no other details available - user no longer has access to the sample!
    assertTrue(updatedContainer.isClearedForPublicView());
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(InventoryTransferEvent.class));

    updatedContainer = containerApiMgr.getApiContainerById(testContainer.getId(), otherUser);
    // new owner can read
    assertFalse(updatedContainer.isClearedForPublicView());
    // location changed to new user's workbench
    assertEquals(otherUserWorkbench.getId(), updatedContainer.getParentContainer().getId());
    // last modification details not updated (ownership change doesn't count as a modification)
    assertEquals(testUser.getUsername(), testContainer.getModifiedBy());
    assertEquals(initialLastModifiedMillis, updatedContainer.getLastModifiedMillis());
    Mockito.verify(mockPublisher, Mockito.times(2))
        .publishEvent(Mockito.any(InventoryAccessEvent.class));

    Mockito.verifyNoMoreInteractions(mockPublisher);
  }

  @Test
  public void containerEditedByTwoUsers() {

    // create a pi, with a group
    User piUser = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(piUser);
    Group group = createGroup("group", piUser);
    addUsersToGroup(piUser, group, testUser);

    // create a container
    ApiContainer testContainer = createBasicContainerForUser(testUser);

    // lock container by pi
    ApiInventoryEditLock apiLock =
        invLockTracker.attemptToLockForEdit(testContainer.getGlobalId(), piUser);
    assertEquals(ApiInventoryEditLockStatus.LOCKED_OK, apiLock.getStatus());

    // try edit by testUser
    testContainer.setName("updated name");
    InventoryEditLockHeldException held =
        assertThrows(
            InventoryEditLockHeldException.class,
            () -> containerApiMgr.updateApiContainer(testContainer, testUser));
    assertEquals(piUser.getUsername(), held.getOwner().getUsername());

    // try delete by testUser
    Long containerId = testContainer.getId();
    held =
        assertThrows(
            InventoryEditLockHeldException.class,
            () -> containerApiMgr.markContainerAsDeleted(containerId, testUser));
    assertEquals(piUser.getUsername(), held.getOwner().getUsername());

    // try transfer by testUser
    held =
        assertThrows(
            InventoryEditLockHeldException.class,
            () -> containerApiMgr.changeApiContainerOwner(testContainer, testUser));
    assertEquals(piUser.getUsername(), held.getOwner().getUsername());

    // pi can edit fine
    ApiContainer updatedContainer = containerApiMgr.updateApiContainer(testContainer, piUser);
    assertEquals("updated name", updatedContainer.getName());

    // pi unlocks
    invLockTracker.attemptToUnlock(testContainer.getGlobalId(), piUser);

    // testUser can now edit fine
    testContainer.setName("updated name 2");
    updatedContainer = containerApiMgr.updateApiContainer(testContainer, testUser);
    assertEquals("updated name 2", updatedContainer.getName());
  }

  @Test
  public void workbenchVisibilityWithinGroup() {

    // create new users, and containers
    User pi = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(pi);
    createBasicContainerForUser(pi, "pi's cont");

    // initially pi can see only their workbench
    ISearchResults<ApiContainerInfo> workbenchResult =
        containerApiMgr.getWorkbenchesForUser(
            PaginationCriteria.createDefaultForClass(Container.class), null, pi);

    // check visibility within a group
    Group group = createGroup("group", pi);
    addUsersToGroup(pi, group, testUser);

    // pi can see both workbenches
    workbenchResult =
        containerApiMgr.getWorkbenchesForUser(
            PaginationCriteria.createDefaultForClass(Container.class), null, pi);
    assertEquals(2, workbenchResult.getTotalHits());
    assertEquals("WORKBENCH", workbenchResult.getFirstResult().getCType());

    // user can also see both workbenches
    workbenchResult =
        containerApiMgr.getWorkbenchesForUser(
            PaginationCriteria.createDefaultForClass(Container.class), null, testUser);
    assertEquals(2, workbenchResult.getTotalHits());
    assertEquals("WORKBENCH", workbenchResult.getFirstResult().getCType());
  }

  @Test
  public void moveContainerToWorkbench() throws InterruptedException {

    ApiContainer workbench = getWorkbenchForUser(testUser);
    assertTrue(workbench.isWorkbench());

    // container and subcontainer to move around
    ApiContainer listContainer = createBasicContainerForUser(testUser);
    ApiContainer subContainer = createBasicContainerForUser(testUser, "test subcontainer");

    // starts at workbench
    assertEquals(workbench.getId(), subContainer.getParentContainer().getId());
    assertNull(subContainer.getLastNonWorkbenchParent());
    assertNull(subContainer.getLastMoveDateMillis());

    // move to be top-level container
    ApiContainer updateRequest = new ApiContainer();
    updateRequest.setId(subContainer.getId());
    updateRequest.setRemoveFromParentContainerRequest(true);
    ApiContainer updatedSubContainer = containerApiMgr.updateApiContainer(updateRequest, testUser);
    assertNull(updatedSubContainer.getParentContainer());
    assertNull(updatedSubContainer.getLastNonWorkbenchParent());
    Long topLevelMoveDateMillis = updatedSubContainer.getLastMoveDateMillis();
    assertNotNull(topLevelMoveDateMillis);

    // move inside list container
    Thread.sleep(100);
    updateRequest = new ApiContainer();
    updateRequest.setId(subContainer.getId());
    updateRequest.setParentContainer(listContainer);
    updatedSubContainer = containerApiMgr.updateApiContainer(updateRequest, testUser);
    assertEquals(listContainer.getId(), updatedSubContainer.getParentContainer().getId());
    assertNull(updatedSubContainer.getLastNonWorkbenchParent());
    Long listMoveDateMillis = updatedSubContainer.getLastMoveDateMillis();
    assertTrue(listMoveDateMillis > topLevelMoveDateMillis);

    // move back to workbench
    Thread.sleep(100);
    updateRequest = new ApiContainer();
    updateRequest.setId(subContainer.getId());
    updateRequest.setParentContainer(workbench);
    updatedSubContainer = containerApiMgr.updateApiContainer(updateRequest, testUser);
    assertEquals(workbench.getId(), updatedSubContainer.getParentContainer().getId());
    assertEquals(listContainer.getId(), updatedSubContainer.getLastNonWorkbenchParent().getId());
    Long workbenchMoveDateMillis = updatedSubContainer.getLastMoveDateMillis();
    assertNotNull(workbenchMoveDateMillis);
    assertTrue(workbenchMoveDateMillis > listMoveDateMillis);

    // move back to list container
    Thread.sleep(100);
    updateRequest = new ApiContainer();
    updateRequest.setId(subContainer.getId());
    updateRequest.setParentContainer(listContainer);
    updatedSubContainer = containerApiMgr.updateApiContainer(updateRequest, testUser);
    assertEquals(listContainer.getId(), updatedSubContainer.getParentContainer().getId());
    assertEquals(listContainer.getId(), updatedSubContainer.getLastNonWorkbenchParent().getId());
    Long anotherListMoveDateMillis = updatedSubContainer.getLastMoveDateMillis();
    assertNotNull(anotherListMoveDateMillis);
    assertTrue(anotherListMoveDateMillis > workbenchMoveDateMillis);
  }

  @Test
  public void checkWorkbenchRetrieval() {
    ApiContainer fullWorkbench = getWorkbenchForUser(testUser);
    assertNotNull(fullWorkbench);
    assertNotNull(fullWorkbench.getId());
    assertEquals(1, fullWorkbench.getContentSummary().getTotalCount());
    Mockito.verify(mockPublisher, Mockito.times(0))
        .publishEvent(Mockito.any(InventoryAccessEvent.class));

    Long workbenchId = containerApiMgr.getWorkbenchIdForUser(testUser);
    assertEquals(fullWorkbench.getId(), workbenchId);

    // confirm that for uninitialized user retrieval of workbench id triggers workbench creation
    User pi = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"), Constants.PI_ROLE);
    Long piWorkbenchId = containerApiMgr.getWorkbenchIdForUser(pi);
    assertNotNull(piWorkbenchId);

    // create group with pi and testUser
    initialiseContentWithEmptyContent(pi);
    Group group = createGroup("group", pi);
    addUsersToGroup(pi, group, testUser);

    // confirm that retrieving own workbench doesn't trigger audit event (RSINV-708)
    containerApiMgr.getApiWorkbenchById(workbenchId, testUser);
    containerApiMgr.getApiWorkbenchById(piWorkbenchId, pi);
    Mockito.verify(mockPublisher, Mockito.times(0))
        .publishEvent(Mockito.any(InventoryAccessEvent.class));

    // confirm that retrieving other user's workbench does trigger audit event
    containerApiMgr.getApiWorkbenchById(workbenchId, pi);
    containerApiMgr.getApiWorkbenchById(piWorkbenchId, testUser);
    Mockito.verify(mockPublisher, Mockito.times(2))
        .publishEvent(Mockito.any(InventoryAccessEvent.class));

    Mockito.verifyNoMoreInteractions(mockPublisher);
  }

  @Test
  public void containerSharingPermissions() {

    // create a pi and other user
    User piUser = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(piUser);
    User otherUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(otherUser);

    // groupA with pi and test user
    Group groupA = createGroup("groupA", piUser);
    addUsersToGroup(piUser, groupA, testUser);
    // groupB with pi and other user
    Group groupB = createGroup("groupB", piUser);
    addUsersToGroup(piUser, groupB, otherUser);

    // create a container, check default sharing
    ApiContainer createdContainer = createBasicContainerForUser(testUser);
    assertEquals(ApiInventorySharingMode.OWNER_GROUPS, createdContainer.getSharingMode());
    assertNotNull(createdContainer.getSharedWith());
    assertThat(createdContainer.getSharedWith()).hasSize(1);
    assertEquals("groupA", createdContainer.getSharedWith().get(0).getGroupInfo().getName());
    assertFalse(createdContainer.getSharedWith().get(0).isShared());

    // save with whitelist permissions pointing to groupB
    ApiContainer containerUpdates = new ApiContainer();
    containerUpdates.setId(createdContainer.getId());
    containerUpdates.setSharingMode(ApiInventorySharingMode.WHITELIST);
    containerUpdates.setSharedWith(
        List.of(ApiGroupInfoWithSharedFlag.forSharingWithGroup(groupB, testUser)));
    ApiContainer updatedContainer = containerApiMgr.updateApiContainer(containerUpdates, testUser);
    assertNotNull(updatedContainer);
    assertEquals(ApiInventorySharingMode.WHITELIST, updatedContainer.getSharingMode());
    assertNotNull(updatedContainer.getSharedWith());
    assertThat(updatedContainer.getSharedWith()).hasSize(2);
    assertEquals("groupA", updatedContainer.getSharedWith().get(0).getGroupInfo().getName());
    assertFalse(
        updatedContainer.getSharedWith().get(0).isShared()); // owner's groups are always present
    assertEquals("groupB", updatedContainer.getSharedWith().get(1).getGroupInfo().getName());
    assertTrue(updatedContainer.getSharedWith().get(1).isShared());
  }

  @Test
  public void checkLimitedReadContainerActions() throws Exception {

    // create a pi and other user
    User piUser = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    User otherUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(piUser, otherUser);

    // groupA with pi and test user
    Group groupA = createGroup("groupA", piUser);
    addUsersToGroup(piUser, groupA, testUser);
    // groupB with pi and other user
    Group groupB = createGroup("groupB", piUser);
    addUsersToGroup(piUser, groupB, otherUser);

    // create a container shared with groupB, and a subcontainer (with subsubcontainer) in it
    ApiContainer apiContainer = createBasicContainerForUser(testUser, "c1", List.of(groupB));
    ApiContainer apiSubContainer = createBasicContainerForUser(testUser, "c2");
    moveContainerIntoListContainer(apiSubContainer.getId(), apiContainer.getId(), testUser);

    // as other user try retrieving the shared container
    ApiContainer containerAsSeenByOtherUser =
        containerApiMgr.getApiContainerById(apiContainer.getId(), otherUser);
    assertThat(containerAsSeenByOtherUser.getPermittedActions()).hasSize(2);
    assertEquals(
        ApiInventoryRecordInfo.ApiInventoryRecordPermittedAction.READ,
        containerAsSeenByOtherUser.getPermittedActions().get(0));
    assertEquals(
        ApiInventoryRecordInfo.ApiInventoryRecordPermittedAction.UPDATE,
        containerAsSeenByOtherUser.getPermittedActions().get(1));
    ApiContainerInfo subContainerInfoAsSeenByOtherUser =
        (ApiContainerInfo) containerAsSeenByOtherUser.getStoredContent().get(0);
    assertThat(subContainerInfoAsSeenByOtherUser.getPermittedActions()).hasSize(1);
    assertEquals(
        ApiInventoryRecordInfo.ApiInventoryRecordPermittedAction.LIMITED_READ,
        subContainerInfoAsSeenByOtherUser.getPermittedActions().get(0));
    assertNotNull(subContainerInfoAsSeenByOtherUser.getName());
    assertNotNull(subContainerInfoAsSeenByOtherUser.getBarcodes());
    assertNotNull(subContainerInfoAsSeenByOtherUser.getParentContainers());
    assertNotNull(subContainerInfoAsSeenByOtherUser.getCType());
    assertNotNull(subContainerInfoAsSeenByOtherUser.getContentSummary());
    assertNull(subContainerInfoAsSeenByOtherUser.getModifiedBy()); // unavailable in limited view

    // as otherUser try retrieving the subcontainer
    ApiContainer subContainerAsSeenByOtherUser =
        containerApiMgr.getApiContainerById(apiSubContainer.getId(), otherUser);
    assertThat(subContainerAsSeenByOtherUser.getPermittedActions()).hasSize(1);
    assertEquals(
        ApiInventoryRecordInfo.ApiInventoryRecordPermittedAction.LIMITED_READ,
        subContainerAsSeenByOtherUser.getPermittedActions().get(0));
    // assert only some fields populated
    assertNotNull(subContainerAsSeenByOtherUser.getName());
    assertNotNull(subContainerAsSeenByOtherUser.getBarcodes());
    assertNotNull(subContainerAsSeenByOtherUser.getParentContainers());
    assertNotNull(subContainerAsSeenByOtherUser.getCType());
    assertNotNull(subContainerAsSeenByOtherUser.getContentSummary());
    assertNull(subContainerAsSeenByOtherUser.getModifiedBy());
    assertNull(subContainerAsSeenByOtherUser.getExtraFields());
    assertNull(subContainerAsSeenByOtherUser.getLocations());

    Long subContainerId = apiSubContainer.getId();
    Long containerCount = getCountOfEntityTable("Container");
    assertThrows(
        NotFoundException.class, () -> containerApiMgr.duplicate(subContainerId, otherUser));
    assertEquals(containerCount, getCountOfEntityTable("Container"));

    // compare with subcontainer as seen by the owner
    ApiContainer subContainerAsSeenByTestUser =
        containerApiMgr.getApiContainerById(apiSubContainer.getId(), testUser);
    assertThat(subContainerAsSeenByTestUser.getPermittedActions()).hasSize(3);
    assertNotNull(subContainerAsSeenByTestUser.getModifiedBy());
    assertNotNull(subContainerAsSeenByTestUser.getExtraFields());
    assertNotNull(subContainerAsSeenByTestUser.getLocations());
  }

  @Test
  public void readSharedContainerAfterGroupDeletion_RSINV761() {

    // create a pi and other user
    User piUser = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    User otherUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(piUser, otherUser);

    // groupA with pi and other user
    Group groupA = createGroup("groupA", piUser);
    addUsersToGroup(piUser, groupA, otherUser);

    // create a container shared with groupA, and a subcontainer (with subsubcontainer) in it
    ApiContainer apiContainer = createBasicContainerForUser(testUser, "c1", List.of(groupA));
    ApiContainer containerAsSeenByTestUser =
        containerApiMgr.getApiContainerById(apiContainer.getId(), testUser);
    assertThat(containerAsSeenByTestUser.getPermittedActions()).hasSize(3);
    ApiContainer containerAsSeenByOtherUser =
        containerApiMgr.getApiContainerById(apiContainer.getId(), otherUser);
    assertThat(containerAsSeenByOtherUser.getPermittedActions()).hasSize(2);

    // now delete the group
    User sysadmin = logoutAndLoginAsSysAdmin();
    grpMgr.removeGroup(groupA.getId(), sysadmin);

    // container can no longer be read by other user
    containerAsSeenByOtherUser =
        containerApiMgr.getApiContainerById(apiContainer.getId(), otherUser);
    assertTrue(containerAsSeenByOtherUser.isPublicReadItem());

    // can be read by test user fine
    containerAsSeenByTestUser = containerApiMgr.getApiContainerById(apiContainer.getId(), testUser);
    assertThat(containerAsSeenByTestUser.getPermittedActions()).hasSize(3);
  }

  @Test
  public void groupmateCannotChangeContainerAccessPermissions() {
    User pi = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    User groupmate = createAndSaveUserIfNotExists(getRandomName(10));
    initialiseContentWithEmptyContent(pi, groupmate);
    Group group = createGroup("group-" + getRandomName(5), pi);
    addUsersToGroup(pi, group, testUser, groupmate);
    ApiContainer created = createBasicContainerForUser(testUser);

    ApiContainer restrict = new ApiContainer();
    restrict.setId(created.getId());
    restrict.setSharingMode(ApiInventorySharingMode.OWNER_ONLY);
    IllegalArgumentException iae =
        assertThrows(
            IllegalArgumentException.class,
            () -> containerApiMgr.updateApiContainer(restrict, groupmate));
    assertThat(iae.getMessage()).endsWith("access permissions cannot be changed by current User");
    assertEquals(
        ApiInventorySharingMode.OWNER_GROUPS,
        containerApiMgr.getApiContainerById(created.getId(), testUser).getSharingMode());
  }

  @Test
  public void contentPageLoadsOnlyPageEntities() {
    ApiContainer listContainer = createBasicContainerForUser(testUser, "big list");
    for (int i = 1; i <= 30; i++) {
      ApiSampleWithFullSubSamples sample = new ApiSampleWithFullSubSamples("sample " + i);
      ApiSubSample subSample = new ApiSubSample(String.format("a-%02d", i));
      subSample.setParentContainer(listContainer);
      sample.getSubSamples().add(subSample);
      sampleApiMgr.createNewApiSample(sample, testUser);
    }
    for (int i = 1; i <= 5; i++) {
      ApiContainer subContainer = new ApiContainer("c-" + i, ContainerType.LIST);
      subContainer.setParentContainer(listContainer);
      containerApiMgr.createNewApiContainer(subContainer, testUser);
    }
    for (int i = 1; i <= 2; i++) {
      ApiInstrument instrument = new ApiInstrument();
      instrument.setName("i-" + i);
      instrument.setParentContainer(listContainer);
      instrumentApiMgr.createNewApiInstrument(instrument, testUser);
    }
    PaginationCriteria<InventoryRecord> firstPageByName =
        PaginationCriteria.createForClass(
            InventoryRecord.class, SearchUtils.ORDER_BY_NAME, "ASC", 0L, 10);

    ApiInventorySearchResult[] result = new ApiInventorySearchResult[1];
    LoadCounts counts =
        loadCountsFor(
            () ->
                result[0] =
                    containerApiMgr.searchForContentOfContainer(
                        listContainer.getId(), null, null, firstPageByName, testUser));

    assertEquals(37, result[0].getTotalHits());
    assertThat(result[0].getRecords())
        .extracting(ApiInventoryRecordInfo::getName)
        .containsExactly(
            "a-01", "a-02", "a-03", "a-04", "a-05", "a-06", "a-07", "a-08", "a-09", "a-10");
    assertEquals(0, counts.containerLocationsFetches(), counts.toString());
    assertThat(counts.subSampleLoads()).as(counts.toString()).isLessThanOrEqualTo(10);
  }

  @Test
  public void contentOrderMatchesLegacySortForEveryOrder() {
    User pi = createAndSaveUserIfNotExists("pi" + getRandomName(8), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(pi);
    Group group = createGroup(getRandomName(8), pi);
    addUsersToGroup(pi, group, testUser);
    ApiContainer piContainer = createBasicContainerForUser(pi, "mixed content");

    createSubSampleInContainer(piContainer, "apple", testUser);
    createSubSampleInContainer(piContainer, "Banana", testUser);
    createSubSampleInContainer(piContainer, "\u00c1pple", testUser);
    createSubSampleInContainer(piContainer, "apple", pi);
    createSubSampleInContainer(piContainer, "apple", pi);
    createSubSampleInContainer(piContainer, "_x", pi);
    for (String name : List.of("Banana", "apple")) {
      ApiContainer subContainer = new ApiContainer(name, ContainerType.LIST);
      subContainer.setParentContainer(piContainer);
      containerApiMgr.createNewApiContainer(subContainer, pi);
    }
    for (String name : List.of("\u00c1pple", "zeta")) {
      ApiInstrument instrument = new ApiInstrument();
      instrument.setName(name);
      instrument.setParentContainer(piContainer);
      instrumentApiMgr.createNewApiInstrument(instrument, pi);
    }
    flushDatabaseState();
    clearSessionAndEvictAll();

    List<InventoryRecord> legacyChildren = new ArrayList<>();
    for (ContainerLocation location :
        containerApiMgr.getContainerById(piContainer.getId(), pi).getLocations()) {
      if (location.getStoredRecord() != null) {
        legacyChildren.add(location.getStoredRecord());
      }
    }
    assertThat(legacyChildren).hasSize(10);

    String otherCaseOwner = pi.getUsername().toUpperCase(Locale.ROOT);
    assertNotEquals(pi.getUsername(), otherCaseOwner);
    List<String> orderBys =
        Arrays.asList(
            null,
            SearchUtils.ORDER_BY_NAME,
            SearchUtils.ORDER_BY_TYPE,
            SearchUtils.ORDER_BY_GLOBAL_ID,
            SearchUtils.ORDER_BY_CREATION_DATE,
            SearchUtils.ORDER_BY_MODIFICATION_DATE);
    List<InventorySearchType> types =
        List.of(
            InventorySearchType.ALL,
            InventorySearchType.SUBSAMPLE,
            InventorySearchType.CONTAINER,
            InventorySearchType.INSTRUMENT,
            InventorySearchType.INSTRUMENT_TEMPLATE);
    List<String> owners = Arrays.asList(null, "  ", pi.getUsername(), otherCaseOwner);

    for (String orderBy : orderBys) {
      for (SortOrder sortOrder : SortOrder.values()) {
        for (long page : List.of(0L, 1L, 5L)) {
          for (InventorySearchType type : types) {
            for (String owner : owners) {
              String combination =
                  String.join(" ", "" + orderBy, "" + sortOrder, "" + page, "" + type, "" + owner);
              PaginationCriteria<InventoryRecord> pgCrit =
                  PaginationCriteria.createForClass(
                      InventoryRecord.class, orderBy, sortOrder.toString(), page, 3);
              ApiInventorySearchResult expected =
                  legacyContentSearch(legacyChildren, owner, type, pgCrit, pi);
              ApiInventorySearchResult actual =
                  containerApiMgr.searchForContentOfContainer(
                      piContainer.getId(), owner, type, pgCrit, pi);
              assertSameContentResult(expected, actual, combination);
              if (owner != null && owner.equals(otherCaseOwner)) {
                assertEquals(0, actual.getTotalHits(), combination);
              }
            }
          }
        }
      }
    }
  }

  @Test
  public void contentModificationOrderKeepsMilliseconds() {
    ApiContainer listContainer = createBasicContainerForUser(testUser, "same second");
    createSubSampleInContainer(listContainer, "first located", testUser);
    createSubSampleInContainer(listContainer, "second located", testUser);
    flushDatabaseState();
    clearSessionAndEvictAll();
    List<InventoryRecord> legacyChildren = new ArrayList<>();
    for (ContainerLocation location :
        containerApiMgr.getContainerById(listContainer.getId(), testUser).getLocations()) {
      legacyChildren.add(location.getStoredRecord());
    }
    // same second in the modificationDate column, opposite order in modificationDateMillis
    long second = 1_767_261_600_000L;
    long[] millis = {second + 900, second + 100};
    for (int i = 0; i < 2; i++) {
      sessionFactory
          .getCurrentSession()
          .createNativeMutationQuery(
              "update SubSample set modificationDate = :date, modificationDateMillis = :millis"
                  + " where id = :id")
          .setParameter("date", new Date(second))
          .setParameter("millis", millis[i])
          .setParameter("id", legacyChildren.get(i).getId())
          .executeUpdate();
    }
    clearSessionAndEvictAll();
    legacyChildren.clear();
    for (ContainerLocation location :
        containerApiMgr.getContainerById(listContainer.getId(), testUser).getLocations()) {
      legacyChildren.add(location.getStoredRecord());
    }
    PaginationCriteria<InventoryRecord> firstByModification =
        PaginationCriteria.createForClass(
            InventoryRecord.class, SearchUtils.ORDER_BY_MODIFICATION_DATE, "ASC", 0L, 1);

    ApiInventorySearchResult expected =
        legacyContentSearch(legacyChildren, null, null, firstByModification, testUser);
    ApiInventorySearchResult actual =
        containerApiMgr.searchForContentOfContainer(
            listContainer.getId(), null, null, firstByModification, testUser);

    assertEquals("second located", actual.getRecords().get(0).getName());
    assertSameContentResult(expected, actual, "modification date in the same second");
  }

  @Test
  public void contentRespectsParentPermissionAndLimitedView() {
    User pi = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    User outsider = createAndSaveUserIfNotExists(getRandomName(10));
    initialiseContentWithEmptyContent(pi, outsider);
    Group group = createGroup(getRandomName(8), pi);
    addUsersToGroup(pi, group, testUser);
    ApiContainer piContainer = createBasicContainerForUser(pi, "pi's cont");
    createSubSampleInContainer(piContainer, "pi's subsample", pi);
    createSubSampleInContainer(piContainer, "user's subsample", testUser);
    PaginationCriteria<InventoryRecord> pgCrit =
        PaginationCriteria.createDefaultForClass(InventoryRecord.class);

    ApiInventorySearchResult outsiderResult =
        containerApiMgr.searchForContentOfContainer(
            piContainer.getId(), null, null, pgCrit, outsider);
    assertEquals(0, outsiderResult.getTotalHits());
    assertThat(outsiderResult.getRecords()).isEmpty();

    // a limited-read child is stripped: remove testUser from the group, so pi's subsample stays
    // readable to testUser only through the parent container
    logoutAndLoginAs(pi);
    grpMgr.removeUserFromGroup(testUser.getUsername(), group.getId(), pi);
    ApiInventorySearchResult userResult =
        containerApiMgr.searchForContentOfContainer(
            piContainer.getId(), null, null, pgCrit, testUser);
    assertEquals(2, userResult.getTotalHits());
    assertEquals("pi's subsample", userResult.getRecords().get(0).getName());
    assertTrue(userResult.getRecords().get(0).isClearedForLimitedView());
    assertEquals("user's subsample", userResult.getRecords().get(1).getName());
    assertFalse(userResult.getRecords().get(1).isClearedForLimitedView());
  }

  @Test
  public void contentForChildDerivedReaderStillWorks() {
    User pi = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    User otherUser = createAndSaveUserIfNotExists(getRandomName(10));
    initialiseContentWithEmptyContent(pi, otherUser);
    Group group = createGroup(getRandomName(8), pi);
    addUsersToGroup(pi, group, otherUser);
    ApiContainer piContainer = createBasicContainerForUser(pi, "pi's cont");
    createSubSampleInContainer(piContainer, "pi's subsample", pi);
    createSubSampleInContainer(piContainer, "other user's subsample", otherUser);
    ApiContainer piSubContainer = new ApiContainer("pi's subcontainer", ContainerType.LIST);
    piSubContainer.setParentContainer(piContainer);
    containerApiMgr.createNewApiContainer(piSubContainer, pi);
    logoutAndLoginAs(pi);
    grpMgr.removeUserFromGroup(otherUser.getUsername(), group.getId(), pi);
    flushDatabaseState();
    clearSessionAndEvictAll();

    List<InventoryRecord> legacyChildren = new ArrayList<>();
    for (ContainerLocation location :
        containerApiMgr.getContainerById(piContainer.getId(), otherUser).getLocations()) {
      if (location.getStoredRecord() != null) {
        legacyChildren.add(location.getStoredRecord());
      }
    }
    PaginationCriteria<InventoryRecord> pgCrit =
        PaginationCriteria.createForClass(
            InventoryRecord.class, SearchUtils.ORDER_BY_NAME, "DESC", 0L, 2);
    ApiInventorySearchResult expected =
        legacyContentSearch(legacyChildren, null, null, pgCrit, otherUser);
    ApiInventorySearchResult actual =
        containerApiMgr.searchForContentOfContainer(
            piContainer.getId(), null, null, pgCrit, otherUser);

    assertEquals(3, actual.getTotalHits());
    assertSameContentResult(expected, actual, "child-derived reader");
  }

  private void createSubSampleInContainer(ApiContainer container, String name, User owner) {
    ApiSampleWithFullSubSamples sample = new ApiSampleWithFullSubSamples();
    ApiSubSample subSample = new ApiSubSample(name);
    subSample.setParentContainer(container);
    sample.getSubSamples().add(subSample);
    sampleApiMgr.createNewApiSample(sample, owner);
  }

  /** The content search as it was before RSDEV-1960, over the container's stored records. */
  private ApiInventorySearchResult legacyContentSearch(
      List<InventoryRecord> storedRecords,
      String ownedBy,
      InventorySearchType searchType,
      PaginationCriteria<InventoryRecord> pgCrit,
      User user) {
    List<InventoryRecord> children = new ArrayList<>(storedRecords);
    if (searchType != null && searchType != InventorySearchType.ALL) {
      children =
          children.stream()
              .filter(ir -> ir.getType().equals(InventoryRecordType.valueOf(searchType.toString())))
              .collect(Collectors.toList());
    }
    if (StringUtils.isNotBlank(ownedBy)) {
      children =
          children.stream()
              .filter(ir -> ir.getOwner().getUsername().equals(ownedBy))
              .collect(Collectors.toList());
    }
    return containerApiMgr.sortRepaginateConvertToApiInventorySearchResult(pgCrit, children, user);
  }

  private void assertSameContentResult(
      ApiInventorySearchResult expected, ApiInventorySearchResult actual, String combination) {
    assertEquals(expected.getTotalHits(), actual.getTotalHits(), combination);
    assertEquals(expected.getPageNumber(), actual.getPageNumber(), combination);
    assertEquals(
        expected.getRecords().stream()
            .map(r -> r.getGlobalId() + ":" + r.isClearedForLimitedView())
            .collect(Collectors.toList()),
        actual.getRecords().stream()
            .map(r -> r.getGlobalId() + ":" + r.isClearedForLimitedView())
            .collect(Collectors.toList()),
        combination);
  }

  private record LoadCounts(
      long containerLocationsFetches, long subSampleLoads, long preparedStatements) {}

  /** Hibernate load counts for the action, run on an empty session and second-level cache. */
  private LoadCounts loadCountsFor(Runnable action) {
    flushDatabaseState();
    clearSessionAndEvictAll();
    sessionFactory.getCache().evictAllRegions();
    Statistics stats = sessionFactory.getStatistics();
    boolean wasEnabled = stats.isStatisticsEnabled();
    stats.clear();
    stats.setStatisticsEnabled(true);
    try {
      action.run();
      return new LoadCounts(
          stats.getCollectionStatistics(Container.class.getName() + ".locations").getFetchCount(),
          stats.getEntityStatistics(SubSample.class.getName()).getLoadCount(),
          stats.getPrepareStatementCount());
    } finally {
      stats.setStatisticsEnabled(wasEnabled);
    }
  }
}
