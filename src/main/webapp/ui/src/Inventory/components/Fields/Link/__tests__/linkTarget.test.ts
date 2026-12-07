import { describe, expect, it, test } from "vitest";
import type { GalleryFile } from "@/eln/gallery/useGalleryListing";
import { filestoreTargetOf, isSameFilestoreTarget, isSelfLink, validateTarget } from "../linkTarget";

describe("validateTarget", () => {
  test("accepts all inventory prefixes, including sample templates", () => {
    for (const globalId of ["SA9", "SS9", "IC9", "IN9", "IT9"]) {
      expect(validateTarget(globalId, "SA1").ok, `${globalId} accepted`).toBe(true);
    }
  });

  test("accepts ELN prefixes", () => {
    for (const globalId of ["SD9", "NB9", "GL9"]) {
      expect(validateTarget(globalId, "SA1").ok, `${globalId} accepted`).toBe(true);
    }
  });

  test("accepts an instrument template target", () => {
    expect(validateTarget("NT7", "SA42").ok).toBe(true);
  });

  test("rejects an instrument template self link", () => {
    expect(validateTarget("NT7", "NT7").ok).toBe(false);
  });

  test("rejects unsupported prefixes", () => {
    const { ok, reason } = validateTarget("GF9", "SA1");
    expect(ok).toBe(false);
    expect(reason).toBe("inventory:fields.link.targetValidation.supportedType");
  });

  test("rejects malformed and empty ids as 'required'", () => {
    expect(validateTarget("", "SA1").reason).toBe("inventory:fields.link.targetValidation.required");
    expect(validateTarget("not-an-id", "SA1").reason).toBe("inventory:fields.link.targetValidation.required");
  });

  test("rejects self-links, ignoring any version suffix", () => {
    expect(validateTarget("SA1", "SA1").ok).toBe(false);
    expect(validateTarget("SA1v3", "SA1").ok).toBe(false);
  });

  test("rejects manually-typed version suffixes: versions are pinned via the clock", () => {
    const inventory = validateTarget("SA6v1", "SA1");
    expect(inventory.ok).toBe(false);
    expect(inventory.reason).toBe("inventory:fields.link.targetValidation.noVersionSuffix");
    const eln = validateTarget("SD7v2", "SA1");
    expect(eln.ok).toBe(false);
    expect(eln.reason).toBe("inventory:fields.link.targetValidation.noVersionSuffix");
    // the base id without a suffix remains valid
    expect(validateTarget("SA6", "SA1").ok).toBe(true);
  });
});

describe("isSelfLink", () => {
  test("matches only the same prefix and id", () => {
    expect(isSelfLink("SA1", "SA1")).toBe(true);
    expect(isSelfLink("SA1", "SS1")).toBe(false);
    expect(isSelfLink("SA1", "SA2")).toBe(false);
  });
});

const filestoreNode = { id: 12, name: "My S3", path: [] } as unknown as GalleryFile;

