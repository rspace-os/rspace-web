package com.researchspace.api.v1.controller;

import static com.researchspace.service.impl.DocumentTagManagerImpl.RSPACTAGS_COMMA__;
import static com.researchspace.service.impl.DocumentTagManagerImpl.RSPACTAGS_FORSL__;

import com.axiope.search.InventorySearchConfig.InventorySearchDeletedOption;
import com.axiope.search.InventorySearchConfig.InventorySearchType;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.researchspace.model.User;
import jakarta.persistence.Transient;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.jetbrains.annotations.NotNull;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

@Data
@EqualsAndHashCode(callSuper = false)
@NoArgsConstructor
public class InventoryApiSearchConfig extends ApiSearchConfig {

  public static final int MAX_QUERY_LENGTH = 2000;

  @Size(max = MAX_QUERY_LENGTH, message = "{errors.inventory.search.maxQueryLength}")
  private String query;

  @Pattern(
      regexp = "SAMPLE|SUBSAMPLE|CONTAINER|SAMPLE_TEMPLATE|INSTRUMENT|INSTRUMENT_TEMPLATE",
      message = "{errors.inventory.search.resultType.invalid}")
  private String resultType;

  @Pattern(
      regexp = "(IC|BE|SA|IT|BA|NT)(\\d+)(v\\d+)?",
      message = "{errors.inventory.search.parentGlobalId.invalid}")
  @JsonProperty("parentGlobalId")
  private String parentGlobalId;

  @Size(max = User.MAX_UNAME_LENGTH, message = "{errors.inventory.search.usernameTooLong}")
  @JsonProperty("ownedBy")
  private String ownedBy;

  @Pattern(
      regexp = "EXCLUDE|INCLUDE|DELETED_ONLY",
      message = "{errors.inventory.search.deletedItems.invalid}")
  private String deletedItems;

  /**
   * Structure search: the chemical structure to search for, as SMILES. Combines with {@link
   * #query}, {@link #resultType}, {@link #ownedBy} and {@link #deletedItems}, but not with {@link
   * #parentGlobalId} or {@link #requestable}.
   */
  @Size(max = MAX_QUERY_LENGTH, message = "{errors.inventory.search.maxQueryLength}")
  private String chemQuery;

  /** Structure search match type; {@code SUBSTRUCTURE} when not given. */
  @Pattern(
      regexp = "(?i)EXACT|SUBSTRUCTURE",
      message = "{errors.inventory.search.chemSearchType.invalid}")
  private String chemSearchType;

  /**
   * Limits Sample search results to samples with a matching {@code requestable} value. When {@code
   * true}, this is an instance-wide search across all requestable Samples not in the trash,
   * regardless of the caller's own permissions, ownership, or group membership.
   */
  @JsonProperty("requestable")
  private Boolean requestable;

  /**
   * Inspect query string for tags: and modify the search term if it contains values we substitute -
   * eg '/'
   *
   * @param query a query string for an Inventory search
   * @return
   */
  public static String modifyTagSearch(String query) {
    if (!org.springframework.util.StringUtils.hasText(query)
        || query.indexOf("tags:") == -1
        || (query.indexOf('/') == -1 && query.indexOf(',') == -1)) {
      return query;
    } else {
      if (query.indexOf(" AND ") == -1
          && query.indexOf(" OR ") == -1
          && query.indexOf(" NOT ") == -1) {
        return getModifiedString(query);
      } else {
        int tagsPos = query.indexOf("tags:");
        // terms can be joined by (AND OR NOT) - find the closest to tags position
        int ANDEND = query.indexOf(" AND ", tagsPos);
        int OREND = query.indexOf(" OR ", tagsPos);
        int NOTEND = query.indexOf(" NOT ", tagsPos);
        List<Integer> combinerPositions = new ArrayList<>();
        if (ANDEND > 0) {
          combinerPositions.add(ANDEND);
        }
        if (OREND > 0) {
          combinerPositions.add(OREND);
        }
        if (NOTEND > 0) {
          combinerPositions.add(NOTEND);
        }
        Collections.sort(combinerPositions);
        int endPositionForTags = combinerPositions.get(0);
        String modified = getModifiedString(query.substring(tagsPos, endPositionForTags));
        return query.substring(0, tagsPos) + modified + query.substring(endPositionForTags);
      }
    }
  }

  @NotNull
  private static String getModifiedString(String query) {
    int tagsPos = query.indexOf("tags:") + 5;
    int end = query.lastIndexOf("\"");
    // search terms are enclosed in quotes but tag values may CONTAIN quotes
    int startingTagQuotePos = query.indexOf("\"", tagsPos) + 1;
    String tagValue = query.substring(startingTagQuotePos, end);
    tagValue = tagValue.replaceAll("/", RSPACTAGS_FORSL__);
    tagValue = tagValue.replaceAll(",", RSPACTAGS_COMMA__);
    query = query.substring(0, startingTagQuotePos) + tagValue + query.substring(end);
    return query;
  }

  @Override
  public MultiValueMap<String, String> toMap() {
    LinkedMultiValueMap<String, String> rc = new LinkedMultiValueMap<>();
    if (!StringUtils.isBlank(query)) {
      rc.add("query", query);
    }
    if (resultType != null) {
      rc.add("resultType", resultType);
    }
    if (parentGlobalId != null) {
      rc.add("parentGlobalId", parentGlobalId);
    }
    if (ownedBy != null) {
      rc.add("ownedBy", ownedBy);
    }
    if (deletedItems != null) {
      rc.add("deletedItems", deletedItems);
    }
    if (requestable != null) {
      rc.add("requestable", requestable.toString());
    }
    if (chemSearchType != null) {
      rc.add("chemSearchType", chemSearchType);
    }
    return rc;
  }

  /** The structure, whose SMILES may contain '+' (a positive charge). */
  @Override
  public MultiValueMap<String, String> toOpaqueMap() {
    LinkedMultiValueMap<String, String> rc = new LinkedMultiValueMap<>();
    if (!StringUtils.isBlank(chemQuery)) {
      rc.add("chemQuery", chemQuery);
    }
    return rc;
  }

  @Transient
  public InventorySearchDeletedOption getDeletedItemsAsEnum() {
    String requestedDeletedItems = getDeletedItems();
    if (StringUtils.isNotBlank(requestedDeletedItems)) {
      return InventorySearchDeletedOption.valueOf(requestedDeletedItems);
    }
    return null;
  }

  /** The requested structure match type, upper-cased; {@code SUBSTRUCTURE} when not given. */
  @Transient
  public String getChemSearchTypeOrDefault() {
    return StringUtils.isBlank(chemSearchType)
        ? "SUBSTRUCTURE"
        : chemSearchType.toUpperCase(Locale.ROOT);
  }

  @Transient
  public InventorySearchType getResultTypeAsEnum() {
    String requestedResultType = getResultType();
    if (StringUtils.isNotBlank(requestedResultType)) {
      return InventorySearchType.valueOf(requestedResultType);
    }
    return null;
  }
}
