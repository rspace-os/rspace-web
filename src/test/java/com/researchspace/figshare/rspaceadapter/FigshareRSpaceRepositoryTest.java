package com.researchspace.figshare.rspaceadapter;

import static com.researchspace.core.util.TransformerUtils.toList;
import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.researchspace.figshare.api.Figshare;
import com.researchspace.figshare.model.*;
import com.researchspace.repository.spi.IDepositor;
import com.researchspace.repository.spi.RepositoryConfig;
import com.researchspace.repository.spi.RepositoryOperationResult;
import com.researchspace.repository.spi.Subject;
import com.researchspace.repository.spi.SubmissionMetadata;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

@ExtendWith(MockitoExtension.class)
public class FigshareRSpaceRepositoryTest {

  private static final long PARENT_CATEGORY_ID = 3L;
  FigshareRSpaceRepositoryTSS repoAdapter;

  @Mock Figshare figshare;
  @Mock Figshare otherUsersFigshare;
  @Mock IDepositor author;
  static FigshareCategory C1 = new FigshareCategory(1L, PARENT_CATEGORY_ID, "c1");
  static FigshareCategory C2 = new FigshareCategory(2L, PARENT_CATEGORY_ID, "c2");
  static final List<FigshareCategory> categories = Arrays.asList(new FigshareCategory[] {C1, C2});

  static class FigshareRSpaceRepositoryTSS extends FigshareRSpaceRepository {
    ArticlePost toPost = null;
    Figshare postedWith = null;
    private boolean posted;

    @Override
    RepositoryOperationResult doPost(
        Figshare figshare, File toDeposit, ArticlePost toPost, SubmissionMetadata metadata) {
      this.toPost = toPost;
      this.postedWith = figshare;
      this.posted = true;
      return null;
    }
  }

  @BeforeEach
  public void setUp() throws Exception {
    repoAdapter = new FigshareRSpaceRepositoryTSS();
    repoAdapter.clientFactory = cfg -> figshare;
    repoAdapter.setMessages(new MessageSourceUtils(new JsonMessageSource()));
  }

  @Test
  void testSubmitDeposit() {
    SubmissionMetadata meta = createMetadata();
    meta.setSubjects(toList(C2.getTitle()));

    when(figshare.getCategories(false)).thenReturn(categories);
    repoAdapter.submitDeposit(null, new File("any"), meta, null);
    assertTrue(repoAdapter.posted);
    assertThat(repoAdapter.toPost.getCategories()).anyMatch(c -> c == C2.getId().intValue());
  }

  @Test
  void planLinksAreSentAsRelatedMaterialsAndNotAsReferences() {
    repoAdapter.setDoiHosts("doi.org, dx.doi.org");
    SubmissionMetadata meta = createMetadata();
    meta.setDmpIdentifiers(
        List.of("https://doi.org/10.48321/D1X", "https://dmponline.dcc.ac.uk/api/v1/plans/12"));
    when(figshare.getCategories(false)).thenReturn(categories);

    repoAdapter.submitDeposit(null, new File("any"), meta, null);

    assertEquals(
        List.of(
            new RelatedMaterial("10.48321/D1X", "DOI", "IsDocumentedBy", null),
            new RelatedMaterial(
                "https://dmponline.dcc.ac.uk/api/v1/plans/12", "URL", "IsDocumentedBy", null)),
        repoAdapter.toPost.getRelatedMaterials());
  }

  @Test
  void configuredDoiHostsDecideWhichPlanLinksAreDois() {
    repoAdapter.setDoiHosts("localhost");
    SubmissionMetadata meta = createMetadata();
    meta.setDmpIdentifiers(List.of("http://localhost:9099/10.1/x", "https://doi.org/10.48321/D1X"));
    when(figshare.getCategories(false)).thenReturn(categories);

    repoAdapter.submitDeposit(null, new File("any"), meta, null);

    assertEquals(
        List.of(
            new RelatedMaterial("10.1/x", "DOI", "IsDocumentedBy", null),
            new RelatedMaterial("https://doi.org/10.48321/D1X", "URL", "IsDocumentedBy", null)),
        repoAdapter.toPost.getRelatedMaterials());
  }

  @Test
  void noPlanLinksSendsNoRelatedMaterials() {
    when(figshare.getCategories(false)).thenReturn(categories);

    repoAdapter.submitDeposit(null, new File("any"), createMetadata(), null);

    assertThat(repoAdapter.toPost.getRelatedMaterials()).isEmpty();
  }