describe("filestoreTargetOf", () => {
  it("names the filestore and the path of a file inside a filestore", () => {
    const file = {
      id: null,
      name: "run.dat",
      path: [filestoreNode],
      remotePath: "/XRD/run.dat",
    } as unknown as GalleryFile;

    expect(filestoreTargetOf(file)).toEqual({
      target: { filestoreId: 12, remotePath: "/XRD/run.dat" },
      filestoreName: "My S3",
    });
  });

  it("gives the path in the server's form: one leading slash, no trailing one, inner slashes kept", () => {
    // a picked folder can end with a slash (SMB lists folders that way); the server stores the
    // link without it, so a re-picked folder must compare equal to the stored link
    const folder = {
      id: null,
      name: "runs",
      path: [filestoreNode],
      remotePath: "//XRD//runs/",
    } as unknown as GalleryFile;

    expect(filestoreTargetOf(folder)?.target.remotePath).toBe("/XRD//runs");
  });

  it("refuses the filestore itself", () => {
    expect(filestoreTargetOf(filestoreNode)).toBeNull();
  });

  it.each(["", "/", "//"])("refuses the filestore's root, given as %j, which the server refuses too", (remotePath) => {
    const root = { id: null, name: "My S3", path: [filestoreNode], remotePath } as unknown as GalleryFile;

    expect(filestoreTargetOf(root)).toBeNull();
  });

  it.each([" ", "/\u001f", "/data/./run.dat", "/data/..", "./run.dat"])(
    "refuses %j, which names no item the server can save",
    (remotePath) => {
      const file = { id: null, name: "x", path: [filestoreNode], remotePath } as unknown as GalleryFile;

      expect(filestoreTargetOf(file)).toBeNull();
    },
  );

  it.each(["/\u00a0", "/\ufeff"])("keeps %j, a name the server does not count as blank", (remotePath) => {
    const file = { id: null, name: "x", path: [filestoreNode], remotePath } as unknown as GalleryFile;

    expect(filestoreTargetOf(file)?.target.remotePath).toBe(remotePath);
  });

  it("keeps a name that only starts with a dot", () => {
    const hidden = {
      id: null,
      name: ".hidden",
      path: [filestoreNode],
      remotePath: "/data/.hidden",
    } as unknown as GalleryFile;

    expect(filestoreTargetOf(hidden)?.target.remotePath).toBe("/data/.hidden");
  });

  it("refuses a file of another Gallery section", () => {
    const gallerySubfolder = { id: 7, name: "Gels", path: [] };
    const local = { id: 5, name: "gel.png", globalId: "GL5", path: [gallerySubfolder] } as unknown as GalleryFile;

    expect(filestoreTargetOf(local)).toBeNull();
  });

  it("carries the item's own id when the listing gives one, for a file and for a folder", () => {
    const file = {
      id: 4711,
      nfsId: 4711,
      name: "run.dat",
      path: [filestoreNode],
      remotePath: "/XRD/run.dat",
    } as unknown as GalleryFile;
    // a folder has an id too (iRODS collection id) and can be listed with a trailing slash
    const folder = {
      id: 4712,
      nfsId: 4712,
      name: "XRD",
      path: [filestoreNode],
      remotePath: "/XRD/",
    } as unknown as GalleryFile;

    expect(filestoreTargetOf(file)?.target).toEqual({ filestoreId: 12, remotePath: "/XRD/run.dat", nfsId: 4711 });
    expect(filestoreTargetOf(folder)?.target).toEqual({ filestoreId: 12, remotePath: "/XRD", nfsId: 4712 });
  });

  it("leaves the id out when the listing gives none", () => {
    // S3, SFTP and SMB rows carry nfsId: null
    const file = {
      id: null,
      nfsId: null,
      name: "run.dat",
      path: [filestoreNode],
      remotePath: "/XRD/run.dat",
    } as unknown as GalleryFile;

    expect(filestoreTargetOf(file)?.target).not.toHaveProperty("nfsId");
  });
});

describe("isSameFilestoreTarget", () => {
  const stored = { filestoreId: 12, remotePath: "/XRD/run.dat", nfsId: 4711 };

  it("is true for the same filestore, path and id, and for no target on either side", () => {
    expect(isSameFilestoreTarget(stored, { ...stored })).toBe(true);
    expect(isSameFilestoreTarget(null, undefined)).toBe(true);
  });

  it("reads an absent id as a null one", () => {
    expect(
      isSameFilestoreTarget({ filestoreId: 12, remotePath: "/a" }, { filestoreId: 12, remotePath: "/a", nfsId: null }),
    ).toBe(true);
  });

  it.each([
    ["another filestore", { ...stored, filestoreId: 13 }],
    ["another path", { ...stored, remotePath: "/XRD/other.dat" }],
    ["another id", { ...stored, nfsId: 9 }],
    ["no id", { filestoreId: 12, remotePath: "/XRD/run.dat" }],
    ["no target", null],
  ])("is false against %s, in either order", (_case, other) => {
    expect(isSameFilestoreTarget(stored, other)).toBe(false);
    expect(isSameFilestoreTarget(other, stored)).toBe(false);
  });
});
