// Developed with funding from the Digital Research Alliance of Canada
package com.researchspace.netfiles.irods;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.researchspace.model.field.LocalizedIOException;
import com.researchspace.netfiles.NfsAuthException;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

class IrodsHttpApiTest {

  private static final String BASE = "https://irods.example.org/irods-http-api/0.7.0";
  private static final String INFO_070 =
      "{\"api_version\":\"0.7.0\",\"build\":\"x\",\"irods_zone\":\"tempZone\","
          + "\"max_number_of_rows_per_catalog_query\":15,"
          + "\"max_size_of_request_body_in_bytes\":8388608}";

  private MockRestServiceServer server;
  private IrodsHttpApi api;

  @BeforeEach
  void setUp() {
    RestTemplate restTemplate = new RestTemplate();
    server = MockRestServiceServer.bindTo(restTemplate).build();
    api = new IrodsHttpApi(BASE, "alice", "päss", restTemplate);
  }

  @ParameterizedTest
  @CsvSource({
    "https://irods.example.org/irods-http-api/0.7.0, false, true",
    "HTTPS://irods.example.org/irods-http-api/0.7.0, false, true",
    "http://localhost:9000/irods-http-api/0.7.0, false, false",
    "http://localhost:9000/irods-http-api/0.7.0, true, true",
    "ftp://irods.example.org/x, true, false",
    "irods.example.org, true, false",
    "https://, true, false",
    "https://irods.example.org/irods-http-api/0.7.0?zone=a, false, false",
    "https://irods.example.org/irods-http-api/0.7.0?, false, false",
    "https://irods.example.org/irods-http-api/0.7.0#top, false, false",
    "https://alice:secret@irods.example.org/irods-http-api/0.7.0, false, false",
    "https://irods.example.org/research%20storage/irods-http-api/0.7.0, false, false",
    "'', true, false"
  })
  void onlyAFullHttpsUrlIsAcceptableAndHttpOnlyWhenAllowed(
      String url, boolean allowHttp, boolean expected) {
    assertEquals(expected, IrodsHttpApi.isAcceptableUrl(url, allowHttp));
  }

  @ParameterizedTest
  @CsvSource({
    "HTTPS://Irods.Example.org/irods-http-api/0.7.0/,"
        + " https://irods.example.org/irods-http-api/0.7.0",
    "https://irods.example.org:443/irods-http-api/0.7.0,"
        + " https://irods.example.org/irods-http-api/0.7.0",
    "http://localhost:80/api//, http://localhost/api",
    "https://irods.example.org:8443/api, https://irods.example.org:8443/api",
    "https://irods.example.org/irods-http-api//0.7.0,"
        + " https://irods.example.org/irods-http-api/0.7.0"
  })
  void oneServerHasOneKeyHoweverItsUrlIsSpelled(String url, String key) {
    assertEquals(key, new IrodsHttpApi(url, "alice", "päss", new RestTemplate()).serverKey());
  }

  @Test
  void infoIsReadWithoutALogin() throws IOException {
    server
        .expect(requestTo(BASE + "/info"))
        .andExpect(method(HttpMethod.GET))
        .andExpect(headerDoesNotExist(HttpHeaders.AUTHORIZATION))
        .andRespond(withSuccess(INFO_070, MediaType.APPLICATION_JSON));

    IrodsHttpApi.ServerInfo info = api.info();

    assertEquals("0.7.0", info.apiVersion());
    assertEquals(8388608L, info.maxRequestBodyBytes());
    server.verify();
  }

  @Test
  void anotherVersionIsRefusedWithItsOwnMessage() {
    server
        .expect(requestTo(BASE + "/info"))
        .andRespond(withSuccess(INFO_070.replace("0.7.0", "0.8.0"), MediaType.APPLICATION_JSON));

    LocalizedIOException refused = assertThrows(LocalizedIOException.class, () -> api.login());

    assertEquals("netFileStores.irods.httpApi.unsupportedVersion", refused.getMessage());
    server.verify(); // no /authenticate was sent
  }

  @ParameterizedTest
  @ValueSource(ints = {404, 500, 302})
  void aUrlWhereNoHttpApiAnswersIsRefusedWithItsOwnMessage(int status) {
    server.expect(requestTo(BASE + "/info")).andRespond(withStatus(HttpStatus.valueOf(status)));

    LocalizedIOException refused = assertThrows(LocalizedIOException.class, () -> api.login());

    assertEquals("netFileStores.irods.httpApi.notFound", refused.getMessage());
  }

  @Test
  void anUnreachableServerIsRefusedWithTheSameMessage() {
    server
        .expect(requestTo(BASE + "/info"))
        .andRespond(withException(new ConnectException("refused")));

    LocalizedIOException refused = assertThrows(LocalizedIOException.class, () -> api.login());

    assertEquals("netFileStores.irods.httpApi.notFound", refused.getMessage());
  }

  @Test
  void loginSendsBasicCredentialsOnceAndWrongOnesAreAnAuthenticationFailure() {
    server
        .expect(requestTo(BASE + "/info"))
        .andRespond(withSuccess(INFO_070, MediaType.APPLICATION_JSON));
    server
        .expect(requestTo(BASE + "/authenticate"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Basic YWxpY2U6cMOkc3M=")) // alice:päss
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON));

    assertThrows(NfsAuthException.class, () -> api.login());
    server.verify();
  }

  @Test
  void theSupportedVersionIsTheOneTheMessagesName() {
    MessageSourceUtils messages = new MessageSourceUtils(new JsonMessageSource());
    for (String key : List.of("unsupportedVersion", "plusInPath", "plusInUploadPath")) {
      assertThat(messages.getMessage("netFileStores.irods.httpApi." + key))
          .contains(IrodsHttpApi.SUPPORTED_VERSION);
    }
  }

