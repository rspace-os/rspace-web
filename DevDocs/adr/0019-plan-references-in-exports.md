---
status: accepted
---

# Plan references in exports and deposit metadata

## Context

A researcher can tick data management plans in the export dialog's repository step. Until
RSDEV-1696 those plans reached only Zenodo's single plan slot, and only for DMPtool, DMPonline and
Argos plans. Someone who downloaded the exported archive could not see which plans it belonged to.

Repository connectors live outside rspace-web until PR 1600 moves them in, so this change avoids
touching the connector interface.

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

Every repository receives the identifiers of all ticked plans as a JSON list of links in the
`otherProperties` entry `dmpIdentifiers`. This entry is the contract for the later connector
change. No connector reads it yet. When exactly one plan is ticked, the single `dmpDoi` slot is
also filled. On a Zenodo deposit that slot has `/api/v1` removed, as it had before this change,
so Zenodo behaves as before. The list is never changed.

Zenodo still refuses more than one ticked plan, in the export dialog and on the server, until its
connector reads `dmpIdentifiers`.

## Consequences

- Plans appear only on exports that go to a repository. The export dialog sends ticked plans only
  with a deposit.
- Zenodo now receives an Argos DOI as a link, and a plan link for DMP Assistant and DSW plans,
  where it received nothing before. A DMP Assistant plan without a DOI reaches Zenodo as its
  `/api/v2` address, because only `/api/v1` is removed for Zenodo.
- Ticking plans makes the export request read their small stored files before it answers.
- A plan's stored links are not refreshed, so a plan registered after import keeps its old link.
