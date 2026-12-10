---
status: accepted
---

# Plan references in exports and deposit metadata

## Context

A researcher can tick data management plans in the export dialog's repository step. Until
RSDEV-1696 those plans reached only Zenodo's single plan slot, and only for DMPtool, DMPonline and
Argos plans. Someone who downloaded the exported archive could not see which plans it belonged to.

PR 1600 moved the repository connectors (the `*RSpaceRepository` classes) and the shared deposit
metadata class into rspace-web, so this change also changes the connector interface. The Java
clients that the connectors call are still separate libraries, and this change does not touch them.

## Decision

`PlanReferenceResolver` turns the ticked plans into a title, a platform name and an identifier,
once per export request. The manifest, the RO-Crate file and the deposit metadata all use that one
list.

### Identifier rule

1. For DMPtool, DMPonline, DMP Assistant and Argos plans, the identifier read from the plan's
   stored file.
2. Otherwise the plan's stored DOI link.
3. Otherwise the stored plan link.
4. A bare DOI (`10.<digits>/<rest>`) becomes `https://doi.org/<value>`.
5. A value that is not an http or https address with a host is skipped and the next source is
   tried. Internal hostnames, such as a self-hosted DSW, are kept.

The identifier is kept as the platform published it. A plan without a DOI or ARK is identified
by its API address on DMPonline and DMP Assistant, as their code intends ("if no DOI then use the
URL for the API's 'show' method" in DMP Assistant's plan presenter). The plan page that removing
`/api/` would give opens only for the plan's owner and collaborators, so it is no more useful to a
reader and is not the published identifier.

A plan with no identifier is still listed by title and platform.

### Manifest

Three numbered lines per plan, counting from 1 in the order of the user's plans:

```
DMP 1 identifier:https://doi.org/10.48321/D1X
DMP 1 platform:DMPTool
DMP 1 title:Soil sampling plan
```

A missing identifier or unknown platform has no line. Line breaks in a title become spaces.

### RO-Crate

No standard defines how an RO-Crate refers to a data management plan. Each plan is a schema.org
`CreativeWork` with a local id `#dmp-<n>` (the manifest's number), `additionalType`
`OutputManagementPlan` (DataCite's type name for a plan), `name`, and `identifier` and `url` when
it has one. Each distinct platform is an `Organization` with id `#dmp-platform-<DMPSource>`, linked
as the plan's `publisher`. The root dataset lists the plans with `subjectOf`.

Local ids are used because two plans can share one link, for example after a DMPonline re-import.

### Deposit metadata

The deposit metadata carries a typed list, `dmpIdentifiers`, holding the identifier of every
ticked plan as the platform published it, in the order of the user's plans. Plans without an
identifier are left out, so the list can be empty but is never null. It replaces the earlier
`dmpIdentifiers` text entry and the single `dmpDoi` slot. Both deposit routes, archive export and
PDF or Word export, fill it in the same place.

Each connector decides how to send the list. Shared code holds no repository-specific rule.
Repeats are sent as they are: two ticked plans with the same link send that link twice.

| Repository | Field | One entry per plan link | Link sent |
| --- | --- | --- | --- |
| Zenodo | `related_identifiers` | relation `isDocumentedBy`, type `publication-datamanagementplan`, before the RAiD | `/api/v1` and `/api/v2` removed |
| Dataverse and Borealis | Other References | plain text, after the RAiD | As published |
| Dryad | `relatedWorks` | relationship `data_management_plan`; type `DOI` when the link's host is one of the `deposit.doi.hosts` setting (default `doi.org`, `dx.doi.org`), otherwise `URL` | As published |
| Figshare | `related_materials` | relation `IsDocumentedBy`; type `DOI` when the link's host is one of the `deposit.doi.hosts` setting, otherwise `URL` | The bare DOI for type `DOI`, otherwise as published |
| Digital Commons Data | `related_links`, added to the draft after the file is uploaded | relation `related_to`, source type `dataset` | As published |

Zenodo gets the plan page, not the API address, for a DMPonline or DMP Assistant plan without a
DOI, so its connector removes `/api/v1` and `/api/v2` from each link. Every other connector sends
the link exactly as published. With no plan links, each connector's request is the same as before
this change. RSpace no longer limits Zenodo to one plan.

Digital Commons Data takes related links through a separate call per link, so a link can be
refused after the deposit itself has succeeded. A link that cannot be attached does not fail the
deposit. The other links are still tried, and the researcher is told how many plan links could
not be added, so they can add them to the dataset by hand.

## Consequences

- Plans appear only on exports that go to a repository. The export dialog sends ticked plans only
  with a deposit.
- Zenodo now receives an Argos DOI as a link, and a plan link for DMP Assistant and DSW plans,
  where it received nothing before.
- One Zenodo export carries two addresses for the same DMPonline or DMP Assistant plan without a
  DOI: the export file (manifest and RO-Crate) holds the link as published, its API address, and
  Zenodo receives the plan page.
- Digital Commons Data's relation `related_to` and source type `dataset` were taken from public
  datasets and have not been confirmed by a real deposit. If Digital Commons Data refuses them, the
  deposit still succeeds but every plan link is reported as not added.
- None of the repository mappings has yet been confirmed by a real deposit.
- Ticking plans makes the export request read their small stored files before it answers.
- A plan's stored links are not refreshed, so a plan registered after import keeps its old link.
