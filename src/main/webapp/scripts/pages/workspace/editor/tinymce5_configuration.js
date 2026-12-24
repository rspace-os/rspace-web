var tinymcesetup = {
	theme: "silver",
	width: "100%",
	height: "580px",
	menu: {
		file: {
			title: RS.msg("legacyjs.tinymce.menu.file"),
			items: 'optSave optSaves | print | undo redo | searchreplace selectall | optSnip | confShortcuts confToolbar'
		},
		insert: {
			title: RS.msg("legacyjs.tinymce.menu.insert"),
			items: 'optMediaGallery optFromComputer | anchor charmap nonbreaking insertdatetime hr | link optInternallink optComments optMathjax codesample'
		},
		format: {
			title: RS.msg("legacyjs.tinymce.menu.format"),
			items: 'bold italic underline strikethrough superscript subscript | formats | indent outdent | removeformat'
		},
		table: {
			title: RS.msg("legacyjs.tinymce.menu.table"),
			items: 'inserttable inserttabledialog optHandsontable tableprops deletetable | cell row column'
		},
		view: {
			title: RS.msg("legacyjs.tinymce.menu.view"),
			items: 'visualaid visualblocks visualchars optHideShowToolbar | code preview fullscreen'
		},
		tools: {
			title: RS.msg("legacyjs.tinymce.menu.scienceTools"),
			items: 'optDilutionCalc optMasterMix optRSpaceTools'
		},
		onlineTools: {
			title: RS.msg("legacyjs.tinymce.menu.onlineTools"),
			items: 'optOnlineBC optOnlineCS optOnlinePM optOnlineSA optOnlineSG'
		},
  },
  mobile: {
    menubar: true
  },

	menubar: 'file insert format table view tools onlineTools',

	plugins: [
		"commandpalette advlist autolink anchor lists link charmap print preview anchor visualchars nonbreaking",
		"searchreplace visualblocks code insertdatetime codesample hr table paste noneditable fullscreen"
	],

	external_plugins: {
		"confirmcancel": "/scripts/externalTinymcePlugins/confirmcancel/plugin.min.js",
		"crudops": "/scripts/externalTinymcePlugins/crudops/plugin.min.js",
		"showinfo": "/scripts/externalTinymcePlugins/info/plugin.min.js",
		"datetime": "/scripts/externalTinymcePlugins/datetime/plugin.min.js",
		"comments": "/scripts/externalTinymcePlugins/comments/plugin.js",
		"shortcuts": "/scripts/externalTinymcePlugins/shortcuts/plugin.min.js",
		"mathjax": "/scripts/externalTinymcePlugins/mathjax/plugin.min.js",
		"handsontable": "/scripts/externalTinymcePlugins/handsontable/plugin.min.js",
		"tools": "/scripts/externalTinymcePlugins/tools/plugin.min.js",
		"toolbar": "/scripts/externalTinymcePlugins/toolbar/plugin.js",
		"internallink": "/scripts/externalTinymcePlugins/internallink/plugin.min.js",
		"snip": "/scripts/externalTinymcePlugins/snip/plugin.min.js",
		"mention": "/scripts/externalTinymcePlugins/mention/plugin.min.js",
		"contexttoolbars": "/scripts/externalTinymcePlugins/contexttoolbars/plugin.min.js",
		"resizeimage": "/scripts/externalTinymcePlugins/resizeimage/plugin.min.js"
	},

	table_default_attributes: { width: '300', border: '1', cellpadding: '5' },
	codesample_languages: [
		{ text: RS.msg("legacyjs.tinymce.codeSample.htmlXml"), value: 'markup' },
		{ text: RS.msg("legacyjs.tinymce.codeSample.c"), value: 'c' },
		{ text: RS.msg("legacyjs.tinymce.codeSample.csharp"), value: 'csharp' },
		{ text: RS.msg("legacyjs.tinymce.codeSample.cpp"), value: 'cpp' },
		{ text: RS.msg("legacyjs.tinymce.codeSample.css"), value: 'css' },
		{ text: RS.msg("legacyjs.tinymce.codeSample.java"), value: 'java' },
		{ text: RS.msg("legacyjs.tinymce.codeSample.javascript"), value: 'javascript' },
		{ text: RS.msg("legacyjs.tinymce.codeSample.json"), value: 'json' },
		{ text: RS.msg("legacyjs.tinymce.codeSample.latex"), value: 'latex' },
		{ text: RS.msg("legacyjs.tinymce.codeSample.matlab"), value: 'matlab' },
		{ text: RS.msg("legacyjs.tinymce.codeSample.php"), value: 'php' },
		{ text: RS.msg("legacyjs.tinymce.codeSample.python"), value: 'python' },
		{ text: RS.msg("legacyjs.tinymce.codeSample.r"), value: 'r' },
		{ text: RS.msg("legacyjs.tinymce.codeSample.ruby"), value: 'ruby' },
		{ text: RS.msg("legacyjs.tinymce.codeSample.sql"), value: 'sql' },
		{ text: RS.msg("legacyjs.tinymce.codeSample.wikiMarkup"), value: 'wiki' },
	],
	elementpath: false,
	fontsize_formats: '9px 10px 12px 14px 16px 20px 24px 30px 40px 64px',
	lineheight_formats: '9px 10px 12px 14px 16px 20px 24px 30px 40px 64px',
	gecko_spellcheck: true,
	relative_urls: false,
	content_css: ["/styles/simplicity/typoEdit.css", "/scripts/tinymce/tinymce5109/plugins/codesample/css/prism.css"],
	image_advtab: true,
	smart_paste: false,
	branding: false,
	icons: 'custom_icons',
	paste_data_images: false,

	paste_postprocess(plugin, args) {
		var innerText = args.node.innerText.trim();
		var innerHTML = args.node.innerHTML.trim();

		var processed = RS.tinymcePasteHandler.processPastedContent(innerText, innerHTML);
		if (processed) {
			args.node.innerText = '';
		}
	},

	setup(ed) {
		var codeSampleAreaSelector = 'pre[class*="language-"]';
		var attachmentSelector = '.attachmentDiv';
		var calcTableSelector = '.rsCalcTableDiv';

		ed.on('keypress', function () {
			ed.setDirty(true);
		});

		// TinyMCE's own command toggles, so picking the value the selection starts
		// with would clear it there instead of setting it on every selected block
		ed.addCommand('LineHeight', function (ui, value) {
			ed.formatter.apply('lineheight', { value: String(value) });
			ed.nodeChanged();
		});

		// The paste plugin keeps its Ctrl+Shift+V state private, so track it here.
		var plainTextKeyboardPaste = false;
		ed.on('keydown', function (e) {
			if ((e.ctrlKey || e.metaKey) && e.keyCode === 86) {
				plainTextKeyboardPaste = e.shiftKey;
			}
		}, true);

		var pendingImagePaste = null;
		// Run before the paste plugin so it can clean up a paste that we cancel.
		ed.on('paste', function (e) {
			pendingImagePaste = null;
			var shortcutUsesPlainText = plainTextKeyboardPaste;
			plainTextKeyboardPaste = false;
			var pastePlugin = ed.plugins.paste;
			if (!pastePlugin || e.isDefaultPrevented()) {
				return;
			}
			var clipboardData = e.clipboardData;
			var imageFile = getSingleImagePasteFile(clipboardData);
			if (!imageFile) {
				return;
			}

			var plainTextMode = shortcutUsesPlainText || pastePlugin.clipboard.pasteFormat.get() === 'text';
			var html = clipboardData.getData('text/html');
			if (!html) {
				// Only when the browser offers nothing but the file: its default paste then supplies the HTML.
				var types = Array.from(clipboardData.types || []);
				if (types.length !== 1 || types[0] !== 'Files') {
					return;
				}
				var pasteBin = ed.dom.get('mcepastebin');
				if (pasteBin) {
					var pending = { file: imageFile, pasteBin: pasteBin, plainTextMode: plainTextMode };
					pendingImagePaste = pending;
					// Let TinyMCE queue its zero-delay paste-bin read before scheduling expiry.
					queueMicrotask(function () {
						setTimeout(function () {
							if (pendingImagePaste === pending) {
								pendingImagePaste = null;
							}
						}, 0);
					});
				}
				return;
			}

			// Parse in an inert template so checking the HTML does not load the local image.
			var template = document.createElement('template');
			template.innerHTML = html;
			if (!isSingleLocalImage(template.content)) {
				return;
			}
			var plainText = plainTextMode ? clipboardData.getData('text/plain') : '';
			if (plainText.trim()) {
				e.preventDefault();
				// The paste plugin removes its paste bin and restores the caret before this runs.
				queueMicrotask(function () {
					if (!ed.removed) {
						ed.execCommand('mceInsertClipboardContent', false, { text: plainText });
					}
				});
				return;
			}
			if (uploadGalleryFile([imageFile], ed)) {
				e.preventDefault();
			}
		}, true);

		// Plain-text paste converts the paste bin to text, dropping the image, before either event; the
		// bin itself still holds what the browser pasted. Cancelling here also skips that text.
		ed.on('PastePreProcess', function (args) {
			var pending = pendingImagePaste;
			if (!pending || !pending.plainTextMode) {
				return;
			}
			pendingImagePaste = null;
			if (isPhotosPasteBin(pending) && uploadGalleryFile([pending.file], ed)) {
				args.preventDefault();
			}
		}, true);

		ed.on('PastePostProcess', function (args) {
			var pending = pendingImagePaste;
			if (!pending || pending.plainTextMode) {
				return;
			}
			pendingImagePaste = null;
			// Check both fragments so filtering cannot make a rich paste eligible.
			if (isPhotosPasteBin(pending) && isSingleLocalImage(args.node) && uploadGalleryFile([pending.file], ed)) {
				args.node.textContent = '';
				args.preventDefault();
			}
		}, true);

		ed.on("dblclick", function (e) {
			var $target = $(e.target ? e.target : e.explicitOriginalTarget);
			if ($target.is('img')) {
				if ($target.hasClass("commentIcon")) {
					tinyMCE.activeEditor.execCommand("cmdComments");
				} else if ($target.hasClass("chem")) {
					if($target.attr("data-chemfileid")) {
						var result = tinyMCE.activeEditor.execCommand("cmdKetcherViewable");
					} else {
						result = tinyMCE.activeEditor.execCommand("cmdKetcherEditable");
					}
					if (!result) {
						apprise(RS.msg("legacyjs.tinymce.chemistryIntegrationRequired"));
					}
				} else if ($target.hasClass("attachmentIcon") && $target.parents(".boxVersionLink").length) {
					showBoxLinkInfo($target.parents(".boxVersionLink"));
				}
			} else if ($target.is('a') && $target.hasClass("rsEquationClickableWrapper")) {
				tinyMCE.activeEditor.execCommand("cmdRsMathJax");
			} else if ($target.hasClass("master-mix") || $target.closest('.master-mix').size() > 0) {
				tinyMCE.activeEditor.execCommand("cmdRSMasterMix");
			}

			var $targetAttachmentDivArea = $target.is(attachmentSelector) ? $target : $target.parents(attachmentSelector);
			if ($targetAttachmentDivArea.length) {
				var attachmentId = getAttachmentIdFrom$Div($targetAttachmentDivArea);
				showRecordInfo(attachmentId);
			}

			var $targetCalcTableArea = $target.is(calcTableSelector) ? $target : $target.parents(calcTableSelector);
			if ($targetCalcTableArea.length) {
				tinyMCE.activeEditor.execCommand("cmdHandsontable");
			}
		});

		ed.on("click", function (e) {
			var fieldId = getFieldIdFromTextFieldId(tinyMCE.activeEditor.id);
			var $fieldName = $('#field-name-' + fieldId);
			hideFieldHint($fieldName);

			var $target = $(e.target ? e.target : e.explicitOriginalTarget);
			if ($target.is('img')) {
				if ($target.hasClass("commentIcon")) {
					showFieldHint($fieldName, RS.msg("legacyjs.tinymce.hint.comment"));
				} else if ($target.hasClass("chem")) {
					showFieldHint($fieldName, RS.msg("legacyjs.tinymce.hint.chemical"));
				}
			} else if ($target.is('a') && $target.hasClass("rsEquationClickableWrapper")) {
				showFieldHint($fieldName, RS.msg("legacyjs.tinymce.hint.equation"));
			}

			var $targetAttachmentDivArea = $target.is(attachmentSelector) ? $target : $target.parents(attachmentSelector);
			if ($targetAttachmentDivArea.length) {
				showFieldHint($fieldName, RS.msg("legacyjs.tinymce.hint.attachment"));
			}

			var $targetCodeSampleArea = $target.is(codeSampleAreaSelector) ? $target : $target.parents(codeSampleAreaSelector);
			if ($targetCodeSampleArea.length) {
				showFieldHint($fieldName, RS.msg("legacyjs.tinymce.hint.codeSample"));
			}

			var $targetCalcTableArea = $target.is(calcTableSelector) ? $target : $target.parents(calcTableSelector);
			if ($targetCalcTableArea.length) {
				showFieldHint($fieldName, RS.msg("legacyjs.tinymce.hint.calculationTable"));
			}
		});

		ed.on("keydown", function (e) {
			if (e.keyCode === $.ui.keyCode.BACKSPACE || e.keyCode === $.ui.keyCode.DELETE) {
				var $currentNode = $(ed.selection.getNode());
				if ($currentNode.is('p')) {
					var contentWithoutSpaces = $currentNode.html().replace(/&nbsp;/g, '').replace(/<br>/g, '').replace(/\s/g, '');
					// if delete or backspace is hit inside empty paragraph remove the paragraph (RSPAC-821)
					if (contentWithoutSpaces === '' || contentWithoutSpaces === "<brdata-mce-bogus=\"1\">") {
						$currentNode.remove();
						e.preventDefault();
						e.stopPropagation();
						e.stopImmediatePropagation();
					}
				}
			}
		});

		ed.on("keyup", function (e) {
			if (e.keyCode === $.ui.keyCode.ENTER) {
				var $currentNode = $(ed.selection.getNode());
				if ($currentNode.is('p')) {
					// RSPAC-1058
					var $moz_abspos_attr = $currentNode.attr('_moz_abspos');
					if ($moz_abspos_attr && $moz_abspos_attr === 'white') {
						$currentNode.removeAttr('_moz_abspos');
					}
				}
			}
		});

		ed.on("init", function () {
			if (navigator.userAgent.indexOf("Firefox") != -1) {
				$(".tox.tox-tinymce").css('display', '');
			}

			// tell React the iframe has beeen rendered
			var event = new CustomEvent('tinymce-iframe-loaded', {'detail': `#${ed.id}_ifr`});
			document.dispatchEvent(event);
		});

    /* dragover event may be triggered on the editor in some cases e.g. if user drops local
    * file directly over tinymce editor, before drag-drop span was applied to the editor */
		ed.on("dragover", function (e) {
			e.preventDefault();
			e.stopPropagation();
			markTinyMCEAreaDroppable();
		});

		ed.on("drop", function (e) {
			/* file upload on drop event is handled by drag-drop span added in documentView.js */
			e.preventDefault();
			e.stopPropagation();
		});
	},

	// 'mention' plugin comes from https://github.com/StevenDevooght/tinyMCE-mention
	mentions: {
		items: Infinity,

		renderDropdown: function() {
			return '<ul class="rte-autocomplete dropdown-menu mentions-list-wrapper"></ul>';
		},

		// RSDEV-992: the plugin's default highlighter builds a regex from its internal query;
		// because of the caret issue (see `source`) that query is always empty, and an empty
		// query produces /()/ig which matches every character boundary and wraps each character
		// of every entry in <strong>, stalling large lists. Skip highlighting when there is
		// no query.
		highlighter: function (text) {
			if (!this.query) {
				return text;
			}
			return text.replace(
				new RegExp('(' + this.query.replace(/([.?*+^$[\]\\(){}|-])/g, '\\$1') + ')', 'ig'),
				function (match, group) {
					return '<strong>' + group + '</strong>';
				}
			);
		},

		// get the items to be shown in the pop up box
		source(query, process, delimiter) {
			// RSDEV-992: in this TinyMCE version the mention plugin's caret lands in the
			// '#autocomplete-delimiter' span, so the typed text never reaches '#autocomplete-searchtext'
			// and the plugin always passes an empty `query`. That made every lookup send term="" and
			// return the entire shared group, which for large labgroups stalled rendering and showed an
			// empty list. Read the actually-typed text from the autocomplete span (inside the editor
			// iframe) and use it as the search term so the server filters the recipient list.
			var term = query;
			try {
				var ed = tinymce.activeEditor;
				// Locate the ACTIVE session's span via the caret: aborted sessions, autosaves
				// or reloads can leave stale #autocomplete spans earlier in the document, and
				// document-order querySelector would read those instead of the typed text.
				var autocomplete = null;
				var caretInSpan = false;
				if (ed) {
					var selNode = ed.selection && ed.selection.getNode();
					if (selNode && selNode.closest) {
						autocomplete = selNode.closest('#autocomplete');
						caretInSpan = !!autocomplete;
					}
					if (!autocomplete) {
						var spans = ed.getBody().querySelectorAll('#autocomplete');
						autocomplete = spans.length ? spans[spans.length - 1] : null;
					}
				}
				if (autocomplete) {
					var typed = autocomplete.textContent || "";
					// In some engines the caret escapes the span and typed characters land in
					// nodes AFTER it; collect following-sibling text up to the caret.
					if (!caretInSpan) {
						var rng = ed.selection && ed.selection.getRng ? ed.selection.getRng() : null;
						var holdsCaret = function (node) {
							return rng && (node === rng.startContainer || (node.contains && node.contains(rng.startContainer)));
						};
						// text of `node` up to the caret: full text when the caret is not inside
						// it, otherwise only the part before the caret (descending into children,
						// so an element sibling does not contribute text past the caret)
						var textUpToCaret = function (node) {
							if (rng && node === rng.startContainer) {
								return (node.textContent || "").substring(0, rng.startOffset);
							}
							if (!holdsCaret(node)) {
								return node.textContent || "";
							}
							var collected = "";
							for (var child = node.firstChild; child; child = child.nextSibling) {
								collected += textUpToCaret(child);
								if (holdsCaret(child)) {
									break;
								}
							}
							return collected;
						};
						for (var node = autocomplete.nextSibling; node; node = node.nextSibling) {
							typed += textUpToCaret(node);
							if (holdsCaret(node)) {
								break;
							}
						}
					}
					// strip the zero-width no-break space left by the plugin's dummy caret span
					typed = typed.replace(/\ufeff/g, "").trim();
					if (delimiter && typed.indexOf(delimiter) === 0) {
						// trim again: whitespace directly after the delimiter survives the first
						// trim ("@ ro" -> " ro") and would be sent to the server
						typed = typed.substring(delimiter.length).trim();
					}
					if (typed) {
						term = typed;
					}
				}
			} catch (e) {
				console.warn("mentions: could not read typed text, falling back to plugin query", e);
			}
			// RSDEV-992: lookups race - the broad term="" request fired on the initial '@' can
			// resolve after a later, narrower request and clobber the filtered dropdown. Tag each
			// lookup and ignore responses that are no longer the latest.
			var mentionsConfig = tinymcesetup.mentions;
			mentionsConfig._lookupSeq = (mentionsConfig._lookupSeq || 0) + 1;
			var seq = mentionsConfig._lookupSeq;
			let id = $('.rs-global-id a:not(.recordInfoIcon)').text().replace(/\D/g, '');
			var get_users = $.get("/messaging/ajax/recipients", { term: term, messageType: "SIMPLE_MESSAGE", targetFinderPolicy: "STRICT", recordId: id }, function (data) {
				if (seq !== mentionsConfig._lookupSeq) {
					return; // a newer lookup is in flight or already rendered
				}
				data = data.data;
				if (!data) {
					process({});
					return;
				}
				for (var i = 0; i < data.length; i++) {
					data[i].name = data[i].firstName + " " + data[i].lastName + " <" + data[i].username + ">";
				}
				// RSDEV-992: the server returns an unordered set; sort so the list is scannable
				// and narrowing as you type is visible
				data.sort(function (a, b) {
					return a.name.localeCompare(b.name);
				});
				process(data);
			});
			get_users.fail(function () {
				if (seq !== mentionsConfig._lookupSeq) {
					return;
				}
				process({});
			});
		},

		// play with the content of the inserted mention
		// send message and insert fullname in blue color
		insert(item) {
			var global_id = $('.rs-global-id a:not(.recordInfoIcon)').text();
			var id = global_id.replace(/\D/g, '');
			var name = $('#recordNameInHeader').text();
			var userRole = "userRole=" + item.role;
			var recipientnames = "&recipientnames=" + item.username;
			var messageType = "&messageType=SIMPLE_MESSAGE";
			var optionalMessage = "&optionalMessage=" + RS.msg("legacyjs.tinymce.mentionMessage", name, global_id);
			var targetFinderPolicy = "&targetFinderPolicy=ALL";
			var recordId = "&recordId=" + id;
			var requestParams = userRole + recipientnames + messageType + optionalMessage + targetFinderPolicy + recordId;
			var jqxhr = $.post('/messaging/ajax/createMention', requestParams);
			jqxhr.fail(function () {
				RS.ajaxFailed(RS.msg("legacyjs.messaging.actionSendingMessage"), false, jqxhr);
			});
			return '<span style="color: #1465b7"> + ' + item.fullname + ' </span>&nbsp;';
		}
	},
	codesample_global_prismjs: true,
};

