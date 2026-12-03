package com.researchspace.service;

import java.util.Set;

/**
 * The message catalogs a message source loaded. An interface so that callers still reach them when
 * the message source bean is a proxy.
 */
public interface MessageCatalogs {

  /**
   * @return the locale folder names (BCP 47 tags) that phrase files were loaded from
   */
  Set<String> getLocaleTags();
}
