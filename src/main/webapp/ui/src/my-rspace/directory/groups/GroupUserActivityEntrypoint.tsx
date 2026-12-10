import { createRoot } from "react-dom/client";
import { MuiCssLayerProvider } from "@/components/MuiCssLayerProvider";
import RSpaceThemeProvider from "@/components/RSpaceThemeProvider";
import I18nRoot from "@/modules/common/i18n/I18nRoot";
import GroupActivity from "@/my-rspace/directory/groups/GroupUserActivity";
import materialTheme from "@/theme";

const domContainer = document.getElementById("groupActivity");
const root = createRoot(domContainer as HTMLElement);
root.render(
  <I18nRoot namespaces={["common"]}>
    <MuiCssLayerProvider>
      <RSpaceThemeProvider theme={materialTheme}>
        <GroupActivity groupId={domContainer?.dataset.groupid as string} />
      </RSpaceThemeProvider>
    </MuiCssLayerProvider>
  </I18nRoot>,
);
