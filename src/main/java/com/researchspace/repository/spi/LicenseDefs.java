package com.researchspace.repository.spi;

import java.net.MalformedURLException;
import java.net.URL;

/** Definitions of commonly used licenses */
public class LicenseDefs {

  public static final LicenseDef CC_0 =
      def("https://creativecommons.org/publicdomain/zero/1.0/", "CC0 1.0");
  public static final LicenseDef CC_BY =
      def("https://creativecommons.org/licenses/by/4.0/", "CC BY 4.0");
  public static final LicenseDef CC_NC =
      def("https://creativecommons.org/licenses/by-nc/4.0/", "CC BY-NC 4.0");
  public static final LicenseDef CC_NC_ND =
      def("https://creativecommons.org/licenses/by-nc-nd/4.0/", "CC BY-NC-ND 4.0");
  public static final LicenseDef CC_NC_SA =
      def("https://creativecommons.org/licenses/by-nc-sa/4.0/", "CC BY-NC-SA 4.0");
  public static final LicenseDef CC_ND =
      def("https://creativecommons.org/licenses/by-nd/4.0/", "CC BY-ND 4.0");
  public static final LicenseDef CC_SA =
      def("https://creativecommons.org/licenses/by-sa/4.0/", "CC BY-SA 4.0");
  public static final LicenseDef MIT = def("https://opensource.org/licenses/MIT", "MIT");
  public static final LicenseDef GPL = def("https://www.gnu.org/copyleft/gpl.html", "GPL");
  public static final LicenseDef GPL2 = def("https://www.gnu.org/licenses/gpl-2.0.html", "GPL-2.0");
  public static final LicenseDef GPL3 = def("https://www.gnu.org/licenses/gpl-3.0.html", "GPL-3.0");
  public static final LicenseDef APACHE_2 =
      def("https://www.apache.org/licenses/LICENSE-2.0.html", "Apache-2");

  /** RSpace-specific URL constant meaning no license should be used. */
  public static final String NO_LICENSE_URL = "https://NO_LICENSE";

  private static LicenseDef def(String url, String name) {
    try {
      return new LicenseDef(new URL(url), name);
    } catch (MalformedURLException e) {
      throw new IllegalStateException("Invalid license URL " + url, e);
    }
  }
}
