package com.researchspace.export.stoichiometry;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.model.User;
import com.researchspace.model.dtos.chemistry.StoichiometryDTO;
import com.researchspace.model.dtos.chemistry.StoichiometryMoleculeDTO;
import com.researchspace.service.LocaleBoundMessages;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.StoichiometryService;
import com.researchspace.service.UserLocaleService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.SneakyThrows;
import org.apache.velocity.app.VelocityEngine;
import org.apache.velocity.spring.VelocityEngineUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class StoichiometryHtmlGenerator {
  @Value("${server.urls.prefix}")
  private String urlPrefix;

  @Autowired private StoichiometryService stoichiometryService;
  @Autowired private VelocityEngine velocityEngine;
  @Autowired private MessageSourceUtils messages;
  @Autowired private UserLocaleService userLocaleService;

  /** Adds the tables in {@code exporter}'s language. */
  public String addStoichiometryLinks(String html, User exporter) {
    return addStoichiometryLinks(html, exporter, userLocaleService.getLocaleFor(exporter));
  }

  /**
   * Adds the tables in {@code locale}, for exports whose language is already resolved.
   *
   * @param user the user the stoichiometry data is read as
   * @param locale the language of the surrounding export
   */
  @SneakyThrows
  public String addStoichiometryLinks(String html, User user, Locale locale) {
    StoichiometryTableData.serverPrefix = urlPrefix;
    Document doc = Jsoup.parse(html);
    Elements stoichiometryElements = doc.getElementsByAttribute("data-stoichiometry-table");
    for (Element stoichiometryElement : stoichiometryElements) {
      String stoichiometryAttribute = stoichiometryElement.attr("data-stoichiometry-table");
      StoichiometryDTO extracted =
          new ObjectMapper().readValue(stoichiometryAttribute, StoichiometryDTO.class);
      StoichiometryDTO stoichiometryDTO =
          stoichiometryService.getById(extracted.getId(), extracted.getRevision(), user);
      List<StoichiometryTableData> molecules = new ArrayList<>();
      for (StoichiometryMoleculeDTO moleculeDTO : stoichiometryDTO.getMolecules()) {
        molecules.add(new StoichiometryTableData(moleculeDTO));
      }
      Map<String, Object> context = new HashMap<>();
      context.put("molecules", molecules);
      context.put("msg", new LocaleBoundMessages(messages, locale));
      String header = stoichiometryElement.attr("alt");
      boolean isReactionLess =
          stoichiometryElement.attr("data-stoichiometry-table-only").equals("true");
      String title;
      if (isReactionLess) {
        title = messages.getMessageForLocale("export.pdf.stoichiometry.reactionlessTitle", locale);
      } else if (header.isEmpty()) {
        title = messages.getMessageForLocale("export.pdf.stoichiometry.reactionTitle", locale);
      } else {
        title =
            messages.getMessage("export.pdf.stoichiometry.title", new Object[] {header}, locale);
      }
      context.put("title", title);
      String stoichiometryTableHtml =
          VelocityEngineUtils.mergeTemplateIntoString(
              velocityEngine, "pdf/stoichiometry-table.vm", "UTF-8", context);
      Element testForLinkToChem = extractLinkToChemistryIfExistsOrNull(stoichiometryElement);
      if (testForLinkToChem != null) {
        testForLinkToChem.after(stoichiometryTableHtml);
      } else {
        stoichiometryElement.after(stoichiometryTableHtml);
      }
    }
    return doc.html();
  }

  private Element extractLinkToChemistryIfExistsOrNull(Element stoichiometryElement) {
    Element first = stoichiometryElement.nextElementSibling();
    if (first == null) {
      return null;
    }
    if (first.nextElementSibling() == null) {
      return null;
    }
    Element second = first.nextElementSibling();
    if (second.tagName() == null) {
      return null;
    }
    Elements links = second.select("a[href]");
    if (links != null && links.size() > 0) {
      Element linkEl = links.get(0);
      if (linkEl.html().contains("cdxml")) {
        return second;
      }
    }
    return null;
  }
}
