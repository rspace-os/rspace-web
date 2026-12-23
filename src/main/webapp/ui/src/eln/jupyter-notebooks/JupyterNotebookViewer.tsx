import { haskell } from "@jupyter-kit/core/langs/haskell";
import { javascript } from "@jupyter-kit/core/langs/javascript";
import { julia } from "@jupyter-kit/core/langs/julia";
import { python } from "@jupyter-kit/core/langs/python";
import { r } from "@jupyter-kit/core/langs/r";
import { ruby } from "@jupyter-kit/core/langs/ruby";
import { createKatexPlugin } from "@jupyter-kit/katex";
import { type Ipynb, Notebook } from "@jupyter-kit/react";
import Box from "@mui/material/Box";
import { createRoot, type Root } from "react-dom/client";
import axios from "@/common/axios";
import "@jupyter-kit/theme-default/default.css";
import "@jupyter-kit/theme-default/syntax/one-dark.css";
import "katex/dist/katex.min.css";

const supportedLanguages = [python, javascript, r, julia, haskell, ruby];

const supportedLanguageNames = new Set(supportedLanguages.flatMap(({ name, aliases = [] }) => [name, ...aliases]));

const notebookPlugins = [createKatexPlugin()];

function getNotebookLanguage(ipynb: Ipynb): string {
  const metadata = ipynb.metadata;
  const kernelspec = metadata?.kernelspec as Record<string, unknown> | undefined;
  const languageInfo = metadata?.language_info as Record<string, unknown> | undefined;
  const rawLanguage =
    (typeof languageInfo?.name === "string" && languageInfo.name) ||
    (typeof kernelspec?.language === "string" && kernelspec.language) ||
    "python";
  const normalisedLanguage = rawLanguage.toLowerCase();

  const aliases: Record<string, string> = {
    js: "javascript",
    node: "javascript",
    python3: "python",
    py: "python",
  };

  const resolvedLanguage = aliases[normalisedLanguage] ?? normalisedLanguage;

  return supportedLanguageNames.has(resolvedLanguage) ? resolvedLanguage : "python";
}

export async function fetchNotebook(fileId: string): Promise<Ipynb> {
  const { data } = await axios.get<Ipynb>(`/Streamfile/${fileId}`);
  return data;
}

/**
 * Mounts a read-only view of a notebook into the container. The caller owns
 * the returned root and must unmount it when the container is discarded.
 */
export function renderNotebook(container: HTMLElement, notebook: Ipynb, fileId: string): Root {
  const root = createRoot(container);
  root.render(
    <Box sx={{ margin: "4rem 2rem", border: "1px solid black" }}>
      <Notebook
        ipynb={notebook}
        filename={`${fileId}.ipynb`}
        language={getNotebookLanguage(notebook)}
        languages={supportedLanguages}
        plugins={notebookPlugins}
      />
    </Box>,
  );
  return root;
}
