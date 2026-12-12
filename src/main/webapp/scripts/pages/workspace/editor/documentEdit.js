/* Script file with methods used when editing a document. */

var fieldsSynchronized = false;
var wasAutosaved = false;
var autoSaveIntervalId;
var autoSaveLastErrorStatus = -1;
var autoSaveFailureCount = 0;
var autoSaveSkipCount = 0;
var autosaveRequestTimeout = 30000; // will increase on failed autosaves
var editSessionExpired = false;
var editsCancelled = false; // set once Cancel has discarded the edits, so a waiting Save must not save them
var chemistryAvailable = false;

var unchangedContentCounter = 0;
var isWorkspacePage = true;

function registerDblClickHandlersOnDocumentFields() {
  /* Handles double click around the text field area and others fields by switching them to edit mode.
   * Dblclick is ignored on some specific elements, and the ones marked with 'ignoreDblClick' class */
  $(document).on("dblclick", ".field-value-inner > div", function (e) {
    var $target = $(e.target);
    var targetClass = $target.attr("class");
    var $clickHandlerDiv = $(this);
    _removeSelections();

    if ($target.hasClass("ignoreDblClick")) {
      // ignore
    } else if (e.target == "[object HTMLImageElement]") {
      if (
        targetClass == "commentIcon" ||
        targetClass == "videoDropped" ||
        targetClass == "AudioDropped"
      ) {
        // do nothing
      } else {
        _editTextFieldAfterDblClickEvent(e, $clickHandlerDiv);
      }
    } else if (
      e.target == "[object HTMLObjectElement]" ||
      targetClass == "linkedRecord"
    ) {
      // do nothing
    } else if ($clickHandlerDiv.hasClass("textFieldViewModeDiv")) {
      _editTextFieldAfterDblClickEvent(e, $clickHandlerDiv);
    } else {
      console.log("dblclick on unrecognized element, ignoring", this);
    }
  });

  // handler for string, date and number fields
  $(document).on("dblclick", ".field-value-inner .plainTextField", function () {
    _removeSelections();
    var id = $(this).closest("tr.field").attr("id").split("_")[1];
    editInputField(id);
  });

  // handler for checkbox / radio buttons
  $(document).on("dblclick", ".field-value-inner .checkboxText", function () {
    _removeSelections();
    var type = $(this).closest("tr.field").attr("name");
    var id = $(this).closest("tr.field").attr("id").split("_")[1];
    if (type == "choice") {
      editFieldByClassChoice(id);
    } else {
      editFieldByClassRadio(id);
    }
  });
}

/* opens the editor and scrolls it to dbl-clicked fragment */
function _editTextFieldAfterDblClickEvent(e, $clickHandlerDiv) {
  var textFieldId = $clickHandlerDiv
    .closest("tr.field")
    .attr("id")
    .split("_")[1];
  var scrollToCallback = RS.tinymceScrollHandler.getScrollToCallback(
    $(e.target),
    textFieldId
  );
  var fieldInitPromise = editTextField(textFieldId);
  fieldInitPromise.done(scrollToCallback);
}

/* gets called when field is opened for edit  */
function _removeSelections() {
  if (document.selection && document.selection.empty) {
    document.selection.empty();
  } else if (window.getSelection) {
    window.getSelection().removeAllRanges();
  }
}

const SESSION_PROBLEM_TYPES = [
  "https://researchspace.com/problems/session-ended",
  "https://researchspace.com/problems/editor-account-changed",
  "https://researchspace.com/problems/edit-lock-missing",
];

// Requests whose failures go through handleEditorSessionExpiry. They list RFC 9457 problem
// details in Accept, so the server reports an ended session or changed account as a problem
// instead of its plain-text error.
const SESSION_AWARE_EDITOR_REQUEST =
  /\/workspace\/editor\/structuredDocument\/ajax\/(requestEdit|getUpdatedFields|autosaveField|cancelAutosavedEdits|saveStructuredDocument|saveCopyStructuredDocument|saveNewStructuredDocument|rename|unlockrecord)(\?|$)/;

$.ajaxPrefilter(function (options) {
  if (SESSION_AWARE_EDITOR_REQUEST.test(options.url)) {
    options.accepts = Object.fromEntries(
      Object.entries(options.accepts).map(([dataType, accept]) => [
        dataType,
        accept + ", application/problem+json;q=0.5",
      ])
    );
  }
});

function isSessionProblem(jqxhr) {
  if (!/^application\/problem\+json\b/.test(jqxhr.getResponseHeader("Content-Type") ?? "")) {
    return false;
  }
  try {
    return SESSION_PROBLEM_TYPES.includes(JSON.parse(jqxhr.responseText).type);
  } catch {
    return false;
  }
}

function handleEditorSessionExpiry(jqxhr, retrying = false) {
  if (!isSessionProblem(jqxhr)) {
    return false;
  }

  enterEditorSessionEnded(!editSessionExpired || retrying);
  return true;
}