tinymce.PluginManager.add('commandpalette', function (editor) {
  if(!window.insertActions) window.insertActions = new Map();
  window.insertActions.set("charmap", {
    text: RS.msg("legacyjs.tinymce.command.specialCharacter"),
    icon: 'insert-character',
    action: () => {
      editor.execCommand('mceShowCharmap');
    },
  });
  window.insertActions.set("nonbreaking", {
    text: RS.msg("legacyjs.tinymce.command.nonbreakingSpace"),
    icon: 'non-breaking',
    action: () => {
      editor.execCommand('mceNonBreaking');
    },
  });
  window.insertActions.set("insertdate", {
    text: RS.msg("legacyjs.tinymce.command.date"),
    icon: 'insert-time',
    action: () => {
      editor.execCommand('mceInsertDate');
    },
  });
  window.insertActions.set("inserttime", {
    text: RS.msg("legacyjs.tinymce.command.time"),
    icon: 'insert-time',
    action: () => {
      editor.execCommand('mceInsertTime');
    },
  });
  window.insertActions.set("hr", {
    text: RS.msg("legacyjs.tinymce.command.horizontalLine"),
    icon: 'horizontal-rule',
    action: () => {
      editor.execCommand('InsertHorizontalRule');
    },
  });
  window.insertActions.set("link", {
    text: RS.msg("legacyjs.tinymce.command.externalLink"),
    icon: 'link',
    action: () => {
      editor.execCommand('mceLink');
    },
  });
  window.insertActions.set("codesample", {
    text: RS.msg("legacyjs.tinymce.command.codeSample"),
    icon: 'code-sample',
    action: () => {
      editor.execCommand('CodeSample');
    },
  });

  editor.ui.registry.addAutocompleter('insertActions', {
    ch: '/',
    minChars: 0,
    columns: 1,
    fetch: function (pattern) {
      const matchedActions = [...window.insertActions.values()].filter((action) => {
        // Normalize the input to match the same action regardless if the end-user used upper or lowercase.
        return (
            action.type === 'separator' ||
            action.text.toLowerCase().indexOf(pattern.toLowerCase()) !== -1 ||
            action.aliases?.some(alias => alias.toLowerCase().indexOf(pattern.toLowerCase()) !== -1)
        );
      }).filter((action, i, actions) => {
        // As the end-user filters the list, separators can end up adjacent to
        // each other which looks bad. This function resolves that
          const prevAction = actions[i - 1];
          const nextAction = actions[i + 1];
          const isRedundantSeparator = action.type === 'separator' && (
              !prevAction ||
              !nextAction ||
              prevAction.type === 'separator' ||
              nextAction.type === 'separator'
          );
          return !isRedundantSeparator;
      });

      // Here the matched autocompleter objects are built
      // https://www.tiny.cloud/docs/ui-components/autocompleter/#autocompleteitem
      return new tinymce.util.Promise(function (resolve) {
        resolve(matchedActions.map((action) => ({
          meta: action,
          text: action.text,
          icon: action.icon,
          value: action.text,
          type: action.type
        })));
      });
    },
    onAction: function (autocompleteApi, rng, action, meta) {
      // In this use-case we want to remove the trigger character and any
      // further characters the user typed to filter the actions.
      // We begin by creating a selection around those characters
      // https://www.tiny.cloud/docs/api/tinymce.dom/tinymce.dom.selection/
      editor.selection.setRng(rng);

      // Delete the selection
      // https://www.tiny.cloud/docs/api/tinymce/tinymce.editor/#execcommand
      editor.execCommand('Delete');

      // Perform the selected action
      meta.action();

      // Finally we hide the autocompleter menu
      // https://www.tiny.cloud/docs/ui-components/autocompleter/#api
      autocompleteApi.hide();
    },
  });
  return {};
});

