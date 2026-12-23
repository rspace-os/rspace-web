package com.axiope.webapp.jsp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.model.field.ChoiceField;
import com.researchspace.model.field.ChoiceFieldForm;
import com.researchspace.model.field.Field;
import com.researchspace.model.field.NumberField;
import com.researchspace.model.field.NumberFieldForm;
import com.researchspace.model.field.RadioField;
import com.researchspace.model.field.RadioFieldForm;
import com.researchspace.model.field.StringField;
import com.researchspace.model.field.StringFieldForm;
import jakarta.el.ELContext;
import jakarta.el.ELProcessor;
import jakarta.el.ELResolver;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.junit.jupiter.api.Test;

/**
 * Renders the document editor's field JSPs from source with the real Jakarta EL implementation and
 * real field entities, so the display-rule markup (picklist placeholder, stored choice and radio
 * data) is checked as the page emits it. Only the tags these JSPs use are supported; anything else
 * fails the render rather than being skipped.
 */
class EditorFieldJspRenderingTest {

  private static final Path INCLUDE_DIR =
      Path.of("src", "main", "webapp", "WEB-INF", "pages", "workspace", "editor", "include");

  @Test
  void picklistWithoutDataShowsASelectedEmptyPlaceholder() {
    Element select = renderPickList("").selectFirst("select.formPickList");

    assertNotNull(select);
    assertFalse(select.attr("data-placeholder").isBlank());
    Element first = select.child(0);
    assertEquals("", first.val());
    assertTrue(first.hasAttr("selected"));
    assertEquals(1, select.select("option[selected]").size());
  }

  @Test
  void picklistWithDataSelectsItAndHasNoPlaceholder() {
    Document page = renderPickList("No");
    Element select = page.selectFirst("select.formPickList");

    assertNotNull(select);
    assertFalse(select.hasAttr("data-placeholder"));
    Elements selected = select.select("option[selected]");
    assertEquals(1, selected.size());
    assertEquals("No", selected.first().val());
    assertEquals("No", page.selectFirst("tr.field").attr("data-field-value"));
  }

  @Test
  void picklistWhoseAnswerIsNoLongerAnOptionShowsTheSelectedPlaceholder() {
    RadioFieldForm form = pickListForm("fieldRadios=Yes&fieldRadios=No&fieldRadios=Retired");
    RadioField field = new RadioField(form);
    field.setId(11L);
    field.setFieldData("Retired");
    // the form's author then removes the answer from its options
    form.setRadioOption("fieldRadios=Yes&fieldRadios=No");

    Document page = render("pickListField.jsp", field);
    Element select = page.selectFirst("select.formPickList");

    assertNotNull(select);
    assertFalse(select.attr("data-placeholder").isBlank());
    Elements selected = select.select("option[selected]");
    assertEquals(1, selected.size());
    assertEquals("", selected.first().val());
    assertEquals("Retired", page.selectFirst("tr.field").attr("data-field-value"));
  }

  @Test
  void picklistAnswerWithMarkupCharactersMatchesItsOption() {
    Element select =
        renderPickList("<5 mg", "fieldRadios=<5 mg&fieldRadios=>5 mg")
            .selectFirst("select.formPickList");

    assertNotNull(select);
    assertFalse(select.hasAttr("data-placeholder"));
    Elements selected = select.select("option[selected]");
    assertEquals(1, selected.size());
    assertEquals("<5 mg", selected.first().val());
  }

  @Test
  void choiceRowCarriesItsStoredDataForDisplayRules() {
    ChoiceFieldForm form = new ChoiceFieldForm("Controls");
    form.setChoiceOptions("fieldChoices=Gloves&fieldChoices=Goggles");
    ChoiceField field = new ChoiceField(form);
    field.setId(13L);
    field.setFieldData("fieldSelectedChoicesFinal_13=Removed");

    Element row = render("choiceField.jsp", field).selectFirst("tr.field");

    assertNotNull(row);
    assertEquals("CHOICE", row.attr("data-field-type"));
    assertEquals("fieldSelectedChoicesFinal_13=Removed", row.attr("data-field-value"));
  }

