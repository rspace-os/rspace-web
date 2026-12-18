import { type Locator, page } from "vitest/browser";
import { bookableItemHeading } from "./bookableItemLocators";

export class BookableItemPage {
  readonly heading: Locator = bookableItemHeading("Confocal microscope", 1);
  readonly globalId: Locator = page.getByText("IN123", { exact: true });
  readonly bookingsTab: Locator = page.getByRole("tab", { name: "Bookings" });
  readonly detailsTab: Locator = page.getByRole("tab", { name: "Details" });
  readonly auditTab: Locator = page.getByRole("tab", { name: "Audit log" });
  readonly accessTab: Locator = page.getByRole("tab", { name: "Access" });
  readonly bookingsPanel: Locator = page.getByRole("tabpanel", { name: "Bookings", includeHidden: true });
  readonly detailsPanel: Locator = page.getByRole("tabpanel", { name: "Details", includeHidden: true });
  readonly auditPanel: Locator = page.getByRole("tabpanel", { name: "Audit log", includeHidden: true });
  readonly accessPanel: Locator = page.getByRole("tabpanel", { name: "Access", includeHidden: true });

  get eventTables(): Locator {
    return this.bookingsPanel.getByRole("table");
  }

  get calendarTrigger(): Locator {
    return page.getByRole("button", { name: "Add to calendar" });
  }

  get calendarDialog(): Locator {
    return page.getByRole("dialog", { name: "Add to your calendar" });
  }

  get calendarUrl(): Locator {
    return page.getByRole("textbox", { name: "Or copy the calendar link below:" });
  }

  get lifecycleActions(): Locator {
    return page.getByRole("button", { name: "Actions for Confocal microscope" });
  }

  get archiveAction(): Locator {
    return page.getByRole("menuitem", { name: "Archive" });
  }

  get restoreAction(): Locator {
    return page.getByRole("menuitem", { name: "Restore" });
  }

  get permanentDeleteAction(): Locator {
    return page.getByRole("menuitem", { name: "Delete permanently" });
  }

  get auditFrom(): Locator {
    return page.getByLabelText("From date");
  }

  get auditTo(): Locator {
    return page.getByLabelText("To date");
  }

  get applyAuditRange(): Locator {
    return page.getByRole("button", { name: "Load audit events" });
  }

  get refreshAudit(): Locator {
    return page.getByRole("button", { name: "Refresh" });
  }

  get edit(): Locator {
    return page.getByRole("button", { name: "Edit configuration" });
  }

  get save(): Locator {
    return page.getByLabelText("Details", { exact: true }).getByRole("button", { name: "Save", exact: true });
  }

  get cancel(): Locator {
    return this.detailsPanel.getByRole("button", { name: "Cancel" });
  }

  get compactDialog(): Locator {
    return page.getByRole("dialog", { name: "New Booking" });
  }

  get compactPurpose(): Locator {
    return this.compactDialog.getByRole("textbox", { name: "Purpose" });
  }

  get moreOptions(): Locator {
    return this.compactDialog.getByRole("button", { name: "More options" });
  }

  get compactDiscardDialog(): Locator {
    return page.getByRole("alertdialog", { name: "Discard this event?" });
  }

  get leaveEditorDialog(): Locator {
    return page.getByRole("alertdialog", { name: "Leave the editor?" });
  }

  get allItemsBreadcrumb(): Locator {
    return page.getByRole("link", { name: "All items", exact: true });
  }

  get bookingPurpose(): Locator {
    return page.getByRole("textbox", { name: "Purpose" });
  }

  get maximumDuration(): Locator {
    return page.getByRole("spinbutton", { name: "Maximum booking duration" });
  }

  get openingHours(): Locator {
    return page.getByRole("list", { name: "Opening hours" });
  }

  dayRow(day: string): Locator {
    return this.openingHours.getByRole("listitem").filter({ hasText: day });
  }

  openingStart(day: string): Locator {
    return this.dayRow(day).getByLabelText("Opening start");
  }

  openingEnd(day: string): Locator {
    return this.dayRow(day).getByLabelText("Opening end");
  }

  async openEditor(): Promise<void> {
    await this.detailsTab.click();
    await this.edit.click();
  }
}