  @Test
  @DisplayName("Unknown category handled gracefully")
  void testSubmitDepositUnknownCategory() {
    SubmissionMetadata meta = createMetadata();
    meta.setSubjects(toList("UNKNOWN"));

    when(figshare.getCategories(false)).thenReturn(categories);
    repoAdapter.submitDeposit(null, new File("any"), meta, null);
    assertTrue(repoAdapter.posted);
    assertThat(repoAdapter.toPost.getCategories())
        .anyMatch(c -> c == FigshareCategory.SOFTWARE_TESTING.getId());
  }

  @Test
  @DisplayName("Default license used if none specified.")
  void testSubmitDepositWithNoLicense() {
    SubmissionMetadata meta = createMetadata();
    meta.setSubjects(toList("UNKNOWN"));

    when(figshare.getCategories(false)).thenReturn(categories);
    repoAdapter.submitDeposit(null, new File("any"), meta, null);
    assertTrue(repoAdapter.posted);
    final int EXPECTED_DEFAULT_LICENSE_VALUE = 1;
    assertEquals(EXPECTED_DEFAULT_LICENSE_VALUE, repoAdapter.toPost.getLicense().intValue());
  }

  @Test
  void depositUsesTheClientForItsOwnConfig() throws MalformedURLException {
    URL api = new URL("https://api.figshare.com/v2");
    RepositoryConfig depositorCfg = new RepositoryConfig(api, "tokenA", null, "figshare");
    RepositoryConfig otherUserCfg = new RepositoryConfig(api, "tokenB", null, "figshare");
    repoAdapter.clientFactory = cfg -> cfg == depositorCfg ? figshare : otherUsersFigshare;

    repoAdapter.getConfigurer(otherUserCfg).getSubjects();
    repoAdapter.submitDeposit(null, new File("any"), createMetadata(), depositorCfg);

    assertSame(figshare, repoAdapter.postedWith);
  }

  @Test
  void urlRetrievalPreferentiallyRetrievesPrivateUrl() throws MalformedURLException {
    ArticlePresenter figshareArticle =
        ArticlePresenter.builder()
            .privateURL(new URL("https://somewhere-private.com"))
            .publicURL(new URL("https://somewhere-public.com"))
            .build();
    Location loc = new Location(new URL("https://privatelocation.com/1234"), emptyList(), "1234");
    when(figshare.createPrivateArticleLink(loc.getId())).thenThrow(RestClientException.class);
    when(figshare.getArticle(loc.getId())).thenReturn(figshareArticle);
    URL link = repoAdapter.getLinkToArticle(figshare, loc);
    verify(figshare).getArticle(loc.getId());
    assertEquals(figshareArticle.getPrivateURL(), link);
  }

  @Test
  void urlRetrievalFallsBackToPublicPublicUrl() throws MalformedURLException {
    ArticlePresenter figshareArticle =
        ArticlePresenter.builder().publicURL(new URL("https://somewhere-public.com")).build();
    Location loc =
        new Location(new URL("https://somewhere-on-figshare.com/1234"), emptyList(), "1234");
    when(figshare.createPrivateArticleLink(loc.getId())).thenThrow(RestClientException.class);
    when(figshare.getArticle(loc.getId())).thenReturn(figshareArticle);
    URL link = repoAdapter.getLinkToArticle(figshare, loc);
    verify(figshare).getArticle(loc.getId());
    assertEquals(figshareArticle.getPublicURL(), link);
  }

  @Test
  void nullUrlCanBeReturned() throws MalformedURLException {
    ArticlePresenter figshareArticle = new ArticlePresenter();
    Location loc =
        new Location(new URL("https://somewhere-on-figshare.com/1234"), emptyList(), "1234");
    when(figshare.createPrivateArticleLink(loc.getId())).thenThrow(RestClientException.class);
    when(figshare.getArticle(loc.getId())).thenReturn(figshareArticle);
    URL link = repoAdapter.getLinkToArticle(figshare, loc);
    verify(figshare).getArticle(loc.getId());
    assertNull(link);
  }

