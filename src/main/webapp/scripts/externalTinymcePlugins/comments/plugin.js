/**
 * Comments plugin
 * Author: fran
 * Date: 23/09/2015
 */
tinymce.PluginManager.add('comments', function (editor, url) {
	editor.addCommand('cmdComments', function () {
		// once a save starts, the dialog stays open until it settles, so a saved comment gets its marker
		// the header Close button and Escape are held too, so no way out of the dialog drops the save
		var saving = false;
		var dialog;
		var swallowEscape = function (e) {
			if (e.key === 'Escape') {
				e.preventDefault();
				e.stopPropagation();
			}
		};
		var setCloseHeld = function (held) {
			var dialogElement = document.querySelector('.tox-dialog');
			if (!dialogElement) {
				return;
			}
			var closeButton = dialogElement.querySelector('.tox-dialog__header .tox-button--icon');
			if (closeButton) {
				closeButton.disabled = held;
			}
			if (held) {
				dialogElement.addEventListener('keydown', swallowEscape, true);
			} else {
				dialogElement.removeEventListener('keydown', swallowEscape, true);
			}
		};
		var onSaveStart = function () {
			saving = true;
			dialog.block(RS.msg("legacyjs.workspace.documentEdit.saving"));
			setCloseHeld(true);
		};
		var onSaveEnd = function () {
			saving = false;
			setCloseHeld(false);
			dialog.unblock();
		};
		editor.on('comments-save-start', onSaveStart);
		editor.on('comments-save-end', onSaveEnd);
		dialog = editor.windowManager.openUrl({
			title: RS.msg("legacyjs.tinymce.comments.title"),
			url: RS.withCacheVersion(url + '/iframe.html'),
			width: 550,
			height: 460,
			buttons: [
				{ 
					text: RS.msg("legacyjs.common.cancel"),
					type: 'custom',
					name: 'cancel' 
				},
				{
					text: RS.msg("legacyjs.tinymce.comments.addComment"),
					type: 'custom',
					name: 'submit',
					primary: true
				}
			],
			onAction: function(api, button) {
				if (saving) {
					return;
				}
				if(button.name === 'cancel') {
					editor.execCommand("cmdConfirmCancel");
				} else if(button.name == 'submit') {
					editor.fire('comments-insert');
				}
			},
			onClose: function () {
				editor.off('comments-save-start', onSaveStart);
				editor.off('comments-save-end', onSaveEnd);
			}
		});
	});

	editor.ui.registry.addButton('comments', {
		icon: "comment",
		tooltip: RS.msg("legacyjs.tinymce.comments.insertComment"),
		onAction: function () { editor.execCommand("cmdComments"); },
		stateSelector: 'img.commentIcon'
	});

	editor.ui.registry.addMenuItem('optComments', {
		text: RS.msg("legacyjs.tinymce.comments.comment"),
		icon: "comment",
		onAction: function () { editor.execCommand("cmdComments"); },
	});

  if(!window.insertActions) window.insertActions = new Map();
  window.insertActions.set("optComments", {
    text: RS.msg("legacyjs.tinymce.comments.comment"),
    icon: 'comment',
    action: () => {
      editor.execCommand('cmdComments');
    },
  });
});
