/**
 * utility class for methods that we use across tinymce plugins
 */
var tinymceDialogUtils = {
  msg: function () {
    var args = Array.prototype.slice.call(arguments);
    try {
      if (window.RS && window.RS.msg) {
        return window.RS.msg.apply(window.RS, args);
      }
      if (window.parent && window.parent.RS && window.parent.RS.msg) {
        return window.parent.RS.msg.apply(window.parent.RS, args);
      }
    } catch (e) {
      return args[0];
    }
    return args[0];
  },

  /**
   * if the relative url of this file contains something before 'scripts' element, 
   * this method will return that first part of the url.
   * i.e. if rspace is deployed at server.com/rspace then the method should return '/rspace'
   */
  getContextPath: function (path) {
    var pathname = path || window.location.pathname;
    var pathElements = pathname.split("/");
    var contextPath = "";
    for (var i = 1; pathElements[i] !== "scripts"; i++) {
      contextPath += "/" + pathElements[i];
    };
    return contextPath;
  },

  showErrorAlert: function (text) {
    alert(text);
  },

  /**
   * Listens for `name` on the parent's active editor, replacing the handler an earlier open of
   * this dialog registered. Each open runs in a new iframe realm, and a stale handler would keep
   * that closed realm alive. Only this dialog's own callback is removed, so other listeners for
   * `name` stay. Returns the editor, or null when there is no parent TinyMCE editor.
   */
  onEditorEvent: function (name, fn) {
    if (!parent || !parent.tinymce || !parent.tinymce.activeEditor) return null;
    var ed = parent.tinymce.activeEditor;
    // Allocated in the parent realm, so the editor never references this iframe's Object.prototype.
    var owned = ed.__rsDialogHandlers || (ed.__rsDialogHandlers = parent.Object.create(null));
    if (owned[name]) ed.off(name, owned[name]);
    owned[name] = fn;
    ed.on(name, fn);
    // Best effort: where pagehide does not fire on removal, the next open still replaces fn.
    window.addEventListener('pagehide', function (event) {
      // a page kept in the back/forward cache may be restored with the dialog still open
      if (event.persisted) return;
      if (owned[name] === fn) {
        ed.off(name, fn);
        delete owned[name];
      }
    });
    return ed;
  },

  resizeDialogToContent: function (activeEditor, $content, extraWidth, extraHeight) {
    var extraWidth = extraWidth || 50;
    var extraHeight = extraHeight || 160;

    var dialogWindow = $(window.parent.document.body).find('.tox-dialog');

    var newWidth = $content.width() + extraWidth;
    var newHeight = $content.height() + extraHeight;

    var maxWidth = $(parent.window).width() - 100;
    if (newWidth > maxWidth) {
      newWidth = maxWidth;
    }
    var maxHeight = $(parent.window).height() - 100;
    if (newHeight > maxHeight) {
      newHeight = maxHeight;
    }
    resizeTo(dialogWindow, newWidth, newHeight);
  }
};

function resizeTo(el, width, height) {
  el.css("width", width);
  el.css("height", height);
  el.css("max-width", width);
  el.css("max-height", height);
}