function enterEditorSessionEnded(showPrompt) {
  editSessionExpired = true;
  hasEditLock = false;
  if (showPrompt && !document.getElementById("editor-session-title")) {
    const title = RS.msg("legacyjs.workspace.documentEdit.sessionExpiredTitle");
    const previousFocus = $(document.activeElement).is(":focusable")
      ? document.activeElement
      : document.getElementById(getTextFieldId(lastTextEdited) + "_ifr");
    const dialog = RS.apprise(
      RS.msg("legacyjs.workspace.documentEdit.sessionExpired"),
      false,
      undefined,
      function () {
        window.open(createURL("/login"), "_blank", "noopener");
        return true;
      },
      {
        title: title,
        textOk: RS.msg("legacyjs.workspace.documentEdit.signIn"),
        close: function () {
          queueMicrotask(() => this.remove());
        },
      }
    );
    dialog.find(".modal-title").attr("id", "editor-session-title");
    dialog.one("shown.bs.modal", function () {
      // Let the shared modal handler finish setting focus before focusing Sign in.
      queueMicrotask(() => dialog.find("#bsm-btn-confirm").focus());
    });
    dialog.attr({
      role: "alertdialog",
      "aria-labelledby": "editor-session-title",
      "aria-modal": "true",
      tabindex: "-1",
    }).modal("show", previousFocus);
  }
}

window.addEventListener("rspace:session-ended", function (event) {
  if (editable === "EDIT_MODE" || editSessionExpired) {
    event.preventDefault();
    enterEditorSessionEnded(true);
  }
});

/* returns a promise of edit lock */
function requestEditStatus(editable, recordId, recoveringSession = false) {
  var deferred = $.Deferred();
  var promise = deferred.promise();

  if (editable == "EDIT_MODE" && !recoveringSession) {
    hasEditLock = !editSessionExpired;
    deferred.resolve();
  } else if (
    recoveringSession || editable == "VIEW_MODE" || editable == "CANNOT_EDIT_OTHER_EDITING"
  ) {
    RS.blockPage(RS.msg("legacyjs.workspace.documentEdit.requestingEditLock"));
    var jqxhr = $.ajax({
      url: createURL("/workspace/editor/structuredDocument/ajax/requestEdit"),
      method: "POST",
      data: { recordId: recordId, expectedUsername: currentUser },
      dataType: "json",
      success: function (data) {
        RS.unblockPage();
        if (data && !recoveringSession) {
          window.editable = data;
          displayStatus(window.editable);
        }
        if (data == "EDIT_MODE") {
          hasEditLock = true;
          editSessionExpired = false;
          deferred.resolve();
        } else {
          var cantEditMsg;
          if (data == "CANNOT_EDIT_OTHER_EDITING") {
            cantEditMsg = RS.msg(
              "legacyjs.workspace.documentEdit.cannotEditOtherEditing",
              editor ? editor : RS.msg("legacyjs.workspace.documentEdit.someoneElse")
            );
          } else {
            cantEditMsg = RS.msg("legacyjs.workspace.documentEdit.cannotEdit");
          }
          apprise(cantEditMsg);
          deferred.reject();
        }
      },
    });
    jqxhr.fail(function () {
      RS.unblockPage();
      deferred.reject();
      if (handleEditorSessionExpiry(jqxhr, true)) return;
      RS.ajaxFailed(RS.msg("legacyjs.workspace.documentEdit.requestEditLockAction"), false, jqxhr);
    });
  }
  return promise;
}

/* Sets a simple field (date, number, string) to be editable */
function editInputField(fieldId) {
  var editStatusPromise = requestEditStatus(editable, recordId);
  editStatusPromise.done(function () {
    updateFieldsContentFromServer().done(function () {
      disableLastFields();

      $("#" + fieldId).attr("disabled", false);
      $(".inputField." + fieldId).show();
      $(".plainTextField." + fieldId).hide();
      updateMenuUponEditStart(fieldId);

      lastInputEdited = fieldId;
      $.scrollTo("#field_" + fieldId, 500);
    });
  });
}

function editFieldByClassRadio(fieldId) {
  var editStatusPromise = requestEditStatus(editable, recordId);
  editStatusPromise.done(function () {
    updateFieldsContentFromServer().done(function () {
      disableLastFields();

      $(".radioLi." + fieldId).show();
      $(".select2:has(#select2-"+fieldId+"-container)").show();
      $("#radioText_" + fieldId).hide();

      lastRadioEdited = fieldId;
      updateMenuUponEditStart(fieldId);
      $.scrollTo("#field_" + fieldId, 500);
    });
  });
}

function editFieldByClassChoice(fieldId) {
  var editStatusPromise = requestEditStatus(editable, recordId);
  editStatusPromise.done(function () {
    updateFieldsContentFromServer().done(function () {
      disableLastFields();

      $(".choiceLi." + fieldId).show();
      $("#choiceText_" + fieldId).hide();

      lastCheckboxEdited = fieldId;
      updateMenuUponEditStart(fieldId);
      $.scrollTo("#field_" + fieldId, 500);
    });
  });
}

