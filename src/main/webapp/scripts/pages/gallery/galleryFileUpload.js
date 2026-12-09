// GalleryFileUpload - still used by Workspace.

var cancelRequested = false;
var currFileJxQr = null;
var toCancel = [];
var totalFiles = 0;
var errorCount = 0;

/*
 * Sets up file uploader using jQuery file upload plugin.
 * @param config a hash of key:value configurations
 *
 */
function setUpFileUpload(config) {
  var url = config.url;
  var fileUploadId = config.fileChooserId;
  var cancelButtonId = config.cancelButtonId;
  var progressBar = config.progressFunction;
  var postDone = config.postDone || function (data) {};
  var postStop = config.postStop || function (event) {};
  var formData = config.formData || [];

  // This variable is loaded from JSPs
  const maxFileSize = RS_MAX_FILE_SIZE;

  // Insertions returned by postDone (e.g. chemistry conversions) that have not settled yet
  var pendingInsertions = [];
  var transfersActive = false;
  // Outcomes of this uploader's requests until the next stop, which overlapping drops share; the
  // early reset when every file of the latest selection failed leaves them alone
  var uploadedCount = 0;
  var chemistryRejections = 0;
  var otherFailures = 0;

  // Keeps the page blocked until every started insertion settles.
  function finishUploads() {
    transfersActive = false;
    _resetFileUploader();
    if (pendingInsertions.length > 0) {
      progressBar.showMessageOnly(RS.msg("legacyjs.gallery.insertingChemFiles"));
    } else {
      progressBar.hide();
    }
  }

  function trackInsertion(insertion) {
    pendingInsertions.push(insertion);
    var settle = function () {
      pendingInsertions.splice(pendingInsertions.indexOf(insertion), 1);
      if (!transfersActive && pendingInsertions.length === 0) {
        progressBar.hide();
      }
    };
    insertion.then(settle, settle);
  }

  $(document).on("click", cancelButtonId, function (e) {
    RS.confirm(RS.msg("legacyjs.gallery.uploadCancellationAttempted"), "success", 3000);
    cancelRequested = true;
    console.log("attempting to cancel  " + toCancel.length + " uploads.");
    for (var i = 0; i < toCancel.length; i++) {
      toCancel[i].abort();
    }
    finishUploads();
  });

  $(fileUploadId).fileupload({
    dataType: "json",
    url: url,
    add: function (e, data) {
      var uploadErrors = [];
      totalFiles = data.originalFiles.length;
      if (data.files[0]["size"] && data.files[0]["size"] > maxFileSize) {
        uploadErrors.push(
          RS.msg("legacyjs.gallery.fileTooBig", data.files[0].name, RS.humanFileSize(data.files[0]["size"]), RS.humanFileSize(maxFileSize))
          );
      }
      if (uploadErrors.length > 0) {
        _hideProgressIfAllError(finishUploads);
        RS.confirm(uploadErrors.join("\n"), "error", 5000);
      } else if (!cancelRequested) {
        console.log("Submitting file " + data.files[0].name);
        progressBar.show({
          msg: RS.msg("legacyjs.gallery.uploadingEllipsis"),
          showCancel: "true",
          progressType: "any",
        }); // just show if at least 1 file can be submitted
        transfersActive = true;
        currFileJxQr = data.submit();
        toCancel.push(currFileJxQr);
      } else {
        console.log(data.files[0].name + " is cancelled");
      }
    },
    paramName: "xfile",
    sequentialUploads: true,
    formData: formData,
    // at end of all uploads
    stop: function (e) {
      // the chemistry rejection toasts already say that nothing was added
      if (uploadedCount > 0 || otherFailures > 0 || chemistryRejections === 0) {
        RS.confirm(RS.msg("legacyjs.gallery.filesUploaded", uploadedCount), "success", 4000);
      }
      uploadedCount = 0;
      chemistryRejections = 0;
      otherFailures = 0;
      postStop(e);
      finishUploads();
    },
    // after each upload
    done: function (e, data) {
      var result = data.result.data;
      if (result) {
        progressBar.message(
          RS.msg("legacyjs.gallery.uploaded", result.hasOwnProperty("name") ? result.name : result.fileName)
        );
        uploadedCount++;
      } else {
        var chemistryRejected = data.result.chemistryRejected === true;
        if (chemistryRejected) {
          chemistryRejections++;
        } else {
          otherFailures++;
        }
        RS.confirm(
          getValidationErrorString(data.result.errorMsg),
          "error",
          chemistryRejected ? 8000 : 6000
        );
        _hideProgressIfAllError(finishUploads);
      }
      var insertion = postDone(data);
      if (insertion && typeof insertion.then === "function") {
        trackInsertion(insertion);
      }
    },
    // on each fail
    fail: function (e, data) {
      otherFailures++;
      _hideProgressIfAllError(finishUploads);
      if (data.textStatus === "abort") {
        console.info("File upload cancelled");
      } else {
        if (data.jqXHR.responseText) {
          var obj = $.parseJSON(data.jqXHR.responseText);
          data.jqXHR.responseText = obj.exceptionMessage;
          RS.ajaxFailed(RS.msg("legacyjs.gallery.actionFileUpload"), false, data.jqXHR);
        } else {
          apprise(RS.msg("legacyjs.gallery.uploadFailedTooBigOrFolder", RS.humanFileSize(data.total)));
        }
      }
    },
    progressall: function (e, data) {
      var progress = parseInt((data.loaded / data.total) * 100, 10);
      progressBar.showProgress(progress);
    },
    progressInterval: 200,
    bitrateInterval: 200,
    dropZone: null /* dropzones handled by the calling page */,
  });
}

