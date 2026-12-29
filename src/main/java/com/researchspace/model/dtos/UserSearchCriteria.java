package com.researchspace.model.dtos;

import com.researchspace.core.util.FilterCriteria;
import com.researchspace.core.util.StringAbbreviationUtils;
import com.researchspace.core.util.UISearchTerm;
import java.time.LocalDate;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;

@Data
@EqualsAndHashCode(
    callSuper = false,
    of = {"allFields"})
public class UserSearchCriteria extends FilterCriteria {

  private static final long serialVersionUID = 1L;

  /**
   * The search term that will be searched across all user data( name, email, username)
   *
   * @return
   */
  @UISearchTerm private String allFields;

  /** The list of tags that results should be limited to */
  @UISearchTerm private String[] tags;

  @UISearchTerm private boolean onlyEnabled;

  private boolean onlyPublicProfiles;

  private boolean withoutBackdoorSysadmins;

  @UISearchTerm private boolean tempAccountsOnly;

  @UISearchTerm private LocalDate creationDateEarlierThan;

  @UISearchTerm private LocalDate lastLoginEarlierThan;

  /**
   * Sets search term from UI, truncated to MAX_SEARCH_LENGTH characters
   *
   * @param allFields
   */
  public void setAllFields(String allFields) {
    this.allFields = StringAbbreviationUtils.abbreviate(allFields, MAX_SEARCH_LENGTH);
  }

  /**
   * Whether any filter is set, so a listing is narrower than all users.
   *
   * @return <code>true</code> if a search term, tag, date or flag restricts the listing
   */
  public boolean hasFilters() {
    return StringUtils.isNotBlank(allFields)
        || ArrayUtils.isNotEmpty(tags)
        || onlyEnabled
        || onlyPublicProfiles
        || withoutBackdoorSysadmins
        || tempAccountsOnly
        || creationDateEarlierThan != null
        || lastLoginEarlierThan != null;
  }

  @Override
  public String toString() {
    return "UserSearchCriteria [allFields=" + allFields + "]";
  }
}