  @Test
  void neitherThePasswordNorTheTokenIsInToString() {
    assertThat(api.toString()).doesNotContain("päss");
  }

  private void expectLogin() {
    expectLogin(INFO_070);
  }

  private void expectLogin(String info) {
    server
        .expect(requestTo(BASE + "/info"))
        .andRespond(withSuccess(info, MediaType.APPLICATION_JSON));
    server
        .expect(requestTo(BASE + "/authenticate"))
        .andRespond(withSuccess("t1", MediaType.TEXT_PLAIN));
  }

  private static Map<String, String> decodedParameters(ClientHttpRequest request) {
    Map<String, String> decoded = new HashMap<>();
    UriComponentsBuilder.fromUri(request.getURI())
        .build()
        .getQueryParams()
        .forEach(
            (name, values) ->
                decoded.put(name, URLDecoder.decode(values.get(0), StandardCharsets.UTF_8)));
    return decoded;
  }

  private static String withoutQuery(URI uri) {
    return uri.getScheme() + "://" + uri.getRawAuthority() + uri.getRawPath();
  }

  /** The request goes to the URL and carries the named parameters, whatever else it carries. */
  private static RequestMatcher requestToPathWithQuery(String url, Map<String, String> expected) {
    return request -> {
      assertEquals(url, withoutQuery(request.getURI()));
      Map<String, String> actual = decodedParameters(request);
      expected.forEach((name, value) -> assertEquals(value, actual.get(name), name));
    };
  }

  private void expectQuery(String genQuery2Text, String rowsJson) {
    server
        .expect(
            request -> {
              assertEquals(BASE + "/query", withoutQuery(request.getURI()));
              assertEquals(
                  Map.of("op", "execute_genquery", "parser", "genquery2", "query", genQuery2Text),
                  decodedParameters(request));
            })
        .andExpect(method(HttpMethod.GET))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer t1"))
        .andRespond(
            withSuccess(
                "{\"irods_response\":{\"status_code\":0},\"rows\":" + rowsJson + "}",
                MediaType.APPLICATION_JSON));
  }

  private static final String DATA = "/tempZone/home/alice/data";

  @Test
  void aFolderIsListedPageAfterPageUntilAnEmptyPage() throws IOException {
    expectLogin();
    String query =
        "SELECT DATA_ID, DATA_NAME, MAX(DATA_SIZE), MAX(DATA_MODIFY_TIME) WHERE COLL_NAME = '"
            + DATA
            + "' GROUP BY DATA_ID, DATA_NAME ORDER BY DATA_ID LIMIT 500 OFFSET ";
    // a short page is not the end
    expectQuery(
        query + "0",
        "[[\"10028\",\"eggs.jpg\",\"912548\",\"01796997222\"],"
            + "[\"10030\",\"coffee.jpg\",\"479299\",\"01796997111\"]]");
    expectQuery(query + "2", "[[\"10031\",\"tea.jpg\",\"7\",\"01796997000\"]]");
    expectQuery(query + "3", "[]");

    List<IrodsHttpApi.DataObject> files = api.dataObjects(DATA);

    assertEquals(
        List.of(
            new IrodsHttpApi.DataObject(10028L, "eggs.jpg", DATA, 912548L, 1796997222000L),
            new IrodsHttpApi.DataObject(10030L, "coffee.jpg", DATA, 479299L, 1796997111000L),
            new IrodsHttpApi.DataObject(10031L, "tea.jpg", DATA, 7L, 1796997000000L)),
        files);
    server.verify();
  }

  @Test
  void aFileIsFoundByItsPathAndItsReplicasAreOneFile() throws IOException {
    expectLogin();
    expectQuery(
        "SELECT DATA_ID, DATA_NAME, COLL_NAME, DATA_SIZE, DATA_MODIFY_TIME WHERE COLL_NAME ="
            + " '/tempZone/home/alice' AND DATA_NAME = 'beans & rice #1.jpg' LIMIT 50",
        // two replicas: the second is larger and newer
        "[[\"10024\",\"beans & rice #1.jpg\",\"/tempZone/home/alice\",\"100\",\"01796997000\"],"
            + "[\"10024\",\"beans & rice #1.jpg\",\"/tempZone/home/alice\",\"1000\","
            + "\"01796997111\"]]");

    IrodsHttpApi.DataObject found =
        api.dataObjectByPath("/tempZone/home/alice/beans & rice #1.jpg").orElseThrow();

    assertEquals(
        new IrodsHttpApi.DataObject(
            10024L, "beans & rice #1.jpg", "/tempZone/home/alice", 1000L, 1796997111000L),
        found);
    server.verify();
  }

  @Test
  void aFileIsFoundByItsQuotedId() throws IOException {
    expectLogin();
    expectQuery(
        "SELECT DATA_ID, DATA_NAME, COLL_NAME, DATA_SIZE, DATA_MODIFY_TIME WHERE DATA_ID = '10024'"
            + " LIMIT 50",
        "[[\"10024\",\"beans.jpg\",\"/tempZone/home/alice\",\"1000\",\"01796997111\"]]");

    assertEquals("/tempZone/home/alice/beans.jpg", api.dataObjectById(10024L).orElseThrow().path());
  }

  // the values that changed a GenQuery1 query in the live probes, a real name with a quote, and
  // names with a backslash, which GenQuery2 reads as the start of a \xNN byte
  static Stream<Arguments> namesAndTheirLiterals() {
    return Stream.of(
        Arguments.of("inj-a.txt' || = 'inj-b.txt", "'inj-a.txt'' || = ''inj-b.txt'"),
        Arguments.of("nope' || like '%", "'nope'' || like ''%'"),
        Arguments.of("it's.txt", "'it''s.txt'"),
        Arguments.of("back\\' or DATA_NAME like '%", "'back\\x5c'' or DATA_NAME like ''%'"),
        Arguments.of("a\\x41.txt", "'a\\x5cx41.txt'"));
  }

