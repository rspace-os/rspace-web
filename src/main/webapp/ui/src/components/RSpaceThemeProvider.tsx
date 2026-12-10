import { ThemeProvider, type ThemeProviderProps } from "@mui/material/styles";
import {
  displayedColorMode,
  legacyDarkMode,
  MUI_DARK_SCHEME_STORAGE_KEY,
  MUI_MODE_STORAGE_KEY,
  subscribeToAppliedMode,
} from "@/colorScheme";

/** MUI receives the palette already applied to the JSP, including in System mode. */
const legacyStorage: NonNullable<ThemeProviderProps["storageManager"]> = ({ key }) => {
  function get(defaultValue: string): string {
    const mode = displayedColorMode();
    if (key === MUI_MODE_STORAGE_KEY) return mode === "light" ? "light" : "dark";
    if (key === MUI_DARK_SCHEME_STORAGE_KEY) return mode === "amoled" ? "amoled" : "dark";
    return defaultValue;
  }

  return {
    get,
    set: () => {},
    subscribe: (handler) => {
      const notify = () => handler(get("light"));
      const unsubscribe = subscribeToAppliedMode(notify);
      notify();
      return unsubscribe;
    },
  };
};

export default function RSpaceThemeProvider<T>(props: ThemeProviderProps<T>) {
  return <ThemeProvider {...props} storageManager={legacyDarkMode() ? legacyStorage : props.storageManager} />;
}
