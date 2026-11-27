import { useParams } from "@tanstack/react-router";
import { Suspense } from "react";
import { BookableItemDetailsLoader } from "./BookableItemDetailsLoader";
import { BookableItemSkeleton } from "./BookableItemSkeleton";

export default function BookableItemPage() {
  const { globalId, tab = "bookings" } = useParams({ from: "/booking/bookable-items/$globalId/{-$tab}/" });
  return (
    <Suspense key={globalId} fallback={<BookableItemSkeleton />}>
      <BookableItemDetailsLoader globalId={globalId} tab={tab} />
    </Suspense>
  );
}
