package com.researchspace.service.inventory.csvexport;

import com.fasterxml.jackson.dataformat.csv.CsvGenerator;
import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.dataformat.csv.CsvParser;
import com.researchspace.archive.ExportScope;
import com.researchspace.model.User;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.inventory.field.ExtraField;
import com.researchspace.model.inventory.field.ExtraLinkField;
import com.researchspace.model.inventory.field.InventoryEntityField;
import com.researchspace.model.inventory.field.InventoryLink;
import com.researchspace.model.inventory.field.InventoryLinkField;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.inventory.InventoryUrls;
import com.researchspace.service.inventory.csvexport.CsvExportCommentGenerator.ExportedCommentProperty;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;

@Slf4j
public abstract class InventoryItemCsvExporter {

  public static final String CSV_COMMENT_PREFIX = "#";

  public static final String CSV_VALUE_LIST_SEPARATOR = "\n----\n";

  public static final String CSV_VALUE_UNAVAILABLE_ITEM_PROPERTY = "#N/A";

  /**
   * Whether a cell holds no value: either empty, or the sentinel this exporter writes for a column
   * the row does not have. A multi-record export gives every row the union of all columns, so an
   * extra-field or per-template column carries the sentinel on every unrelated row; a reader that
   * took it for real data would not survive the round trip its own export produced.
   */
  public static boolean isAbsentCsvValue(String value) {
    return StringUtils.isBlank(value) || CSV_VALUE_UNAVAILABLE_ITEM_PROPERTY.equals(value.trim());
  }

  /** CSV headings remain en-US because scripts and re-import treat them as a stable contract. */
  public static final Locale CSV_HEADER_LOCALE = Locale.US;

  public enum ExportableInvRecProperty {
    GLOBAL_ID("inventory:recordDetails.labels.globalId"),
    NAME("inventory:fields.name.label"),
    DESCRIPTION("inventory:fields.description.label"),
    TAGS("inventory:fields.tags.label"),
    OWNER("inventory:fields.owner.label"),
    EXTRA_FIELDS("inventory:fields.identifiers.wrapper.inventoryFields.extraFields"),

    CONTAINER_GLOBAL_ID("export.inventory.csv.headerContainerGlobalId"),
    SAMPLE_GLOBAL_ID("export.inventory.csv.headerSampleGlobalId"),
    QUANTITY("inventory:fields.quantity.label"),
    NOTES("inventory:fields.notes.label"),
    EXPIRY_DATE("inventory:tableColumns.expiryDate"),

    SAMPLE_SOURCE("export.inventory.csv.headerSampleSource"),
    STORAGE_TEMPERATURE_MIN("export.inventory.csv.headerStorageTemperatureMin"),
    STORAGE_TEMPERATURE_MAX("export.inventory.csv.headerStorageTemperatureMax"),
    TOTAL_QUANTITY("inventory:fields.quantity.totalLabel"),
    TEMPLATE_GLOBAL_ID("export.inventory.csv.headerTemplateGlobalId"),
    TEMPLATE_NAME("export.inventory.csv.headerTemplateName"),

    CONTAINER_TYPE("inventory:tableColumns.containerType"),
    CAN_STORE_CONTAINERS("export.inventory.csv.headerCanStoreContainers"),
    CAN_STORE_SUBSAMPLES("export.inventory.csv.headerCanStoreSubsamples"),
    STORED_CONTAINERS_COUNT("export.inventory.csv.headerStoredContainersCount"),
    STORED_SUBSAMPLES_COUNT("export.inventory.csv.headerStoredSubsamplesCount"),

    LOM_GLOBAL_ID("export.inventory.csv.headerLomGlobalId"),
    LOM_NAME("export.inventory.csv.headerLomName"),
    MATERIAL_GLOBAL_ID("export.inventory.csv.headerMaterialGlobalId"),
    MATERIAL_TYPE("export.inventory.csv.headerMaterialType"),
    MATERIAL_NAME("export.inventory.csv.headerMaterialName"),
    USED_QUANTITY("export.inventory.csv.headerUsedQuantity");