function editTextField(fieldId) {
  var editorInitialised = $.Deferred();
  var textFieldId = getTextFieldId(fieldId);

  // don't reload tinyMCE if field is already opened (RSPAC-965)
  if (tinyMCE.activeEditor && tinyMCE.activeEditor.id === textFieldId) {
    console.log("editor already opened for field " + textFieldId);
    runAfterTinymceActiveEditorInitialized(function () {
      editorInitialised.resolve();
    });
    return editorInitialised.promise();
  }

  var editStatusPromise = requestEditStatus(editable, recordId);
  editStatusPromise.done(function () {
    updateFieldsContentFromServer().done(function () {
      disableLastFields();
      $("#div_" + textFieldId)
        .html("")
        .hide();
      $("#" + textFieldId).show();
      toggleMobilePhotoField(true, textFieldId);

      updateMenuUponEditStart(fieldId);
      initTinyMCE(textFieldId).done(function () {
        editorInitialised.resolve();
        updateActiveEditorContentWithRetrievedMediaFileInfos();
        _scrollBrowserWindowToField(fieldId);
      });
      lastTextEdited = fieldId;
    });
  });
  return editorInitialised.promise();
}

function _scrollBrowserWindowToField(fieldId) {
  // if window is scrolled below the field starting point, scroll back to the beginning of the field
  var fieldTopRelativeToViewport = $("#field_" + fieldId)
    .get(0)
    .getBoundingClientRect().top;
  if (fieldTopRelativeToViewport < 0) {
    $(window).scrollTop($("#field_" + fieldId).offset().top);
  }

  // otherwise, if field starts in the bottom part of the window, scroll it up to the middle
  var windowHeight = $(window).height();
  var fieldTopDistanceFromWindowBottom =
    $(window).height() - fieldTopRelativeToViewport;
  if (fieldTopDistanceFromWindowBottom < windowHeight * 0.5) {
    $(window).scrollTop(
      $("#field_" + fieldId).offset().top - windowHeight * 0.5
    );
  }
}

function updateMenuUponEditStart(fieldId) {
  $("." + fieldId).attr("disabled", false);
  $("#saveandclose_" + fieldId).show();
  $("#view_" + fieldId).show();
  $("#saveandnew_" + fieldId).show();

  $("#edit_" + fieldId).hide();
  $("#stopEdit_" + fieldId).show();
  $("#signDocument, #delete, .templateActionDiv").hide();

  RS.checkToolbarDividers(".toolbar-divider");
}

function _updateMenuUponEditStop() {
  $(".editMode").hide();
  $("#signDocument, #delete, .templateActionDiv").show();
  RS.checkToolbarDividers(".toolbar-divider");
}

/*
 * Gets updated fields, in case record has been modified on the server,
 * perhaps by another user or the same user in a different window.
 *
 * returns a promise
 */
function updateFieldsContentFromServer(forceUpdate) {
  // if edit lock is kept and we just switch the fields, then skip the synchronization
  if (editSessionExpired || _wasAnyFieldChanged() || (fieldsSynchronized && !forceUpdate)) {
    return $.Deferred().resolve().promise();
  }

  console.log("getting updated fields from the server");
  var modificationDate = $("#lastModificationRecord").val();
  var data = {
    recordId: recordId,
    modificationDate: modificationDate,
  };

  RS.blockPage(RS.msg("legacyjs.workspace.documentEdit.retrievingFieldContent"));
  var jqxhr = $.get(
    createURL("/workspace/editor/structuredDocument/ajax/getUpdatedFields"),
    data
  );
  jqxhr.done(function (data) {
    if (!data || editSessionExpired || _wasAnyFieldChanged()) {
      return;
    }
    _updateFields(data.data);
    renderToolbar({ canSign: data.data.every(f => f.mandatoryStateSatisfied) && data.data.length > 0 });

    /* if user have the lock the content won't be edited by others (RSPAC-418) */
    if (hasEditLock) {
      fieldsSynchronized = true;
    }
  });
  jqxhr.fail(function () {
    if (editable === "EDIT_MODE") {
      handleEditorSessionExpiry(jqxhr);
    }
  });
  jqxhr.always(function () {
    RS.unblockPage();
  });
  return jqxhr;
}

/*
 * Replaces all field data with newly loaded data from the server.
 * This is called when beginning to edit a document, or after save.
 * @param fields A List of Fields in JSON format
 */
function _updateFields(fields) {
  // disable active field, but define the callback to re-activate it later
  var activeFieldId = -1;
  var reactivateField = null;
  if (hasEditLock) {
    if (lastTextEdited != -1) {
      activeFieldId = lastTextEdited;
      reactivateField = function () {
        editTextField(activeFieldId).done(function () {
          if (tinyMCE.activeEditor) {
            tinyMCE.activeEditor.focus();
          }
        });
      };
      disableLastTextField();
    } else if (lastCheckboxEdited != -1) {
      activeFieldId = lastCheckboxEdited;
      reactivateField = function () {
        editFieldByClassChoice(activeFieldId);
      };
      disableLastCheckboxField();
    } else if (lastRadioEdited != -1) {
      activeFieldId = lastRadioEdited;
      reactivateField = function () {
        editFieldByClassRadio(activeFieldId);
      };
      disableLastRadioField();
    } else if (lastInputEdited != -1) {
      activeFieldId = lastInputEdited;
      reactivateField = function () {
        editInputField(activeFieldId);
      };
      disableLastInputField();
    }
  }

  // update the fields, and last modification date
  var lastModificationDate = $("#lastModificationRecord").val();
  $.each(fields, function (i, field) {
    if (field.type == "TEXT") {
      get$textField(field.id).val(field.fieldData);
      updateRichTextViewModeContent(getTextFieldId(field.id), field.fieldData);
      return;
    }

    if (field.type == "CHOICE") {
      syncChoiceInputType(field.id, field.shownAsCheckboxes);
      $("[name=fieldSelectedChoicesFinal_" + field.id + "]").prop(
        "checked",
        false
      );
      $.each(field.choiceOptionSelectedAsList, function (j, val) {
        $("[name=fieldSelectedChoicesFinal_" + field.id + "]").each(
          function () {
            if ($(this).val() == val) {
              $(this).prop("checked", true);
            }
          }
        );
      });
      $("#choiceText_" + field.id).text(field.choiceOptionSelectedAsString);
      return;
    }

    if (field.type == "RADIO") {
      $("." + field.id).prop("checked", false);
      $("[name=fieldDefaultRadioFinal_" + field.id + "]").each(function () {
        if ($(this).val() == field.fieldData) {
          $(this).prop("checked", true);
        }
      });
      $("#radioText_" + field.id).text(field.fieldData);
      return;
    }

    //string, number, date, time
    $("#" + field.id).val(field.fieldData);
    setInputFieldViewModeValue(field.id, field.fieldData);

    if (field.modificationDate > lastModificationDate) {
      lastModificationDate = field.modificationDate;
    }
  });

  $("#lastModificationRecord").val(lastModificationDate);

  // re-enable previously active field
  if (typeof reactivateField === "function") {
    reactivateField();
  }
}