var initTinyMCE_cachedPropertiesResponse;
var initTinyMCE_cachedIntegrationsResponse;
var initTinyMCE_cachedBoxSelectRequest;
var initTinyMCE_cachedDropboxScriptRequest;
var initTinyMCE_cachedOneDriveScriptRequest;
var initTinyMCE_cachedGoogleDriveScriptsRequest;
var initTinyMCE_cachedOwnCloudClientRequest;
var initTinyMCE_cachedNextCloudClientRequest;
var defaultTinymceVitePluginBundles = {
	gallery: "tinymceGallery",
	pyrat: "tinymcePyrat",
	stoichiometry: "tinymceStoichiometry",
	identifiers: "tinymceIdentifiers",
	pubchem: "tinymcePubchem",
};

function loadBoxSelectScript() {
	if (typeof BoxSelect === 'function') {
		return $.Deferred().resolve().promise();
	}

	if (!initTinyMCE_cachedBoxSelectRequest) {
		initTinyMCE_cachedBoxSelectRequest = $.getScript("https://app.box.com/js/static/select.js");
		initTinyMCE_cachedBoxSelectRequest.fail(function () {
			initTinyMCE_cachedBoxSelectRequest = null;
		});
	} else {
		console.log('using cached box select script request');
	}

	return initTinyMCE_cachedBoxSelectRequest;
}