    private final String messageKey;

    private ExportableInvRecProperty(String messageKey) {
      this.messageKey = messageKey;
    }

    public String getCsvColumnHeader(MessageSourceUtils messages) {
      return messages.getMessageForLocale(messageKey, CSV_HEADER_LOCALE);
    }
  }

  // common props to export for any item type
  private static ExportableInvRecProperty[] INV_REC_CORE_PROPS = {
    ExportableInvRecProperty.GLOBAL_ID,
    ExportableInvRecProperty.NAME,
    ExportableInvRecProperty.TAGS,
    ExportableInvRecProperty.OWNER,
    ExportableInvRecProperty.DESCRIPTION
  };

  public enum ExportedContentType {
    SAMPLES,
    SAMPLE_TEMPLATES,
    SUBSAMPLES,
    CONTAINERS,
    LIST_OF_MATERIALS,
    INSTRUMENTS,
    INSTRUMENT_TEMPLATES
  }

  protected @Autowired CsvExportCommentGenerator exportCommentGenerator;
  protected @Autowired MessageSourceUtils messages;
  protected @Autowired IPropertyHolder properties;

  /** CSV cell for a template-defined field: its link if it holds one, its plain data otherwise. */
  protected String csvValueForField(InventoryEntityField field) {
    return field instanceof InventoryLinkField linkField
        ? csvValueForLink(linkField.getLink())
        : field.getData();
  }

  /**
   * CSV cell for a link field: {@code "<RelationType> <serverUrl>/globalId/<GID>[vN]"}, or empty
   * when the field holds no link. The version pin travels as the {@code vN} suffix so a single
   * Global ID URL carries the whole link. A Filestore item target is written {@code "<RelationType>
   * <filestoreId>:<path>"}: it names no Global ID page, so the import refuses it rather than
   * dropping the link silently.
   */
  protected String csvValueForLink(InventoryLink link) {
    if (link == null) {
      return "";
    }
    if (link.isFilestoreTarget()) {
      return link.getRelationType()
          + " "
          + link.getFilestoreId()
          + ":"
          + link.getTargetRemotePath();
    }
    String versionSuffix = link.getVersionPin() == null ? "" : "v" + link.getVersionPin();
    return InventoryUrls.globalIdPageUrl(
            properties.getServerUrl(), link.getTargetGlobalId() + versionSuffix)
        .map(url -> link.getRelationType() + " " + url)
        // no server URL configured: the cell cannot name a resolvable target, so export the
        // relation alone rather than an address pointing at nowhere
        .orElse(link.getRelationType());
  }

  public String getCsvCommentHeader() {
    return messages.getMessageForLocale("export.inventory.csv.commentHeader", CSV_HEADER_LOCALE);
  }

  /** Writes the comment lines that open a section of the export into {@code outputStream}. */
  protected void writeCsvCommentFragment(
      String exportedContentString,
      ExportScope selection,
      CsvExportMode exportMode,
      User user,
      OutputStream outputStream)
      throws IOException {

    Map<ExportedCommentProperty, String> propertiesForCsvComment =
        exportCommentGenerator.getPropertiesForCsvCommentFragment(
            exportedContentString, selection, exportMode, user);

    CsvMapper csvMapper = getCsvMapper();

    writeCsvCommentLine(csvMapper, outputStream, getCsvCommentHeader());
    for (Map.Entry<ExportedCommentProperty, String> commentEntry :
        propertiesForCsvComment.entrySet()) {
      writeCsvCommentLine(
          csvMapper,
          outputStream,
          commentEntry.getKey().getCsvPropertyName() + ": " + commentEntry.getValue());
    }
  }

  private void writeCsvCommentLine(
      CsvMapper csvtMapper, OutputStream outputStream, String commentText) throws IOException {
    writeCsvLine(csvtMapper, outputStream, List.of(CSV_COMMENT_PREFIX + " " + commentText));
  }

