import { type Context, runInContext, runInThisContext } from "node:vm";

/** Vitest's jsdom environment exposes its JSDOM instance as a global under every pool. */
declare const jsdom: { window: unknown; getInternalVMContext(): Context };

/**
 * Runs a legacy script the way a page's `<script>` tag does, in the realm the test runs in, so
 * its top-level declarations become globals the test can reach. The forks and threads pools copy
 * jsdom's globals onto Node's own context, but the VM pools run tests inside jsdom's context,
 * which `runInThisContext` would miss.
 */
export function runLegacyScript(source: string): unknown {
  return jsdom.window === globalThis ? runInContext(source, jsdom.getInternalVMContext()) : runInThisContext(source);
}
