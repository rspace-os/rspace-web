<%@ include file="/common/taglibs.jsp"%>
<!DOCTYPE html>
<html lang="${fn:escapeXml(empty requestScope.rsResolvedLocaleTag ? 'en-US' : requestScope.rsResolvedLocaleTag)}">
<head>
  <title><spring:message code="apps.dialogTitles.clustermarket"/></title>
  <rst:viteClient />
  <script src="<rst:assetUrl value='/scripts/bower_components/jquery/dist/jquery.min.js'/>"></script>
  <script src="<rst:assetUrl value='/scripts/bower_components/jquery-ui/jquery-ui.min.js'/>"></script>
  <script src="<rst:assetUrl value='/scripts/bower_components/blockui/jquery.blockUI.js'/>"></script>
  <script defer src="<rst:assetUrl value='/scripts/global.settingsStorage.js'/>"></script>
  <script src="<rst:assetUrl value='/scripts/global.js'/>"></script>
  <%-- global.js skips its ready-handler setup when currentUser is undefined; this page has always run it. --%>
  <script>if (typeof window.currentUser === "undefined") { window.currentUser = ""; }</script>
  <rst:bundle bundle="tinymceClustermarket" />
  <link rel="stylesheet" href="<rst:assetUrl value='/styles/google-roboto-font/Roboto_300_400_500_700.css'/>" />
  <link rel="stylesheet" type="text/css" href="<rst:assetUrl value='/styles/bootstrap-custom-flat.css'/>" />
</head>

<body>
<div>
  <div id="tinymce-clustermarket"></div>
</div>
</body>
</html>