  @ParameterizedTest
  @MethodSource("namesAndTheirLiterals")
  void aNameIsAlwaysSentAsALiteralWithItsQuotesDoubled(String name, String expectedLiteral)
      throws IOException {
    expectLogin();
    expectQuery(
        "SELECT DATA_ID, DATA_NAME, COLL_NAME, DATA_SIZE, DATA_MODIFY_TIME WHERE COLL_NAME ="
            + " '/tempZone/home/alice' AND DATA_NAME = "
            + expectedLiteral
            + " LIMIT 50",
        "[]");

    assertTrue(api.dataObjectByPath("/tempZone/home/alice/" + name).isEmpty());
    server.verify();
  }

  @Test
  void aFolderNameIsQuotedTheSameWay() throws IOException {
    expectLogin();
    expectQuery(
        "SELECT COLL_ID, COLL_NAME, COLL_PARENT_NAME, COLL_MODIFY_TIME WHERE COLL_PARENT_NAME ="
            + " '/tempZone/home/alice/x'' || like ''%' ORDER BY COLL_ID LIMIT 500 OFFSET 0",
        "[]");

    assertTrue(api.subCollections("/tempZone/home/alice/x' || like '%").isEmpty());
    server.verify();
  }

  @Test
  void anItemTheUserCannotSeeIsSimplyAbsent() throws IOException {
    expectLogin();
    expectQuery(
        "SELECT COLL_ID, COLL_NAME, COLL_PARENT_NAME, COLL_MODIFY_TIME WHERE COLL_ID = '99' LIMIT"
            + " 1",
        "[]");

    assertTrue(api.collectionById(99L).isEmpty());
  }

  @Test
  void subCollectionsLeaveOutTheParentItself() throws IOException {
    expectLogin();
    String query =
        "SELECT COLL_ID, COLL_NAME, COLL_PARENT_NAME, COLL_MODIFY_TIME WHERE COLL_PARENT_NAME = '/'"
            + " ORDER BY COLL_ID LIMIT 500 OFFSET ";
    expectQuery(
        query + "0",
        "[[\"1\",\"/\",\"/\",\"01796997111\"],[\"2\",\"/tempZone\",\"/\",\"01796997111\"]]");
    expectQuery(query + "2", "[]");

    assertEquals(
        List.of("/tempZone"),
        api.subCollections("/").stream().map(IrodsHttpApi.Collection::path).toList());
  }

  // GenQuery2 repeats a row once per route of access, e.g. the user's own and a group's
  @Test
  void aFolderReachedByTwoRoutesIsListedOnce() throws IOException {
    expectLogin();
    String query =
        "SELECT COLL_ID, COLL_NAME, COLL_PARENT_NAME, COLL_MODIFY_TIME WHERE COLL_PARENT_NAME ="
            + " '/tempZone/home' ORDER BY COLL_ID LIMIT 500 OFFSET ";
    String shared = "[\"7\",\"/tempZone/home/shared\",\"/tempZone/home\",\"01796997111\"]";
    expectQuery(query + "0", "[" + shared + "," + shared + "]");
    expectQuery(query + "2", "[]");

    assertEquals(
        List.of("/tempZone/home/shared"),
        api.subCollections("/tempZone/home").stream().map(IrodsHttpApi.Collection::path).toList());
  }

  @ParameterizedTest
  @CsvSource({"0, true", "-170000, false"})
  void statSaysWhetherAPathIsACollection(int statusCode, boolean expected) throws IOException {
    expectLogin();
    server
        .expect(
            requestToPathWithQuery(
                BASE + "/collections", Map.of("op", "stat", "lpath", "/tempZone/home/alice/x y")))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer t1"))
        .andRespond(
            withSuccess(
                "{\"irods_response\":{\"status_code\":" + statusCode + "}}",
                MediaType.APPLICATION_JSON));

    assertEquals(expected, api.isCollection("/tempZone/home/alice/x y"));
  }

  private void expectDataObjectStat(int statusCode) {
    server
        .expect(
            requestToPathWithQuery(
                BASE + "/data-objects",
                Map.of("op", "stat", "lpath", "/tempZone/home/alice/bob's/a.txt")))
        .andExpect(method(HttpMethod.GET))
        .andRespond(
            withSuccess(
                "{\"irods_response\":{\"status_code\":" + statusCode + "}}",
                MediaType.APPLICATION_JSON));
  }

  @ParameterizedTest
  @CsvSource({"-171000, true", "0, false", "-166000, false"})
  void statSaysWhetherAPathIsFreeForANewFile(int statusCode, boolean free) throws IOException {
    expectLogin();
    expectDataObjectStat(statusCode);

    assertEquals(free, api.isFreeForNewDataObject("/tempZone/home/alice/bob's/a.txt"));
  }

  @Test
  void aDataObjectStatWithAnotherStatusIsNeitherFreeNorTaken() {
    expectLogin();
    expectDataObjectStat(-818000);

    assertThrows(
        IOException.class, () -> api.isFreeForNewDataObject("/tempZone/home/alice/bob's/a.txt"));
  }

  @Test
  void aQueryIrodsRefusesIsAnError() {
    expectLogin();
    server
        .expect(requestToPathWithQuery(BASE + "/query", Map.of("op", "execute_genquery")))
        .andRespond(
            withSuccess(
                "{\"irods_response\":{\"status_code\":-167000}}", MediaType.APPLICATION_JSON));

    assertThrows(IOException.class, () -> api.collectionById(1L));
  }

