import { act, fireEvent, render, screen } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { Tooltip, TooltipContent, TooltipProvider, TooltipTrigger } from "./tooltip";

function Hint({ delay }: { delay?: number }) {
  return (
    <Tooltip>
      <TooltipTrigger delay={delay}>{"Hover me"}</TooltipTrigger>
      <TooltipContent>{"Hint"}</TooltipContent>
    </Tooltip>
  );
}

beforeEach(() => vi.useFakeTimers());
afterEach(() => vi.useRealTimers());

/** Hovers the trigger and reports whether the tooltip is open 1 ms before `at` and at `at`. */
async function openTimes(ui: ReactNode, at: number) {
  render(ui);
  const trigger = screen.getByRole("button", { name: "Hover me" });
  fireEvent.pointerEnter(trigger, { pointerType: "mouse" });
  fireEvent.mouseEnter(trigger);
  fireEvent.mouseMove(trigger);
  await act(() => vi.advanceTimersByTimeAsync(at - 1));
  const before = screen.queryByText("Hint") !== null;
  await act(() => vi.advanceTimersByTimeAsync(1));
  return { before, after: screen.queryByText("Hint") !== null };
}

describe("tooltip delay on first hover", () => {
  it.each<[string, number, ReactNode]>([
    ["without a provider", 250, <Hint key="hint" />],
    [
      "inside a provider with no delay",
      250,
      <TooltipProvider key="provider">
        <Hint />
      </TooltipProvider>,
    ],
    [
      "inside a provider with its own delay",
      500,
      <TooltipProvider key="provider" delay={500}>
        <Hint />
      </TooltipProvider>,
    ],
    [
      "with the trigger's own delay inside a provider",
      100,
      <TooltipProvider key="provider" delay={500}>
        <Hint delay={100} />
      </TooltipProvider>,
    ],
  ])("opens %s after %i ms", async (_case, at, ui) => {
    expect(await openTimes(ui, at)).toEqual({ before: false, after: true });
  });
});
