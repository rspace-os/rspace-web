import { BellIcon, ClockIcon, GlobeIcon } from "lucide-react";
import { useState } from "react";
import { Checkbox } from "@/modules/common/ui/checkbox";
import { Input } from "@/modules/common/ui/input";
import { SettingsLayout } from "./SettingsLayout";
import { SubmitOnEnter, useSettingsDraft } from "./settingsDrafts";
import type { SettingsEntry } from "./settingsSearch";

const text = {
  title: "Settings",
  hours: "Hours",
  allDay: "Open all day",
  opensAt: "Opens at",
  region: "Region",
  zone: "Time zone",
  alerts: "Alerts",
  email: "Email alerts",
};

const sections = [
  { id: "hours", title: text.hours, icon: ClockIcon },
  { id: "region", title: text.region, icon: GlobeIcon },
  { id: "alerts", title: text.alerts, icon: BellIcon },
];

const entries: SettingsEntry[] = [
  { id: "all-day", section: "hours", label: text.allDay },
  {
    id: "opens-at",
    section: "hours",
    label: text.opensAt,
    requires: { setting: "all-day", hint: "Turn off “Open all day” first" },
  },
  { id: "zone", section: "region", label: text.zone, keywords: "utc" },
  { id: "email", section: "alerts", label: text.email },
];

const initialHours = { allDay: true, opensAt: "09:00", zone: "UTC" };

/** A page with one short form, which needs no search or section menu. */
export function SettingsLayoutWithoutSidebarStory({ onSave }: { onSave: (value: unknown) => void }) {
  return (
    <main className="p-4">
      <h1>{text.title}</h1>
      <SettingsLayout>
        <AlertsForm onSave={onSave} />
      </SettingsLayout>
    </main>
  );
}

/** Two forms on one page: hours and region save together, alerts on their own. An empty time zone is invalid. */
export function SettingsLayoutStory({ onSave }: { onSave: (form: "hours" | "alerts", value: unknown) => void }) {
  return (
    <main className="p-4">
      <h1>{text.title}</h1>
      <SettingsLayout sections={sections} entries={entries}>
        <HoursForm onSave={(value) => onSave("hours", value)} />
        <AlertsForm onSave={(value) => onSave("alerts", value)} />
      </SettingsLayout>
    </main>
  );
}

function useStoryForm<Value>(initial: Value, onSave: (value: Value) => void) {
  const [baseline, setBaseline] = useState(initial);
  const [value, setValue] = useState(initial);
  const [saved, setSaved] = useState(false);
  return {
    baseline,
    value,
    saved: saved && value === baseline,
    change: (next: Partial<Value>) => {
      setSaved(false);
      setValue({ ...value, ...next });
    },
    discard: () => setValue(baseline),
    save: () => {
      onSave(value);
      setBaseline(value);
      setSaved(true);
    },
  };
}

function HoursForm({ onSave }: { onSave: (value: typeof initialHours) => void }) {
  const { baseline, value, saved, change, discard, save } = useStoryForm(initialHours, onSave);
  const formId = useSettingsDraft({
    changedSections: [
      ...(value.allDay !== baseline.allDay || value.opensAt !== baseline.opensAt ? ["hours"] : []),
      ...(value.zone !== baseline.zone ? ["region"] : []),
    ],
    valid: value.zone !== "",
    pending: false,
    saved,
    failed: false,
    onDiscard: discard,
  });
  return (
    <form
      id={formId}
      onSubmit={(event) => {
        event.preventDefault();
        save();
      }}
    >
      <fieldset data-settings-section="hours" className="min-h-[40rem] space-y-4">
        <legend>{text.hours}</legend>
        <label htmlFor="story-all-day" className="flex w-fit gap-2" data-setting="all-day">
          <Checkbox id="story-all-day" checked={value.allDay} onCheckedChange={(allDay) => change({ allDay })} />
          {text.allDay}
        </label>
        <div data-setting="opens-at">
          <label htmlFor="story-opens-at">{text.opensAt}</label>
          <Input
            id="story-opens-at"
            type="time"
            disabled={value.allDay}
            value={value.opensAt}
            onChange={(event) => change({ opensAt: event.currentTarget.value })}
          />
        </div>
      </fieldset>
      <section data-settings-section="region" className="min-h-[40rem]">
        <h2>{text.region}</h2>
        <div data-setting="zone">
          <label htmlFor="story-zone">{text.zone}</label>
          <Input
            id="story-zone"
            aria-invalid={value.zone === ""}
            value={value.zone}
            onChange={(event) => change({ zone: event.currentTarget.value })}
          />
        </div>
      </section>
      <SubmitOnEnter />
    </form>
  );
}

function AlertsForm({ onSave }: { onSave: (value: { email: boolean }) => void }) {
  const { baseline, value, saved, change, discard, save } = useStoryForm({ email: false }, onSave);
  const formId = useSettingsDraft({
    changedSections: value.email === baseline.email ? [] : ["alerts"],
    valid: true,
    pending: false,
    saved,
    failed: false,
    onDiscard: discard,
  });
  return (
    <form
      id={formId}
      data-settings-section="alerts"
      onSubmit={(event) => {
        event.preventDefault();
        save();
      }}
    >
      <h2>{text.alerts}</h2>
      <label htmlFor="story-email" className="flex w-fit gap-2" data-setting="email">
        <Checkbox id="story-email" checked={value.email} onCheckedChange={(email) => change({ email })} />
        {text.email}
      </label>
    </form>
  );
}