function _hideProgressIfAllError(onAllFailed) {
  errorCount++;
  if (errorCount >= totalFiles) {
    console.info("all files are errors, resetting");
    onAllFailed();
  }
}

function _resetFileUploader() {
  cancelRequested = false;
  toCancel = [];
  errorCount = 0;
  totalFiles = 0;
}

/*
 * droppable area handling
 */
var _areaMarkedAsDroppable = false;
var _areaMarkedAsDroppableTimeoutId;

function markAreaDroppable(areaSelector, manualCleanup) {
  if (_areaMarkedAsDroppable) {
    return;
  }

  $(".drag-drop-gallery").remove();
  $(".drag-drop-chem").remove();
  var $areaSelector = $(areaSelector);
  $areaSelector.prepend(
    "<span class='drag-drop-gallery chem-enabled'><p class='title'>" + RS.msg("legacyjs.gallery.importFile") +
      "</p><p class='description'>" + RS.msg("legacyjs.gallery.dragAndDropDescription") + "</p></span>"
  );

  var width = $areaSelector.width();
  var height = $areaSelector.height();

  // correct for thick border
  if ($areaSelector.css("box-sizing") != "border-box") {
    width -= 10;
    height -= 10;
  }

  $(".drag-drop-gallery").css({ height: height });
  $(".drag-drop-gallery p").css({ marginTop: height / 2 - 30 });

  $(".drag-drop-gallery").css({ width: width });

  _areaMarkedAsDroppable = true;

  if (!manualCleanup) {
    _resetAreaCleanupTimeout(areaSelector);
  }
}

function clearAreaDroppable(areaSelector) {
  if (!_areaMarkedAsDroppable) {
    return;
  }
  $(areaSelector + " .drag-drop-gallery").remove();
  $(areaSelector + " .drag-drop-chem").remove();
  _areaMarkedAsDroppable = false;
}

function _resetAreaCleanupTimeout(areaSelector) {
  clearTimeout(_areaMarkedAsDroppableTimeoutId);
  _areaMarkedAsDroppableTimeoutId = setTimeout(function () {
    clearAreaDroppable(areaSelector);
  }, 500);
}

function initDragDropAreaHandling(
  areaSelector,
  uploadGalleryFileCallback,
  uploadChemFileCallback
) {
  $(document).on("dragover", function (e) {
    // An inner drop target (e.g. Ketcher's Open dialog) accepted the drag; keep its dropEffect.
    var acceptedByInnerTarget = e.originalEvent.defaultPrevented;
    e.preventDefault();
    e.stopPropagation();
    markAreaDroppable(areaSelector);

    var $target = $(e.target);
    var insideDragDropAreaGallery =
      $target.is("span.drag-drop-gallery") ||
      $target.parent().is("span.drag-drop-gallery");
    var insideDragDropAreaChem =
      $target.is("span.drag-drop-chem") ||
      $target.parent().is("span.drag-drop-chem");
    if (insideDragDropAreaGallery || insideDragDropAreaChem) {
      e.originalEvent.dataTransfer.dropEffect = "copy";
    } else if (!acceptedByInnerTarget) {
      e.originalEvent.dataTransfer.dropEffect = "none";
    }

    /* using cleanup timeout rather than dragenter/dragleave, as
     * I can't make the latter to work cross-browser */
    _resetAreaCleanupTimeout(areaSelector);
  });

  $(document).on("drop", function (e) {
    e.preventDefault();
    e.stopPropagation();
    var $target = $(e.target);
    var insideGalleryDragDropArea =
      $target.is("span.drag-drop-gallery") ||
      $target.parent().is("span.drag-drop-gallery");
    var insideChemDragDropArea =
      $target.is("span.drag-drop-chem") ||
      $target.parent().is("span.drag-drop-chem");
    if (insideGalleryDragDropArea) {
      // passing original event as it has datatransfer property
      uploadGalleryFileCallback(e);
    } else if (insideChemDragDropArea) {
      uploadChemFileCallback(e);
    }
    clearAreaDroppable(areaSelector);
  });
}