function loadDropboxScript() {
	if (typeof Dropbox === 'object') {
		return $.Deferred().resolve().promise();
	}

	if (!initTinyMCE_cachedDropboxScriptRequest) {
		initTinyMCE_cachedDropboxScriptRequest = $.getScript("https://www.dropbox.com/static/api/2/dropins.js");
		initTinyMCE_cachedDropboxScriptRequest.fail(function () {
			initTinyMCE_cachedDropboxScriptRequest = null;
		});
	} else {
		console.log('using cached dropbox script request');
	}

	return initTinyMCE_cachedDropboxScriptRequest;
}

function loadOneDriveScript() {
	if (typeof OneDrive === 'function') {
		return $.Deferred().resolve().promise();
	}
	if (!initTinyMCE_cachedOneDriveScriptRequest) {
		initTinyMCE_cachedOneDriveScriptRequest = $.getScript("https://js.live.net/v7.2/OneDrive.js");
		initTinyMCE_cachedOneDriveScriptRequest.fail(function () {
			initTinyMCE_cachedOneDriveScriptRequest = null;
		});
	} else {
		console.log('using cached onedrive script request');
	}

	return initTinyMCE_cachedOneDriveScriptRequest;
}

function loadGoogleDriveScripts() {
	if (!initTinyMCE_cachedGoogleDriveScriptsRequest) {
		initTinyMCE_cachedGoogleDriveScriptsRequest = $.when(
			$.getScript("https://accounts.google.com/gsi/client"),
			$.getScript("https://apis.google.com/js/api.js")
		);
		initTinyMCE_cachedGoogleDriveScriptsRequest.fail(function () {
			initTinyMCE_cachedGoogleDriveScriptsRequest = null;
		});
	} else {
		console.log('using cached google drive script requests');
	}

	return initTinyMCE_cachedGoogleDriveScriptsRequest;
}