/*
 * This is called after an 'import file' or drag & drop.
 * Returns a promise for a chemistry file, which settles once its element is inserted or has failed.
 */
function insertContentAfterFileUpload(activeEditorId, result) {
  var template = "";
  var json = {};
  if (result.type == "Video" || result.type == "Audio") {
    var videoHTML = "";
    if (isPlayableOnJWPlayer(result.extension)) {
      videoHTML = setUpJWMediaPlayer(result.id, result.name, result.extension);
    }
    json.videoHTML = videoHTML;
    json.id = result.id;
    json.filename = result.name;
    json.extension = result.extension;
    json.imgClass = result.type == "Video" ? "videoDropped" : "audioDropped";
    json.iconSrc = RS.getIconPathForExtension(result.extension);
    json.compositeId = activeEditorId + "-" + result.id;

    template = "avTableForTinymceTemplate";
  } else if (result.type == "Image") {
    json.milliseconds = result.modificationDate;
    json.itemId = result.id;
    json.fieldId = activeEditorId;
    json.name = result.name;
    json.width = result.widthResized;
    json.height = result.heightResized;
    json.rotation = result.rotation;

    template = "insertedImageTemplate";
  } else if (result.type == "Document" || result.type == "Miscellaneous"
      || (result.type == "Chemistry" && !chemistryAvailable)) {
    json.id = result.id;
    json.name = result.name;
    json.iconPath = RS.getIconPathForExtension(result.extension);

    template =
      result.type == "Document"
        ? "insertedDocumentTemplate"
        : "insertedMiscdocTemplate";
  } else if (result.type == "Chemistry") {
    return insertChemElement(result.id, activeEditorId, result.name);
  }

  if (template) {
    RS.insertTemplateIntoTinyMCE(template, json);
  }
}

var saveInProgress = false; // set to 'true' at the start of save
var autosaveInProgressPromise; // the promise of currently running autosave
var runAnotherAutosave = false; // should another autosave be triggered after currently running one

function isAutosaveInProgress() {
  return (
    autosaveInProgressPromise !== undefined &&
    autosaveInProgressPromise.state() === "pending"
  );
}

// checks if autosave event should progress, be delayed or skipped.
function autosave(isPartOfSave) {
  if (editable !== "EDIT_MODE") {
    //console.log('not in EDIT_MODE, so skipping the autosave');
    return; // must be periodic autosave, it's fine to return nothing
  }
  if (editSessionExpired && !isPartOfSave) {
    return;
  }
  if (saveInProgress && !isPartOfSave) {
    console.log(
      "save in progress, so skipping autosave request that doesn't come from save"
    );
    return;
  }
  if (isAutosaveInProgress()) {
    if (isPartOfSave) {
      // starting the save, but there is autosave running. lets attach our to run immediately after
      //console.log('binding part-of-save autosave to currently running promise');
      var deferred = $.Deferred();
      autosaveInProgressPromise
        .done(function () {
          //console.log('previous autosaved finished, running one being part of save');
          autosave(true)
            .done(function () {
              //console.log('scheduled part-of-save autosave completes');
              deferred.resolve();
            })
            .fail(function () {
              deferred.reject();
            });
        })
        .fail(function () {
          deferred.reject();
        });
      // also let's cancel queued autosave (if any), because the one being part of save will be enough
      runAnotherAutosave = false;
      return deferred.promise();
    } else {
      // one autosave is in progress, but we have periodic request for another. note it down by setting the flag
      //console.log('got request for another autosave, setting runAnotherAutosave to true');
      runAnotherAutosave = true;
      return;
    }
  }

  // no running save or autosave, so starting a new one
  if (isPartOfSave) {
    _resetAutosaveErrorHandling(true);
  } else if (_shouldAutoSaveBeSkipped()) {
    return;
  }

  return _autosaveFields();
}