  @Test
  void publishErrorIsShownAfterASuccessfulDeposit() throws MalformedURLException {
    FigshareRSpaceRepository repo = new FigshareRSpaceRepository();
    repo.setMessages(new MessageSourceUtils(new JsonMessageSource()));
    ArticlePost toPost = ArticlePost.builder().title("title").build();
    Location loc =
        new Location(
            new URL("https://api.figshare.com/v3/account/items/1234"), emptyList(), "1234");
    when(figshare.createArticle(toPost)).thenReturn(loc);
    when(figshare.createPrivateArticleLink(loc.getId()))
        .thenReturn(new PrivateArticleLink(new URL("https://figshare.com/s/abc123"), null));
    FigshareError error = new FigshareError();
    error.setMessage("Item is missing a category");
    when(figshare.publishArticle(loc.getId())).thenReturn(new FigshareResponse<>(null, error));
    SubmissionMetadata meta = new SubmissionMetadata();
    meta.setPublish(true);

    RepositoryOperationResult result =
        repo.doPost(figshare, new File("src/test/resources/test.txt"), toPost, meta);

    assertTrue(result.isSucceeded());
    assertEquals(
        "Deposit succeeded, but publishing failed: Item is missing a category",
        result.getMessage());
  }

  @Test
  void publishRefusedByAnExceptionStillReportsTheDepositWithItsLink() throws MalformedURLException {
    FigshareRSpaceRepository repo = new FigshareRSpaceRepository();
    repo.setMessages(new MessageSourceUtils(new JsonMessageSource()));
    ArticlePost toPost = ArticlePost.builder().title("title").build();
    Location loc =
        new Location(
            new URL("https://api.figshare.com/v3/account/items/1234"), emptyList(), "1234");
    when(figshare.createArticle(toPost)).thenReturn(loc);
    when(figshare.createPrivateArticleLink(loc.getId()))
        .thenReturn(new PrivateArticleLink(new URL("https://figshare.com/s/abc123"), null));
    when(figshare.publishArticle(loc.getId()))
        .thenThrow(new HttpClientErrorException(HttpStatus.FORBIDDEN, "Not your item"));
    SubmissionMetadata meta = new SubmissionMetadata();
    meta.setPublish(true);

    RepositoryOperationResult result =
        repo.doPost(figshare, new File("src/test/resources/test.txt"), toPost, meta);

    assertTrue(result.isSucceeded());
    assertEquals("https://figshare.com/s/abc123", result.getUrl().toString());
    assertEquals(
        "Deposit succeeded, but publishing failed: 403 Not your item", result.getMessage());
  }

  private List<Author> postedAuthors(String... names) {
    List<IDepositor> authors = new ArrayList<>();
    for (String name : names) {
      authors.add(new Depositor("a@b.com", name, emptyList()));
    }
    SubmissionMetadata meta = new SubmissionMetadata();
    meta.setAuthors(authors);
    meta.setTitle("title");
    meta.setDescription("desc");
    meta.setSubjects(toList("subject"));
    when(figshare.getCategories(false)).thenReturn(categories);
    repoAdapter.submitDeposit(null, new File("any"), meta, null);
    return repoAdapter.toPost.getAuthors();
  }

  @Test
  @DisplayName("Author names are split on the last space")
  void authorNamesAreSplitOnTheLastSpace() {
    assertThat(postedAuthors("Ada Lovelace", "Mary Ann Evans", "Plato", "  Ada   Lovelace "))
        .containsExactly(
            new Author("Ada", "Lovelace"),
            new Author("Mary Ann", "Evans"),
            new Author(null, "Plato"),
            new Author("Ada", "Lovelace"));
  }

  @Test
  @DisplayName("Authors without a name are not sent")
  void authorsWithoutANameAreNotSent() {
    assertThat(postedAuthors(" ", null, "\u0001", " \u0001 ", "Ada Lovelace"))
        .containsExactly(new Author("Ada", "Lovelace"));
  }

  private SubmissionMetadata createMetadata() {
    SubmissionMetadata md = new SubmissionMetadata();
    when(author.getUniqueName()).thenReturn("anyone");

    md.setAuthors(Collections.singletonList(author));
    md.setContacts(Collections.singletonList(author));
    md.setDescription("desc");
    md.setPublish(false);
    md.setSubjects(toList("subject"));
    md.setTitle("title");
    return md;
  }