function loadOwnCloudClientScript() {
	if (window.oc) {
		return $.Deferred().resolve().promise();
	}

	if (!initTinyMCE_cachedOwnCloudClientRequest) {
		initTinyMCE_cachedOwnCloudClientRequest = $.getScript("/scripts/bower_components/js-owncloud-client/owncloud.js");
		initTinyMCE_cachedOwnCloudClientRequest.fail(function () {
			initTinyMCE_cachedOwnCloudClientRequest = null;
		});
	} else {
		console.log('using cached owncloud client script request');
	}

	return initTinyMCE_cachedOwnCloudClientRequest;
}

function loadNextCloudClientScript() {
	if (window.nextcloud) {
		return $.Deferred().resolve().promise();
	}

	if (!initTinyMCE_cachedNextCloudClientRequest) {
		initTinyMCE_cachedNextCloudClientRequest = $.getScript("/scripts/bower_components/js-owncloud-client/nextcloud_owncloud.js");
		initTinyMCE_cachedNextCloudClientRequest.fail(function () {
			initTinyMCE_cachedNextCloudClientRequest = null;
		});
	} else {
		console.log('using cached nextcloud client script request');
	}

	return initTinyMCE_cachedNextCloudClientRequest;
}

function waitForLegacyTinyMCEDependencies(dependencyRequests) {
	if (!dependencyRequests.length) {
		return Promise.resolve();
	}

	return new Promise(function (resolve, reject) {
		$.when.apply($, dependencyRequests)
			.done(function () {
				resolve();
			})
			.fail(function () {
				reject(new Error('One or more legacy TinyMCE dependency scripts failed to load'));
			});
	});
}

function getTinymceVitePluginBundle(pluginName) {
	var configuredPluginBundles = window.RSTinyMCEPluginBundles || {};
	return configuredPluginBundles[pluginName] || defaultTinymceVitePluginBundles[pluginName];
}

var tinymceVitePluginLoaderPromise;

function getTinymceVitePluginLoader() {
	if (!tinymceVitePluginLoaderPromise) {
		var loaderUrl = window.RSTinyMCEPluginBundleLoaderUrl || "/scripts/viteBundleLoader.mjs";
		tinymceVitePluginLoaderPromise = import(loaderUrl).then(function (loaderModule) {
			if (typeof loaderModule.loadTinyMCEPluginBundles !== "function") {
				throw new Error("loadTinyMCEPluginBundles export is unavailable");
			}

			return loaderModule.loadTinyMCEPluginBundles;
		});
	}

	return tinymceVitePluginLoaderPromise;
}

function ensureTinymceVitePluginsLoaded(pluginNames) {
	var uniquePluginNames = Array.from(new Set(pluginNames.filter(Boolean)));
	if (!uniquePluginNames.length) {
		return Promise.resolve();
	}

	var bundleNames = uniquePluginNames
		.map(getTinymceVitePluginBundle)
		.filter(Boolean);
	if (!bundleNames.length) {
		return Promise.resolve();
	}

	return getTinymceVitePluginLoader().then(function (loadTinyMCEPluginBundles) {
		return loadTinyMCEPluginBundles(bundleNames);
	});
}

function addPluginIfNotPresent(localTinymcesetup, pluginName) {
	var plugins = localTinymcesetup.plugins || [];
	var alreadyPresent = plugins.some(function (pluginGroup) {
		return pluginGroup.split(/\s+/).indexOf(pluginName) !== -1;
	});
	if (!alreadyPresent) {
		plugins.push(pluginName);
	}
	localTinymcesetup.plugins = plugins;
}

function configureGoogleDrive(localTinymcesetup, properties, googleDriveEnabled) {
	delete localTinymcesetup.external_plugins["googledrive"];
	delete localTinymcesetup.googledrive_app_id;
	delete localTinymcesetup.googledrive_client_id;
	delete localTinymcesetup.googledrive_developer_key;
	delete localTinymcesetup.googledrive_scope;

	if (!googleDriveEnabled) {
		return false;
	}

	const googleDriveClientId = properties['googledrive.client.id'];
	const googleDriveDeveloperKey = properties['googledrive.developer.key'];
	const googleDriveAppId = properties['googledrive.app.id'];
	const hasValidGoogleDriveConfig =
		typeof googleDriveAppId === "string" && /^\d+$/.test(googleDriveAppId) &&
		typeof googleDriveClientId === "string" && googleDriveClientId.trim() !== "" &&
		typeof googleDriveDeveloperKey === "string" && googleDriveDeveloperKey.trim() !== "";

	if (!hasValidGoogleDriveConfig) {
		return false;
	}

	localTinymcesetup.external_plugins["googledrive"] = "/scripts/externalTinymcePlugins/googledrive/plugin.min.js";
	localTinymcesetup.googledrive_app_id = googleDriveAppId;
	localTinymcesetup.googledrive_client_id = googleDriveClientId;
	localTinymcesetup.googledrive_developer_key = googleDriveDeveloperKey;
	localTinymcesetup.googledrive_scope = "https://www.googleapis.com/auth/drive.file";
	return true;
}