function _shouldAutoSaveBeSkipped() {
  /* start skipping autosave attempts if ajax call continuously fails (RSPAC-1687) */
  if (autoSaveFailureCount > 3) {
    autoSaveSkipCount++;
    // start with 1 in 2 rate, then for every 10 failures reduce the rate, down to 1 in 6
    var allowRequestRate = Math.min(
      2 + Math.floor(autoSaveFailureCount / 10),
      6
    );
    var currentAttemptForRate = autoSaveSkipCount % allowRequestRate;
    if (currentAttemptForRate != 0) {
      console.log(
        "skipping autosave attempt due to continuous failures " +
          "(currently allowing 1 in " +
          allowRequestRate +
          ")"
      );
      return true;
    }
  }
  return false;
}

//returns a promise of autosaving all modified fields
function _autosaveFields() {
  var fieldPromises = [];
  $.each($(".field"), function (i, val) {
    var $field = $(val);
    var currentId, $fieldName;

    var wasFieldChanged = _getWasChangedFlagFromField($field);
    if (!wasFieldChanged) {
      return;
    }

    var attr = $field.attr("name");
    if (attr === "text") {
      var textFieldId = $field.find("textarea[name='fieldRtfData']").attr("id");
      currentId = getFieldIdFromTextFieldId(textFieldId);

      fieldPromises.push(_autosaveText($field));
    } else {
      currentId = $field.attr("id").split("_")[1];

      if (attr === "number") {
        fieldPromises.push(_autosaveNumber($field));
      } else if (attr === "string") {
        fieldPromises.push(_autosaveString($field));
      } else if (attr === "radio") {
        fieldPromises.push(_autosaveRadio($field));
      } else if (attr === "picklist") {
        fieldPromises.push(_autosavePickList($field));
      } else if (attr === "choice") {
        fieldPromises.push(_autosaveChoice($field));
      } else if (attr === "date") {
        fieldPromises.push(_autosaveDate($field));
      } else if (attr === "time") {
        fieldPromises.push(_autosaveTime($field));
      }
    }

    $fieldName = $("#field-name-" + currentId);
    showFieldNotification($fieldName, RS.msg("legacyjs.workspace.documentEdit.autosaving"));
    wasAutosaved = true;
  }); // end of .field loop

  // Wait for every field before allowing a retry, even if one request fails first.
  let failed = false;
  const completed = fieldPromises.map(function (request) {
    const completion = $.Deferred();
    request.fail(function () {
      failed = true;
    }).always(function () {
      completion.resolve();
    });
    return completion;
  });
  autosaveInProgressPromise = $.when(...completed).then(function () {
    if (failed) {
      return $.Deferred().reject().promise();
    }
  });
  autosaveInProgressPromise.always(function () {
    if (runAnotherAutosave) {
      runAnotherAutosave = false;
      if (!failed) autosave();
    }
  });
  return autosaveInProgressPromise;
}

function _autosaveText($field) {
  const textArea = $field.find("textarea[name='fieldRtfData']");
  const textFieldId = textArea.attr("id");
  const editor = tinyMCE.get(textFieldId);
  const cachedEdit = dirtyFieldsMgr.getEdit(textFieldId);
  const hasActiveEdit = editor?.isDirty();
  const html = hasActiveEdit ? editor.getContent() : (cachedEdit?.html ?? textArea.val());
  let editedSinceRequest = false;
  const editEvents = "input change undo redo SetContent";
  const markEdited = () => { editedSinceRequest = true; };
  editor?.on(editEvents, markEdited);

  const request = _postAutosave(html, $field, function () {
    dirtyFieldsMgr.remove(textFieldId, cachedEdit);
    if (editor && tinyMCE.get(textFieldId) === editor && !editedSinceRequest &&
        editor.getContent() === html) {
      editor.setDirty(false);
    }
  });
  request.always(function () {
    editor?.off(editEvents, markEdited);
  });
  return request;
}

function _autosaveNumber($field) {
  var dataV = $field.find("input[name='fieldData']").val();
  return _postAutosave(dataV, $field);
}

function _autosaveString($field) {
  var dataV = $field.find("input[name='fieldData']").val();
  return _postAutosave(dataV, $field);
}

function _autosaveRadio($field) {
  var fieldId = $field.find("input[name='fieldId']").val();
  const radioSelected = $field.find("input[name=fieldDefaultRadioFinal_" + fieldId + "]:checked").val();
  return _postAutosave(radioSelected, $field);
}

function _autosavePickList($field) {
  var fieldId = $field.find("input[name='fieldId']").val();
  const pickListSelected = $field
      .find("option[class='radioLi " + fieldId + "' ]:selected")
      .val();
  return _postAutosave(pickListSelected, $field);
}

function _autosaveChoice($field) {
  var fieldId = $field.find("input[name='fieldId']").val();
  var selectedValues = $field.find(
    "input[name='fieldSelectedChoicesFinal_" + fieldId + "']:checked"
  );
  selectedValues =
    selectedValues === undefined
      ? ""
      : RS._serializeWithNoEscapes(selectedValues);
  return _postAutosave(selectedValues, $field);
}

function _autosaveDate($field) {
  var fieldId = $field.find("input[name='fieldId']").val();
  var dateData = $field.find("input[name='dateField_" + fieldId + "']").val();
  return _postAutosave(dateData, $field);
}

