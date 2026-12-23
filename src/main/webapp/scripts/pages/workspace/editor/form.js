var LISTFORMS_BY_MODFICATIONDATE_DESC = "/workspace/editor/form/list?orderBy=modificationDate&sortOrder=DESC&userFormsOnly=true";

/* Set before the page navigates on purpose, so leaving does not ask about unsaved fields. */
var leavingFormEditor = false;

/*
 * Set while a Save or Update has saved the fields but not yet the form, and kept if the form step
 * fails: the fields are no longer dirty, but leaving would still lose the save the user asked for.
 */
var formSaveIncomplete = false;

/* Set while the access dialog's publish request runs, so closing the dialog does not cancel it. */
var publishRequestRunning = false;

/*
 * The revision of the field list that Publish saved or checked before opening the access dialog.
 * The publish request sends it, so the server refuses to publish fields saved elsewhere meanwhile.
 */
var publishFieldsRevision = null;

/*
 * Ends a Publish. The fields were held read-only from the field save until now, so no edit is made
 * that the save did not include; if the form was not published, editing resumes.
 */
function finishPublish(published) {
  publishRequestRunning = false;
  if (!published && window.formFieldEditor) {
    window.formFieldEditor.setReadOnly(false);
  }
  endToolbarAction();
}

/* One toolbar action (Save, Update, Publish, Revert) at a time; a second click while one runs is ignored. */
var toolbarActionRunning = false;

function startToolbarAction() {
  if (toolbarActionRunning) {
    return false;
  }
  toolbarActionRunning = true;
  return true;
}

function endToolbarAction() {
  toolbarActionRunning = false;
}

function initChangeFormIconDialog() {
  $('#changeFormIconDialog').dialog({
    title: RS.msg("legacyjs.workspace.form.changeIconDialogTitle"),
    resizable: true,
    autoOpen: false,
    height: 250,
    width: 350,
    modal: true,
    buttons: {
      [RS.msg("legacyjs.workspace.form.cancelButton")]: function () {
        $("#changeFormIconDialog").dialog('close');
      },
      [RS.msg("legacyjs.workspace.form.submitButton")]: function () {
        var cfg = {
          fileInputId: "#newIconImage",
          postParamName: "filex",
          postURL: "/workspace/editor/form/ajax/saveImage/" + recordId,
          "onloadSuccess": function (json) {
            $("#changeFormIconDialog").dialog('close');
            $('#iconImgSrc').attr('src', createURL('/image/getIconImage/' + json.data));
            RS.confirm(RS.msg("legacyjs.workspace.form.iconChanged"), "success", 3000);
          }
        };
        RS.submitIconUpload(cfg);
      }
    }
  });
}

