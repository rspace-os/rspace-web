<%@ include file="/common/taglibs.jsp"%>

<!-- Styles for the ownCloud / NextCloud import picker dialog (#owncloudDialog) -->
<link rel="stylesheet" href="<rst:assetUrl value='/styles/ownCloud.css'/>" />

<script>
  const RS_MAX_FILE_SIZE = ${applicationScope['RS_DEPLOY_PROPS']['maxUploadSize']};
</script>

<script src="<rst:assetUrl value='/scripts/tinymceDialogUtils.js'/>"></script>
<script src="<rst:assetUrl value='/scripts/tinymce/tinymce5109/dompurify.min.js'/>"></script>

<%-- Editor-only scripts load only when this user can edit the document now or once
     another user stops editing it (documentView.js canBeEditable()). --%>
<c:set var="canBecomeEditable" scope="request"
       value="${editStatus eq 'VIEW_MODE' or editStatus eq 'EDIT_MODE' or editStatus eq 'CANNOT_EDIT_OTHER_EDITING'}" />
<c:if test="${canBecomeEditable}">
<!-- Load the legacy TinyMCE 5 runtime first, then preload Vite-managed helper bundles. -->
<script src="<rst:assetUrl value='/scripts/tinymce/tinymce5109/jquery.tinymce.min.js'/>"></script>
<script src="<rst:assetUrl value='/scripts/tinymce/tinymce5109/tinymce.min.js'/>"></script>
<rst:bundle bundle="tinymceGalleryUtils" />
<script>
  window.RSTinyMCEPluginBundleLoaderUrl = "<rst:assetUrl value='/scripts/viteBundleLoader.mjs'/>";
  window.RSTinyMCEPluginBundles = Object.assign(
    {},
    window.RSTinyMCEPluginBundles,
    {
      gallery: "tinymceGallery",
      pyrat: "tinymcePyrat",
      stoichiometry: "tinymceStoichiometry",
      identifiers: "tinymceIdentifiers",
      pubchem: "tinymcePubchem",
    },
  );
</script>
<script src="<rst:assetUrl value='/scripts/pages/workspace/editor/tinymce5_configuration.js'/>"></script>
<script src="<rst:assetUrl value='/scripts/pages/workspace/editor/tinymceRS_pasteHandler.js'/>"></script>
<script src="<rst:assetUrl value='/scripts/pages/workspace/editor/tinymceRS_scrollHandler.js'/>"></script>
<%-- TinyMCE's codesample plugin uses the global Prism (codesample_global_prismjs). --%>
<script src="<rst:assetUrl value='/scripts/tinymce/tinymce5109/plugins/codesample/js/prism.js'/>"></script>
<script src="<rst:assetUrl value='/scripts/jwplayer.js'/>"></script>
</c:if>

<script src="<rst:assetUrl value='/scripts/bower_components/blueimp-file-upload/js/jquery.fileupload.js'/>"></script>
<script src="<rst:assetUrl value='/scripts/bower_components/blueimp-file-upload/js/jquery.iframe-transport.js'/>"></script>
<script src="<rst:assetUrl value='/scripts/pages/gallery/galleryFileUpload.js'/>"></script>

<script src="<rst:assetUrl value='/scripts/pages/workspace/editor/documentEdit.js'/>"></script>

<script src="<rst:assetUrl value='/scripts/pages/messaging/notifications.js'/>"></script>
<script src="<rst:assetUrl value='/scripts/pages/messaging/messages.js'/>"></script>
<script>
  const enforceOntologies = "${enforce_ontologies}" === "true";
  const allowBioOntologies = "${allow_bioOntologies}"  === "true";
</script>
<div class="mainDocumentView">
  <axt:fileTreeBrowser />
  <rs:chkRecordPermssns user="${user}" record="${structuredDocument}" action="COPY">
    <c:set var="canCopy" value="true"></c:set>
  </rs:chkRecordPermssns>

  <c:choose>
  <c:when test="${isDeleted == true}">
    <c:set var="closeHref" value="/workspace/trash/list"></c:set>
  </c:when>
  <c:when test="${not empty docRevision}">
    <c:set var="closeHref" value="/workspace/revisionHistory/list/${structuredDocument.id}?settingsKey=${settingsKey}"></c:set>
  </c:when>
  <c:when test="${not empty fromNotebook}">
    <c:set var="closeHref" value="/notebookEditor/${fromNotebook}?initialRecordToDisplay=${id}&settingsKey=${settingsKey}"></c:set>
  </c:when>
  <c:otherwise>
    <c:set var="closeHref" value="/workspace/${parentId}?settingsKey=${settingsKey}"></c:set>
  </c:otherwise>
  </c:choose>

  <rs:chkRecordPermssns user="${user}" record="${structuredDocument}" action="SHARE">
  <rst:hasDeploymentProperty name="cloud" value="true">
    <c:set var="canShare" value="true"></c:set>
    <c:set var="isCloud" value="true"></c:set>
  </rst:hasDeploymentProperty>
  <rst:hasDeploymentProperty name="cloud" value="false">
  <c:if test="${not empty groups}">
    <c:set var="canShare" value="true"></c:set>
    <c:set var="isCloud" value="false"></c:set>
  </c:if>
  </rst:hasDeploymentProperty>
  </rs:chkRecordPermssns>

  <rs:chkRecordPermssns user="${user}" record="${structuredDocument}" action="DELETE">
  <c:if test="${structuredDocument.owner == user}">
    <c:set var="canDelete" value="true"></c:set>
  </c:if>
  </rs:chkRecordPermssns>

  <rs:chkRecordPermssns user="${user}" record="${structuredDocument}" action="SIGN">
    <c:if test="${not structuredDocument.signed}">
      <c:set var="canSign" value="${structuredDocument.allFieldsValid}"></c:set>
    </c:if>
  </rs:chkRecordPermssns>
    <div class="documentPanel">
      <div
              id="toolbar2"
              data-close-href="${closeHref}"
              data-can-copy="${canCopy}"
              data-can-witness="${canWitness}"
              data-can-sign="${canSign}"
              data-can-delete="${canDelete}"
              data-cloud="${isCloud}"
              data-can-share="${canShare}"
              data-docrevision-empty="${not empty docRevision}"
              data-is-template="${fn:contains(structuredDocument.type, 'TEMPLATE')}"
              data-version="${structuredDocument.userVersion.version}"
      ></div>
      <div id="tinymce-ketcher"></div>
  <jsp:include page="structuredDocumentMainPanel.jsp" >
    <jsp:param name="publicDocument" value="false"/>
  </jsp:include>
    </div>
  <jsp:include page="include/messagingDialogs.jsp" />

  <%-- Import picker dialog for the ownCloud / NextCloud TinyMCE plugins. Both
       plugins share this dialog id. --%>
  <div id="owncloudDialog" title="<spring:message code='documentView.importFromOwncloudTitle'/>"></div>

  <div id="tempData" style="display: none"></div>

  <!-- React Scripts -->
  <rst:bundle bundle="structuredDocumentToolbar" />
  <rst:bundle bundle="fileTreeToolbar" />
  <rst:bundle bundle="internalLink" />
  <rst:bundle bundle="materialsListing" />
  <rst:bundle bundle="externalWorkFlows" />
  <rst:bundle bundle="jupyterNotebooks" />
  <rst:bundle bundle="associatedInventoryRecords" />
  <c:if test="${canBecomeEditable}">
  <rst:bundle bundle="tinymceSidebarInfo" />
  <rst:bundle bundle="tinymceKetcher" />
  </c:if>
  <rst:bundle bundle="ketcherViewer" />

  <!--End React Scripts -->