  protected List<String> getBasicItemPropertiesForExport(
      InventoryRecord item, CsvExportMode exportMode) {
    List<String> itemProperties = new ArrayList<>();
    for (ExportableInvRecProperty prop : INV_REC_CORE_PROPS) {
      String valueForProp = null;
      switch (prop) {
        case NAME:
          valueForProp = item.getName();
          break;
        case GLOBAL_ID:
          valueForProp = item.getGlobalIdentifier();
          break;
        case TAGS:
          valueForProp = item.getTags();
          break;
        case DESCRIPTION:
          valueForProp = item.getDescription();
          break;
        case OWNER:
          valueForProp = item.getOwner() != null ? item.getOwner().getUsername() : null;
          break;
      }
      itemProperties.add(valueForProp != null ? valueForProp : "");
    }
    return itemProperties;
  }

  protected void addVariableItemPropertiesForExport(
      InventoryRecord item,
      CsvExportMode exportMode,
      List<String> csvColumnNames,
      List<String> itemProperties) {

    int numberOfCsvColumns = csvColumnNames.size();
    populateItemPropertiesWithNotAvailableValuesForRemainingColumns(
        numberOfCsvColumns, itemProperties);

    if (CsvExportMode.FULL.equals(exportMode) && item.getActiveExtraFields() != null) {
      for (ExtraField ef : item.getActiveExtraFields()) {
        String valueForProp =
            ef instanceof ExtraLinkField linkField
                ? csvValueForLink(linkField.getLink())
                : ef.getData();
        int columnIndexForValue = csvColumnNames.indexOf(getColumnNameForExtraField(ef));
        itemProperties.set(columnIndexForValue, valueForProp != null ? valueForProp : "");
      }
    }
  }

  protected void populateItemPropertiesWithNotAvailableValuesForRemainingColumns(
      int numberOfCsvColumns, List<String> itemProperties) {
    int numberOfColumnsToAdd = numberOfCsvColumns - itemProperties.size();
    if (numberOfColumnsToAdd > 0) {
      itemProperties.addAll(
          Collections.nCopies(numberOfColumnsToAdd, CSV_VALUE_UNAVAILABLE_ITEM_PROPERTY));
    }
  }

  protected String convertListToCsvStringValue(List<?> items) {
    return StringUtils.join(items, CSV_VALUE_LIST_SEPARATOR);
  }

  protected List<String> getBasicColumnNamesForCsv(CsvExportMode exportMode) {
    List<String> columnNames = new ArrayList<>();
    for (ExportableInvRecProperty prop : INV_REC_CORE_PROPS) {
      columnNames.add(prop.getCsvColumnHeader(messages));
    }
    return columnNames;
  }

  protected List<ExtraField> getExtraFieldsFromAllItems(List<? extends InventoryRecord> items) {
    return items.stream()
        .flatMap(item -> item.getActiveExtraFields().stream())
        .collect(Collectors.toList());
  }

  protected List<String> getExtraFieldColumnNamesForCsv(
      List<ExtraField> extraFields, CsvExportMode exportMode) {
    List<String> columnNames = new ArrayList<>();
    if (CsvExportMode.FULL.equals(exportMode) && extraFields != null) {
      for (ExtraField ef : extraFields) {
        String extraFieldColumName = getColumnNameForExtraField(ef);
        if (!columnNames.contains(extraFieldColumName)) {
          columnNames.add(extraFieldColumName);
        }
      }
    }
    return columnNames;
  }

  protected String getColumnNameForExtraField(ExtraField ef) {
    return String.format(
        "%s (%s, %s)", ef.getName(), ef.getType(), ef.getConnectedRecordGlobalIdentifier());
  }

  protected void writeCsvLine(
      CsvMapper mapper, OutputStream outputStream, List<String> csvLineValues) throws IOException {
    mapper
        .writerFor(String[].class)
        .writeValues(outputStream)
        .write(csvLineValues.toArray(new String[0]));
  }

  protected CsvMapper getCsvMapper() {
    CsvMapper mapper = new CsvMapper();
    mapper.enable(CsvParser.Feature.TRIM_SPACES);
    mapper.enable(CsvGenerator.Feature.STRICT_CHECK_FOR_QUOTING); // so comments are left unquoted
    return mapper;
  }
}