function _autosaveTime($field) {
  var fieldId = $field.find("input[name='fieldId']").val();
  var timeData = $field.find("input[name='timeField_" + fieldId + "']").val();
  return _postAutosave(timeData, $field);
}

function _postAutosave(dataValue, $field, clearTextEdit) {
  const generation = $field.data("editGeneration");
  var fieldId = $field.find("input[name='fieldId']").val();
  var data = {
    dataValue: dataValue,
    fieldId: fieldId,
    expectedUsername: currentUser,
  };
  var jqxhr = $.ajax({
    type: "POST",
    url: "/workspace/editor/structuredDocument/ajax/autosaveField",
    data: data,
    dataType: "json",
    timeout: autosaveRequestTimeout,
  });
  const result = jqxhr.then(function (data) {
    if (clearTextEdit) {
      clearTextEdit();
    } else if ($field.data("editGeneration") === generation) {
      $field.find("input[name='wasChanged']").val(false);
    }
    if (data.data !== true) {
      apprise(RS.msg("legacyjs.workspace.documentEdit.autosaveErrors", getValidationErrorString(data.errorMsg, ";", true)));
    }
    if (autoSaveFailureCount > 0) {
      // let user know that autosave recovered after connection failure
      RS.defaultConfirm(RS.msg("legacyjs.workspace.documentEdit.autosaveRecovered"));
      _resetAutosaveErrorHandling();
    }
  });
  jqxhr.fail(function () {
    if (handleEditorSessionExpiry(jqxhr)) {
      return;
    }
    var errorStatus = jqxhr.status;
    if (errorStatus !== autoSaveLastErrorStatus) {
      // new problem with autosave, showing apprise to the user
      RS.ajaxFailed(RS.msg("legacyjs.workspace.documentEdit.autosaveAction"), false, jqxhr);
    } else {
      // user already acknowledged that particular autosave problem, so just show a toast
      RS.confirm(
        RS.msg("legacyjs.workspace.documentEdit.autosaveFailedAgain", errorStatus),
        "warning",
        4000
      );
    }
    autoSaveFailureCount++;
    autoSaveLastErrorStatus = errorStatus;
    autosaveRequestTimeout = Math.min(autosaveRequestTimeout + 15000, 60000); // increasing timeout up to 60s
  });

  return result;
}

/* resets autosave error handling variables, so next incoming autosave error
 * will be treated as first ever occurrence of the error */
function _resetAutosaveErrorHandling(resetErrorStatus) {
  if (resetErrorStatus) {
    autoSaveLastErrorStatus = -1;
  }
  autoSaveFailureCount = 0;
  autoSaveSkipCount = 0;
}

function _markFieldChanged($field) {
  $field.data("editGeneration", ($field.data("editGeneration") || 0) + 1);
  $field.find("input[name='wasChanged']").val(true);
}

function _getWasChangedFlagFromField($field) {
  if ($field.attr("name") === "text") {
    var textFieldId = $field.find("textarea[name='fieldRtfData']").attr("id");

    // For any reason it takes wrong tinymce instances with wrong id, so let's check
    // id attribute from tinymce instance is the same that the textFieldId
    var tinyMCECurrentInstace = tinyMCE.get(textFieldId);
    var tinyMCEInstanceDirty =
      tinyMCECurrentInstace &&
      $(tinyMCECurrentInstace).attr("id") === textFieldId &&
      tinyMCECurrentInstace.isDirty();
    return dirtyFieldsMgr.isDirty(textFieldId) || tinyMCEInstanceDirty;
  } else {
    return $field.find("input[name='wasChanged']").val() === "true";
  }
}

function _wasAnyFieldChanged() {
  var changedFieldFound = false;
  $.each($(".field"), function (i, val) {
    var $field = $(val);
    changedFieldFound = _getWasChangedFlagFromField($field);
    if (changedFieldFound) {
      return false;
    }
  });
  return changedFieldFound;
}

function showFieldNotification($fieldName, message) {
  $fieldName
    .find(".fieldNotification")
    .queue(function (next) {
      $(this).html(message).hide();
      next();
    })
    .fadeIn(500)
    .delay(1000)
    .fadeOut(1000, function () {
      $(this).html("").show();
    });
}

function checkNumber(element) {
  var match = element.find("input[name='fieldData']");
  var value = match.val();
  var minValue = $(element).find("input[name='minValue']").val();
  var maxValue = $(element).find("input[name='maxValue']").val();
  var numberData = Number(value);

  var minNumber = Number(minValue);
  var maxNumber = Number(maxValue);
  var error = "";

  // if the minValue maxValue is valid then do default value validation,
  // otherwise the user will be confused
  if (isNaN(value)) {
    error = RS.msg("legacyjs.workspace.documentEdit.valueNotANumber", value);
  } else if (value != "" && maxValue != "" && numberData > maxNumber) {
    error = RS.msg("legacyjs.workspace.documentEdit.valueGreaterThanMax", maxValue);
  } else if (value != "" && minValue != "" && numberData < minNumber) {
    error = RS.msg("legacyjs.workspace.documentEdit.valueLessThanMin", minValue);
  }
  return error;
}

// marks it as modified for autosaving
function checkAndMarkField(element, fieldId) {
  var currentId = fieldId !== undefined ? fieldId : $(element).attr("id");
  var $field = $("#field_" + currentId);
  _markFieldChanged($field);
}

