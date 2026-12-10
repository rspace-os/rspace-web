-- RSDEV-1852 / RSDEV-1843: read-only check to run before upgrading.
--
-- SMBJ file systems now read every filestore path from the share root, as browsing in the
-- Gallery always listed it. Before, downloads and the linked-documents lookup put a folder from
-- the server URL in front of the path: the part after the share when the URL path started with the
-- configured share (`project` in smb://host/share/project), otherwise the whole URL path (`project`
-- in smb://host/project with share `lab`). Filestores created by browsing hold share-root paths and
-- are fixed by the upgrade. A filestore whose path was typed by hand relative to that folder will
-- stop opening its files.
--
-- This lists every filestore on a pure SMBJ file system whose server URL gave such a folder, with
-- the folder and its document and Inventory link counts. RSpace cannot tell the two kinds of path
-- apart, so check the listed filestores by hand: open a few linked files from each, and recreate a
-- filestore through browsing if its links no longer open. The folder is worked out as the old
-- client did, so the share is matched case-sensitively. jcifs (SAMBA) file systems and other types
-- are not affected. MariaDB 10.5 or later.
WITH smbj AS (
  SELECT id, name, url,
    TRIM(BOTH '/' FROM REGEXP_REPLACE(url, '^[^:]+://[^/]*', '')) AS url_path,
    TRIM(LEADING '/' FROM
      REGEXP_SUBSTR(clientOptions, '(?m)(?<=^SAMBA_SHARE_NAME=).*')) AS share
  FROM NfsFileSystem
  WHERE clientType = 'SMBJ'
), with_folder AS (
  SELECT id, name, url, share,
    CASE
      WHEN BINARY LEFT(url_path, CHAR_LENGTH(share)) = BINARY share
        THEN TRIM(BOTH '/' FROM SUBSTRING(url_path, CHAR_LENGTH(share) + 1))
      ELSE url_path
    END AS folder
  FROM smbj
  WHERE share <> ''
)
SELECT f.id AS file_system_id, f.name AS file_system, f.url, f.share, f.folder,
  s.id AS filestore_id, s.name AS filestore, s.path, u.username AS owner, s.deleted,
  (SELECT COUNT(*) FROM NfsFieldLink l WHERE l.fileStore_id = s.id) AS document_links,
  (SELECT COUNT(*) FROM InventoryLink i WHERE i.filestore_id = s.id) AS inventory_links
FROM with_folder f
JOIN NfsFileStore s ON s.fileSystem_id = f.id
LEFT JOIN User u ON u.id = s.user_id
WHERE f.folder <> ''
ORDER BY f.id, s.id;