$(document).ready(function () {

  initChangeFormIconDialog();

  $('#changeFormIconButton').click(function () {
    $('#changeFormIconDialog').dialog('open');
  });

  $('body').on('click', 'a.templateSharingForm_help', function () {
    $(this).next('p').show();
  });

  $('body').on('click', 'a.templateSharingForm_help_hide', function () {
    $(this).closest('p').hide();
  });

  $('#publishShareDlg').dialog({
    modal: true,
    autoOpen: false,
    width: 350,
    title: RS.msg("legacyjs.workspace.form.publishShareDialogTitle"),
    // closing the dialog any way but OK cancels publishing
    close: function () {
      if (!publishRequestRunning) {
        finishPublish(false);
      }
    },
    buttons: {
      [RS.msg("legacyjs.workspace.form.cancelButton")]: function () {
        $(this).dialog('close');
      },
      [RS.msg("legacyjs.workspace.form.okButton")]: function () {
        publishRequestRunning = true;
        $(this).dialog('close');
        var $form = $('#rsFormSharingForm');
        var data = $form.serialize() + '&' + $.param({ fieldsRevision: publishFieldsRevision });
        $.ajax({
          url: $form.attr('action'),
          type: $form.attr('method'),
          dataType: 'json',
          data: data,
          success: function (response) {
            $('#publishingStatus').html(response.data);
            $('#publish').hide();
            $('#unpublish').show();
            stylePublishStatus(response.data);
            if (window.formFieldEditor) {
              window.formFieldEditor.markPublished();
            }
            finishPublish(true);
          },
          error: function (xhr, err) {
            finishPublish(false);
            if (reportFieldsConflict(xhr)) {
              return;
            }
            alert(RS.msg("legacyjs.workspace.form.genericError"));
          }
        });
      }
    },
  });

  $(document).on("change", "#newIconImage", function (e) {
    e.preventDefault();
    var files = e.target.files; // FileList object      
    // This code generates a thumb-nail in the dialog.
    // Loop through the FileList and render image files as thumb-nails.
    for (var i = 0, f; f = files[i]; i++) {
      // Only process image files.
      if (!f.type.match('image.*')) {
        continue;
      }

      var reader = new FileReader();
      // Closure to capture the file information.
      reader.onload = (function (theFile) {
        return function (e) {
          // $('#msgAreaImage').hide();
          // Render thumbnail.
          var span = document.createElement('span');
          span.innerHTML = ['<img class="thumb" height="32" width="32" src="', e.target.result, '" title="', RS.escapeHtml(theFile.name), '"/>'].join('');
          document.getElementById('imagePreview').insertBefore(span, null);
        };
      })(f);
      // Read in the image file as a data URL.
      reader.readAsDataURL(f);
    }

  });

  if (editable != 'EDIT_MODE') {
    $('#save').hide();
    $('#unpublish').hide();
  } else {
    $('#tmp_tag').prop('disabled', false);

    $('#save').bootstrapButton().click(function () {
      saveForm();
    });

    $('#update').click(function () {
      updateForm();
    });

    $('#abandon').click(function () {
      abandonUpdateForm();
    });

    setUpPublishButtons();

    // The form field editor (formFieldEditor bundle) reports its field count, so Publish is offered
    // once the form has a field, saved or not: publishing saves the fields first.
    window.addEventListener('formFieldEditor:change', function (e) {
      if ($('#unpublish').is(':visible')) {
        return;
      }
      $('#publish').toggle(e.detail.fieldCount > 0);
    });

    $(window).on('beforeunload', function (e) {
      var fieldsDirty = window.formFieldEditor && window.formFieldEditor.isDirty();
      if (!leavingFormEditor && (formSaveIncomplete || fieldsDirty)) {
        var message = RS.msg("legacyjs.workspace.documentEdit.exitWithoutSavingConfirm");
        e.preventDefault();
        e.originalEvent.returnValue = message;
        return message;
      }
    });

    // release the edit lock whenever the page is left, however it is left
    $(window).on('pagehide', function () {
      unlockform();
    });

    // A page restored from the back-forward cache released its lock when it was left, so load it
    // again: that takes the lock, or shows that someone else is editing.
    window.addEventListener('pageshow', function (e) {
      if (e.persisted) {
        window.location.reload();
      }
    });
  }
});

/*
 * Releases the edit lock this page acquired, by its token: a page left earlier (another tab, or this
 * page before a reload) holds another token, so it can never release this page's lock.
 */
function unlockform() {
  if (!editLockToken) {
    // this page took no lock (a new form, or another user is editing)
    return;
  }
  var url = createURL('/workspace/editor/form/unlockform');
  var data = new URLSearchParams({ id: recordId, lockToken: editLockToken });
  if (navigator.sendBeacon && navigator.sendBeacon(url, data)) {
    return;
  }
  fetch(url, { method: 'POST', body: data, keepalive: true });
}

/*
 * Saves the form field editor's changes; with none, the editor checks that its fields are still
 * the server's, so a page left open cannot update or publish fields its author never saw.
 * Resolves with the revision of the field list the server then holds, which Update and Publish
 * send so that the server refuses them if the fields are saved elsewhere meanwhile; null when the
 * save or check failed, in which case the editor stays open and shows why. If the editor is not
 * there, or its fields did not load, nothing can be checked, so null too, and an alert says so.
 */
