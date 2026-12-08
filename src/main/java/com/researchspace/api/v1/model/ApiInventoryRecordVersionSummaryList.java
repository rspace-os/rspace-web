package com.researchspace.api.v1.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.researchspace.core.util.jsonserialisers.ISO8601DateTimeDeserialiser;
import com.researchspace.core.util.jsonserialisers.ISO8601DateTimeSerialiser;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Version history of one Inventory record: one entry per audit revision, carrying only the fields
 * the version history views show. Keeps the JSON shape of {@link ApiInventoryRecordRevisionList} so
 * the same client code reads both.
 */
@Data
@JsonPropertyOrder({"revisionsCount", "revisions"})
public class ApiInventoryRecordVersionSummaryList {

  /** One audit revision of the record. */
  @Data
  @AllArgsConstructor
  @NoArgsConstructor
  @JsonPropertyOrder({"revisionId", "revisionType", "record"})
  public static class ApiInventoryRecordVersionSummary {
    @JsonProperty("revisionId")
    private Long revisionId;

    @JsonProperty("revisionType")
    private String revisionType;

    @JsonProperty("record")
    private ApiInventoryRecordVersionInfo record;
  }

  /** The record's version and last edit at one audit revision. */
  @Data
  @AllArgsConstructor
  @NoArgsConstructor
  @JsonPropertyOrder({"version", "lastModified", "modifiedBy", "modifiedByFullName"})
  public static class ApiInventoryRecordVersionInfo {
    @JsonProperty("version")
    private Long version;

    @JsonProperty("lastModified")
    @JsonSerialize(using = ISO8601DateTimeSerialiser.class)
    @JsonDeserialize(using = ISO8601DateTimeDeserialiser.class)
    private Long lastModifiedMillis;

    @JsonProperty("modifiedBy")
    private String modifiedBy;

    @JsonProperty("modifiedByFullName")
    private String modifiedByFullName;
  }

  @JsonProperty("revisions")
  private List<ApiInventoryRecordVersionSummary> revisions = new ArrayList<>();

  @JsonProperty("revisionsCount")
  private Integer revisionsCount;
}