// radios cannot be unticked one by one, so a single-selection Choice field is cleared here
function clearChoiceField(fieldId) {
  $("input[name='fieldSelectedChoicesFinal_" + fieldId + "']").prop("checked", false);
  checkAndMarkField(null, fieldId);
}

// checks if it has any error and marks it as modified for autosaving
function checkAndMarkNumber(element) {
  var currentId = $(element).attr("id");
  var $field = $("#field_" + currentId);
  var error = checkNumber($field);
  if (error == "") {
    $field
      .find("input[name='lastValue']")
      .val($field.find("input[name='fieldData']").val());
    _markFieldChanged($field);
  } else {
    apprise(RS.escapeHtml(error));
    $field
      .find("input[name='fieldData']")
      .val($field.find("input[name='lastValue']").val());
  }
}

function cancelAutosavedEdits() {
  if (editable !== "EDIT_MODE") {
    apprise(RS.msg("legacyjs.workspace.documentEdit.cannotCancelDocument"));
    return;
  }
  apprise(
    RS.msg("legacyjs.workspace.documentEdit.cancelConfirm"),
    {
      confirm: true,
      textOk: RS.msg("legacyjs.workspace.documentEdit.cancelConfirmYes"),
      textCancel: RS.msg("legacyjs.workspace.documentEdit.cancelConfirmNo"),
    },
    function () {
      RS.blockPage(RS.msg("legacyjs.workspace.documentEdit.cancellingEdits"));
      var jqxhr = $.post(
        createURL(
          "/workspace/editor/structuredDocument/ajax/cancelAutosavedEdits"
        ),
        {
          structuredDocumentId: recordId,
          expectedUsername: currentUser,
        },
        function (success) {
          if (success.data !== null) {
            var url = success.data;
            wasAutosaved = false;
            hasEditLock = false;
            editsCancelled = true;
            RS.confirmAndNavigateTo(RS.msg("legacyjs.workspace.documentEdit.editsCancelled"), "success", 1000, url);
          }
        },
        "json"
      );
      jqxhr.always(function () {
        RS.unblockPage();
      });
      jqxhr.fail(function () {
        if (handleEditorSessionExpiry(jqxhr, true)) return;
        RS.ajaxFailed(RS.msg("legacyjs.workspace.documentEdit.cancelEditsAction"), false, jqxhr);
      });
    }
  );
}

function prepareDocumentSave() {
  saveInProgress = true;
  // Let autosaves sent under the ended session fail first: a late failure would mark the
  // reacquired lock as expired, and the next Save would take a second lock.
  // The page isn't blocked during that wait, so the user can confirm Cancel before the Save goes on.
  const ready = editSessionExpired
    ? previousAutosaveSettled().then(() =>
        editsCancelled ? $.Deferred().reject().promise() : requestEditStatus(editable, recordId, true)
      )
    : $.Deferred().resolve().promise();

  return ready.then(renameDocumentBeforeSaving).fail(function () {
    saveInProgress = false;
  });
}

function previousAutosaveSettled() {
  const settled = $.Deferred();
  $.when(autosaveInProgressPromise).always(() => settled.resolve());
  return settled.promise();
}

function autosaveBeforeDocumentSave() {
  RS.blockPage(RS.msg("legacyjs.workspace.documentEdit.autosaving"));
  return autosave(true).always(function () {
    RS.unblockPage();
  }).fail(function () {
    saveInProgress = false;
  });
}

function reportDocumentSaveFailure(jqxhr) {
  if (!handleEditorSessionExpiry(jqxhr)) {
    RS.ajaxFailed(RS.msg("legacyjs.workspace.documentEdit.saveDocumentAction"), false, jqxhr);
  }
}

function saveStructuredDocument(close, unlock, implicitSave, urlToOpen) {
  if (editable !== "EDIT_MODE") {
    apprise(RS.msg("legacyjs.workspace.documentEdit.cannotSaveDocument"));
    displayStatus(editable);
    return;
  }

  if (saveInProgress) {
    console.log("there is already save in progress, skipping Save request");
    return;
  }

  prepareDocumentSave().done(function () {
    autosaveBeforeDocumentSave().done(function () {
      RS.blockPage(RS.msg("legacyjs.workspace.documentEdit.saving"));
      var postData = {
        structuredDocumentId: recordId,
        unlock: unlock,
        settingsKey: settingsKey,
        expectedUsername: currentUser,
      };
      var jqxhr = $.post(
        createURL(
          "/workspace/editor/structuredDocument/ajax/saveStructuredDocument"
        ),
        postData,
        null,
        "json"
      );
      jqxhr.always(function () {
        RS.unblockPage();
        saveInProgress = false;
      });
      jqxhr.done(function (response) {
        if (response.data !== null) {
          var url = urlToOpen || response.data;
          wasAutosaved = false;

          // If we asked for it to be unlocked, it's now unlocked.
          if (unlock) {
            hasEditLock = false;
          }

          var msgToDisplay = RS.msg("legacyjs.workspace.documentEdit.documentSaved");
          var msgType = "success";
          var msgTime = 1000;

          if (
            response.error &&
            response.error.errorMessages[0] === "content.not.changed"
          ) {
            unchangedContentCounter++;
            msgToDisplay = RS.msg("legacyjs.workspace.documentEdit.documentSavedNoChange");
            msgType = "warning";
            msgTime = 1500;
          } else {
            unchangedContentCounter = 0;
          }

          if (close && implicitSave && unchangedContentCounter) {
            // if its implicit save that doesn't result in changed content, then skip warning toast
            RS.navigateTo(url);
          } else if (close || (fromNotebook && unlock && basicDocument)) {
            // if closing, redirect to parent folder or notebook page,
            // or if 'save&view' for notebook basicDoc entry go to notebook view (RSPAC-1741)
            RS.confirmAndNavigateTo(msgToDisplay, msgType, msgTime, url);
          } else {
            // stay on the page, display a toast unless nothing changed after implicit save
            if (!implicitSave || !unchangedContentCounter) {
              if (unchangedContentCounter > 2) {
                apprise(RS.msg("legacyjs.workspace.documentEdit.unchangedContentWarning"));
              }
              RS.confirm(msgToDisplay, msgType, msgTime * 3);
            }
          }

          if (unlock) {
            fieldsSynchronized = false;
            disableLastFields();
            _updateMenuUponEditStop();
            editable = "VIEW_MODE";
            displayStatus(editable);
          }

          if (!close) {
            updateFieldsContentFromServer(true);
          }
        }
      });
      jqxhr.fail(reportDocumentSaveFailure);
      displayStatus(editable);
    });
  });
}