  // a 200 that does not say how iRODS answered is a failure, never a success
  @ParameterizedTest
  @ValueSource(strings = {"{}", "", "{\"irods_response\":{}}"})
  void anAnswerWithoutAStatusCodeIsAFailure(String body) {
    expectLogin();
    server
        .expect(requestToPathWithQuery(BASE + "/collections", Map.of("op", "stat")))
        .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

    assertThrows(IOException.class, () -> api.isCollection("/tempZone/home/alice"));
  }

  @Test
  void anExpiredTokenIsRenewedOnceAndTheCallRepeated() throws IOException {
    expectLogin(); // token t1
    server
        .expect(requestToPathWithQuery(BASE + "/collections", Map.of("op", "stat")))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer t1"))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON));
    server
        .expect(requestTo(BASE + "/authenticate"))
        .andRespond(withSuccess("t2", MediaType.TEXT_PLAIN));
    server
        .expect(requestToPathWithQuery(BASE + "/collections", Map.of("op", "stat")))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer t2"))
        .andRespond(
            withSuccess("{\"irods_response\":{\"status_code\":0}}", MediaType.APPLICATION_JSON));

    assertTrue(api.isCollection("/tempZone/home/alice"));
    server.verify();
  }

  @Test
  void aSecondRefusalIsAnAuthenticationFailureNotALoop() {
    expectLogin();
    server
        .expect(requestToPathWithQuery(BASE + "/collections", Map.of("op", "stat")))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON));
    server
        .expect(requestTo(BASE + "/authenticate"))
        .andRespond(withSuccess("t2", MediaType.TEXT_PLAIN));
    server
        .expect(requestToPathWithQuery(BASE + "/collections", Map.of("op", "stat")))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON));

    assertThrows(NfsAuthException.class, () -> api.isCollection("/tempZone/home/alice"));
    server.verify();
  }

  private void expectRead(String path, long offset, int count, byte[] answer) {
    server
        .expect(
            requestToPathWithQuery(
                BASE + "/data-objects",
                Map.of(
                    "op",
                    "read",
                    "lpath",
                    path,
                    "offset",
                    String.valueOf(offset),
                    "count",
                    String.valueOf(count))))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer t1"))
        // the real server labels the bytes of a read as JSON
        .andRespond(withSuccess(answer, MediaType.APPLICATION_JSON));
  }

  /** Field name to value; for "bytes", its length. */
  private static Map<String, String> multipartFields(ClientHttpRequest request) {
    String boundary = request.getHeaders().getContentType().getParameter("boundary");
    // ISO-8859-1 keeps one char per byte, so lengths and UTF-8 values survive the split
    String body =
        new String(((MockClientHttpRequest) request).getBodyAsBytes(), StandardCharsets.ISO_8859_1);
    Map<String, String> fields = new HashMap<>();
    for (String part : body.split("--" + Pattern.quote(boundary))) {
      int headersEnd = part.indexOf("\r\n\r\n");
      if (headersEnd < 0) {
        continue;
      }
      String headers = part.substring(0, headersEnd);
      String value = part.substring(headersEnd + 4, part.length() - 2); // before the CRLF
      Matcher name = Pattern.compile("name=\"([^\"]+)\"").matcher(headers);
      assertTrue(name.find());
      fields.put(
          name.group(1),
          "bytes".equals(name.group(1))
              ? String.valueOf(value.length())
              : new String(value.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8));
    }
    return fields;
  }

  @Test
  void aDownloadAsksForOneRangeAtATimeAndNeverPastTheEnd() throws IOException {
    int size = IrodsHttpApi.TRANSFER_BYTES + 3;
    byte[] first = new byte[IrodsHttpApi.TRANSFER_BYTES];
    Arrays.fill(first, (byte) 7);
    IrodsHttpApi.DataObject object =
        new IrodsHttpApi.DataObject(5L, "big.bin", "/tempZone/home/alice", size, 0L);
    expectLogin();
    expectRead("/tempZone/home/alice/big.bin", 0, IrodsHttpApi.TRANSFER_BYTES, first);
    expectRead(
        "/tempZone/home/alice/big.bin", IrodsHttpApi.TRANSFER_BYTES, 3, new byte[] {1, 2, 3});

    byte[] all;
    try (InputStream in = api.read(object)) {
      all = in.readAllBytes();
    }

    assertEquals(size, all.length);
    assertArrayEquals(new byte[] {1, 2, 3}, Arrays.copyOfRange(all, size - 3, size));
    server.verify();
  }

  @Test
  void aRangeShorterThanAskedFailsTheDownload() throws IOException {
    IrodsHttpApi.DataObject object =
        new IrodsHttpApi.DataObject(5L, "f.bin", "/tempZone/home/alice", 10L, 0L);
    expectLogin();
    expectRead("/tempZone/home/alice/f.bin", 0, 10, new byte[4]);

    try (InputStream in = api.read(object)) {
      assertThrows(IOException.class, in::readAllBytes);
    }
  }

  private void expectFailedRead(String path, long offset) {
    server
        .expect(
            requestToPathWithQuery(
                BASE + "/data-objects",
                Map.of("op", "read", "lpath", path, "offset", String.valueOf(offset))))
        .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
  }

  @ParameterizedTest
  @CsvSource({"/tempZone/home/alice, it's.txt", "/tempZone/home/alice/bob's, f.txt"})
  void aFirstRangeThatFailsOnAQuotedPathNamesTheQuote(String collection, String name)
      throws IOException {
    IrodsHttpApi.DataObject object = new IrodsHttpApi.DataObject(5L, name, collection, 10L, 0L);
    expectLogin();
    expectFailedRead(object.path(), 0);

    LocalizedIOException refused;
    try (InputStream in = api.read(object)) {
      refused = assertThrows(LocalizedIOException.class, in::readAllBytes);
    }

    assertThat(new MessageSourceUtils(new JsonMessageSource()).getMessage(refused))
        .contains("a single quote");
  }

  @Test
  void aRefusedTokenOnAQuotedPathStaysAnAuthenticationFailure() throws IOException {
    IrodsHttpApi.DataObject object =
        new IrodsHttpApi.DataObject(5L, "it's.txt", "/tempZone/home/alice", 10L, 0L);
    expectLogin();
    server
        .expect(requestToPathWithQuery(BASE + "/data-objects", Map.of("op", "read")))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
    server
        .expect(requestTo(BASE + "/authenticate"))
        .andRespond(withSuccess("t2", MediaType.TEXT_PLAIN));
    server
        .expect(requestToPathWithQuery(BASE + "/data-objects", Map.of("op", "read")))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

    try (InputStream in = api.read(object)) {
      assertThrows(NfsAuthException.class, in::readAllBytes);
    }
  }

  @Test
  void aFirstRangeThatFailsOnAPathWithoutAQuoteKeepsTheReadFailure() throws IOException {
    IrodsHttpApi.DataObject object =
        new IrodsHttpApi.DataObject(5L, "f.txt", "/tempZone/home/alice", 10L, 0L);
    expectLogin();
    expectFailedRead(object.path(), 0);

    IOException failed;
    try (InputStream in = api.read(object)) {
      failed = assertThrows(IOException.class, in::readAllBytes);
    }

    assertEquals("iRODS HTTP API read failed: HTTP 500", failed.getMessage());
  }

  @Test
  void aLaterRangeThatFailsOnAQuotedPathKeepsTheReadFailure() throws IOException {
    IrodsHttpApi.DataObject object =
        new IrodsHttpApi.DataObject(
            5L, "it's.bin", "/tempZone/home/alice", IrodsHttpApi.TRANSFER_BYTES + 3, 0L);
    expectLogin();
    expectRead(
        object.path(), 0, IrodsHttpApi.TRANSFER_BYTES, new byte[IrodsHttpApi.TRANSFER_BYTES]);
    expectFailedRead(object.path(), IrodsHttpApi.TRANSFER_BYTES);

    IOException failed;
    try (InputStream in = api.read(object)) {
      failed = assertThrows(IOException.class, in::readAllBytes);
    }

    assertEquals("iRODS HTTP API read failed: HTTP 500", failed.getMessage());
  }

  @Test
  void anEmptyFileIsReadWithoutARequest() throws IOException {
    try (InputStream in =
        api.read(new IrodsHttpApi.DataObject(5L, "e", "/tempZone/home/alice", 0L, 0L))) {
      assertEquals(-1, in.read());
    }
    server.verify();
  }

  @Test
  void anUploadGoesInChunksUnderTheBodyLimitTheFirstTruncatingTheRestAppending(@TempDir Path dir)
      throws IOException {
    // body limit 1 MiB: chunks of 1 MiB minus the multipart allowance
    int chunk = 1024 * 1024 - IrodsHttpApi.MULTIPART_OVERHEAD_BYTES;
    File source = dir.resolve("é漢.bin").toFile();
    Files.write(source.toPath(), new byte[chunk + 5]);
    expectLogin(INFO_070.replace("8388608", "1048576"));
    List<Map<String, String>> sent = new ArrayList<>();
    for (long stored : new long[] {chunk, chunk + 5}) {
      server
          .expect(requestTo(BASE + "/data-objects"))
          .andExpect(method(HttpMethod.POST))
          .andExpect(request -> sent.add(multipartFields(request)))
          .andRespond(
              withSuccess("{\"irods_response\":{\"status_code\":0}}", MediaType.APPLICATION_JSON));
      expectStoredSize("é漢.bin", stored);
    }

    IrodsHttpApi.DataObject stored = api.write(source, "/tempZone/home/alice/é漢.bin");

    server.verify();
    assertEquals(7L, stored.id());
    assertEquals(chunk + 5, stored.size());

    assertEquals(
        List.of(
            Map.of(
                "op",
                "write",
                "lpath",
                "/tempZone/home/alice/é漢.bin",
                "offset",
                "0",
                "truncate",
                "1",
                "bytes",
                String.valueOf(chunk)),
            Map.of(
                "op",
                "write",
                "lpath",
                "/tempZone/home/alice/é漢.bin",
                "offset",
                String.valueOf(chunk),
                "truncate",
                "0",
                "bytes",
                "5")),
        sent);
  }

  @ParameterizedTest
  @ValueSource(strings = {"65536", "0"})
  void aBodyLimitWithNoRoomForBytesFailsBeforeAnythingIsSent(String limit, @TempDir Path dir)
      throws IOException {
    File source = Files.writeString(dir.resolve("a.txt"), "abc").toFile();
    expectLogin(INFO_070.replace("8388608", limit));

    assertThrows(IOException.class, () -> api.write(source, "/tempZone/home/alice/a.txt"));
  }

  @Test
  void anEmptyFileIsWrittenAsOneTruncatingRequest(@TempDir Path dir) throws IOException {
    File source = Files.writeString(dir.resolve("e.txt"), "").toFile();
    expectLogin();
    List<Map<String, String>> sent = new ArrayList<>();
    server
        .expect(requestTo(BASE + "/data-objects"))
        .andExpect(request -> sent.add(multipartFields(request)))
        .andRespond(
            withSuccess("{\"irods_response\":{\"status_code\":0}}", MediaType.APPLICATION_JSON));
    expectStoredSize("e.txt", 0L);

    api.write(source, "/tempZone/home/alice/e.txt");

    server.verify();
    assertEquals("1", sent.get(0).get("truncate"));
    assertEquals("0", sent.get(0).get("bytes"));
  }

  // null: no such object
  private void expectStoredSize(String name, Long size) {
    expectStoredObject(7, name, size);
  }

  private void expectStoredObject(long id, String name, Long size) {
    expectQuery(
        "SELECT DATA_ID, DATA_NAME, COLL_NAME, DATA_SIZE, DATA_MODIFY_TIME WHERE COLL_NAME ="
            + " '/tempZone/home/alice' AND DATA_NAME = '"
            + name
            + "' LIMIT 50",
        size == null
            ? "[]"
            : "[[\""
                + id
                + "\",\""
                + name
                + "\",\"/tempZone/home/alice\",\""
                + size
                + "\",\"01796997000\"]]");
  }

  private void expectWrite() {
    server
        .expect(requestTo(BASE + "/data-objects"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            withSuccess("{\"irods_response\":{\"status_code\":0}}", MediaType.APPLICATION_JSON));
  }

  private File twoChunkSource(Path dir) throws IOException {
    File source = dir.resolve("a.bin").toFile();
    Files.write(source.toPath(), new byte[1024 * 1024 - IrodsHttpApi.MULTIPART_OVERHEAD_BYTES + 5]);
    expectLogin(INFO_070.replace("8388608", "1048576"));
    return source;
  }

  @Test
  void aChunkStoredShorterThanSentStopsTheUploadBeforeTheNextChunk(@TempDir Path dir)
      throws IOException {
    File source = twoChunkSource(dir);
    expectWrite();
    expectStoredSize("a.bin", 1000L);

    IrodsHttpApi.IncompleteWriteException failed =
        assertThrows(
            IrodsHttpApi.IncompleteWriteException.class,
            () -> api.write(source, "/tempZone/home/alice/a.bin"));
    server.verify();
    assertEquals(7L, failed.id());
  }

  @Test
  void aChunkAfterWhichTheObjectIsGoneStopsTheUpload(@TempDir Path dir) throws IOException {
    File source = twoChunkSource(dir);
    expectWrite();
    expectStoredSize("a.bin", null);

    IOException failed =
        assertThrows(IOException.class, () -> api.write(source, "/tempZone/home/alice/a.bin"));

    assertFalse(failed instanceof IrodsHttpApi.IncompleteWriteException);
    server.verify();
  }

  @Test
  void aWriteThatIrodsRefusesFails(@TempDir Path dir) throws IOException {
    File source = Files.writeString(dir.resolve("a.txt"), "abc").toFile();
    expectLogin();
    server
        .expect(requestTo(BASE + "/data-objects"))
        .andRespond(
            withSuccess(
                "{\"irods_response\":{\"status_code\":-175000}}", MediaType.APPLICATION_JSON));

    IOException failed =
        assertThrows(
            IOException.class, () -> api.write(source, "/tempZone/home/alice/missing/a.txt"));

    // iRODS refused the request, so nothing at the name can be the write's own
    assertFalse(failed instanceof IrodsHttpApi.UnconfirmedWriteException);
  }

  private static ResponseCreator irodsAnswers(String body) {
    return withSuccess(body, MediaType.APPLICATION_JSON);
  }

  static Stream<Arguments> firstWriteAnswers() {
    return Stream.of(
        Arguments.of(
            "read timeout", withException(new SocketTimeoutException("Read timed out")), true),
        Arguments.of("reset", withException(new SocketException("Connection reset")), true),
        Arguments.of("no connection", withException(new ConnectException("refused")), true),
        Arguments.of("500", withStatus(HttpStatus.INTERNAL_SERVER_ERROR), true),
        Arguments.of("502", withStatus(HttpStatus.BAD_GATEWAY), true),
        Arguments.of("504", withStatus(HttpStatus.GATEWAY_TIMEOUT), true),
        Arguments.of("no status code", irodsAnswers("{}"), true),
        Arguments.of("not JSON", irodsAnswers("<html>"), true),
        Arguments.of(
            "iRODS status", irodsAnswers("{\"irods_response\":{\"status_code\":-818000}}"), false),
        Arguments.of("400", withStatus(HttpStatus.BAD_REQUEST), false),
        Arguments.of("403", withStatus(HttpStatus.FORBIDDEN), false),
        Arguments.of("413", withStatus(HttpStatus.PAYLOAD_TOO_LARGE), false));
  }

  // without a definite refusal, iRODS may hold some or all of the file
  @ParameterizedTest(name = "{0}: unconfirmed {2}")
  @MethodSource("firstWriteAnswers")
  void aFirstWriteIsUnconfirmedUnlessItWasRefused(
      String answer, ResponseCreator response, boolean unconfirmed, @TempDir Path dir)
      throws IOException {
    File source = Files.writeString(dir.resolve("a.txt"), "abc").toFile();
    expectLogin();
    server.expect(requestTo(BASE + "/data-objects")).andRespond(response);

    IOException failed =
        assertThrows(IOException.class, () -> api.write(source, "/tempZone/home/alice/a.txt"));

    server.verify();
    assertEquals(unconfirmed, failed instanceof IrodsHttpApi.UnconfirmedWriteException);
    assertFalse(failed instanceof IrodsHttpApi.PartlyWrittenException);
  }

  @Test
  void aFirstWriteWhoseLoginIsRefusedIsAnAuthenticationFailure(@TempDir Path dir)
      throws IOException {
    File source = Files.writeString(dir.resolve("a.txt"), "abc").toFile();
    expectLogin();
    server
        .expect(requestTo(BASE + "/data-objects"))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
    server
        .expect(requestTo(BASE + "/authenticate"))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

    assertThrows(NfsAuthException.class, () -> api.write(source, "/tempZone/home/alice/a.txt"));
    server.verify();
  }

  /** Gives this many bytes, then fails as a broken local disk would. */
  private static InputStream readableFor(int bytes) {
    return new SequenceInputStream(
        new ByteArrayInputStream(new byte[bytes]),
        new InputStream() {
          @Override
          public int read() throws IOException {
            throw new IOException("local read failed");
          }
        });
  }

  @Test
  void aLocalReadThatFailsAfterAConfirmedChunkCarriesTheIdOfWhatWasWritten() throws IOException {
    int chunk = 1024 * 1024 - IrodsHttpApi.MULTIPART_OVERHEAD_BYTES;
    expectLogin(INFO_070.replace("8388608", "1048576"));
    expectWrite();
    expectStoredSize("a.bin", (long) chunk);

    IrodsHttpApi.PartlyWrittenException failed =
        assertThrows(
            IrodsHttpApi.PartlyWrittenException.class,
            () -> api.write(readableFor(chunk), chunk + 5, "/tempZone/home/alice/a.bin"));

    server.verify();
    assertEquals(7L, failed.id());
  }

  @Test
  void aLocalReadThatFailsBeforeAnythingWasSentIsAPlainFailure() {
    server
        .expect(requestTo(BASE + "/info"))
        .andRespond(withSuccess(INFO_070, MediaType.APPLICATION_JSON));

    IOException failed =
        assertThrows(
            IOException.class, () -> api.write(readableFor(0), 5, "/tempZone/home/alice/a.bin"));

    server.verify();
    assertFalse(failed instanceof IrodsHttpApi.UnconfirmedWriteException);
  }

  // something replaced the object between two chunks: only the first id is the write's own
  @Test
  void aChunkFoundInAnotherObjectStopsTheUploadWithTheFirstId(@TempDir Path dir)
      throws IOException {
    int chunk = 1024 * 1024 - IrodsHttpApi.MULTIPART_OVERHEAD_BYTES;
    File source = twoChunkSource(dir);
    expectWrite();
    expectStoredSize("a.bin", (long) chunk);
    expectWrite();
    expectStoredObject(8, "a.bin", chunk + 5L);

    IrodsHttpApi.PartlyWrittenException failed =
        assertThrows(
            IrodsHttpApi.PartlyWrittenException.class,
            () -> api.write(source, "/tempZone/home/alice/a.bin"));

    server.verify();
    assertEquals(7L, failed.id());
    assertFalse(failed instanceof IrodsHttpApi.IncompleteWriteException);
  }

  // iRODS accepted the first chunk, but whether it is stored is unknown
  @Test
  void aFirstChunkWhoseLookupFailsIsAnUnconfirmedWriteWithoutAnId(@TempDir Path dir)
      throws IOException {
    File source = Files.writeString(dir.resolve("a.txt"), "abc").toFile();
    expectLogin();
    expectWrite();
    server
        .expect(requestToPathWithQuery(BASE + "/query", Map.of("op", "execute_genquery")))
        .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

    IOException failed =
        assertThrows(IOException.class, () -> api.write(source, "/tempZone/home/alice/a.txt"));

    server.verify();
    assertTrue(failed instanceof IrodsHttpApi.UnconfirmedWriteException);
    assertFalse(failed instanceof IrodsHttpApi.PartlyWrittenException);
  }

  @Test
  void aChunkThatFailsAfterAConfirmedOneCarriesTheIdOfWhatWasWritten(@TempDir Path dir)
      throws IOException {
    File source = twoChunkSource(dir);
    expectWrite();
    expectStoredSize("a.bin", (long) (1024 * 1024 - IrodsHttpApi.MULTIPART_OVERHEAD_BYTES));
    server
        .expect(requestTo(BASE + "/data-objects"))
        .andRespond(
            withSuccess(
                "{\"irods_response\":{\"status_code\":-818000}}", MediaType.APPLICATION_JSON));

    IrodsHttpApi.PartlyWrittenException failed =
        assertThrows(
            IrodsHttpApi.PartlyWrittenException.class,
            () -> api.write(source, "/tempZone/home/alice/a.bin"));
    server.verify();
    assertEquals(7L, failed.id());
    assertThat(failed.getCause()).hasMessageContaining("-818000");
  }

  @Test
  void removeDeletesForGood() throws IOException {
    expectLogin();
    server
        .expect(requestTo(BASE + "/data-objects"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(
            content()
                .formDataContains(
                    Map.of(
                        "op",
                        "remove",
                        "lpath",
                        "/tempZone/home/alice/a.txt",
                        "catalog-only",
                        "0",
                        "no-trash",
                        "1")))
        .andRespond(
            withSuccess("{\"irods_response\":{\"status_code\":0}}", MediaType.APPLICATION_JSON));

    api.remove("/tempZone/home/alice/a.txt");
    server.verify();
  }

  private static final String PARTIAL =
      "/tempZone/home/alice/rspace-move-0123456789abcdef0123456789abcdef.part";
  private static final String FINAL_NAME = "/tempZone/home/alice/é漢 it's.bin";

  private void expectRename(int httpStatus, int statusCode) {
    server
        .expect(requestTo(BASE + "/data-objects"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer t1"))
        .andExpect(
            content()
                .formDataContains(
                    Map.of("op", "rename", "old-lpath", PARTIAL, "new-lpath", FINAL_NAME)))
        .andRespond(
            withStatus(HttpStatus.valueOf(httpStatus))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"irods_response\":{\"status_code\":" + statusCode + "}}"));
  }

  @Test
  void renameSendsBothPathsAndTakesStatusZeroAsDone() throws IOException {
    expectLogin();
    expectRename(200, 0);

    api.rename(PARTIAL, FINAL_NAME);

    server.verify();
  }

  // -834000: a data object has the name; -809000: another rename or create took it at that instant
  @ParameterizedTest
  @ValueSource(ints = {-834000, -809000})
  void aRenameOntoANameThatExistsIsItsOwnFailure(int statusCode) {
    expectLogin();
    expectRename(200, statusCode);

    assertThrows(IrodsHttpApi.NameTakenException.class, () -> api.rename(PARTIAL, FINAL_NAME));
  }

  // a folder of that name, another refusal, and a source that is gone (HTTP 400, refused before the
  // status is read)
  @ParameterizedTest
  @CsvSource({"200, -1105000", "200, -818000", "400, -171000"})
  void aRenameRefusedForAnotherReasonIsAPlainFailure(int httpStatus, int statusCode) {
    expectLogin();
    expectRename(httpStatus, statusCode);

    IOException failed = assertThrows(IOException.class, () -> api.rename(PARTIAL, FINAL_NAME));

    assertFalse(failed instanceof IrodsHttpApi.NameTakenException);
  }

  private static final String SHARED = "/tempZone/home/bob/shared";
  private static final String BOB_OWNS =
      "{\"name\":\"bob\",\"perm\":\"own\",\"type\":\"rodsuser\",\"zone\":\"tempZone\"}";
  private static final String GROUP_OWNS =
      "{\"name\":\"labgroup\",\"perm\":\"own\",\"type\":\"rodsgroup\"," + "\"zone\":\"tempZone\"}";

  private static String collectionStat(String inheritance, String permissions) {
    return "{\"irods_response\":{\"status_code\":0},\"type\":\"collection\","
        + "\"inheritance_enabled\":"
        + inheritance
        + ",\"permissions\":"
        + permissions
        + ",\"registered\":true,\"modified_at\":1796997000}";
  }

  private static String alice(String perm, String type, String zone) {
    return "{\"name\":\"alice\",\"perm\":\""
        + perm
        + "\",\"type\":\""
        + type
        + "\",\"zone\":\""
        + zone
        + "\"}";
  }

  private void expectCollectionStat(String answer) {
    expectCollectionStat(SHARED, answer);
  }

  private void expectCollectionStat(String path, String answer) {
    server
        .expect(requestToPathWithQuery(BASE + "/collections", Map.of("op", "stat", "lpath", path)))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess(answer, MediaType.APPLICATION_JSON));
  }

  private void expectMembership(String answer) {
    server
        .expect(
            requestToPathWithQuery(
                BASE + "/users-groups",
                Map.of(
                    "op",
                    "is_member_of_group",
                    "group",
                    "labgroup",
                    "user",
                    "alice",
                    "zone",
                    "tempZone")))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess(answer, MediaType.APPLICATION_JSON));
  }

  static Stream<Arguments> collectionStatsThatNeedNoMembershipRequest() {
    return Stream.of(
        Arguments.of(SHARED, collectionStat("false", "[" + BOB_OWNS + "]"), true),
        Arguments.of(
            SHARED,
            collectionStat(
                "true", "[" + BOB_OWNS + "," + alice("own", "rodsuser", "tempZone") + "]"),
            true),
        Arguments.of(
            SHARED,
            collectionStat("true", "[" + alice("own", "rodsadmin", "tempZone") + "]"),
            true),
        Arguments.of(
            SHARED,
            collectionStat(
                "true",
                "[" + BOB_OWNS + "," + alice("modify_object", "rodsuser", "tempZone") + "]"),
            false),
        Arguments.of(
            SHARED,
            collectionStat("true", "[" + alice("own", "rodsuser", "otherZone") + "]"),
            false),
        Arguments.of(SHARED, collectionStat("\"no\"", "[" + BOB_OWNS + "]"), false),
        Arguments.of(SHARED, collectionStat("true", "{}"), false),
        Arguments.of(SHARED, "{\"irods_response\":{\"status_code\":0},\"permissions\":[]}", false),
        Arguments.of(SHARED, "{\"irods_response\":{\"status_code\":-170000}}", false),
        // no zone segment to compare an entry with
        Arguments.of(
            "/", collectionStat("true", "[" + alice("own", "rodsuser", "tempZone") + "]"), false));
  }

  // false means "not shown", which the move answers with a direct write
  @ParameterizedTest
  @MethodSource("collectionStatsThatNeedNoMembershipRequest")
  void theCollectionStatSaysWhetherTheUserOwnsWhatTheyCreate(
      String path, String answer, boolean owns) throws IOException {
    expectLogin();
    expectCollectionStat(path, answer);

    assertEquals(owns, api.ownsWhatItCreatesIn(path));
    server.verify();
  }

  @Test
  void ownThroughAGroupTheUserIsInCounts() throws IOException {
    expectLogin();
    expectCollectionStat(
        collectionStat(
            "true",
            "["
                + BOB_OWNS
                + ","
                + GROUP_OWNS
                + ","
                + alice("modify_object", "rodsuser", "tempZone")
                + "]"));
    expectMembership("{\"irods_response\":{\"status_code\":0},\"is_member\":true}");

    assertTrue(api.ownsWhatItCreatesIn(SHARED));
    server.verify();
  }

  // a non-zero status of the membership request does not count either
  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"irods_response\":{\"status_code\":0},\"is_member\":false}",
        "{\"irods_response\":{\"status_code\":-818000}}"
      })
  void ownThroughAGroupTheUserIsNotInDoesNotCount(String membership) throws IOException {
    expectLogin();
    expectCollectionStat(collectionStat("true", "[" + BOB_OWNS + "," + GROUP_OWNS + "]"));
    expectMembership(membership);

    assertFalse(api.ownsWhatItCreatesIn(SHARED));
    server.verify();
  }

  @Test
  void aCollectionStatWithoutAStatusCodeIsAFailure() {
    expectLogin();
    expectCollectionStat("{}");

    assertThrows(IOException.class, () -> api.ownsWhatItCreatesIn(SHARED));
  }
}
