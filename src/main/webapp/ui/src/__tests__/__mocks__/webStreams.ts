/*
 * Under the VM pools (vmThreads, vmForks), Vitest's jsdom environment copies
 * fetch and Response from Node into the window but not the Web Streams
 * classes, so MSW fails with "ReadableStream is not defined" when it clones a
 * mocked response. The forks and threads pools already expose Node's classes.
 */
import { ReadableStream, TransformStream, WritableStream } from "node:stream/web";

for (const [name, value] of Object.entries({ ReadableStream, TransformStream, WritableStream })) {
  if (!(name in globalThis)) {
    Object.defineProperty(globalThis, name, { writable: true, configurable: true, value });
  }
}
