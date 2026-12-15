import i18next from "i18next";
import ICU from "i18next-icu";
import * as v from "valibot";
import { afterEach, describe, expect, test, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import enUS from "../locales/en-US/valibot.json";
import { localiseValibot } from "../valibot";

const schemas = [
  v.string(),
  v.pipe(v.string(), v.minLength(3)),
  v.pipe(v.string(), v.email()),
  v.pipe(
    v.number(),
    v.check((n) => n > 0),
  ),
];
const inputs = [1, "ab", "not an email", -1];
const messages = () => schemas.map((schema, i) => v.safeParse(schema, inputs[i]).issues?.[0].message);

async function instanceIn(lng: string) {
  const instance = i18next.createInstance().use(ICU);
  localiseValibot(instance);
  await instance.init({
    lng,
    fallbackLng: "en-US",
    resources: {
      "en-US": { valibot: enUS },
      "de-DE": {
        valibot: {
          ...enUS,
          schema: "Ungültiger Typ: {expected} erwartet aber {received} erhalten",
          minLength: "Ungültige Länge: {expected} erwartet aber {received} erhalten",
        },
      },
    },
  });
  return instance;
}

describe("localiseValibot", () => {
  afterEach(() => {
    v.deleteGlobalConfig();
  });

  test.each(["en-US", "cimode"])("follows the i18next language, and %s restores the built-in messages", async (lng) => {
    const builtIn = messages();
    const instance = await instanceIn("de-DE");
    await vi.waitFor(() =>
      expect(messages().slice(0, 2)).toEqual([
        "Ungültiger Typ: string erwartet aber 1 erhalten",
        "Ungültige Länge: >=3 erwartet aber 2 erhalten",
      ]),
    );

    await instance.changeLanguage(lng);
    expect(v.getGlobalConfig().lang).toBeUndefined();
    expect(messages()).toEqual(builtIn);
  });

  test("ignores a catalogue that finishes loading after the language changed again", async () => {
    let finishGermanLoad = () => {};
    const instance = i18next.createInstance().use(ICU);
    instance.use({
      type: "backend",
      init() {},
      read(language: string, _namespace: string, callback: (error: null, data: typeof enUS) => void) {
        if (language === "de-DE") finishGermanLoad = () => callback(null, enUS);
        else callback(null, enUS);
      },
    });
    localiseValibot(instance);
    await instance.init({ lng: "de-DE", fallbackLng: "en-US", ns: [] });
    await instance.changeLanguage("en-US");

    finishGermanLoad();
    await new Promise((resolve) => setTimeout(resolve));
    expect(v.getGlobalConfig().lang).toBeUndefined();
  });

  test.each([
    ["every catalogue fails", []],
    ["only the active language's catalogue fails", ["en-US"]],
  ])("keeps the built-in messages when %s to load", async (_case, loadingLanguages: string[]) => {
    const builtIn = messages();
    const restoreConsole = silenceConsole(["warn"], ["Could not load the Valibot messages"]);
    const { warn } = console;
    try {
      const instance = i18next.createInstance().use(ICU);
      instance.use({
        type: "backend",
        init() {},
        read(language: string, _namespace: string, callback: (error: Error | null, data: typeof enUS | false) => void) {
          if (loadingLanguages.includes(language)) callback(null, enUS);
          else callback(new Error("chunk failed to load"), false);
        },
      });
      localiseValibot(instance);
      await instance.init({ lng: "de-DE", fallbackLng: "en-US", ns: [] });

      await vi.waitFor(() =>
        expect(vi.mocked(warn)).toHaveBeenCalledWith("Could not load the Valibot messages for de-DE"),
      );
      expect(v.getGlobalConfig().lang).toBeUndefined();
      expect(messages()).toEqual(builtIn);
    } finally {
      restoreConsole();
    }
  });
});