  @Test
  void numberAndTextRowsCarryTheirKindAndData() {
    NumberField number = new NumberField(new NumberFieldForm("Dose"));
    number.setId(14L);
    number.setFieldData("5");
    StringField text = new StringField(new StringFieldForm("Batch"));
    text.setId(15L);
    text.setFieldData("LOT \"7\"");

    Element numberRow = render("numberField.jsp", number).selectFirst("tr.field");
    Element textRow = render("stringField.jsp", text).selectFirst("tr.field");

    assertNotNull(numberRow);
    assertEquals("NUMBER", numberRow.attr("data-field-source-kind"));
    assertEquals("5", numberRow.attr("data-field-value"));
    assertNotNull(textRow);
    assertEquals("TEXT", textRow.attr("data-field-source-kind"));
    assertEquals("LOT \"7\"", textRow.attr("data-field-value"));
  }

  private static Document renderPickList(String fieldData) {
    return renderPickList(fieldData, "fieldRadios=Yes&fieldRadios=No");
  }

  private static Document renderPickList(String fieldData, String options) {
    RadioField field = new RadioField(pickListForm(options));
    field.setId(11L);
    field.setFieldData(fieldData);
    return render("pickListField.jsp", field);
  }

  private static RadioFieldForm pickListForm(String options) {
    RadioFieldForm form = new RadioFieldForm("Hazard?");
    form.setRadioOption(options);
    form.setShowAsPickList(true);
    return form;
  }

  private static Document render(String jsp, Field field) {
    ELProcessor el = new ELProcessor();
    // As on the page: EscapeXmlELResolverListener registers the escaping resolver, and page and
    // request attributes resolve after it, so every String value is escaped, loop variables too.
    PageScope scope = new PageScope();
    el.getELManager().addELResolver(new EscapeXmlELResolver());
    el.getELManager().addELResolver(scope);
    scope.put("field", field);
    String html = new Renderer(el, scope).render(preprocess(read(INCLUDE_DIR.resolve(jsp))));
    return Jsoup.parse("<table>" + html + "</table>");
  }

  /** The JSP's scoped attributes, resolved last, as Jasper's ScopedAttributeELResolver is. */
  private static final class PageScope extends ELResolver {
    private final Map<String, Object> attributes = new HashMap<>();

    void put(String name, Object value) {
      attributes.put(name, value);
    }

    @Override
    public Object getValue(ELContext context, Object base, Object property) {
      if (base != null || !(property instanceof String name) || !attributes.containsKey(name)) {
        return null;
      }
      context.setPropertyResolved(base, property);
      return attributes.get(name);
    }

    @Override
    public Class<?> getType(ELContext context, Object base, Object property) {
      return null;
    }

    @Override
    public void setValue(ELContext context, Object base, Object property, Object value) {}

    @Override
    public boolean isReadOnly(ELContext context, Object base, Object property) {
      return true;
    }

    @Override
    public Class<?> getCommonPropertyType(ELContext context, Object base) {
      return base == null ? String.class : null;
    }
  }

