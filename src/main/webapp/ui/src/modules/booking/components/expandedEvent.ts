export function expandedEventIdAfterChange(
  currentId: string | null,
  eventId: string,
  expanded: boolean,
): string | null {
  if (expanded) return eventId;
  if (currentId === eventId) return null;
  return currentId;
}
