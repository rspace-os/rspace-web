package com.researchspace.linkedelements;

import com.researchspace.model.netfiles.NfsElement;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.nodes.Element;

@Slf4j
public class NfsConverter extends AbstractFieldElementConverter implements FieldElementConverter {

  // <a class="nfs_file mceNonEditable" data-linktype="file|directory" href="#"
  // rel="62:/readme.txt">

  @Override
  public Optional<NfsElement> jsoup2LinkableElement(FieldContents contents, Element el) {
    String link = el.attr("rel");
    Optional<NfsElement> rc = NfsElement.fromLink(link);
    if (rc.isPresent()) {
      NfsElement nfs = rc.get();
      nfs.setLinkType(el.attr("data-linktype"));
      if (isLong(el.attr("data-nfsid"))) {
        nfs.setNfsId(Long.valueOf(el.attr("data-nfsid")));
      }
      contents.addElement(nfs, link, NfsElement.class);
    } else {
      log.warn("NfsElement with rel attribute [{}] not found", link);
    }
    return rc;
  }

  private boolean isLong(String nfsId) {
    try {
      Long.valueOf(nfsId);
      return true;
    } catch (NumberFormatException e) {
      return false;
    }
  }
}