  /** Inlines local includes and replaces the message and asset tags with their keys. */
  private static String preprocess(String source) {
    Matcher includes = Pattern.compile("<%@\\s*include\\s+file=\"([^\"]+)\"\\s*%>").matcher(source);
    StringBuilder inlined = new StringBuilder();
    while (includes.find()) {
      String file = includes.group(1);
      String replacement = file.startsWith("/") ? "" : preprocess(read(INCLUDE_DIR.resolve(file)));
      includes.appendReplacement(inlined, Matcher.quoteReplacement(replacement));
    }
    includes.appendTail(inlined);
    return inlined
        .toString()
        .replaceAll("(?s)<%--.*?--%>", "")
        .replaceAll("<spring:message\\s+code=['\"]([^'\"]+)['\"][^>]*/>", "[$1]")
        .replaceAll("<rst:assetUrl\\s+value=['\"]([^'\"]+)['\"]\\s*/>", "$1");
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new IllegalStateException("Could not read " + file, e);
    }
  }

  /** Evaluates c:if, c:choose, c:forEach, c:set and ${...} as the JSTL tags would. */
  private static final class Renderer {
    private static final Pattern TAG =
        Pattern.compile("<(/?)c:(\\w+)((?:\\s+\\w+=\"[^\"]*\")*)\\s*(/?)>|<\\w+:\\w+");
    private static final Pattern ATTRIBUTE = Pattern.compile("(\\w+)=\"([^\"]*)\"");
    private static final Pattern EXPRESSION = Pattern.compile("\\$\\{([^}]*)}");

    private final ELProcessor el;
    private final PageScope scope;

    Renderer(ELProcessor el, PageScope scope) {
      this.el = el;
      this.scope = scope;
    }

    String render(String source) {
      StringBuilder out = new StringBuilder();
      Matcher tag = TAG.matcher(source);
      int position = 0;
      while (tag.find(position)) {
        out.append(substitute(source.substring(position, tag.start())));
        if (tag.group(2) == null) {
          throw new IllegalStateException("Unsupported tag at: " + tag.group());
        }
        String name = tag.group(2);
        Map<String, String> attributes = attributes(tag.group(3));
        if (name.equals("set")) {
          scope.put(attributes.get("var"), evaluateAttribute(attributes.get("value")));
          position = tag.end();
          continue;
        }
        int bodyEnd = matchingClose(source, tag.end(), name);
        String body = source.substring(tag.end(), bodyEnd);
        position = bodyEnd + ("</c:" + name + ">").length();
        if (name.equals("if")) {
          if (Boolean.TRUE.equals(evaluateAttribute(attributes.get("test")))) {
            out.append(render(body));
          }
        } else if (name.equals("forEach")) {
          Object items = evaluateAttribute(attributes.get("items"));
          int index = 0;
          for (Object item : (Iterable<?>) items) {
            scope.put(attributes.get("var"), item);
            if (attributes.containsKey("varStatus")) {
              scope.put(attributes.get("varStatus"), Map.of("index", index));
            }
            index++;
            out.append(render(body));
          }
        } else if (name.equals("choose")) {
          out.append(render(chosenBranch(body)));
        } else {
          throw new IllegalStateException("Unsupported tag c:" + name);
        }
      }
      return out.append(substitute(source.substring(position))).toString();
    }

    /** The body of the first c:when whose test holds, else of c:otherwise, else nothing. */
    private String chosenBranch(String choose) {
      Matcher branch =
          Pattern.compile("<c:(when|otherwise)((?:\\s+\\w+=\"[^\"]*\")*)\\s*>").matcher(choose);
      int position = 0;
      while (branch.find(position)) {
        String name = branch.group(1);
        int bodyEnd = matchingClose(choose, branch.end(), name);
        position = bodyEnd + ("</c:" + name + ">").length();
        if (name.equals("otherwise")
            || Boolean.TRUE.equals(evaluateAttribute(attributes(branch.group(2)).get("test")))) {
          return choose.substring(branch.end(), bodyEnd);
        }
      }
      return "";
    }

    private static int matchingClose(String source, int from, String name) {
      Matcher tag = Pattern.compile("<(/?)c:" + name + "\\b[^>]*?(/?)>").matcher(source);
      Deque<Integer> open = new ArrayDeque<>();
      open.push(from);
      int position = from;
      while (tag.find(position)) {
        position = tag.end();
        if (!tag.group(1).isEmpty()) {
          open.pop();
          if (open.isEmpty()) {
            return tag.start();
          }
        } else if (tag.group(2).isEmpty()) {
          open.push(tag.start());
        }
      }
      throw new IllegalStateException("Unclosed c:" + name);
    }

    private static Map<String, String> attributes(String source) {
      Map<String, String> attributes = new LinkedHashMap<>();
      Matcher attribute = ATTRIBUTE.matcher(source);
      while (attribute.find()) {
        attributes.put(attribute.group(1), attribute.group(2));
      }
      return attributes;
    }

    private Object evaluateAttribute(String value) {
      Matcher expression = EXPRESSION.matcher(value);
      return expression.matches() ? el.eval(expression.group(1)) : value;
    }

    /** Writes each value as the JSP would: escaping is left to the registered resolver. */
    private String substitute(String text) {
      Matcher expression = EXPRESSION.matcher(text);
      StringBuilder out = new StringBuilder();
      while (expression.find()) {
        Object value = el.eval(expression.group(1));
        String written = value == null ? "" : String.valueOf(value);
        expression.appendReplacement(out, Matcher.quoteReplacement(written));
      }
      return expression.appendTail(out).toString();
    }
  }
}
