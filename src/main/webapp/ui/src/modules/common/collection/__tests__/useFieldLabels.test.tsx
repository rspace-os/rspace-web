import { act, renderHook } from "@testing-library/react";
import { createInstance } from "i18next";
import ICU from "i18next-icu";
import { I18nextProvider, initReactI18next } from "react-i18next";
import { describe, expect, it } from "vitest";
import { useFieldLabels } from "../useFieldLabels";

const ownerField = {
  labelKey: "tableList.targetFields.name" as const,
  derivedLabel: { key: "common:tableList.targetFields.name" as const },
  origin: { via: { name: "owner", label: { key: "common:tableList.fields.location" as const } } },
};

const emptyOwnerField = {
  labelKey: "tableList.targetFields.name" as const,
  derivedLabel: { key: "common:tableList.targetFields.name" as const },
  origin: { via: { name: "owner", label: { text: "" } } },
};

function useLabels() {
  const { fieldLabel, fieldOptionLabel } = useFieldLabels();
  return {
    qualified: fieldLabel(ownerField),
    otherNamespace: fieldLabel({ labelKey: "about:copyright" }),
    emptyOwner: fieldLabel(emptyOwnerField),
    source: fieldOptionLabel({ ...ownerField, origin: { ...ownerField.origin, sourceLabel: "Template" } }),
    literal: fieldLabel({ labelKey: "tableList.targetFields.name", derivedLabel: { text: "targetFields.name" } }),
    emptyOverride: fieldLabel({
      labelKey: "tableListExamples:fields.title",
      label: "",
      derivedLabel: { text: "Ignored" },
    }),
  };
}

async function createI18n() {
  const i18n = createInstance();
  await i18n
    .use(ICU)
    .use(initReactI18next)
    .init({
      lng: "en-US",
      fallbackLng: false,
      defaultNS: "common",
      ns: ["common", "about"],
      interpolation: { escapeValue: false },
      resources: {
        "en-US": {
          common: {
            tableList: {
              fields: {
                hierarchicalLabel: "{owner} → {field}",
                labelWithSource: "{label} ({source})",
                location: "Instrument",
              },
              targetFields: { name: "Name" },
            },
          },
          about: { copyright: "Page title" },
        },
        "fr-FR": {
          common: {
            tableList: {
              fields: {
                hierarchicalLabel: "{owner} → {field}",
                labelWithSource: "{label} ({source})",
                location: "Instrument de réservation",
              },
              targetFields: { name: "Nom" },
            },
          },
          about: { copyright: "Titre de page" },
        },
      },
    });
  return i18n;
}

async function renderLabels() {
  const i18n = await createI18n();
  const view = renderHook(useLabels, {
    wrapper: ({ children }) => <I18nextProvider i18n={i18n}>{children}</I18nextProvider>,
  });
  return { i18n, ...view };
}

describe("useFieldLabels", () => {
  it("translates qualified descriptors and preserves literal overrides", async () => {
    const { result } = await renderLabels();

    expect(result.current).toEqual({
      qualified: "Instrument → Name",
      otherNamespace: "Page title",
      emptyOwner: "Name",
      source: "Instrument → Name (Template)",
      literal: "targetFields.name",
      emptyOverride: "",
    });
  });

  it("follows a language switch", async () => {
    const { i18n, result } = await renderLabels();

    await act(async () => {
      await i18n.changeLanguage("fr-FR");
    });

    expect(result.current).toEqual({
      qualified: "Instrument de réservation → Nom",
      otherNamespace: "Titre de page",
      emptyOwner: "Nom",
      source: "Instrument de réservation → Nom (Template)",
      literal: "targetFields.name",
      emptyOverride: "",
    });
  });
});
