package com.researchspace.service.dmp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.researchspace.argos.model.ArgosDMP;
import com.researchspace.files.service.FileStore;
import com.researchspace.model.User;
import com.researchspace.model.dmps.DMPSource;
import com.researchspace.model.dmps.DMPUser;
import com.researchspace.model.repository.PlanReference;
import com.researchspace.service.DMPManager;
import com.researchspace.service.MessageSourceUtils;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

/**
 * Turns the plans ticked in the export dialog into their title, platform and identifier, by one
 * rule for the export file and the deposit metadata.
 */
@Slf4j
public class PlanReferenceResolver {

  private static final Pattern BARE_DOI = Pattern.compile("^10\\.\\d+/\\S+$");

  private final DMPManager dmpManager;
  private final FileStore fileStore;
  private final MessageSourceUtils messages;

  public PlanReferenceResolver(
      DMPManager dmpManager, FileStore fileStore, MessageSourceUtils messages) {
    this.dmpManager = dmpManager;
    this.fileStore = fileStore;
    this.messages = messages;
  }

  /**
   * The identifier is, in order: the one read from the plan's stored file (DMPtool, DMPonline, DMP
   * Assistant, Argos), the stored DOI link, the stored plan link without its API part. A bare DOI
   * becomes a doi.org link and a value that is not a web address is skipped.
   *
   * @param user the exporter, whose plans are searched
   * @param tickedPlanIds row ids of the ticked plans; may be null
   * @return the ticked plans found among the user's plans, in the user's plan order; never throws
   *     for one plan
   */
  public List<PlanReference> resolve(User user, List<Long> tickedPlanIds) {
    if (tickedPlanIds == null || tickedPlanIds.isEmpty()) {
      return List.of();
    }
    List<DMPUser> ticked =
        dmpManager.findDMPsForUser(user).stream()
            .filter(plan -> tickedPlanIds.contains(plan.getId()))
            .toList();
    if (ticked.isEmpty()) {
      log.warn(
          "None of the {} plans ticked by {} was found among their plans",
          tickedPlanIds.size(),
          user.getUsername());
    }
    return ticked.stream().map(this::toReference).toList();
  }

  private PlanReference toReference(DMPUser plan) {
    String identifier =
        readFileIdentifier(plan)
            .flatMap(PlanReferenceResolver::asLink)
            .or(() -> asLink(plan.getDoiLink()))
            .or(() -> asLink(withoutApiPart(plan.getDmpLink())))
            .orElse(null);
    if (identifier == null) {
      log.warn("Plan {} has no identifier to attach to the export", plan.getId());
    }
    String platformName =
        plan.hasKnownSource()
            ? messages.getMessage(DmpPlatformStatusResolver.platformNameKey(plan.getSource()))
            : "";
    return new PlanReference(plan.getTitle(), plan.getSource(), platformName, identifier);
  }

  private Optional<String> readFileIdentifier(DMPUser plan) {
    DMPSource source = plan.getSource();
    if ((source != DMPSource.DMP_TOOL
            && source != DMPSource.DMP_ONLINE
            && source != DMPSource.DMP_ASSISTANT
            && source != DMPSource.ARGOS)
        || plan.getDmpDownloadFile() == null) {
      return Optional.empty();
    }
    try {
      File file = fileStore.findFile(plan.getDmpDownloadFile().getFileProperty());
      ObjectMapper objectMapper = new ObjectMapper();
      return source == DMPSource.ARGOS
          ? objectMapper.readValue(file, ArgosDMP.class).getDoi()
          : extractUrlFromDmpFile(objectMapper.readValue(file, JsonNode.class));
    } catch (IOException | RuntimeException e) {
      // parser messages can quote the file, so only the exception type is logged
      log.warn(
          "Couldn't read the identifier of plan {}: {}",
          plan.getId(),
          e.getClass().getSimpleName());
      return Optional.empty();
    }
  }

  // DMPonline saves the plan's dmp object, DMPTool and DMP Assistant their API response
  private static Optional<String> extractUrlFromDmpFile(JsonNode dmpFile) {
    JsonNode dmp =
        dmpFile.has("dmp_id")
            ? dmpFile
            : dmpFile.has("dmp") ? dmpFile.path("dmp") : firstPlanItem(dmpFile.path("items"));
    return Optional.of(withoutApiPart(dmp.path("dmp_id").path("identifier").asText()));
  }

  private static JsonNode firstPlanItem(JsonNode items) {
    for (JsonNode item : items) {
      if (item.has("dmp")) {
        return item.path("dmp");
      }
    }
    return MissingNode.getInstance();
  }

  // platforms store their API address; the browser-facing plan page drops the API segment
  private static String withoutApiPart(String link) {
    return link == null ? null : link.replace("/api/v1", "").replace("/api/v2", "");
  }

  private static Optional<String> asLink(String value) {
    if (StringUtils.isBlank(value)) {
      return Optional.empty();
    }
    String link = value.trim();
    if (BARE_DOI.matcher(link).matches()) {
      link = "https://doi.org/" + link;
    }
    return isWebAddress(link) ? Optional.of(link) : Optional.empty();
  }

  // self-hosted platforms such as DSW can sit on internal hostnames without a public suffix
  private static boolean isWebAddress(String link) {
    try {
      URI uri = new URI(link);
      return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
          && uri.getHost() != null;
    } catch (URISyntaxException e) {
      return false;
    }
  }
}
