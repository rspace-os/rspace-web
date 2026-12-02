import { fireEvent, render, screen } from "@testing-library/react";
import { expect, test, vi } from "vitest";
import GalleryThumbnail from "./GalleryThumbnail";

test("the browser can lazy-load the thumbnail without Avatar preloading it", () => {
  const image = vi.spyOn(window, "Image");
  try {
    render(<GalleryThumbnail src="/thumbnail.png" fallback={<span>{"Thumbnail unavailable"}</span>} />);

    expect(screen.getByRole("presentation")).toHaveAttribute("loading", "lazy");
    expect(image).not.toHaveBeenCalled();
  } finally {
    image.mockRestore();
  }
});

test("shows the fallback after an error and tries a new thumbnail URL", () => {
  const fallback = <span>{"Thumbnail unavailable"}</span>;
  const { rerender } = render(<GalleryThumbnail src="/first.png" fallback={fallback} />);

  fireEvent.error(screen.getByRole("presentation"));

  expect(screen.getByText("Thumbnail unavailable")).toBeVisible();
  expect(screen.queryByRole("presentation")).not.toBeInTheDocument();

  rerender(<GalleryThumbnail src="/second.png" fallback={fallback} />);

  expect(screen.getByRole("presentation")).toHaveAttribute("src", "/second.png");
  expect(screen.queryByText("Thumbnail unavailable")).not.toBeInTheDocument();
});

test("shows the fallback when the thumbnail URL is empty", () => {
  render(<GalleryThumbnail src="" fallback={<span>{"Thumbnail unavailable"}</span>} />);

  expect(screen.getByText("Thumbnail unavailable")).toBeVisible();
  expect(screen.queryByRole("presentation")).not.toBeInTheDocument();
});
