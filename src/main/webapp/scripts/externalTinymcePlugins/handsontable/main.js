/**
 * Script loaded inside Handsontable tinymce plugin dialog 
 */

var activeEditor;
var CONTEXT_MENU = ["row_above", "row_below", "col_left", "col_right", "remove_row", "remove_col", "---------", "undo", "redo"];

var hotDialog = {
	hot: null,
	init: function (ed) {
		var nodeTableData = null;
		var calcTableData = null;
		var $node = $(ed.selection.getNode());
		if ($node.hasClass("rsCalcTableDiv")) {
			nodeTableData = $node.data('tabledata');
			calcTableData = nodeTableData.data;
		}

		var container = document.getElementById('hotTableDiv');

		function resizeDialogCallback(resizeAgainAfterRender) {
			setTimeout(function () {
				tinymceDialogUtils.resizeDialogToContent(activeEditor, $('.wtHider:first'), 50, 240);
				hotDialog.hot.render();
				if (resizeAgainAfterRender) {
					tinymceDialogUtils.resizeDialogToContent(activeEditor, $('.wtHider:first'), 50, 240);
				}
			}, 0);
		}

		hotDialog.hot = new Handsontable(container, {
			data: calcTableData,
			rowHeaders: true,
			colHeaders: true,
			contextMenu: CONTEXT_MENU,
			formulas: true,
			minRows: 8,
			minCols: 12,
			renderAllRows: true,
		});

		hotDialog.hot.addHook('afterCreateCol', resizeDialogCallback);
		hotDialog.hot.addHook('afterCreateRow', resizeDialogCallback);
		hotDialog.hot.addHook('afterRemoveCol', resizeDialogCallback);
		hotDialog.hot.addHook('afterRemoveRow', resizeDialogCallback);
		resizeDialogCallback(true);

		$('#addColumnLink').click(function () {
			if (!hotDialog.insertInProgress) {
				hotDialog.hot.alter('insert_col');
			}
		});
		$('#addRowLink').click(function () {
			if (!hotDialog.insertInProgress) {
				hotDialog.hot.alter('insert_row');
			}
		});
	},

	insert: function (ed) {
		// in case cell editor is active
		hotDialog.hot.deselectCell()
		var data = getDataFromHot();
		var dataAsHtml = convertHotToHtmlTable();

		// a second Insert while the request is in flight must not insert the table twice
		if (hotDialog.insertInProgress) {
			return;
		}
		hotDialog.insertInProgress = true;
		// edits made while the request is pending would be lost when the dialog closes
		hotDialog.hot.updateSettings({ readOnly: true, contextMenu: false });
		var jqxhr = $.get("/fieldTemplates/ajax/calcTableLink", function (htmlTemplate) {
			var json = {
				data: data,
				tableHtml: dataAsHtml
			};
			var html = Mustache.render(htmlTemplate, json);
			if (html != "") {
				ed.execCommand('mceInsertContent', false, html);
			}
			// close mathjax dialog
			ed.windowManager.close();
		});
		jqxhr.always(function () {
			hotDialog.insertInProgress = false;
		});
		jqxhr.fail(function () {
			hotDialog.hot.updateSettings({ readOnly: false, contextMenu: CONTEXT_MENU });
			tinymceDialogUtils.showErrorAlert(tinymceDialogUtils.msg("legacyjs.tinymce.handsontable.insertFailed"));
		});
	},
};

function convertHotToHtmlTable() {
	var data = hotDialog.hot.getData();
	var html = "";
	var rowCount = 0;
	var colHeaders = hotDialog.hot.getColHeader();

	// add header row
	var headerRow = "";
	$.each(colHeaders, function (i, cell) {
		headerRow += "<th scope='col'>" + cell + "</th>";
	});
	html += "<thead><tr><th></th>" + headerRow + "</th></thead>";

	$.each(data, function () {
		var rowHeader = hotDialog.hot.getRowHeader(rowCount);
		var row = "<th scope='row'>" + rowHeader + "</th>";
		var colCount = 0;
		$.each(this, function (i, cell) {
			var cellRef = colHeaders[colCount] + rowHeader;
			var cellValue = cell == null ? '' : getCalculatedHotCellValue(cellRef);
			row += "<td>" + cellValue + "</td>";
			colCount++;
		})
		html += "<tr>" + row + "</tr>";
		rowCount++;
	})

	var tableHtml = "<table class='rsCalcTable'>" + html + "</table>";
	return tableHtml;
}

function getCalculatedHotCellValue(cellRef) {
	var value;
	try {
		value = hotDialog.hot.plugin.helper.cellValue(cellRef);
	} catch (e) {
		value = e.message;
	}
	return value;
}

function getDataFromHot() {
	var rawData = hotDialog.hot.getData();
	var jsonData = JSON.stringify({ data: rawData, settings: 'dummy' });
	return jsonData;
}

$(document).ready(function () {
	activeEditor = parent.tinymce.activeEditor;

	hotDialog.init(activeEditor);
	activeEditor.handsonDialog = hotDialog;
});
