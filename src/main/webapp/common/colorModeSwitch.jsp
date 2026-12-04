<%--
  Lets logged-out users choose the colour mode, which logged-in users change
  from the account menu. It reads and stores the mode through
  window.rsDarkMode (scripts/darkMode.js), which keeps it in the same storage
  keys as ui/src/colorScheme.ts and applies it as common/legacyDarkMode.jsp
  does. Hidden where the browser cannot show the page dark.
--%>
<div class="colorModeSwitch" hidden>
  <label for="colorModeSwitch"><spring:message code="colorMode.label"/></label>
  <select id="colorModeSwitch">
    <option value="system"><spring:message code="colorMode.system"/></option>
    <option value="light"><spring:message code="colorMode.light"/></option>
    <option value="dark"><spring:message code="colorMode.dark"/></option>
    <option value="amoled"><spring:message code="colorMode.amoled"/></option>
  </select>
</div>
<script>
  (function () {
    var darkMode = window.rsDarkMode;
    if (!document.documentElement.hasAttribute("data-dark-mode") || !darkMode) return;
    var select = document.getElementById("colorModeSwitch");
    select.value = darkMode.storedMode();
    select.parentElement.hidden = false;
    select.addEventListener("change", function () {
      darkMode.setMode(select.value);
    });
    // Choices made in other tabs.
    window.addEventListener("storage", function (event) {
      if (event.storageArea) select.value = darkMode.storedMode();
    });
  })();
</script>
