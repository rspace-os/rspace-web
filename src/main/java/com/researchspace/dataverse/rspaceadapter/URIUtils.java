package com.researchspace.dataverse.rspaceadapter;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Utility class for manipulating URIs and URLs generated from Dataverse deposit. */
public class URIUtils {

  static final Pattern DOI = Pattern.compile(("^/([^/]+)(/.+)"));

  /**
   * Converts from a persistent DOI or other PID to a Dataverse Web URL
   *
   * @param serverUrl
   * @param persistentURL
   * @param protocol
   * @return the dataset web URL, or {@code persistentURL} if its path is not /prefix/suffix
   * @throws MalformedURLException
   */
  static URL persistentIDToWebUrl(URL serverUrl, URL persistentURL, String protocol)
      throws MalformedURLException {

    String path = persistentURL.getPath();
    Matcher m = DOI.matcher(path);
    if (!m.find()) {
      return persistentURL;
    }
    String prefix = m.group(1);
    String suffix = m.group(2);
    String doi = protocol + ":" + prefix + suffix;

    String newUrl = serverUrl + "/" + "dataset.xhtml?persistentId=" + doi;
    return new URL(newUrl);
  }
}