function saveFieldEditor() {
  var fieldEditor = window.formFieldEditor;
  if (!fieldEditor) {
    apprise(RS.msg("legacyjs.workspace.form.fieldEditorUnavailable"));
    return Promise.resolve(null);
  }
  return fieldEditor.save().then(function (revision) {
    return revision;
  }, function (error) {
    if (error && error.name === 'FormFieldEditorUnavailableError') {
      apprise(RS.msg("legacyjs.workspace.form.fieldEditorUnavailable"));
    }
    return null;
  });
}

/* A refusal because the fields were saved elsewhere since this page saved or checked them. */
function reportFieldsConflict(jqxhr) {
  if (jqxhr.status !== 409 || !window.formFieldEditor) {
    return false;
  }
  window.formFieldEditor.reportConflict();
  return true;
}

/**
 * Handles Ajax post of form publishing, and toggles display of publish / unpublish buttons.
 */
function setUpPublishButtons() {
  stylePublishStatus($('#publishingStatus').html());

  $('.publishAction').click(function (e) {
    e.preventDefault();
    var $button = $(this);
    // by id: the label is translated
    var publishing = $button.attr('id') === 'publish';
    var data = {
      publish: publishing,
      templateId: recordId
    };
    if (publishing) {
      if (!startToolbarAction()) {
        return;
      }
      // Read-only from the field save until publishing ends: an edit made meanwhile would miss the
      // saved fields and then be locked in by the published editor.
      if (window.formFieldEditor) {
        window.formFieldEditor.setReadOnly(true);
      }
      RS.blockPage(RS.msg("legacyjs.workspace.form.savingFormBlock"));
      saveFieldEditor().then(function (revision) {
        RS.unblockPage();
        if (revision === null) {
          finishPublish(false);
          return;
        }
        publishFieldsRevision = revision;
        //get the access control dialog; closing it ends publishing
        var jqxhr = $.get(createURL("/workspace/editor/form/ajax/publishAndShare?templateId=" + recordId), function (data) {
          $('#publishShareDlgContent').html(data);
          $('#publishShareDlg').dialog('open');
        });
        jqxhr.fail(function () {
          finishPublish(false);
          alert(RS.msg("legacyjs.workspace.form.genericError"));
        });
      });
    } else {
      // unpublishing
      var jqxhr = $.post(createURL("/workspace/editor/form/ajax/publish"), data, function (response) {
        $('#publishingStatus').html(response.data);
        $('#unpublish').hide();
        $('#publish').show();
        stylePublishStatus(response.data);
      });
      jqxhr.fail(function () {
        RS.ajaxFailed(RS.msg("legacyjs.workspace.form.unpublishingFormAction"), false, jqxhr);
      });
    }
  });
}

function stylePublishStatus(statusString) {
  if (statusString == 'PUBLISHED') {
    $('#publishingStatus').css('color', 'green');
  } else if (statusString == 'UNPUBLISHED') {
    $('#publishingStatus').css('color', 'red');
  }
}

function getValidationErrorString(errorList) {
  var rc = "";
  for (var i = 0; i < errorList.errorMessages.length; i++) {
    rc += errorList.errorMessages[i];
    if (i != errorList.errorMessages.length - 1) {
      rc += "; ";
    }
  }
  return rc;
}

/*
 * Saves the fields, then the form, and goes to the list of forms
 */
function saveForm() {
  if (!startToolbarAction()) {
    return;
  }
  RS.blockPage(RS.msg("legacyjs.workspace.form.savingFormBlock"));
  saveFieldEditor().then(function (revision) {
    if (revision === null) {
      RS.unblockPage();
      endToolbarAction();
      return;
    }
    formSaveIncomplete = true;
    saveFormTag().always(function () {
      var jqxhr = $.post(createURL("/workspace/editor/form/ajax/saveForm"), {
        templateId: recordId,
        lockToken: editLockToken
      }, function (success) {
        if (success.data !== null) {
          formSaveIncomplete = false;
          // still blocked until the page goes: nothing done now would be saved or warned about
          leavingFormEditor = true;
          window.location.assign(createURL(LISTFORMS_BY_MODFICATIONDATE_DESC));
          return;
        }
        if (success.errorMsg !== null) {
          apprise(RS.msg("legacyjs.workspace.form.fieldErrors", getValidationErrorString(success.errorMsg)));
        }
        RS.unblockPage();
        endToolbarAction();
      }, "json");

      jqxhr.fail(function () {
        RS.unblockPage();
        endToolbarAction();
        RS.ajaxFailed(RS.msg("legacyjs.workspace.form.savingFormAction"), true, jqxhr);
      });
    });
  });
}

