import { onDomReady } from "@/util/domReady";
import { createConfirmationDialog } from "./ConfirmationDialog";

onDomReady(() => {
  window.RS ??= {};
  window.RS.createConfirmationDialog = createConfirmationDialog;
});
