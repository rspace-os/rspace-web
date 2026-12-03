import type { LanguageOption } from "@/modules/common/api/v2/generated/models/languageOption";

/** The CJK face for a tag, matching theme.css's per-locale stacks; null for languages Noto Sans covers. */
function cjkFace(tag: string): string | null {
  const [language, ...rest] = tag.toLowerCase().split("-");
  if (language === "ja") return "Noto Sans JP Variable";
  if (language === "ko") return "Noto Sans KR Variable";
  if (language !== "zh") return null;
  if (rest.includes("hk") || rest.includes("mo")) return "Noto Sans HK Variable";
  if (rest.includes("hant") || rest.includes("tw")) return "Noto Sans TC Variable";
  return "Noto Sans SC Variable";
}

/**
 * The font stack for one language's name, scoped to that name so the page's own font is untouched. Where the Noto
 * faces are not loaded (JSP pages), the browser falls through to system-ui.
 */
export function languageFontFamily(tag: string): string {
  const cjk = cjkFace(tag);
  return ['"Noto Sans Variable"', ...(cjk ? [`"${cjk}"`] : []), "system-ui", "sans-serif"].join(", ");
}

/** A language's name in itself, tagged so screen readers and fonts treat it as that language. */
export default function NativeName({ language }: { language: LanguageOption }) {
  return (
    <span lang={language.tag} style={{ fontFamily: languageFontFamily(language.tag) }}>
      {language.nativeName}
    </span>
  );
}