function initTinyMCE(selector) {
	var localTinymcesetup = tinymcesetup;
	// THIS IS USED BY THE GALAXY INTEGRATION
	localTinymcesetup.recordId = recordId;
	localTinymcesetup.selector = selector;
	var toolbarRequest, propertiesRequest, integrationsRequest;

	// load toolbar configuration
	toolbarRequest = $.getJSON(RS.withCacheVersion("/scripts/externalTinymcePlugins/toolbar/config.json")).then(function (json) {
		let saved = JSON.parse(localStorage.getItem('custom_toolbar'));
		if (!saved) {
			return json;
		}
		// saved settings can name tools that were renamed or removed since
		let renamed = { lineheightselect: 'lineheight' };
		let cleaned = {};
		for (let key in saved) {
			let row = saved[key].split(' | ')
				.map(group => group.split(' ')
					.map(tool => renamed[tool] || tool)
					.filter(tool => tool in json.actions)
					.join(' '))
				.filter(group => group)
				.join(' | ');
			if (row) {
				cleaned[key] = row;
			}
		}
		if (JSON.stringify(cleaned) !== JSON.stringify(saved)) {
			localStorage.setItem('custom_toolbar', JSON.stringify(cleaned));
		}
		return Object.values(cleaned);
	});
	toolbarRequest.done(function (toolbarResponse) {
		localTinymcesetup.toolbar = toolbarResponse['default'] || toolbarResponse;
	});

	// load the map of deployment properties to see which buttons are globally enabled
	if (initTinyMCE_cachedPropertiesResponse) {
		console.log('using cached deploymentproperties/ajax/properties response');
		propertiesRequest = $.Deferred()
		propertiesRequest.resolve(initTinyMCE_cachedPropertiesResponse);
	} else {
		propertiesRequest = $.get("/deploymentproperties/ajax/properties");
	}

	// load the map of integration preferences to see which options user have enabled
	if (initTinyMCE_cachedIntegrationsResponse) {
		console.log('using cached /integration/allIntegrations response');
		integrationsRequest = $.Deferred()
		integrationsRequest.resolve(initTinyMCE_cachedIntegrationsResponse);
	} else {
		integrationsRequest = $.get("/integration/allIntegrations");
	}

	let requestsPromise = $.when(propertiesRequest, integrationsRequest, toolbarRequest);
	var legacyDependencyLoadPromise = Promise.resolve();
	var vitePluginLoadPromise = Promise.resolve();
	requestsPromise.done(function (propertiesResponse, integrationsResponse, toolbarResponse) {
		var requiredVitePlugins = ["gallery", "stoichiometry"];

		initTinyMCE_cachedPropertiesResponse = propertiesResponse;
		initTinyMCE_cachedIntegrationsResponse = integrationsResponse;

		addPluginIfNotPresent(localTinymcesetup, "gallery");

		var properties = propertiesResponse[0];
		var integrations = integrationsResponse[0].data;

		var dropboxEnabled     = integrations.DROPBOX.enabled && integrations.DROPBOX.available && integrations.DROPBOX.options['dropbox.linking.enabled'];
		const boxEnabled = integrations.BOX.enabled && integrations.BOX.available && integrations.BOX.options['box.linking.enabled'];
		var oneDriveEnabled    = integrations.ONEDRIVE.enabled && integrations.ONEDRIVE.available && integrations.ONEDRIVE.options['onedrive.linking.enabled'];
		var googleDriveEnabled = integrations.GOOGLEDRIVE.enabled && integrations.GOOGLEDRIVE.available && integrations.GOOGLEDRIVE.options['googledrive.linking.enabled'];
		var gitHubEnabled      = integrations.GITHUB.enabled && integrations.GITHUB.available;
		var chemistryEnabled   = integrations.CHEMISTRY.enabled && integrations.CHEMISTRY.available;
		var protocolsIOEnabled = integrations.PROTOCOLS_IO.enabled && integrations.PROTOCOLS_IO.available;
		var ownCloudEnabled    = integrations.OWNCLOUD.enabled && integrations.OWNCLOUD.available && properties["owncloud.url"] !== '';
		var nextCloudEnabled   = integrations.NEXTCLOUD.enabled && integrations.NEXTCLOUD.available && properties["nextcloud.url"] !== '';
		let pyratEnabled       = integrations.PYRAT.enabled && integrations.PYRAT.available && properties["pyrat.server.config"] !== "";
		const clustermarketEnabled =  integrations.CLUSTERMARKET.enabled && integrations.CLUSTERMARKET.available && properties["clustermarket.web.url"] !== "";
		const omeroEnabled =  integrations.OMERO.enabled && integrations.OMERO.available && properties["omero.api.url"] !== "";
		const identifiersEnabled = false; // Once RSDEV-484 is complete, this should check whether Inventory is available
    	const pubchemEnabled = chemistryEnabled;
		const galaxyEnabled = integrations.GALAXY.enabled && integrations.GALAXY.available;
		const boxClientId = properties['box.client.id'];
		const hasValidBoxClientId = typeof boxClientId === "string" && boxClientId.trim() !== ''

		// Backwards-compatiblity warning
		if (boxEnabled && !hasValidBoxClientId) {
			apprise(RS.msg("legacyjs.tinymce.boxConfigMissing"));
		}

		const chemistryProvider = properties["chemistry.provider"];
		// Both gates must be on: the sysadmin setting and the user's Apps page toggle.
		chemistryAvailable = chemistryEnabled;
		// Read by the contexttoolbars plugin when the editor is built, so set it before tinymce.init.
		RS.chemistryEnabled = chemistryEnabled;

		// File repositories section
		var enabledFileRepositories = "";
		var fileRepositoriesMenu = "";
		if (dropboxEnabled) {
			localTinymcesetup.external_plugins["dropbox"] = "/scripts/externalTinymcePlugins/dropbox/plugin.min.js";
			enabledFileRepositories += " dropbox";
			fileRepositoriesMenu += " optDropbox";
		}
		if (clustermarketEnabled) {
			localTinymcesetup.external_plugins["clustermarket"] = "/scripts/externalTinymcePlugins/clustermarket/plugin.min.js";
			localTinymcesetup.clustermarket_api_url = properties["clustermarket.api.url"];
			localTinymcesetup.clustermarket_web_url = properties["clustermarket.web.url"];
			enabledFileRepositories += " clustermarket";
			fileRepositoriesMenu += " optClustermarket";
		}
		if (galaxyEnabled) {
			localTinymcesetup.external_plugins["galaxy"] = "/scripts/externalTinymcePlugins/galaxy/plugin.min.js";
			enabledFileRepositories += " galaxy";
			fileRepositoriesMenu += " optGalaxy";
		}
		if (omeroEnabled) {
			localTinymcesetup.external_plugins["omero"] = "/scripts/externalTinymcePlugins/omero/plugin.min.js";
			localTinymcesetup.omero_web_url = properties["omero.api.url"];
			enabledFileRepositories += " omero";
			fileRepositoriesMenu += " optOmero";
		}
		localTinymcesetup.external_plugins["videoembed"] = "/scripts/externalTinymcePlugins/video/plugin.js";
		enabledFileRepositories += " videoembed";
		fileRepositoriesMenu += " optVideoEmbed";
		if (boxEnabled && hasValidBoxClientId) {
			localTinymcesetup.external_plugins["box"] = "/scripts/externalTinymcePlugins/box/plugin.min.js";
			localTinymcesetup.box_client_id = boxClientId;
			enabledFileRepositories += " box";
			fileRepositoriesMenu += " optBox";
		}
		if (oneDriveEnabled) {
			const oneDriveClientId = properties['onedrive.client.id'];
			const oneDriveRedirect = properties['onedrive.redirect'];
			const hasValidOneDriveConfig =
				typeof oneDriveClientId === "string" && oneDriveClientId.trim() !== "" &&
				typeof oneDriveRedirect === "string" && oneDriveRedirect.trim() !== "";

			if (!hasValidOneDriveConfig) {
				apprise(RS.msg("legacyjs.tinymce.oneDriveConfigMissing"));
				oneDriveEnabled = false;
			} else {
				localTinymcesetup.external_plugins["onedrive"] = "/scripts/externalTinymcePlugins/onedrive/plugin.min.js";
				localTinymcesetup.onedrive_client_id = oneDriveClientId;
				localTinymcesetup.onedrive_redirect = oneDriveRedirect;
				enabledFileRepositories += " onedrive";
				fileRepositoriesMenu += " optOneDrive";
			}
		}
		const googleDriveConfigured = configureGoogleDrive(localTinymcesetup, properties, googleDriveEnabled);
		if (googleDriveConfigured) {
			enabledFileRepositories += " googledrive";
			fileRepositoriesMenu += " optGoogleDrive";
		}
		if (gitHubEnabled) {
			localTinymcesetup.external_plugins["github"] = "/scripts/externalTinymcePlugins/github/plugin.min.js";
			enabledFileRepositories += " github";
			fileRepositoriesMenu += " optGitHub";
		}
		if (ownCloudEnabled) {
			localTinymcesetup.external_plugins["owncloud"] = "/scripts/externalTinymcePlugins/owncloud/plugin.min.js";
			enabledFileRepositories += " owncloud";
			fileRepositoriesMenu += " optOwnCloud";
		}
		if (nextCloudEnabled) {
			localTinymcesetup.external_plugins["nextcloud"] = "/scripts/externalTinymcePlugins/nextcloud/plugin.min.js";
			enabledFileRepositories += " nextcloud";
			fileRepositoriesMenu += " optNextCloud";
		}
		if (enabledFileRepositories) {
			addToToolbarIfNotPresent(localTinymcesetup, " | " + enabledFileRepositories);
			addToMenuIfNotPresent(localTinymcesetup, " | " + fileRepositoriesMenu);
		}
		if (protocolsIOEnabled) {
			localTinymcesetup.external_plugins["protocols_io"] = "/scripts/externalTinymcePlugins/protocols_io/plugin.min.js";
			localTinymcesetup.protocols_io_access_token = getAccessToken(integrations.PROTOCOLS_IO);
			addToToolbarIfNotPresent(localTinymcesetup, " | protocols_io");
			addToMenuIfNotPresent(localTinymcesetup, " | optProtocols_io");
		}
		if (pyratEnabled) {
			requiredVitePlugins.push("pyrat");
			addPluginIfNotPresent(localTinymcesetup, "pyrat");
			addToToolbarIfNotPresent(localTinymcesetup, " | pyrat");
			addToMenuIfNotPresent(localTinymcesetup, " | optPyrat");
		}
		// always load tinymceStoichiometry as it handles the case of chemistry not being enabled
		addPluginIfNotPresent(localTinymcesetup, "stoichiometry");
		addToMenuIfNotPresent(localTinymcesetup, " | stoichiometryMenuItem");
		if (chemistryEnabled) {
			localTinymcesetup.external_plugins["cheminfo"] = "/scripts/externalTinymcePlugins/chemInfo/plugin.min.js";
			localTinymcesetup.external_plugins["ketcher"] = "/scripts/externalTinymcePlugins/ketcher/plugin.min.js";
			addToMenuIfNotPresent(localTinymcesetup, " ketcherMenuItem");
			addToToolbarIfNotPresent(localTinymcesetup, "| ketcher23 stoichiometryInsertButton");
		}
		if (identifiersEnabled) {
			requiredVitePlugins.push("identifiers");
			addPluginIfNotPresent(localTinymcesetup, "identifiers");
			addToToolbarIfNotPresent(localTinymcesetup, " | identifiers");
			addToMenuIfNotPresent(localTinymcesetup, " | optIdentifiers");
		}
		if (pubchemEnabled) {
			requiredVitePlugins.push("pubchem");
			addPluginIfNotPresent(localTinymcesetup, "pubchem");
			addToToolbarIfNotPresent(localTinymcesetup, " | pubchem");
			addToMenuIfNotPresent(localTinymcesetup, " | optPubchem");
		}

		var dependencyRequests = [];
		if (dropboxEnabled) {
			dependencyRequests.push(loadDropboxScript());
		}
		if (boxEnabled && hasValidBoxClientId) {
			dependencyRequests.push(loadBoxSelectScript());
		}
		if (oneDriveEnabled) {
			dependencyRequests.push(loadOneDriveScript());
		}
		if (googleDriveConfigured) {
			dependencyRequests.push(loadGoogleDriveScripts());
		}
		if (ownCloudEnabled) {
			dependencyRequests.push(loadOwnCloudClientScript());
		}
		if (nextCloudEnabled) {
			dependencyRequests.push(loadNextCloudClientScript());
		}

		legacyDependencyLoadPromise = waitForLegacyTinyMCEDependencies(dependencyRequests);
		vitePluginLoadPromise = ensureTinymceVitePluginsLoaded(requiredVitePlugins);
	});

	requestsPromise.fail(function () {
		console.log('properties, integrations or toolbar call failed - starting with default tinymce settings');
	});

	let tinymceInitialisedDeferred = $.Deferred();
	requestsPromise.always(function () {
		Promise.all([
			legacyDependencyLoadPromise.catch(function (error) {
				console.log('box, dropbox, google drive, owncloud or nextcloud client script failed to load - starting with configured tinymce settings');
				console.error(error);
			}),
			vitePluginLoadPromise.catch(function (error) {
				console.error("Failed to preload TinyMCE Vite plugins", error);
			}),
		])
			.finally(function () {
				if (localTinymcesetup.toolbar) {
					complete2ndToolbar(localTinymcesetup);
				}
				$('#' + selector).tinymce(localTinymcesetup);
				tinyMCE.activeEditor.on("init", function () {
					tinymceInitialisedDeferred.resolve();
				});
			});
	});

	return tinymceInitialisedDeferred.promise();
}

