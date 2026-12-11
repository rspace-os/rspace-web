package com.researchspace.service.inventory.csvexport;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Captures what an exporter writes into a stream, as UTF-8 text. */
final class CsvTestOutput {

  @FunctionalInterface
  interface StreamWriter {
    void writeTo(OutputStream out) throws IOException;
  }

  private CsvTestOutput() {}

  static String write(StreamWriter writer) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    writer.writeTo(out);
    return out.toString(StandardCharsets.UTF_8);
  }
}
