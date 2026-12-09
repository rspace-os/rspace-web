import { camel } from "orval";

/** The generated `get<Mutation>MutationOptions` declaration, up to the next export. */
export function mutationOptionsSource(generated: string, mutation: string): string | undefined {
  const start = generated.indexOf(`export const ${camel(`get-${mutation}-mutation-options`)} =`);
  if (start === -1) return undefined;
  const end = generated.indexOf("\nexport ", start + 1);
  return generated.slice(start, end === -1 ? undefined : end);
}

/** The query-key calls a mutation invalidates, so a target that lost its path parameters (`getGetBookingQueryKey()`) shows. */
export function invalidatedKeyCalls(options: string): string[] {
  return [...options.matchAll(/\bget\w+QueryKey\([^)]*\)/g)].map((match) => match[0]);
}

/** The route prefixes of Orval's predicate for a target without params on a query with path parameters. */
export function invalidatedPrefixes(options: string): string[] {
  return [
    ...options.matchAll(
      /typeof\s+query\.queryKey\[\s*0\s*\]\s*===\s*(['"])string\1\s*&&\s*query\.queryKey\[\s*0\s*\]\.startsWith\(\s*(['"`])(.*?)\2\s*\)/g,
    ),
  ].map((match) => match[3]);
}