/*
 * Saves the fields if they changed, then makes the draft the new version of the form
 */
function updateForm() {
  if (!startToolbarAction()) {
    return;
  }
  RS.blockPage(RS.msg("legacyjs.workspace.form.updatingFormBlock"));
  saveFieldEditor().then(function (revision) {
    if (revision === null) {
      RS.unblockPage();
      endToolbarAction();
      return;
    }
    formSaveIncomplete = true;
    var jqxhr = $.post(createURL("/workspace/editor/form/ajax/updateForm"), {
      templateId: recordId,
      lockToken: editLockToken,
      fieldsRevision: revision
    }, function (data) {
      if (data.data !== null) {
        formSaveIncomplete = false;
        // still blocked until the page goes: nothing done now would be saved or warned about
        leavingFormEditor = true;
        RS.blockPage(RS.msg("legacyjs.workspace.form.formUpdatedMessage"));
        setTimeout(function () {
          window.location = createURL(LISTFORMS_BY_MODFICATIONDATE_DESC);
        }, 1000);
        return;
      }
      RS.unblockPage();
      if (data.errorMsg !== null) {
        apprise(RS.msg("legacyjs.workspace.form.fieldErrors", getValidationErrorString(data.errorMsg)));
      }
      endToolbarAction();
    }, "json");

    jqxhr.fail(function () {
      RS.unblockPage();
      endToolbarAction();
      if (!reportFieldsConflict(jqxhr)) {
        RS.ajaxFailed(RS.msg("legacyjs.workspace.form.updatingFormAction"), true, jqxhr);
      }
    });
  });
}

/*
 * Asks, then discards the draft and every change made since the form was last published
 */
function abandonUpdateForm() {
  // Without the editor's bundle there is no way to ask, and the draft is never discarded unasked.
  if (!window.formFieldEditor || !startToolbarAction()) {
    return;
  }
  window.formFieldEditor.confirmAbandon().then(function (abandon) {
    if (!abandon) {
      endToolbarAction();
      return;
    }
    RS.blockPage(RS.msg("legacyjs.workspace.form.abandoningFormUpdatesBlock"));
    var jqxhr = $.post(createURL("/workspace/editor/form/ajax/abandonUpdateForm"), {
      templateId: recordId
    }, function (data) {
      if (data.data !== null) {
        // still blocked until the page goes: nothing done now would be saved or warned about
        leavingFormEditor = true;
        window.location = createURL(LISTFORMS_BY_MODFICATIONDATE_DESC);
        return;
      }
      RS.unblockPage();
      if (data.errorMsg !== null) {
        apprise(RS.msg("legacyjs.workspace.form.fieldErrors", getValidationErrorString(data.errorMsg)));
      }
      endToolbarAction();
    }, "json");

    jqxhr.fail(function () {
      RS.unblockPage();
      endToolbarAction();
      RS.ajaxFailed(RS.msg("legacyjs.workspace.form.revertingFormAction"), true, jqxhr);
    });
  });
}

//using function expression
var saveFormTag = function saveTmpTag() {
  var tagTxt = $('#tmp_tag').val();
  var jqxhr = $.post(createURL("/workspace/editor/form/ajax/savetag"), { recordId: recordId, tagtext: tagTxt }, function (data) {
    if (!data.data) {
      apprise(getValidationErrorString(data.error));
    }
  });
  jqxhr.fail(function () {
    RS.ajaxFailed(RS.msg("legacyjs.workspace.form.savingFormTagsAction"), false, jqxhr);
  });
  return jqxhr;
};

