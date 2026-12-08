var commentsDialog = {
	/**
	 * Gets comments from the server.
	 */
	getComments: function (fieldId, commentId, revision) {
		var data = {
			commentId: commentId,
			revision: revision
		};

		//Getting previous comments from the server
		var jxqr = $.get("/workspace/editor/structuredDocument/getComments", data,
			function (result) {
				var commentRowTemplate = $('#commentRowTemplate').html();
				$.each(result, function (i, val) {
					var commentRow = Mustache.render(commentRowTemplate,
						{ user: val.lastUpdater, date: val.formatDate, comment: val.itemContent });
					$('#tablecomments').append(commentRow);
				});
			});
		jxqr.fail(function () {
			tinymceDialogUtils.showErrorAlert(RS.msg("legacyjs.tinymce.comments.getFailed"));
		});
	},

	init: function (ed) {
		// focus input
		$("#commentText").focus();
		
		var fieldId = parent.tinymce.activeEditor.id.split("_")[1];
		$('.fieldIdComment').attr("data-id", fieldId);

		var node = ed.selection.getNode();

		//Checks if <img class="commentIcon" /> already exists.
		if ((node.nodeName = "IMG") && (node.getAttribute("class") == "commentIcon")) {
			// Marks as previous comment on the dialog.htm
			$('#commentText').attr("class", "previousComment");

			// Add commentId to dialog.htm
			var commentId = node.getAttribute("id");
			$('.commentIdComment').attr("data-id", commentId);

			// Function getComments to retrieve previous comments from the server.
			commentsDialog.getComments(fieldId, commentId, null);
		}
	},

	insert: function (ed) {
		// a second Save while the requests are in flight must not write the comment twice
		if (commentsDialog.saveInProgress) {
			return;
		}
		var prefix = tinymceDialogUtils.getContextPath();

		var fieldId = $('.fieldIdComment').attr("data-id");
		var $commentText = $('#commentText');
		var comment = $commentText.val();
		var typeComment = $commentText.attr("class");
		// text typed after Save would be lost when the dialog closes, so keep it read-only until the
		// requests settle; each opening loads a fresh dialog document, so it starts editable
		// the plugin blocks the dialog while saving, so Cancel cannot drop a saved comment's marker
		var saveFinished = function () {
			commentsDialog.saveInProgress = false;
			$commentText.prop("readOnly", false);
			ed.fire('comments-save-end');
		};
		commentsDialog.saveInProgress = true;
		$commentText.prop("readOnly", true);
		ed.fire('comments-save-start');

		//If is a newComment it should insert a new <img class="commentIcon" /> on the text
		if (typeComment == "newComment") {

			var formdata = {
				fieldId: fieldId,
				comment: comment
			};
			var imageURL = prefix.concat('/images/commentIcon.gif');
			// fetch the template before saving, so a failed fetch leaves no saved comment behind
			$.get("/fieldTemplates/ajax/commentLink").done(function (htmlTemplate) {
				var jxqr = $.post(prefix.concat("/workspace/editor/structuredDocument/insertComment"), formdata,
					function (data) {
						if (data.data != null) {
							var html = Mustache.render(htmlTemplate, { id: data.data, imageURL: imageURL });
							if (html != "") {
								ed.execCommand('mceInsertContent', false, html);
							}
							// closing the dialog removes its frame, so close only after the last request
							ed.windowManager.close();
						} else {
							if (data.errorMsg.errorMessages.length) {
								tinymceDialogUtils.showErrorAlert(data.errorMsg.errorMessages.join(' '));
							}
						}
					});
				jxqr.fail(function () {
					tinymceDialogUtils.showErrorAlert(RS.msg("legacyjs.tinymce.comments.insertFailed"));
				});
				jxqr.always(saveFinished);
			}).fail(function () {
				saveFinished();
				tinymceDialogUtils.showErrorAlert(RS.msg("legacyjs.tinymce.comments.insertFailed"));
			});

		} else {
			var commentId = $('.commentIdComment').attr("data-id");
			var data = {
				fieldId: fieldId,
				commentId: commentId,
				comment: comment
			};
			var jxqr = $.post(prefix.concat("/workspace/editor/structuredDocument/addComment"), data,
				function (data) {
					if (data.data != null) {
						ed.windowManager.close();
					} else {
						if (data.errorMsg.errorMessages.length) {
							tinymceDialogUtils.showErrorAlert(data.errorMsg.errorMessages.join(' '));
						}
					}
				});
			jxqr.fail(function () {
				tinymceDialogUtils.showErrorAlert(RS.msg("legacyjs.tinymce.comments.addFailed"));
			});
			jxqr.always(saveFinished);
		}
	}
};

$(document).ready(function (e) {
	commentsDialog.init(parent.tinymce.activeEditor);

	// listen for insert button click
	tinymceDialogUtils.onEditorEvent('comments-insert', function () {
		if(parent && parent.tinymce) {
			commentsDialog.insert(parent.tinymce.activeEditor);
		}
	});
});
