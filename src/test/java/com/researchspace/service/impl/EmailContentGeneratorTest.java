package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.researchspace.model.User;
import com.researchspace.model.UserPreference;
import com.researchspace.model.preference.Preference;
import com.researchspace.service.EmailContent;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.UserManager;
import com.researchspace.testutils.TestFactory;
import com.researchspace.testutils.TestUserLocales;
import java.io.Writer;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.velocity.app.VelocityEngine;
import org.apache.velocity.context.Context;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class EmailContentGeneratorTest {

  private EmailContentGenerator generator;

  @BeforeEach
  void setUp() {
    VelocityEngine velocity =
        new VelocityEngine() {
          @Override
          public boolean mergeTemplate(
              String name, String encoding, Context context, Writer writer) {
            String path =
                name.contains("/")
                    ? name
                    : "velocityTemplates/messageAndNotificationEmails/" + name;
            return super.mergeTemplate(path, encoding, context, writer);
          }
        };
    velocity.setProperty("resource.loaders", "class");
    velocity.setProperty(
        "resource.loader.class.class",
        "org.apache.velocity.runtime.resource.loader.ClasspathResourceLoader");
    velocity.setProperty("velocimacro.library", "velocityTemplates/VM_global_library.vm");
    velocity.init();

    generator = new EmailContentGenerator();
    ReflectionTestUtils.setField(generator, "velocity", velocity);
    ReflectionTestUtils.setField(
        generator, "messages", new MessageSourceUtils(new JsonMessageSource()));
    ReflectionTestUtils.setField(generator, "userLocaleService", TestUserLocales.englishOnly());
  }

  @Test
  void resolvesSubjectAndRendersLocalizedAlternativesWithoutMutatingTheModel() {
    Map<String, Object> model = new HashMap<>();
    model.put("runAs", TestFactory.createAnyUser("runAsUser"));
    model.put("systemUser", TestFactory.createAnyUser("systemUser"));
    setDeploymentLocale("de-DE");
    EmailContent content =
        generator.render(
            "email.admin.adminRunningAsUserNotification.subject",
            "velocityTemplates/adminRunningAsUserNotification.vm",
            model);

    assertFalse(model.containsKey("msg"));
    assertEquals("RSpace admin is using your account", content.subject());
    assertThat(content.htmlContent()).startsWith("<html lang=\"de-DE\">\n<body>\n");
    assertThat(content.htmlContent()).endsWith("\n</body>\n</html>");
    assertThat(content.plainTextContent()).contains("RSpace admin");
  }

  @Test
  void rendersForTheRecipientsLanguageRatherThanTheDefault() {
    UserManager userManager = mock(UserManager.class);
    when(userManager.getPreferenceForUsername("recipient", Preference.UI_LANGUAGE))
        .thenReturn(new UserPreference(Preference.UI_LANGUAGE, null, "de-DE"));
    ReflectionTestUtils.setField(
        generator,
        "userLocaleService",
        TestUserLocales.with(
            "{\"enabled\":[\"en-US\",\"de-DE\"],\"default\":\"en-US\","
                + "\"userChoice\":true,\"browserDetection\":false}",
            List.of("en-US", "de-DE"),
            userManager));
    Map<String, Object> model = new HashMap<>();
    model.put("runAs", TestFactory.createAnyUser("runAsUser"));
    model.put("systemUser", TestFactory.createAnyUser("systemUser"));
    String subject = "email.admin.adminRunningAsUserNotification.subject";
    String template = "velocityTemplates/adminRunningAsUserNotification.vm";

    EmailContent forRecipient =
        generator.renderFor(new User("recipient"), subject, null, template, model);
    EmailContent unknownRecipient = generator.render(subject, template, model);

    assertThat(forRecipient.htmlContent()).startsWith("<html lang=\"de-DE\">");
    assertThat(unknownRecipient.htmlContent()).startsWith("<html lang=\"en-US\">");
  }

  @Test
  void createsBothAlternativesFromRenderedBodyFragment() {
    EmailContent content =
        generator.fromHtmlFragment(
            "subject", "  <p>Hello <a href=\"https://example.com\">there</a></p>  ", Locale.UK);

    assertEquals(
        "<html lang=\"en-GB\">\n"
            + "<body>\n"
            + "<p>Hello <a href=\"https://example.com\">there</a></p>\n"
            + "</body>\n"
            + "</html>",
        content.htmlContent());
    assertEquals("Hello there (https://example.com)", content.plainTextContent());
  }

  @Test
  void rendersEmailFragmentsWithoutNestedHeadAndPreservesAdminContact() {
    var user = TestFactory.createAnyUser("disabledUser");
    var systemUser = TestFactory.createAnyUser("systemUser");
    Map<String, Object> model = new HashMap<>();
    model.put("user", user);
    model.put("systemUser", systemUser);
    model.put("accountDisabled", "true");

    setDeploymentLocale("en-GB");
    EmailContent content =
        generator.render(
            "email.account.accountEnablementNotification.subjectEnabled",
            "velocityTemplates/accountOperations/accountEnablementNotification.vm",
            model);

    assertThat(content.htmlContent()).doesNotContain("<head>");
    assertThat(content.plainTextContent()).contains(systemUser.getEmail());
  }

  @Test
  void escapesNotificationOriginatorNames() {
    setDeploymentLocale("en-US");
    var originator = TestFactory.createAnyUser("actor");
    originator.setId(7L);
    originator.setFirstName("Actor <script>");
    var notification = TestFactory.createANotification(originator);

    EmailContent content =
        new CommunicationEmailContentGenerator(generator, "https://rspace.example")
            .generate(notification);

    assertThat(content.htmlContent())
        .contains("Actor &lt;script&gt;", "href=\"https://rspace.example/userform?userId=7\"")
        .doesNotContain("Actor <script>");
    assertThat(content.plainTextContent()).contains("Actor <script>");
  }

  private void setDeploymentLocale(String languageTag) {
    ReflectionTestUtils.setField(
        generator, "userLocaleService", TestUserLocales.withDefault(languageTag));
  }
}
