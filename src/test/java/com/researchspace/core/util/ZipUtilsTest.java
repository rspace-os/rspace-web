package com.researchspace.core.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.FileTime;
import java.util.Collection;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.filefilter.FalseFileFilter;
import org.apache.commons.io.filefilter.FileFilterUtils;
import org.apache.commons.io.filefilter.TrueFileFilter;
import org.apache.commons.io.filefilter.WildcardFileFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class ZipUtilsTest {

  @TempDir public File tempFolder;
  private String PREFIX;
  private String EXTRACTED;
  private String ROOTFOLDER;
  private File ROOTFOLDER_FILE;
  File EXTRACTED_FOLDER;
  // contents of file A
  final String EXPECTED_CONTENTS = "this is file A.";

  @BeforeEach
  public void setUp() throws Exception {
    PREFIX = tempFolder.getAbsolutePath();
    EXTRACTED = PREFIX + "extracted/";
    ROOTFOLDER = "src/test/resources/archives/rootFolder/";
    ROOTFOLDER_FILE = new File(ROOTFOLDER);
    FileUtils.copyDirectoryToDirectory(ROOTFOLDER_FILE, tempFolder);
    EXTRACTED_FOLDER = new File(EXTRACTED);
    EXTRACTED_FOLDER.mkdir();
  }

  @AfterEach
  public void tearDown() throws Exception {
    FileUtils.deleteDirectory(EXTRACTED_FOLDER);
  }

  @Test
  public void testFileFilter() throws IOException {
    // get 2 files
    assertThat(FileUtils.listFiles(ROOTFOLDER_FILE, TrueFileFilter.TRUE, null)).hasSize(2);
    Collection dirs =
        FileUtils.listFilesAndDirs(
            ROOTFOLDER_FILE, FalseFileFilter.FALSE, new WildcardFileFilter("*evel1"));
    // this includes the original direcotry
    assertThat(dirs).hasSize(2);
  }

  @Test
  public void test2() throws IOException {
    String path = "src/test/resources/chem-data-sheets.zip";
    ZipUtils.extractZip(path, PREFIX + "extracted");
    assertThat(EXTRACTED_FOLDER.listFiles()).hasSize(1);
  }

  @Test
  public void test() throws IOException {
    ZipUtils.createZip(PREFIX + "archive.zip", new File(ROOTFOLDER));
    ZipUtils.extractZip(PREFIX + "archive.zip", PREFIX + "extracted");
    assertThat(EXTRACTED_FOLDER.listFiles()).hasSize(1);
    File zipRoot = new File(EXTRACTED + "rootFolder");
    // 2 files
    assertThat(
            FileUtils.listFiles(zipRoot, FileFilterUtils.makeSVNAware(TrueFileFilter.TRUE), null))
        .hasSize(2);
    String contents = FileUtils.readFileToString(new File(zipRoot, "a.txt"));
    assertEquals(EXPECTED_CONTENTS, contents);
  }

  @Test
  public void createZipReturningCrc32MatchesFileChecksum() throws IOException {
    File content = createChecksumFixture();
    File zip = new File(tempFolder, "crc.zip");

    long crc = ZipUtils.createZipReturningCrc32(zip, content);

    assertEquals(FileUtils.checksumCRC32(zip), crc);
    ZipUtils.extractZip(zip, EXTRACTED_FOLDER);
    File extracted = new File(EXTRACTED_FOLDER, content.getName());
    assertThat(new File(extracted, "empty")).isEmptyDirectory();
    assertThat(new File(extracted, ".hidden")).hasContent("hidden");
    assertThat(new File(extracted, "nested/deeper/c.txt")).hasContent("c");
    assertThat(new File(extracted, "nested/large.bin"))
        .hasSameBinaryContentAs(new File(content, "nested/large.bin"));
  }

  @Test
  public void createZipReturningCrc32WritesSameBytesAsCreateZip() throws IOException {
    File content = createChecksumFixture();
    File plainZip = new File(tempFolder, "plain.zip");
    File crcZip = new File(tempFolder, "withCrc.zip");

    resetAccessTimes(content);
    ZipUtils.createZip(plainZip, content);
    resetAccessTimes(content);
    ZipUtils.createZipReturningCrc32(crcZip, content);

    assertArrayEquals(
        FileUtils.readFileToByteArray(plainZip), FileUtils.readFileToByteArray(crcZip));
  }

  // entries record each file's last-access time, which reading during the first pass can change
  private static void resetAccessTimes(File root) throws IOException {
    FileTime fixed = FileTime.fromMillis(1_700_000_000_000L);
    List<Path> paths;
    try (Stream<Path> walk = Files.walk(root.toPath())) {
      paths = walk.toList();
    }
    // set after listing, since listing a directory can update its access time
    for (Path path : paths) {
      Files.getFileAttributeView(path, BasicFileAttributeView.class).setTimes(null, fixed, null);
    }
  }

  // nested and empty folders, a hidden file, and a binary file larger than the 8 KB stream buffer
  private File createChecksumFixture() throws IOException {
    File content = new File(tempFolder, "content");
    File deeper = new File(content, "nested/deeper");
    deeper.mkdirs();
    new File(content, "empty").mkdirs();
    FileUtils.writeStringToFile(new File(content, ".hidden"), "hidden", "UTF-8");
    FileUtils.writeStringToFile(new File(deeper, "c.txt"), "c", "UTF-8");
    byte[] binary = new byte[100_000];
    new Random(42).nextBytes(binary);
    FileUtils.writeByteArrayToFile(new File(content, "nested/large.bin"), binary);
    return content;
  }
}
