package com.researchspace.service.chemistry;

import com.researchspace.model.ChemElementsFormat;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.dtos.chemistry.ChemicalExportFormat;
import com.researchspace.model.dtos.chemistry.ChemicalSearchResultsDTO;
import com.researchspace.model.dtos.chemistry.ElementalAnalysisDTO;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Test {@link ChemistryProvider} that answers like {@link DefaultChemistryProvider} and records,
 * per call, the method, whether a transaction was active, and the calling thread.
 */
public class RecordingChemistryProvider implements ChemistryProvider {

  /** One provider call. */
  public record Call(String method, boolean inTransaction, Thread thread) {}

  private final DefaultChemistryProvider delegate = new DefaultChemistryProvider();
  private final List<Call> calls = new CopyOnWriteArrayList<>();

  public RecordingChemistryProvider() {
    delegate.setConvertedChemString("converted");
    delegate.setChemString("C");
  }

  private void record(String method) {
    calls.add(
        new Call(
            method,
            TransactionSynchronizationManager.isActualTransactionActive(),
            Thread.currentThread()));
  }

  /** The conversion and image calls, which must run outside the field transaction. */
  public List<Call> conversionCalls() {
    return calls.stream().filter(call -> !call.method().equals("save")).toList();
  }

  public void clear() {
    calls.clear();
  }

  @Override
  public byte[] exportToImage(
      String chemicalString, String inputFormat, ChemicalExportFormat format) {
    record("exportToImage");
    return new byte[] {(byte) 0x89, 'P', 'N', 'G'};
  }

  @Override
  public RSChemElement save(RSChemElement rsChemElement) {
    record("save");
    return delegate.save(rsChemElement);
  }

  @Override
  public String convertToDefaultFormat(String chemical) {
    record("convertToDefaultFormat");
    return delegate.convertToDefaultFormat(chemical);
  }

  @Override
  public String convertToDefaultFormat(String chemicalInput, String inputFormat) {
    record("convertToDefaultFormat");
    return delegate.convertToDefaultFormat(chemicalInput, inputFormat);
  }

  @Override
  public String convert(String chemical, String outputFormat) {
    record("convert");
    return delegate.convert(chemical, outputFormat);
  }

  @Override
  public String convert(String chemical, String inputFormat, String outputFormat) {
    record("convert");
    return delegate.convert(chemical, inputFormat, outputFormat);
  }

  @Override
  public String convert(File file) throws IOException {
    record("convert");
    return delegate.convert(file);
  }

  @Override
  public Optional<ElementalAnalysisDTO> getProperties(String chemical) {
    return delegate.getProperties(chemical);
  }

  @Override
  public Optional<ElementalAnalysisDTO> getStoichiometry(RSChemElement chemicalElement) {
    return delegate.getStoichiometry(chemicalElement);
  }

  @Override
  public ChemicalSearchResultsDTO search(String chemQuery, String chemicalSearchType) {
    return delegate.search(chemQuery, chemicalSearchType);
  }

  @Override
  public List<String> getSupportedFileTypes() {
    return delegate.getSupportedFileTypes();
  }

  @Override
  public ChemElementsFormat defaultFormat() {
    return delegate.defaultFormat();
  }
}