// reset tinymce
function resetTinyMCE() {
	var id = tinymce.activeEditor.id;
	tinymce.activeEditor.destroy();
	initTinyMCE(id);
}

function runAfterTinymceActiveEditorInitialized(afterInitCallback) {
	if (tinyMCE.activeEditor && tinyMCE.activeEditor.initialized !== true) {
		console.log("noticed tinymce editor during initialization, will wait until it's complete");
		tinyMCE.activeEditor.on("init", afterInitCallback);
	} else {
		afterInitCallback();
	}
	return;
}

function addToToolbarIfNotPresent(localTinymcesetup, toolBarName) {
  while (localTinymcesetup.toolbar.length < 2) localTinymcesetup.toolbar.push('');
	if (localTinymcesetup.toolbar[1].indexOf(toolBarName) === -1) {
		localTinymcesetup.toolbar[1] = localTinymcesetup.toolbar[1] + toolBarName;
	}
}

function complete2ndToolbar(localTinymcesetup) {
	addToToolbarIfNotPresent(localTinymcesetup, localTinymcesetup.toolbar[1]);
}

function addToMenuIfNotPresent(localTinymcesetup, menuName) {
	if (localTinymcesetup.menu.insert.items.indexOf(menuName) === -1) {
		localTinymcesetup.menu.insert.items = localTinymcesetup.menu.insert.items + menuName;
	}
}

