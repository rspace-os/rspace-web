/**
 * snippet creation common for notebook and structuredDocument
 */
var snippetDialog = {

	init: function () {
		var selectedContent = parent.tinymce.activeEditor.selection.getContent();
		$("#snippet_name").val("");
		$("#snippet_name").removeAttr("disabled");
		$('#snippet_content').html(selectedContent);
	},

	saveSnippet: function (ed) {
		var snippetName = $("#snippet_name").val();
		var snippetContent = $("#snippet_content").html();

		if (snippetName === "") {
			apprise(RS.msg("legacyjs.tinymce.snip.nameRequired"));
			return;
		}

		if (snippetContent === "") {
			apprise(RS.msg("legacyjs.tinymce.snip.noContentSelected"));
			return;
		}

		var url = "/snippet/create";
		var fieldId = ed.id.split("_")[1];
		var data = {
			snippetName: snippetName,
			content: snippetContent,
			fieldId: fieldId
		};

		// a second Create while the request is in flight must not create the snippet twice
		if (snippetDialog.saveInProgress) {
			return;
		}
		snippetDialog.saveInProgress = true;
		// a name typed while the request is pending would be lost when the dialog closes
		$("#snippet_name").prop("readOnly", true);

		var jxqr = $.post(url, data, function (result) {
			if (result.errorMsg !== null) {
				apprise(RS.msg(result.errorMsg.key, ...result.errorMsg.arguments));
			} else {
				RS.confirm(RS.msg(result.data.key, ...result.data.arguments), "success", 3000, null, null);
				ed.windowManager.close();
			}
		});
		jxqr.fail(function () {
			tinymceDialogUtils.showErrorAlert(RS.msg("legacyjs.tinymce.snip.createFailed"));
		});
		jxqr.always(function () {
			snippetDialog.saveInProgress = false;
			$("#snippet_name").prop("readOnly", false);
		});
	},
};

$(document).ready(function (e) {
	snippetDialog.init();

	// listen for create button click
	tinymceDialogUtils.onEditorEvent('snippet-create', function () {
		if(parent && parent.tinymce) {
			snippetDialog.saveSnippet(parent.tinymce.activeEditor);
		}
	});
});