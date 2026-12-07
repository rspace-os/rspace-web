package com.researchspace.snapgene.wclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.apiutils.rest.utils.SimpleResilienceFacade;
import com.researchspace.zmq.snapgene.requests.GeneratePngMapConfig;
import com.researchspace.zmq.snapgene.requests.ReportEnzymesConfig;
import com.researchspace.zmq.snapgene.responses.SnapgeneResponse;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

@ExtendWith(MockitoExtension.class)
class SnapgeneWSClientImplTest {

  private static final byte[] DOWNLOADED = "converted".getBytes(StandardCharsets.UTF_8);

  @Mock RestTemplate template;
  @Captor ArgumentCaptor<HttpEntity<MultiValueMap<String, Object>>> request;
  @TempDir File tempDir;
  SnapgeneWSClientImpl client;

  @BeforeEach
  void setUp() {
    client =
        new SnapgeneWSClientImpl(
            URI.create("http://snapgene.example"),
            template,
            new SimpleResilienceFacade("snapgene", 10, 20),
            () -> "customer");
    client.init();
  }

  @Test
  void convertedDnaFileIsWrittenToANewTempFileAndDeleted() throws IOException {
    String serverFileName = "../escaped-" + System.nanoTime() + ".dna";
    when(template.exchange(
            eq(URI.create("http://snapgene.example/snapgene/importDNAFile")),
            eq(HttpMethod.POST),
            any(HttpEntity.class),
            eq(SnapgeneResponse.class)))
        .thenReturn(ResponseEntity.ok(response(serverFileName)));
    when(template.getForEntity(any(URI.class), eq(byte[].class)))
        .thenReturn(ResponseEntity.ok(DOWNLOADED));
    when(template.exchange(
            eq(URI.create("http://snapgene.example/snapgene/reportEnzymes")),
            eq(HttpMethod.POST),
            any(HttpEntity.class),
            eq(String.class)))
        .thenReturn(ResponseEntity.ok("enzymes"));

    String enzymes = client.enzymes(writeFile("sequence.fasta"), new ReportEnzymesConfig()).get();

    assertEquals("enzymes", enzymes);
    verify(template)
        .exchange(
            eq(URI.create("http://snapgene.example/snapgene/reportEnzymes")),
            eq(HttpMethod.POST),
            request.capture(),
            eq(String.class));
    assertThat(sentFile(request.getValue())).doesNotExist();
    File tmp = FileUtils.getTempDirectory();
    assertThat(new File(tmp, serverFileName)).doesNotExist();
    assertThat(new File(tmp, new File(serverFileName).getName())).doesNotExist();
  }

  @Test
  void pngIsDownloadedOnce() throws IOException {
    when(template.exchange(
            eq(URI.create("http://snapgene.example/snapgene/exportPng")),
            eq(HttpMethod.POST),
            any(HttpEntity.class),
            eq(SnapgeneResponse.class)))
        .thenReturn(ResponseEntity.ok(response("map.png")));
    when(template.getForEntity(any(URI.class), eq(byte[].class)))
        .thenReturn(ResponseEntity.ok(DOWNLOADED));

    byte[] png =
        client
            .uploadAndDownloadPng(writeFile("plasmid.dna"), GeneratePngMapConfig.builder().build())
            .get();

    assertArrayEquals(DOWNLOADED, png);
    verify(template, times(1)).getForEntity(any(URI.class), eq(byte[].class));
  }

  @Test
  void convertedDnaFileIsDeletedAfterPngExport() throws IOException {
    when(template.exchange(
            eq(URI.create("http://snapgene.example/snapgene/importDNAFile")),
            eq(HttpMethod.POST),
            any(HttpEntity.class),
            eq(SnapgeneResponse.class)))
        .thenReturn(ResponseEntity.ok(response("converted.dna")));
    when(template.exchange(
            eq(URI.create("http://snapgene.example/snapgene/exportPng")),
            eq(HttpMethod.POST),
            request.capture(),
            eq(SnapgeneResponse.class)))
        .thenReturn(ResponseEntity.ok(response("map.png")));
    when(template.getForEntity(any(URI.class), eq(byte[].class)))
        .thenReturn(ResponseEntity.ok(DOWNLOADED));

    byte[] png =
        client
            .uploadAndDownloadPng(
                writeFile("sequence.fasta"), GeneratePngMapConfig.builder().build())
            .get();

    assertArrayEquals(DOWNLOADED, png);
    assertThat(sentFile(request.getValue())).doesNotExist();
  }

  private static File sentFile(HttpEntity<MultiValueMap<String, Object>> entity)
      throws IOException {
    return ((FileSystemResource) entity.getBody().getFirst("file")).getFile();
  }

  private SnapgeneResponse response(String outputFileName) {
    SnapgeneResponse response = new SnapgeneResponse();
    response.setOutputFileName(outputFileName);
    return response;
  }

  private File writeFile(String name) throws IOException {
    File file = new File(tempDir, name);
    Files.writeString(file.toPath(), "ACGT");
    return file;
  }
}