function loadVideo(videoId, videoData) {
	var data = videoData.split(",");
	var id = data[0];
	var filename = data[1];
	var extension = data[2];
	openMedia(id, filename, extension);
}

// Uploads files dropped or pasted into a text field to the Gallery; the upload inserts them into the field.
// Returns false if the field's Gallery upload widget isn't initialised.
function uploadGalleryFile(files, ed) {
	var fieldEditing = getFieldIdFromTextFieldId(ed.id);
	var $galleryUpload = $('#fromLocalComputerToGallery_' + fieldEditing);
	if (!$galleryUpload.data('blueimp-fileupload')) {
		return false;
	}
	$galleryUpload.fileupload('add', { files: files });
	return true;
}

var LOCAL_IMAGE_PASTE_WRAPPERS = ['HTML', 'HEAD', 'BODY', 'META', 'DIV', 'SPAN', 'P', 'BR'];

function _hasRSpaceMarkup(element) {
	return Array.from(element.attributes).some(function (attr) {
		return attr.name === 'class' || attr.name === 'id' || attr.name.indexOf('data-') === 0;
	});
}

function getSingleImagePasteFile(clipboardData) {
	if (!clipboardData) {
		return null;
	}
	var files = Array.from(clipboardData.files || []);
	if (!files.length && clipboardData.items) {
		files = Array.from(clipboardData.items)
			.filter(function (item) { return item.kind === 'file'; })
			.map(function (item) { return item.getAsFile(); })
			.filter(Boolean);
	}
	return files.length === 1 && /^image\//.test(files[0].type) ? files[0] : null;
}

// TinyMCE removes the paste bin and restores the caret before it processes the bin's content.
function isPhotosPasteBin(pending) {
	return !pending.pasteBin.isConnected && isSingleLocalImage(pending.pasteBin);
}

// Windows Photos can supply HTML containing only an image pointed at a local file.
function isSingleLocalImage(fragment) {
	var images = fragment.querySelectorAll('img');
	if (images.length !== 1 || !/^file:/i.test((images[0].getAttribute('src') || '').trim())
			|| fragment.textContent.trim()) {
		return false;
	}
	return Array.from(fragment.querySelectorAll('*')).every(function (element) {
		return !_hasRSpaceMarkup(element)
			&& (element === images[0] || LOCAL_IMAGE_PASTE_WRAPPERS.indexOf(element.nodeName) !== -1);
	});
}

//Handles Dnd into text editor using jqueryFileUpload plugin for chem
function uploadChemFile(event, ed) {
	if (event.dataTransfer) {
		let files = event.dataTransfer.files;
		// fetch accepted extensions
		$.ajax({
			url: "/chemical/ajax/supportedFileTypes",
			success: function (data) {
				let allowed_extensions = data.data, extension = null;

				files = Array.from(files);
				let allowed_files = files.filter(file => allowed_extensions.includes(file.name.split('.').pop()));
				let removed_files = files.filter(file => !allowed_extensions.includes(file.name.split('.').pop()));

				if (removed_files.length) {
					RS.confirm(RS.msg("legacyjs.workspace.coreEditor.chemFileIncompatibleExtension", removed_files.length, removed_files.map(f => `<li>${RS.escapeHtml(f.name)}</li>`).join('')), 'error', 5000 + removed_files.length * 1000);
				}
				if (allowed_files.length) {
					var fieldEditing = getFieldIdFromTextFieldId(ed.id);
					$(`#fromLocalComputerToChem_${fieldEditing}`).fileupload('add', { files: allowed_files });
				}
			}
		});
	}
}

function showFieldHint($fieldName, message) {
	$fieldName.find('.fieldHint')
		.html(message)
		.toggle(message !== "");
}

function hideFieldHint($fieldName, message) {
	showFieldHint($fieldName, "");
}

/* looks to see for file upload if a link is selected, if this is the case
 * then fileupload will use this same link.
 * result = 0 no link selected
 * result = -1 more than one links selected
 * result = any number id attachment selected. */
function checkSelection(ed) {
	var result = "0";
	var contentSelection = ed.selection.getContent();
	if (contentSelection != "") {
		var initAttach = contentSelection.indexOf("<a id=");
		var endAttach = contentSelection.indexOf("</a>");

		//if it find more than one occurrence of link it returns -1
		if (initAttach != -1) {
			if (contentSelection.match(/<a id=/g).length > 1) {
				result = -1;
			} else {
				var attachElement = $(contentSelection.substr(initAttach, endAttach + 2));
				result = $(attachElement).attr('id');
			}
		}
	}
	return result;
}

function getAccessToken(integration) {
	var accessToken = null;
	$.each(integration.options, function (k, v) {

		if (k === 'ACCESS_TOKEN')
			accessToken = 'Bearer ' + v;
	});
	return accessToken;
}
