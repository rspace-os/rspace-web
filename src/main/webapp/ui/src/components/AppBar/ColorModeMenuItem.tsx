import CheckIcon from "@mui/icons-material/Check";
import CircleIcon from "@mui/icons-material/Circle";
import DarkModeIcon from "@mui/icons-material/DarkMode";
import LightModeIcon from "@mui/icons-material/LightMode";
import SettingsBrightnessIcon from "@mui/icons-material/SettingsBrightness";
import Divider from "@mui/material/Divider";
import { useColorScheme } from "@mui/material/styles";
import { type ReactNode, useSyncExternalStore } from "react";
import { useTranslation } from "react-i18next";
import {
  type ColorMode,
  colorModeFrom,
  darkModeAvailable,
  darkModeUnsupported,
  legacyColorModePreference,
  setColorMode,
  subscribeToAppliedMode,
} from "@/colorScheme";
import AccentMenuItem from "../AccentMenuItem";

const MODES: ReadonlyArray<{ mode: ColorMode; icon: ReactNode }> = [
  { mode: "system", icon: <SettingsBrightnessIcon /> },
  { mode: "light", icon: <LightModeIcon /> },
  { mode: "dark", icon: <DarkModeIcon /> },
  { mode: "amoled", icon: <CircleIcon /> },
];

/**
 * Lets the user choose the colour mode of every React root on the page:
 * following the system setting, light, dark, or AMOLED (dark with black
 * surfaces). The items are flat radio items between two dividers, the first
 * of which names them; a group element around them would break the menu's
 * arrow-key navigation. Where the browser cannot show the page dark, it says
 * so instead.
 */
export default function ColorModeMenuItem({ onClose }: { onClose: () => void }) {
  const { t } = useTranslation("common");
  const { mode, darkColorScheme } = useColorScheme();
  const legacyPreference = useSyncExternalStore(subscribeToAppliedMode, legacyColorModePreference, () => undefined);
  if (darkModeUnsupported) {
    return (
      <AccentMenuItem
        title={t("appBar.switchToDarkMode")}
        subheader={t("appBar.darkModeNeedsNewerBrowser")}
        avatar={<DarkModeIcon />}
        compact
        disabled
      />
    );
  }
  if (!darkModeAvailable) return null;
  // MUI keeps the mode before it knows the stored one undefined.
  const current = legacyPreference ?? (mode === undefined ? undefined : colorModeFrom(mode, darkColorScheme));
  const titles: Record<ColorMode, string> = {
    system: t("appBar.colorMode.system"),
    light: t("appBar.colorMode.light"),
    dark: t("appBar.colorMode.dark"),
    amoled: t("appBar.colorMode.amoled"),
  };
  const heading = t("appBar.colorMode.heading");
  return (
    <>
      <Divider
        component="li"
        textAlign="left"
        aria-label={heading}
        sx={{ color: "text.secondary", typography: "body2" }}
      >
        {heading}
      </Divider>
      {MODES.map(({ mode: choice, icon }) => (
        <AccentMenuItem
          key={choice}
          role="menuitemradio"
          aria-checked={current === choice}
          title={titles[choice]}
          avatar={icon}
          action={current === choice ? <CheckIcon /> : undefined}
          compact
          onClick={() => {
            setColorMode(choice);
            onClose();
          }}
        />
      ))}
      <Divider component="li" />
    </>
  );
}
