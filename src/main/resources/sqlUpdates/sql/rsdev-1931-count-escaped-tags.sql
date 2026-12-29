-- RSDEV-1931: read-only count of tags stored escaped before RSDEV-1871.
-- Run on a copy of production before releasing the unescape-stored-tags changeset.
-- "multiply_escaped_rows" need more than one decoding pass: an escaped entity whose own
-- ampersand was escaped again (&amp;amp;, &amp;#039;, &amp;#034;). Either column may be null.
select 'StructuredDocument' as source,
       count(*) as escaped_rows,
       coalesce(sum(coalesce(docTag, '') regexp '&amp;(amp|#039|#034);'
                    or coalesce(tagMetaData, '') regexp '&amp;(amp|#039|#034);'), 0) as multiply_escaped_rows
from StructuredDocument
where docTag regexp '&(amp|#039|#034);' or tagMetaData regexp '&(amp|#039|#034);'
union all
select 'Folder',
       count(*),
       coalesce(sum(coalesce(docTag, '') regexp '&amp;(amp|#039|#034);'
                    or coalesce(tagMetaData, '') regexp '&amp;(amp|#039|#034);'), 0)
from Folder
where docTag regexp '&(amp|#039|#034);' or tagMetaData regexp '&(amp|#039|#034);';