  @Test
  void testStaticConfigurationOfFigshare() throws IOException {
    String categoriesJson =
        new String(Files.readAllBytes(Paths.get("src/test/resources/categories.json")));
    String licensesJson =
        new String(Files.readAllBytes(Paths.get("src/test/resources/licenses.json")));
    repoAdapter.setStaticFigshareConfig(licensesJson, categoriesJson);
    List<FigshareCategory> categories = repoAdapter.getFigshareCategories();
    List<FigshareLicense> licenses = repoAdapter.getFigshareLicenses();

    assertEquals(4, categories.size());
    assertThat(categories).extracting(FigshareCategory::getTitle).doesNotContain("Defence");
    assertTrue(categories.stream().anyMatch(s -> s.getTitle().equals("Science")));

    assertTrue(licenses.size() == 17);
    assertTrue(licenses.stream().anyMatch(l -> l.getName().equals("CC BY-SA 4.0")));
  }

  @Test
  void cachedListsAreSortedWithoutChangingTheListsSet() throws MalformedURLException {
    repoAdapter.setCategories(List.of(C2, C1));
    repoAdapter.setFigshareLicenses(List.of(license("Zeta"), license("Alpha")));

    assertThat(repoAdapter.getFigshareCategories()).containsExactly(C1, C2);
    assertThat(repoAdapter.getConfigurer(null).getSubjects())
        .extracting(Subject::getName)
        .containsExactly("c1", "c2");
    assertThat(repoAdapter.getFigshareLicenses())
        .extracting(FigshareLicense::getName)
        .containsExactly("Alpha", "Zeta");
    assertThat(repoAdapter.getConfigurer(null).getLicenseConfigInfo().getLicenses())
        .extracting(l -> l.getLicenseDefinition().getName())
        .containsExactly("Alpha", "Zeta");
  }

  @Test
  void parentCategoriesAreNotOfferedAsSubjects() {
    FigshareCategory parent = new FigshareCategory(PARENT_CATEGORY_ID, 0L, "parent");
    FigshareCategory noParentId = new FigshareCategory(4L, null, "c4");

    repoAdapter.setCategories(List.of(parent, C2, noParentId, C1));

    assertThat(repoAdapter.getFigshareCategories()).containsExactly(C1, C2, noParentId);
    assertThat(repoAdapter.getConfigurer(null).getSubjects())
        .extracting(Subject::getName)
        .containsExactly("c1", "c2", "c4");
  }

  @Test
  void aSubjectNamedLikeItsParentIsSentAsTheChild() {
    FigshareCategory parent = new FigshareCategory(10L, 0L, "Theology");
    FigshareCategory child = new FigshareCategory(11L, 10L, "Theology");
    repoAdapter.setCategories(List.of(parent, child));
    SubmissionMetadata meta = createMetadata();
    meta.setSubjects(toList("Theology"));

    repoAdapter.submitDeposit(null, new File("any"), meta, null);

    assertThat(repoAdapter.toPost.getCategories()).containsExactly(11L);
  }

  @Test
  void depositFailsWhenFigshareReturnsNoLocation() {
    FigshareRSpaceRepository repo = new FigshareRSpaceRepository();
    repo.setMessages(new MessageSourceUtils(new JsonMessageSource()));
    ArticlePost toPost = ArticlePost.builder().title("title").build();
    when(figshare.createArticle(toPost)).thenReturn(null);

    RepositoryOperationResult result =
        repo.doPost(
            figshare, new File("src/test/resources/test.txt"), toPost, new SubmissionMetadata());

    assertFalse(result.isSucceeded());
    assertEquals(
        "Deposit to Figshare failed: Figshare could not create the article.", result.getMessage());
  }

  private FigshareLicense license(String name) throws MalformedURLException {
    return new FigshareLicense(new URL("https://licenses.example/" + name), name, 1, false);
  }

  @Test
  void testToSubjectsToLicensesThrowsException() {
    String emptyValidJson = "{}";
    String emptyString = "";
    // Empty Valid JSON throws JsonProcessingException
    assertThrows(
        JsonProcessingException.class,
        () -> repoAdapter.setStaticFigshareConfig(emptyValidJson, emptyValidJson));
    // Empty String throws JsonProcessingException
    assertThrows(
        JsonProcessingException.class,
        () -> repoAdapter.setStaticFigshareConfig(emptyString, emptyString));
    // Null json throws IAE
    assertThrows(
        IllegalArgumentException.class, () -> repoAdapter.setStaticFigshareConfig(null, null));
  }
}