function saveCopyStructuredDocument() {
  if (editable != "EDIT_MODE" || canCopy != true) {
    apprise(RS.msg("legacyjs.workspace.documentEdit.cannotSaveAndCopy"));
    return;
  }
  if (saveInProgress) {
    console.log(
      "there is already save in progress, skiping Save and Copy request"
    );
    return;
  }

  prepareDocumentSave().done(function () {
    autosaveBeforeDocumentSave().done(function () {
      RS.blockPage(RS.msg("legacyjs.workspace.documentEdit.savingAndCopying"));
      var jqxhr = $.post(
        createURL(
          "/workspace/editor/structuredDocument/ajax/saveCopyStructuredDocument"
        ),
        {
          structuredDocumentId: recordId,
          recordName: recordName,
          expectedUsername: currentUser,
        },
        function (success) {
          if (success.data != null) {
            var url = success.data;
            wasAutosaved = false;
            hasEditLock = false;
            RS.confirmAndNavigateTo(RS.msg("legacyjs.workspace.documentEdit.documentSaved"), "success", 1000, url);
          }
        },
        "json"
      );
      jqxhr.always(function () {
        RS.unblockPage();
        saveInProgress = false;
      });
      jqxhr.fail(reportDocumentSaveFailure);
    });
  });
}

function saveNewStructuredDocument() {
  if (editable != "EDIT_MODE" || canCopy != true) {
    apprise(RS.msg("legacyjs.workspace.documentEdit.cannotSaveAndNew"));
    return;
  }
  if (saveInProgress) {
    console.log(
      "there is already save in progress, skiping Save and New request"
    );
    return;
  }

  prepareDocumentSave().done(function () {
    autosaveBeforeDocumentSave().done(function () {
      RS.blockPage(RS.msg("legacyjs.workspace.documentEdit.savingAndCreatingNew"));
      var jqxhr = $.post(
        createURL(
          "/workspace/editor/structuredDocument/ajax/saveNewStructuredDocument"
        ),
        { structuredDocumentId: recordId, expectedUsername: currentUser },
        function (success) {
          if (success.data != null) {
            var url = success.data;
            wasAutosaved = false;
            hasEditLock = false;
            RS.confirmAndNavigateTo(RS.msg("legacyjs.workspace.documentEdit.documentSaved"), "success", 1000, url);
          } else if (success.errorMsg != null) {
            apprise(getValidationErrorString(success.errorMsg));
          }
        },
        "json"
      );
      jqxhr.always(function () {
        RS.unblockPage();
        saveInProgress = false;
      });
      jqxhr.fail(reportDocumentSaveFailure);
    });
  });
}

function unlockRecord() {
  // have we previously saved and unlocked the record? If so, don't do it again.
  if (!hasEditLock) {
    return;
  }
  console.log("unlocking record as window is closing...");
  var data = { id: recordId, expectedUsername: currentUser };
  $.post(
    createURL("/workspace/editor/structuredDocument/ajax/unlockrecord"),
    data,
    function (data) {
      console.log("edit lock removed for document " + recordId);
      hasEditLock = false;
    }
  );
}

// if any of the fields were changed or autosaved, but there was no full save
function checkForUnsavedChanges() {
  return wasAutosaved || _wasAnyFieldChanged();
}

$(document).ready(function () {
  if (canBeEditable()) {
    registerDblClickHandlersOnDocumentFields();

    autoSaveIntervalId = setInterval(autosave, 10000);

    $(window).bind("beforeunload", function (e) {
      if (checkForUnsavedChanges()) {
        var confirmationMsg = RS.msg(
          "legacyjs.workspace.documentEdit.exitWithoutSavingConfirm"
        );
        e.returnValue = confirmationMsg;
        return confirmationMsg;
      }
      unlockRecord(); // in Chrome works only when called from 'beforeunload' event
    });
    $(window).unload(function () {
      unlockRecord(); // in FF works only when called from 'unload' event
    });
  }
});
