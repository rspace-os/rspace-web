import { createRoot } from "react-dom/client";
import Analytics from "./Analytics";

/*
 * Sets up analytics on page load for public pages that have no other
 * Analytics-wrapped UI at that point. Load it only on pages that are meant to
 * record a pageview for every visit.
 */
const container = document.createElement("div");
document.body.appendChild(container);
createRoot(container).render(<Analytics>{null}</Analytics>);
