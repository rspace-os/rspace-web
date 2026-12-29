import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { createContext, runInContext } from "node:vm";
import { describe, expect, it } from "vitest";

type DragOverEvent = {
  target: unknown;
  preventDefault: () => void;
  stopPropagation: () => void;
  originalEvent: { defaultPrevented: boolean; dataTransfer: { dropEffect: string } };
};

const uploaderScript = () =>
  readFileSync(resolve(__dirname, "../../../scripts/pages/gallery/galleryFileUpload.js"), "utf8");

function loadDragOverHandler(): (event: DragOverEvent) => void {
  const document = {};
  const handlers: Record<string, (event: DragOverEvent) => void> = {};
  const jquery = (value: unknown) => {
    if (value === document) {
      return {
        on: (eventName: string, handler: (event: DragOverEvent) => void) => {
          handlers[eventName] = handler;
        },
      };
    }
    return { is: () => false, parent: () => ({ is: () => false }) };
  };

  const context = createContext({ $: jquery, document });
  runInContext(uploaderScript(), context);
  runInContext(
    `markAreaDroppable = function () {};
     _resetAreaCleanupTimeout = function () {};
     initDragDropAreaHandling(".field", function () {}, function () {});`,
    context,
  );

  const dragover = handlers.dragover;
  if (!dragover) throw new Error("dragover handler was not registered");
  return dragover;
}

function dragOverEvent(defaultPrevented: boolean): DragOverEvent {
  return {
    target: {},
    preventDefault: () => {},
    stopPropagation: () => {},
    originalEvent: { defaultPrevented, dataTransfer: { dropEffect: "copy" } },
  };
}

describe("galleryFileUpload document dragover handler", () => {
  it("keeps the dropEffect of an inner drop target that accepted the drag", () => {
    const event = dragOverEvent(true);
    loadDragOverHandler()(event);
    expect(event.originalEvent.dataTransfer.dropEffect).toBe("copy");
  });

  it("refuses drops outside the legacy drop area when nothing accepted the drag", () => {
    const event = dragOverEvent(false);
    loadDragOverHandler()(event);
    expect(event.originalEvent.dataTransfer.dropEffect).toBe("none");
  });
});

type UploadResult = { data: unknown; errorMsg?: { errorMessages: Array<string> }; chemistryRejected?: boolean };
type UploaderOptions = {
  add: (e: unknown, data: unknown) => void;
  done: (e: unknown, data: { result: UploadResult }) => void;
  stop: (e: unknown) => void;
};
type Toast = { message: string; variant: string; duration: number };

function loadUploader(): { uploader: UploaderOptions; toasts: Array<Toast> } {
  const toasts: Array<Toast> = [];
  let uploader: UploaderOptions | undefined;
  const jquery = () => ({
    on: () => {},
    fileupload: (options: UploaderOptions) => {
      uploader = options;
    },
  });
  const noop = () => {};
  const context = createContext({
    $: jquery,
    document: {},
    console: { log: noop, info: noop },
    RS_MAX_FILE_SIZE: 1000,
    RS: {
      msg: (key: string, ...args: Array<unknown>) => [key, ...args].join(":"),
      humanFileSize: (size: number) => `${size} B`,
      confirm: (message: string, variant: string, duration: number) => {
        toasts.push({ message, variant, duration });
      },
    },
    getValidationErrorString: (errors: { errorMessages: Array<string> }) => errors.errorMessages.join(", "),
    progressBar: { show: noop, hide: noop, message: noop, showMessageOnly: noop, showProgress: noop },
  });
  runInContext(uploaderScript(), context);
  runInContext(
    `setUpFileUpload({ url: "/upload", fileChooserId: "#file", cancelButtonId: "#cancel", progressFunction: progressBar });`,
    context,
  );
  if (!uploader) throw new Error("file upload was not set up");
  return { uploader, toasts };
}

function addFiles(uploader: UploaderOptions, names: Array<string>, size = 1) {
  const originalFiles = names.map((name) => ({ name, size }));
  for (const file of originalFiles) {
    uploader.add({}, { files: [file], originalFiles, submit: () => ({ abort: () => {} }) });
  }
}

const uploaded: UploadResult = { data: { name: "colchicine.mol" } };
const chemistryRejected: UploadResult = {
  data: null,
  errorMsg: { errorMessages: ["amine.rdf was not added"] },
  chemistryRejected: true,
};
const otherError: UploadResult = { data: null, errorMsg: { errorMessages: ["Save action failed"] } };

const countToasts = (toasts: Array<Toast>) =>
  toasts.filter((toast) => toast.variant === "success").map((toast) => toast.message);

describe("galleryFileUpload uploaded-count toast", () => {
  it("is not shown when chemistry rejections alone made the count zero", () => {
    const { uploader, toasts } = loadUploader();
    addFiles(uploader, ["amine.rdf"]);
    uploader.done({}, { result: chemistryRejected });
    uploader.stop({});

    expect(countToasts(toasts)).toEqual([]);
    expect(toasts).toEqual([{ message: "amine.rdf was not added", variant: "error", duration: 8000 }]);
  });

  it.each([
    ["rejected file first", [chemistryRejected, uploaded]],
    ["rejected file last", [uploaded, chemistryRejected]],
  ])("counts the uploaded file in a mixed drop (%s)", (_, results) => {
    const { uploader, toasts } = loadUploader();
    addFiles(uploader, ["a", "b"]);
    for (const result of results) uploader.done({}, { result });
    uploader.stop({});

    expect(countToasts(toasts)).toEqual(["legacyjs.gallery.filesUploaded:1"]);
  });

  it("counts a second drop that starts before the first drop's rejection stops", () => {
    const { uploader, toasts } = loadUploader();
    addFiles(uploader, ["amine.rdf"]);
    uploader.done({}, { result: chemistryRejected });
    addFiles(uploader, ["colchicine.mol"]);
    uploader.done({}, { result: uploaded });
    uploader.stop({});

    expect(countToasts(toasts)).toEqual(["legacyjs.gallery.filesUploaded:1"]);
  });

  it("keeps an overlapping drop's upload when the other drop's rejection resets the uploader", () => {
    const { uploader, toasts } = loadUploader();
    addFiles(uploader, ["colchicine.mol"]);
    addFiles(uploader, ["amine.rdf"]);
    uploader.done({}, { result: uploaded });
    uploader.done({}, { result: chemistryRejected });
    uploader.stop({});

    expect(countToasts(toasts)).toEqual(["legacyjs.gallery.filesUploaded:1"]);
  });

  it("is not shown for a rejected drop after a selection the size check refused", () => {
    const { uploader, toasts } = loadUploader();
    addFiles(uploader, ["huge.mol"], 5000);
    addFiles(uploader, ["amine.rdf"]);
    uploader.done({}, { result: chemistryRejected });
    uploader.stop({});

    expect(countToasts(toasts)).toEqual([]);
  });

  it("still shows zero uploaded for an unrelated failure after a rejected drop", () => {
    const { uploader, toasts } = loadUploader();
    addFiles(uploader, ["amine.rdf"]);
    uploader.done({}, { result: chemistryRejected });
    uploader.stop({});
    addFiles(uploader, ["notes.txt"]);
    uploader.done({}, { result: otherError });
    uploader.stop({});

    expect(countToasts(toasts)).toEqual(["legacyjs.gallery.filesUploaded:0"]);
  });
});
