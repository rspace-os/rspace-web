# DMP platforms and repositories: what we know

Last updated: 2 December 2026

This is a record of facts learned while investigating RSDEV-1516 (DMP write-back for the DRAC repositories) and its sub-task RSDEV-1687 (generic DMP reporting service), between 9 and 17 November 2026. It is a reference document. It is not a plan and not a decision record, so it holds no recommendations and no decisions.

How to read it:

- Each fact carries a tag saying where it came from.
  - `[code]` read in source code: RSpace, one of our connectors, or a platform's public source.
  - `[live]` checked against a live site on the date given.
  - `[docs]` the platform's or repository's own documentation.
  - `[jira]` a Jira ticket or comment.
  - `[notes]` internal notes.
  - `[guide]` a third-party guide, such as a university library page.
  - `[inferred]` an inference that has not been confirmed.
  - `[unverified]` stated somewhere but not checked.

## Contents

1. Terms
2. Organisations
3. Tickets
4. How the write-back works today
5. How RSpace stores a plan
6. DMP platforms
7. Standards: Common Standard, platform APIs, common API
8. Repositories
9. Plan identifier in exports and deposit metadata
10. Which plans the export dialog offers
11. Failures and tokens
12. DataCite and B2INST inside RSpace
13. Risks using DOI links
14. Not known or not verified
15. Sources
17. Change log
18. Export of DMP Plan DOIs (RSDEV-1696, self-contained)
19. The `/api` part of plan links

## 1. Terms

| Term | Meaning |
| --- | --- |
| DMP | Data management plan. A document a researcher writes describing how they will handle their data. |
| DMP platform | A product for writing plans: DMPtool, DMPonline, DMP Assistant, Argos, DSW. "DMP platforms" is the collective term used here. "DMP tools" is avoided because it is confused with DMPtool. |
| Repository | A service that stores and publishes datasets: Dataverse, Zenodo, Figshare, Dryad, Digital Commons Data, and for DRAC, Borealis and FRDR. |
| Connector | A small separate library, one per repository, that talks to that repository on RSpace's behalf. RSpace never talks to a repository directly. Also called an adapter in the code. |
| Deposit | Sending an RSpace export to a repository, creating a dataset there. |
| Write-back | After a deposit, telling the DMP platform which dataset the plan produced. |
| DOI | A permanent identifier registered with a registration agency such as DataCite. |
| DOI link | The DOI written as a web link: `https://doi.org/...`. Opening it forwards to the dataset's landing page once the DOI is active. |
| Landing page | The repository's own web page for one dataset: title, authors, description, files, citation. |
| Repository link | Whatever web link the connector hands back to RSpace after a deposit. It is a landing page for only some repositories. |
| Reserved DOI | A DOI number set aside for a draft. It does not open until the dataset is published. |
| DMP ID | The plan's own DOI, minted by the DMP platform. Different from the dataset's DOI. |
| maDMP | Machine-actionable DMP. In practice, a plan written in the RDA Common Standard JSON layout. |
| DataCite | A DOI registration agency. It issues DOIs and stores a metadata record per DOI. It holds no data files and is not a repository. |
| DataCite Canada | The Canadian consortium of DataCite members. Borealis and FRDR get their DOIs through it. |
| FRDR | Federated Research Data Repository. The Digital Research Alliance of Canada's national repository for large datasets. French name Dépôt fédéré de données de recherche, hence frdr-dfdr.ca. |
| DRAC | Digital Research Alliance of Canada. |
| RAiD | Research Activity Identifier. A project identifier RSpace already writes into exports and reports DOIs to. |

There are two DOIs in this work and they are easy to mix up:

- **The dataset's DOI.** Created by the repository for the deposit. This is what goes into the plan.
- **The plan's DOI (DMP ID).** Created by the DMP platform for the plan. This is what goes into the dataset's metadata and the export files.

## 2. Organisations

| Who | Role | Source |
| --- | --- | --- |
| Scholars Portal | Runs Borealis. | `[docs]` |
| Portage / Alliance | Maintains DMP Assistant, a fork of DMPRoadmap (`portagenetwork/roadmap`). | `[docs]` |
| CDL / UC3 | Runs DMPtool and DMPHub. | `[docs]` |

## 3. Tickets

### The current work

Jira, `main` and GitHub were all read on 9 December 2026. `[jira]` `[code]` Ticket titles are quoted as Jira has them. "Release Prep" is Jira's state for work that is finished for the user but still needs documentation and testing.

**Delivered**

| Ticket | What it is | On `main` | Jira state |
| --- | --- | --- | --- |
| RSDEV-1687 | Sub-task of RSDEV-1516: "Create Generic DMP Reporting Service". Write-back is routed by each plan's platform, the export dialog warns about plans that will not be updated, and a plan notification follows the deposit (section 4). Links: "is blocked by" RSDEV-1695, "connects to" RSDEV-1696, and "relates to" RSDEV-1853, RSDEV-1854, RSDEV-1857, RSDEV-1861, RSDEV-1866, RSDEV-1869, RSDEV-2003 and RSDEV-2004. | Merged 8 December 2026, pull request 1572 | Release Prep |
| RSDEV-1853 | Bug: "Export wizard: Repository step loses or silently replaces answers after leaving and returning to the step". The second of the three stacked pull requests. Links: "relates to" RSDEV-1687 and RSDEV-1869. | Merged 8 December 2026, pull request 1598 | To-Do, no assignee |
| RSDEV-1696 | Sub-task of RSDEV-1516: "Include DOI and metadata from DMP Plan in export archives." The plan identifier goes into `manifest.txt`, the RO-Crate file and the deposit metadata (section 16). It was criterion 3 of RSDEV-1687 until 17 November 2026. Links: "is connected to" RSDEV-1687, "relates to" RSDEV-1999. | Merged 8 December 2026, pull request 1612 | Release Prep |
| RSDEV-2004 | Sub-task of RSDEV-1516: "Send Figshare plan links as related materials". It needed a change in the Java client (`figshare-client-java` pull request 11, merged 7 December 2026). | Merged inside pull request 1612. rspace-web uses `figshare-client-java` 1.1.0. | In Review |
| RSDEV-1999 | Task: "Digital Commons Data client: add a call that attaches a plan's link to a draft dataset". A change in the Java client, not in rspace-web (`digital-commons-data-java-client` pull request 7, merged 8 December 2026). Links: "relates to" RSDEV-1696 and RSDEV-1695. | rspace-web uses `digital-commons-data-java-client` 1.1.0 | Release Prep |
| RSDEV-2003 | Sub-task of RSDEV-1516: "Send plan links to Digital Commons Data with a deposit". Uses the call from RSDEV-1999. | Merged 8 December 2026, pull request 1641 | Release Prep |
| RSDEV-918 | Improvement: "user should get a notification after repository export is linked (or not) with DMP". Labels DMP and good-first-issue. Links: "relates to" RSDEV-1516 and RSDEV-903. It is not linked to RSDEV-1687. | The plan notification from RSDEV-1687 does what the title asks (section 4). `[inferred]` | To-Do, last changed 21 September 2026 |

**Open**

| Ticket | What it is | On `main` | Jira state |
| --- | --- | --- | --- |
| RPD-276 | Idea: "ADMS: Streamline DMP workflows". The product idea behind RSDEV-1516, which "implements" it. Also "relates to" RPD-192 (Done), RSDEV-841 and RPD-293. | Not applicable | Ready for delivery |
| RSDEV-1516 | New Feature: "DMP write-back to DMPassistant for DRAC repository deposits (FRDR, Borealis)". Labels ADMS, DMP, ai-assisted and backend. Six sub-tasks: RSDEV-1687, RSDEV-1695, RSDEV-1696, RSDEV-2003, RSDEV-2004 and RSDEV-2018. Links: "implements" RPD-276, and "relates to" RSDEV-1515, RSDEV-1102, RSDEV-918, RSDEV-903 and RSDEV-1783. | The generic service is in place, but DMP Assistant plans are not updated, because only DMPtool has a reporter (section 4). No code names FRDR. | To-Do |
| RSDEV-1695 | Sub-task of RSDEV-1516: "Change our repository connectors to pass on the DOI". Covers Dryad, Digital Commons Data and Figshare. Links: "blocks" RSDEV-1687, "relates to" RSDEV-1999. | Digital Commons Data returns a DOI link with the deposit result. Dryad and Figshare return a repository link only. No pull request in rspace-web names the ticket. | In Progress |
| RSDEV-2018 | Sub-task of RSDEV-1516: "Knowlegebase". This document. | Not on `main` on 9 December 2026 | In Review |
| RSDEV-1783 | Improvement: "Translate repository deposit result messages". It says RSpace should show its own translated message based on success or failure and keep the connector's text only as extra detail. Links: "relates to" RSDEV-1516. Not changed since 24 November 2026. | The deposit messages now come from RSpace's message catalog and not from the connectors (pull request 1602, under RSDEV-1324). The catalog is English only (section 8). So the ticket looks part done. `[inferred]` | To-Do |
| RSDEV-1857 | Task: "DMP write-back: work out whether a researcher is connected to the DSW server a plan came from". Until then DSW always counts as connected (section 4). Links: "relates to" RSDEV-1687. | No commit names it | To-Do |
| RSDEV-1861 | Bug: "Re-importing a DMPonline plan adds a second copy of the plan instead of updating the existing one" (section 5). Links: "relates to" RSDEV-1687. | No commit names it | To-Do |
| RSDEV-1866 | Bug: "Match imported plans by platform as well as plan id". The plan lookup ignores the platform (section 5). Links: "relates to" RSDEV-1687. | No commit names it | To-Do |
| RSDEV-1854 | Bug: "Dataverse deposit with a rejected API key shows a Java null-pointer message instead of saying the key was refused". Links: "relates to" RSDEV-1687. | No commit names it | To-Do |
| RSDEV-1869 | Task: "Export to repository: describe each repository's fields and rules in one place instead of repository-name checks". Links: "relates to" RSDEV-1687 and RSDEV-1853. | No commit names it | To-Do |
| RSDEV-841 | Improvement: "review DMP metadata in Gallery info panel behaviour". Links: "relates to" RPD-276. Last changed 27 April 2026. | No commit names it | To-Do |
| RSDEV-1998 | Story: "Figshare migration to API V3". Not linked to RSDEV-1516, but it changes the Figshare connector class that sends the plan links. | Open pull request 1640, with `figshare-client-java` pull request 12 also open | In Review |
| RSDEV-1742 | Technical debt: "Add HTTP timeouts to Pyrat and webhook clients via one shared RestTemplate factory". No links. It does not mention DMPtool, and its relation to the DMPtool client having no time limits is an inference (section 11). `[inferred]` | No commit names it | To-Do |

**FRDR and DMP Assistant**

| Ticket | What it is | Jira state |
| --- | --- | --- |
| RSDEV-1515 | Epic: "FRDR repository integration", under the DRAC / Alliance ADMS contract. "Implements" RPD-326 and "relates to" RSDEV-1516. It does not name RSDEV-1687. The ticket has not changed since 17 November 2026, so the text read on 26 November 2026 stands: connector estimated at 4 to 6 dev weeks, fiscal deadline 20 March 2027. Its description puts "DOI write-back to DMP Assistant" in its M3.4 scope and says "This is a build on our side and depends on DMP Assistant exposing a call for it, which nobody has confirmed". Its acceptance text includes "A researcher can deposit selected records and linked files to FRDR from RSpace and get the DOI back on the record and into the DMP." Out of scope: the sensitivity round trip written back to the DMP, and native DOI minting or reservation by RSpace (Phase 2). How its write-back scope and RSDEV-1687 divide is not stated. | To-Do |
| RSDEV-1517 | Task under RSDEV-1515: "Spike: FRDR deposit API, template and Globus path". Timebox 3 to 5 days. In sprint RSpace-1.130 (4 December 2026 to 7 January 2027). No comments. Question 7 reads "DMP Assistant write-back. Whether a write-back call exists at all ([DMP Assistant contact]). If not, what the fallback is for getting the DOI into the DMP." The blocker lines read "FRDR API documentation and test account, plus a tech lead introduction ([FRDR contact], brokered by [DRAC contact]). Due Wk 6, offered but not yet received" and "DMP Assistant specification and test environment, including whether a write-back call exists ([DMP Assistant contact]). Due Wk 6, not requested yet". | To-Do |
| RSDEV-1529 | Task under RSDEV-1515: "Investigate FRDR dev VM and API for the repository integration". Timebox 1 day. In sprint RSpace-1.130. "Implements" RPD-326. The FRDR dev machine is `dev1-web-n1.frdr.ca`, which replaced `dev6-web-n1.frdr.ca` on 16 November 2026. Question 2 reads "The DOI is reserved and minted when a deposit starts, and registered once curation approves it. At which point should RSpace report the DOI back to the DMP?" Question 5 reads "Is the DOI from question 2 enough for the DMPassistant write-back in RSDEV-1516 (Critical)?" One comment, on 16 November 2026, gives the access steps. No findings comment yet. | To-Do |
| RPD-326 | Idea: "ADMS: FRDR repository integration". "Is blocked by" RPD-212. Implemented by RSDEV-1515 and RSDEV-1529. It holds the FRDR tech lead's statement that a DOI is assigned at the start of a deposit (carried over, not read again). | Ready for delivery |
| RPD-212 | Idea: "ADMS: Globus workflow integration". "Blocks" RPD-326. | Discovery |
| RPD-293 | Idea: "upgrade DMPTool endpoints to maDMP API". "Relates to" RPD-276. No delivery ticket. | Ready for delivery |
| RSDEV-1102 | New Feature: "Create an Integration with DMP Assistant". Fix version 1.124.0. "Implements" RPD-192 and "relates to" RSDEV-1516. | Done |


### History tickets

| Ticket | What it tells us |
| --- | --- |
| RSPAC-2348 (Sep 2021) | Original use case: "User exports some RSpace document to Dataverse or Figshare. This generates a DOI; RSpace sends the DOI back to update the DMP." (F23) Several plans per deposit were part of the first design: ResearchSpace specified the export step on 21 September 2021 as "choose 1 or more DMPs from a list of linked DMPS", and reported it built on 23 September 2021: "User can choose one or more DMPs to update." The description also notes "One RSpace User can have many DMPs". (J1) `[jira]` |
| RSTEST-336 (Sep 2021, updated Aug 2023) | Manual test script for the DMPtool integration. Its write-back scenario has the step "Choose one DMP to update". (J2) `[jira]` |
| RSDEV-527 (Feb 2025, fixed Mar 2025) | Bug: a repository export with a DMPtool plan failed when DMPonline was also enabled. The fix (PR 274) made the deposit metadata step run when DMPtool is enabled as well as DMPonline, including its check that exactly one plan is ticked. Before that fix the step returned early unless DMPonline was enabled, so with only DMPtool enabled the write-back loop ran for every ticked plan. The Argos step already had the same check in the first open-source commit (June 2024). The ticket text does not mention several plans. Read on 24 November 2026. (J3) `[code]` `[jira]` |
| RSPAC-2419 (Dec 2021) | DMPtool's requested format, with `"type": "doi"` and `"identifier": "https://doi.org/10.1234/abcd123"`. Source of RSpace's fixed "doi" label. (F24) |
| RSPAC-2387, RSPAC-2593 | Long-standing requests to put the plan's link into the deposit. Both To-Do. RSPAC-2387 quotes DMPtool staff: "The DMP is often private and there is also the potential for it to be altered after any deposit is made into a repository. The link back to the DMP is the best option at this point." (G13) |
| RSPAC-2492, RSPAC-2564 | A link written by RSpace cannot be removed in DMPtool. The ticket says: "This is something for DMPTool to address". (F29) |
| TSK-384, RSPAC-2789, RSDEV-528, PRT-1053 | Occasions when write-back broke without the researcher being told. (G12) |
| RSDEV-528 | DMPtool's server log shows the Zenodo value RSpace sent: `https://zenodo.org/deposit/14864501`. "No citation available" was seen on the plan. (F27, F28) |
| PRT-1053 | Shows the Dataverse value sent: `https://demo.dataverse.org/dataset.xhtml?persistentId=doi:10.70122/FK2/GPILXM`, dataset in DRAFT state. Also shows a DMP ID with prefix `10.48321`. The DMPtool backlink was intermittently missing in DMPHub. |
| PRT-1058 | DSW plans were hidden from the export dialog. The general problem was deferred to RPD-276. |
| RSDEV-563 (Sep 2025) | Added the `source` column to stored plans, default UNKNOWN, with no backfill. |
| RSDEV-903 | Bug: write-back overwrote the stored plan's DOI link with the dataset's link. (now fixed) (PR 568). Read again on 26 November 2026 (H19) `[jira]`: status Done, "relates to" RSDEV-1516 and RSDEV-918. Expected behaviour: "the DMP DOI metadata must not be overwritten (unless the DMP itself updates at the source)" and "If we were to add the DOI of the Export to the DMP metadata in RSpace, it should appear in a separate section".  
| RSDEV-1011, RSDEV-1013 (Feb 2026) | Added the DOI link slot to the deposit result, for Zenodo and RAiD only. (F26, F61) |
| RSDEV-1241 | Cleared DMPtool client secrets from `defaultDeployment.properties` and rotated them. Done. (G14) |
| RSPAC-2435, RSPAC-2546, RSTEST-371 | Dryad integration, 2022. (F59) |
| RPD-48, RSDEV-221, RSDEV-271 | Digital Commons Data integration, 2024. (F60) |
| RSDEV-288 | Dryad connection broken on test servers since June 2024. Still In Progress. (F62) |

## 4. How the DMP Plan write-back works


### One deposit, step by step

1. **Earlier, the plan is imported.** The researcher imports a plan from a DMP platform into the RSpace Gallery. RSpace stores the plan's id, title, source platform, plan link and DOI link, plus the plan's JSON as a Gallery file (section 5).
2. **Export dialog.** The researcher selects content, chooses a repository, fills in title, description, subject, licence and authors, and ticks one or more plans. A plan that RSpace will not update shows a warning under its title (see "What the researcher sees").
3. **Export.** RSpace builds the export file in the background.
4. **Deposit.** RSpace asks the repository's connector to create a dataset and upload the file. The connector also sends the link of every ticked plan that has one to the dataset, in that repository's own field (section 9, "The deposit metadata").
5. **Result.** The connector classes in rspace-web return a short report with four slots: succeeded, message, repository link, DOI link.
6. **Deposit notification.** RSpace tells the researcher whether the deposit worked.
7. **Write-back.** For each ticked plan that passes the checks below, RSpace sends the plan's platform one request holding the plan's id and one link: the DOI link if the deposit has one, otherwise the repository link. Only DMPtool plans are sent today.
8. **Plan notification.** One notification lists every ticked plan with its outcome.
9. **Later, outside RSpace.** The researcher finishes and publishes the dataset in the repository. Only then does the DOI become active. `[not rechecked]`

The researcher gets up to four notifications: export complete, deposit complete, the plan notification (only when plans were ticked and the deposit succeeded), and a RAiD report (only for a Dataverse or Zenodo deposit with RAiD chosen).

### The exact request for DMPtool

```
POST /api/v2/related_identifiers          Authorization: Bearer <researcher's DMPtool token>
{"dmp": {
   "dmp_id": {"type": "url", "identifier": "<stored plan id>"},
   "dmproadmap_related_identifiers": [
     {"descriptor": "documents", "work_type": "dataset",
      "type": "doi" or "url", "identifier": "<DOI link, else repository link>"}]}}
```

The request is built by `DMPToolClientImpl.postRelatedIdentifiers` in `dmptool-java-client` 1.0.0 (read with `javap`). The token is the researcher's stored DMPtool access token and is not refreshed (section 11).

### Behaviour of the write-back

- **DMPtool only, for now.** (F1) `DMPUpdateHandler` picks a reporter by the plan's source platform from a list of `DmpReporter` beans. `DmpToolReporter` is the only reporter. A plan from any other platform is sent nowhere.
- **Old code ignored where the plan came from.** Before RSDEV-1687 it sent every ticked plan to DMPtool, so it would try to update a ticked DMP Assistant plan there. It always sent the repository link, labelled `"doi"`.
- **One rule decides whether a plan is updated** (`DMPUpdateHandler.noWriteBackReason`). The same rule runs when the dialog lists the plans and again after the deposit. It checks, in this order: the plan's source is unknown, the platform is switched off (not available or not enabled), RSpace has no reporter for the platform, the researcher is not connected to the platform.
- **Which link is sent.** The link in the deposit's DOI slot if there is one, otherwise the repository link (`DepositReport.valueToSend`).
- **Which label the link gets.** `"type": "doi"` only when the DOI-slot link's host is listed in `deposit.doi.hosts` (default `doi.org,dx.doi.org`). Any other link is sent with `"type": "url"`. That includes a repository link and a persistent link in the DOI slot that is not a DOI, such as a Dataverse Handle.
- **Which repositories fill the DOI slot.** Zenodo, Dataverse and Borealis (the dataset's persistent link) and Digital Commons Data (when the dataset has a DOI). Figshare and Dryad return a repository link only. RSDEV-1695 is the ticket for passing on their DOI and is in progress. `[jira]`
- **Dryad gets special treatment.** RSpace turns Dryad's edit link into the dataset's landing page, with the secret edit code removed, before sending it. A Dryad link that cannot be turned into a landing page sends nothing. See section 8.
- **Failures are shown to the researcher.** The plan notification gives each plan's outcome, and the server log holds one line per plan. The one exception is a DMPtool call that never answers (see the failure table).
- **Write-back cannot fail the deposit.** `AsyncDepositorImpl.updateDMPS` never throws, and it runs after the deposit notification is sent. A failure on one plan does not stop the next plan.
- **The RSpace stored plan record is not changed.** A regression test protects this (RSDEV-903, `DMPUpdateHandlerTest.storedPlanRowIsNotChanged`). (F10)
- **A second, manual path exists.** `POST /apps/dmptool/addDoiIdentifierToDmp` takes a `doi` and a `dmpId` and calls DMPtool directly, bypassing `DMPUpdateHandler` and all checking of plan ownership and origin. It always labels the value `"doi"` and returns nothing, so the caller is not told of a failure. Nothing in the RSpace web pages calls it. (F20)
- **No end-to-end test covers write-back** (the DMPtool staging environment was not considered suitably stable `[not rechecked]`). Unit tests cover it: `DMPUpdateHandlerTest`, `DmpToolReporterTest`, `DMPToolDMPProviderImplTest`, `DmpPlatformStatusResolverTest` and `AsyncDepositorImplTest`.

### The order of events after a deposit

(H24) `AsyncDepositorImpl.postDeposit` and `updateDMPS`, for both the archive route and the PDF or Word route.

1. The deposit notification is sent.
2. If the deposit failed, or no plan was ticked, nothing more happens: no write-back and no plan notification.
3. RSpace builds a deposit report holding the DOI-slot link, or the repository link when there is none.
4. RSpace loads the researcher's plans, keeps the ticked ones and applies the rule above to each. Each platform's state is looked up once per deposit.
5. For a plan that passes the rule, the reporter sends the link. If the deposit has no link at all, nothing is sent and the outcome is `NOTHING_TO_SEND`.
6. One summary line per plan is written to the log.
7. The plan notification is sent.

**What "connected" means per platform** (`DmpPlatformStatusResolver`). DMPtool and DMP Assistant use their OAuth connection. DMPonline uses a stored token. Argos and DSW are always counted as connected. Argos imports public plans only, so it has no connection to check. DSW needs follow-up work (RSDEV-1857) before its connected state can be worked out.

**The off check comes before the reporter check.** A plan whose platform is switched off and has no reporter, such as DSW switched off, shows "switched off" and not "cannot yet update".

### What the researcher sees

Platform names are shown as "DMPTool", "DMPonline", "DMP Assistant", "Argos" and "DSW / FAIR Wizard".

| Status | Warning in the export dialog | Plan's line in the plan notification |
| --- | --- | --- |
| `OK` (DMPtool, available, enabled, connected) | None | "<link> was added to the plan." or "<link> could not be added. <reason> You can add this link to the plan by hand." |
| `UNKNOWN_SOURCE` | "RSpace does not know which service this plan came from, so it will not be updated." | "RSpace does not know which service this plan came from, so it was not updated." |
| `PLATFORM_OFF` | "<platform> is switched off, so this plan will not be updated." | "<platform> is switched off, so the plan was not updated." |
| `NOT_SUPPORTED` (DMPonline, Argos, DMP Assistant, DSW, while switched on) | "RSpace cannot yet update plans on <platform>, so this plan will not be updated." | "RSpace cannot yet update plans on <platform>, so the plan was not updated." |
| `NOT_CONNECTED` (DMPtool only) | "DMPTool is not connected, so this plan will not be updated." | "DMPTool is not connected, so the plan was not updated." |
| `NOTHING_TO_SEND` | None. It is not known until after the deposit. | "<repository> returned no link that RSpace could add to the plan, so nothing was added." |

- **The dialog warning** shows under the title of every listed plan it applies to, whether the plan is ticked or not (`DMPTableSmall.tsx`).
- **`NOTHING_TO_SEND`** happens when the connector returned neither a DOI link nor a repository link, or when Dryad's link could not be turned into a landing page.

**The plan notification, top to bottom** (`dmpUpdateCompleteNotification.vm`).

1. An opening line: "RSpace tried to add your deposit on "<repository>" to the plan you selected." or "...the plans you selected."
2. One entry per ticked plan: a heading "<plan title> (<platform>)", then the plan's line from the table. A plan with an unknown source shows its title alone.
3. If any ticked plan was not found among the researcher's plans: "A plan you selected no longer exists, so it was not updated." or "<n> plans you selected no longer exist, so they were not updated."
4. If the deposit has a DOI-slot link: "The DOI link for this deposit is <link>." When that link is not on a DOI host the line reads "The persistent link for this deposit is <link>."
5. If the deposit has a DOI-slot link and a repository link: "You can open your deposit on <repository> at <link>."

### What happens when the write-back fails

The deposit succeeds in every row except the last. "Summary WARN" is the line "Write-back to plan row ...: REPORTED, written: false, ..." from `DMPUpdateHandler.logOutcome`.

| Failure | Log | What the researcher sees |
| --- | --- | --- |
| HTTP 401 from DMPtool | WARN "DMPtool refused related identifier for plan <id>: HTTP 401" (`DMPToolDMPProviderImpl.addRelatedIdentifierToDMP`), then the summary WARN | "<link> could not be added. DMPTool refused the update because RSpace is no longer authorised. Reconnect DMPTool on the Apps page. You can add this link to the plan by hand." |
| Any other HTTP 4xx or 5xx from DMPtool | The same WARN with its status, then the summary WARN | "<link> could not be added. DMPTool refused the update (error 404). You can add this link to the plan by hand." |
| Connection refused, I/O error, bad JSON or bad URL | WARN "Couldn't send related identifier to DMPtool plan <id>: <exception class>", then the summary WARN | "<link> could not be added. DMPTool could not be reached. You can add this link to the plan by hand." |
| No answer, a hang | Nothing | Nothing about the plans. The deposit notification is already sent, but the background task does not return (section 11, H83). |
| No stored DMPtool connection although the integration says connected | ERROR "No DMPtool OAuth connection found for user <username>", then the summary WARN | "<link> could not be added. Access token isn't enabled - user must connect in Apps page. You can add this link to the plan by hand." |
| Unexpected error in the reporter | WARN "Couldn't add the deposit's DOI link to DMPtool plan <id> of user <username>" (or "repository link") with a stack trace, then the summary WARN | "<link> could not be added. An unexpected error occurred. You can add this link to the plan by hand." |
| Unexpected error in the handler for one plan | WARN "Write-back to plan <id> of user <username> on <platform> failed" with a stack trace (`DMPUpdateHandler.attemptPlan`), then the summary WARN | The same line. When the deposit has no link it reads "The plan could not be updated. An unexpected error occurred." |
| Unexpected error for the whole step, such as a database read | ERROR "Updating plans after a deposit to <repository> failed" (`AsyncDepositorImpl.updateDMPS`) | A notification of its own: "RSpace could not update the plan you selected after your deposit on "<repository>". You can add the deposit to it by hand." With several plans it reads "the plans you selected" and "to them by hand". If sending that notification fails too, an ERROR "Notifying that plans could not be updated after a deposit failed" is logged and the researcher sees nothing about the plans. |
| Error while building or sending the plan notification | ERROR "Notifying the plan updates after a deposit to <repository> failed" (`AsyncDepositorImpl.updateDMPS`) | Nothing about the plans |
| Platform off, not connected, not supported, unknown source, nothing to send | One summary WARN per plan, ending in the status name | One line per plan, as in the table above |
| A ticked plan no longer exists | Nothing from the write-back. At export time, a WARN "None of the <n> plans ticked by <username> was found among their plans" is logged only when none of the ticked plans is found (`PlanReferenceResolver.resolve`). | "A plan you selected no longer exists, so it was not updated." |
| The deposit itself failed | None for plans | No plan notification |

### What RSpace stores and shows after a deposit

- **Nothing about the deposit is stored.** The deposit result exists in memory only. No table or field holds the deposit, the repository link or the dataset's DOI link. (P1)
- **However, the outcome is logged**, one line per plan (`DMPUpdateHandler.logOutcome`). A write-back that worked is an INFO line. Any other outcome is a WARN.
  - For a DOI link: "Write-back to plan row 42 of user user1a on DMP_TOOL (plan id 133534): REPORTED, written: true, type: doi, value: https://doi.org/10.5281/zenodo.1234567"
  - For any other link: "Write-back to plan row 42 of user user1a on DMP_TOOL (plan id 133534): REPORTED, written: true, type: url". The link is not logged, because a repository link can carry an access token (a Figshare private link).
  - For a plan that was not attempted, the line ends in the status name: "Write-back to plan row 42 of user user1a on DMP_TOOL (plan id 133534): NOT_CONNECTED"
- **Nothing about the deposit is written onto the exported document or shown in the Gallery.** The "DOI Link" in the Gallery info panel is the plan's own DOI (section 5). The export file does hold the ticked plans' details (section 9). (P4)
- **Delivery.** The deposit notification, the plan notification and the RAiD report go through `systemNotify` with type `PROCESS_COMPLETED` and broadcast on. The archive export notification uses type `ARCHIVE_EXPORT_COMPLETED`. (P5)

### History and differences between the repository link and the DOI

- Until February 2026 the response from repositories had only one identifier. The Dataverse connector took the DOI and turned it into a landing page address before returning it. `[not rechecked]`
- A DOI in the response was added in February 2026 for RAiD (RSDEV-1013). The DMP write-back did not use it until RSDEV-1687. Until then it sent the repository link.
- The Digital Commons Data connector now returns the dataset's DOI link from a deposit.
- The DMP write-back now sends the DOI-slot link if there is one.
- One practical difference exists: before publication the repository link opens for the logged-in owner and the DOI link does not. (F30) `[not rechecked]`
- Some repository links allow anonymous access or are edit links, and some open for the owner only. `[not rechecked]`

### Plans whose source is unknown

Older plans were saved without a source (section 5).

- **RSpace works the source out when the export dialog lists the plans** (`DMPUpdateHandler.linkablePlans`, `DMPManager.detectMissingSources`). For each plan with no source it reads the plan's stored file, works out the platform from the file's layout (`DmpSourceDetector`) and saves it to the DB.
- **The write-back does not work it out again.** It reads the saved source.
- **If detection fails**, or the source cannot be saved, the plan stays unknown: the dialog shows the `UNKNOWN_SOURCE` warning and no write-back is attempted.
- **Re-importing a plan can also set its source** (section 5).

### Ticking several plans

Any number of plans can be ticked for any repository, and the link of every ticked plan that has one is sent to Zenodo, Dataverse (and so Borealis), Dryad, Figshare and Digital Commons Data (section 9). RSpace used to allow only one ticked plan for Zenodo. The reason was historical: we decided we could not write the Zenodo identifier to a DMP plan, so we wrote the plan's identifier to Zenodo instead. We have since chosen to send plan identifiers to every repository. `[not rechecked]`


## 5. How RSpace stores a plan

Read on `main` on 9 December 2026. `[code]` unless tagged otherwise.

### The plan row

- **Entity `DMPUser`** (`model/dmps/DMPUser.java`). Each row is one plan imported by one user. Fields: `user`, `timestamp`, `dmpDownloadFile` (the plan's file in the Gallery), `source`, `doiLink`, `dmpLink`, `dmpId`, `title`.
- **`DMPSource`** values: `UNKNOWN`, `DMP_TOOL`, `DMP_ONLINE`, `ARGOS`, `DSW`, `DMP_ASSISTANT`.
- **`dmpId` is the plan's id on its platform.** It is not RSpace's own row id. The export dialog and the export request use the row id (section 16). The DMPtool write-back sends `dmpId` (section 4).
- **`doiLink` is the plan's own DOI link**, not a dataset's. Nothing about a deposit is stored on the row (section 4).
- **`source`, `doiLink` and `dmpLink` were added by RSDEV-563** (`changeLog-rsdev-563.xml`, merged 5 September 2025, first release 2.14.0). `source` got the default UNKNOWN and existing rows were not backfilled. A row with an empty source counts as unknown (`DMPUser.hasKnownSource`).
- **"Older row" in this section** means a row created before its server was upgraded to 2.14.0.
- **The plan's file sits in the DMPs section of the Gallery** (`MediaManager.saveNewDMP`).
- **Deleting the plan's Gallery file deletes the row** (`RecordDeletionManagerImpl.deleteDMPs`).

### What each platform's import stores

| Platform | `dmpId` | `doiLink` | `dmpLink` |
| --- | --- | --- | --- |
| DMPtool | The plan number, taken from the end of the plan's `links.get` address | The plan identifier (`dmp_id`) when its type is `doi`, else blank | The plan's `links.get` value, an API address |
| DMPonline | The plan number, taken from the end of the plan identifier. Older rows hold the plan's whole API address. | Always blank | The plan identifier, an API address. Older rows have none. |
| DMP Assistant | The id the import dialog sends: the last part of the plan identifier's address, or the identifier unchanged when it is not a web address | Always blank. The import hardcodes it. | The plan identifier, whatever its type. A plan DOI would land in this field. It is blank when the saved reply holds the plan inside an `items` list, because the import does not look there. |
| Argos | The Argos plan id | Blank | Blank |
| DSW | The project UUID | Blank | The DSW server's projects address followed by the UUID |

- **The shared plan model picks the field by the identifier's type** (`rda-dmp-common-standard`, `DMP.getDoiLink` and `DMP.getDmpLink`). Type `doi` gives a DOI link. Type `url` gives a plan link. DMPtool's model replaces the plan link with `links.get`.
- **A DMPonline row never holds a DOI link.** The import accepts only an identifier that ends in `/api/v2/plans/<number>`. A plan listed with a DOI as its identifier is refused with "The plan identifier is not a DMPonline plan URL." and nothing is saved.
- **A DMPtool plan gets its DOI when it is registered on the platform.** `[not rechecked]` A plan imported before that keeps a blank DOI link, because importing it again is refused (see below).

### Importing the same plan again

- **Every import looks for an existing row by user and plan id only** (`DMPDaoHibernate.findByDmpId`). The platform is not part of the match. DMPtool, DMPonline and DMP Assistant plan ids are all plain numbers, so ids from two platforms can collide for one user (RSDEV-1866, To-Do).

| Platform | Row looked up by | Row found | What importing again changes | Sets an unknown source |
| --- | --- | --- | --- | --- |
| DMPtool | Plan number | Yes | Nothing. The import is refused: "Couldn't download DMP for id: <id>. A DMP with id <id>, title: <title> already exists" | Yes, but only when the stored file is DMPtool's (see below) |
| DMPonline, row created on 2.14.0 or later | The plan's API address | No. The row holds the plan number. | A second row and a second Gallery file are created (E6; RSDEV-1861, To-Do). | No. The first row already has a source. |
| DMPonline, older row | The plan's API address | Yes, when DMPonline still lists the plan under the same address. The row holds the address. | The stored file | Yes, to `DMP_ONLINE` |
| DMP Assistant | Plan id | Yes | The stored file | No |
| Argos | Plan id | Yes | The stored file | Yes, to `ARGOS` |
| DSW | Project UUID | Yes | The stored file, the plan link and the title | No |

- **"The stored file" means a new Gallery file.** The import saves a new file and points the row at it. The earlier file stays in the Gallery without a plan row, so its info panel shows the source "Unknown" and no links.
- **No import changes a stored DOI link.** Only DSW changes a stored plan link, because the link changes when a DSW server is upgraded to version 5.
- **A replaced file can hold a newer identifier than the row does.** Exports read the file before the row (section 16).

### Plans with an unknown source

- **Which plans.** Older rows. They can be from DMPtool, DMPonline or Argos, which all existed before the column was added. DSW plan import (24 February 2026) and DMP Assistant (9 June 2026) came later and recorded the source from their first version, so their plans always have one.
- **Three things set the source of such a row.**
  1. The export dialog lists the user's plans (`DMPUpdateHandler.linkablePlans`, `DMPManagerImpl.detectMissingSources`). The platform is read from the stored file and saved in its own transaction (section 4).
  2. The plan is imported again from DMPtool, and the stored file is DMPtool's (`DMPManagerImpl.hasPlanAdoptingConfirmedSource`).
  3. The plan is imported again from Argos, or from DMPonline when the row is found. The stored file is not read.
- **A known source is never changed** (`DMPUser.adoptSourceIfUnknown`).
- **The write-back does not work the source out.** It reads the saved value (section 4).
- **How the platform is read from the stored file** (`DmpSourceDetector`). The first rule that matches wins.
  1. The file starts with `%PDF`: DMPtool. DMPtool imports saved a PDF until release 2.1.0 (the change was merged 19 June 2024).
  2. The JSON has `perPage` or `totalItems` at the top level: DMPonline.
  3. The JSON has `items[0].dmp`: DMPtool.
  4. The JSON has `dmp_id` at the top level: DMPonline, the layout of older rows.
  5. The JSON has `label` and `dois` at the top level: Argos.
  6. Anything else: unknown.
- **A row with no stored file, or a file that cannot be read, stays unknown.** An unreadable file logs a warning with the error type only.
- **DSW and DMP Assistant layouts are not detected.** Their rows always have a source.
- **How many production plans cannot be detected is not known** (H58).

### What reads the row

- **The Gallery info panel** (`RecordManagerImpl.decorateRecordInfo`). It finds the row by the file and the viewing user and shows "Link", "Source" and "DOI Link" under "DMP Details".
  - `/api/v2/` is removed from the plan link of every platform before it is shown. This changes DMPtool, DMPonline and DMP Assistant links, which are API addresses. The DB value keeps the API form.
  - DMP Assistant has no source label. `formatDmpSource` (`webapp/ui/src/eln/gallery/components/InfoPanel.tsx`) has no case for it, so the panel shows the raw value `DMP_ASSISTANT`.
- **The export dialog** lists every row with its row id, title, plan id, platform name and write-back status (section 10).
- **Exports and deposits** (`PlanReferenceResolver`). The identifier comes from the stored file, then the stored DOI link, then the stored plan link (sections 9 and 16).
- **The write-back** reads the source, the plan id and the title (section 4).

### What the stored plan file holds

- **DMPonline stores the whole plan list.**  The stored file begins `{"page":1,"perPage":1,"totalItems":1,"items":[{"dmp":...`, with camel-case keys.  `[live]`
- **This layout began with RSDEV-563** (release 2.14.0), the same change that added the `source` column. Before it, DMPonline stored the inner plan object.
- **DMPtool stores its API response**, with the keys `page`, `per_page`, `total_items` and `items[0].dmp`. (E4) `[live]` local stack with mocks
- **DMPtool files saved before release 2.1.0 are PDFs.**
- **Argos stores its plan details object**, which holds `label` and `dois`.
- **DMP Assistant stores the plan JSON returned by its API**, asked for with `complete=true`.
- **DSW stores the project's questionnaire JSON** (`projects/<uuid>/questionnaire`). The project description is saved as the Gallery file's description.

## 6. DMP platforms

Read on 9 December 2026. Statements about RSpace are from `main`. Statements about DMPtool and DMP Assistant are from their public source and wiki, read the same day, and say nothing about what their production sites run. `[code]` unless tagged otherwise. Lines tagged `[not rechecked]` were carried over from the earlier text and not checked again.

### Overview

| Platform | RSpace integrates | Plan in Common Standard layout | Own API, as RSpace uses it | Write-back call available | RSpace writes back on `main` | Common API status |
| --- | --- | --- | --- | --- | --- | --- |
| DMPtool (United States) | Yes | Yes | DMPRoadmap style: list plans, read a plan, add a related identifier | Yes | Yes | Committed for its rebuilt site. Target was summer 2026. Launch not confirmed. |
| DMPonline (United Kingdom) | Yes | Yes | DMPRoadmap style, read only: list plans, read a plan | No | No | Took part in the working group. Status not stated. |
| DMP Assistant (Canada) | Yes | Yes, claims version 1.0 | DMPRoadmap style. The RSpace interface lists and reads plans. RSpace also has pass-through routes for create plan and edit answers, and nothing calls them. | No. The only edit call overwrites plan answers. | No | Not mentioned anywhere. Absent from the working group pages. |
| Argos (OpenAIRE) | Yes | Import and export | Its own public API with no sign-in: list plans, read a plan | No | No | Took part. Status not stated. |
| DSW | Yes | Export through a template | Its own, with an API key per server: current user, list projects, read a project's questionnaire | No | No | Took part. Status not stated. |
| DMP OPIDoR (France) | No | Yes | Not used | n/a | n/a | Took part. Status not stated. |
| RDMO (Germany) | No | Yes | Not used | n/a | n/a | Not mentioned. |
| DAMAP (Austria) | No | Yes | Not used | n/a | n/a | Implemented, as of release 5.1. |

- **"RSpace writes back" means a reporter exists for the platform.** `DmpToolReporter` is the only class on `main` that implements `DmpReporter`. For a plan from any of the other four platforms the export dialog shows a warning before the deposit and the plan notification says the plan was not updated (section 4).
- **Columns not rechecked.** "Plan in Common Standard layout" and "Common API status" for every row, and "Write-back call available" for DMPonline, Argos and DSW. `[docs]` `[not rechecked]`
- DMPtool, DMPonline and DMP Assistant all descend from the open source DMPRoadmap codebase, so their APIs look alike but are not identical. `[docs]` `[not rechecked]`

### DMPtool

**The related identifiers call.** `POST /api/v2/related_identifiers`. Read from the public source on the main branch of `CDLUC3/dmptool`. The head of that branch on 9 December 2026 is still the commit that the links in this part point at.

- **Add-only.** It inserts new identifiers on the plan. It never replaces, edits or deletes one, and touches nothing else in the plan.
- **A repeat is a no-op.** It looks up an existing row by plan and identifier value and skips the save if one exists.
- **A repeat cannot correct anything.** Posting the same value with a different relation or work type changes nothing.
- **The server overrides the relation.** It forces the relation to "documents", under the code comment "TODO: Remove this once RSpace has updated their call to us". Work type defaults to "dataset". RSpace sends `documents` and `dataset` in every request (section 4).
- **The server decides the type from the value.** Before it validates a related identifier it works the type out again from the value: an ARK, then a DOI pattern, then `http`, then "other". The DOI pattern is not anchored, so it matches a DOI anywhere inside the value. (G6)
  - **The label RSpace sends does not decide what DMPtool stores.** Since RSDEV-1687 RSpace labels the value `doi` or `url` (section 4). DMPtool replaces that label with its own result. The request must still carry a type, because a related identifier without a descriptor, a type and an identifier is refused.
  - A DOI link, which RSpace now sends for a Zenodo, Dataverse, Borealis or Digital Commons Data deposit that has one (section 4), matches the DOI pattern, so it is stored as type doi. `[inferred]`
  - A repository link with no DOI in it, such as a Figshare private link or a Digital Commons Data draft link, is stored as type url. `[inferred]`
  - The Dryad landing page that RSpace builds from an edit link is stored as type url. RSpace cuts the edit link at the first slash after `doi:`, so the landing page holds the whole DOI only when Dryad wrote it URL-encoded, and the pattern needs a plain slash. A Dryad link that already is a landing page is sent unchanged, and is stored as type doi when its DOI is written with a plain slash. `[inferred]`
  - Before RSDEV-1687 RSpace sent the repository link for every repository, and plans updated then still hold those values. A Dataverse landing page address contains `doi:10.x/...`, so DMPtool stored it as type doi. A Zenodo `zenodo.org/deposit/<id>` address contains no DOI, so it was stored as type url. `[not rechecked]`
- **Citation lookup.** For values typed doi, DMPtool tries to fetch a citation before saving, when that feature is enabled. (G7) RSpace now sends a DOI link for a deposit that is still a draft, so the lookup can run on a DOI that is reserved and not yet active. `[inferred]` The value sent in RSDEV-528, where "no citation available" was seen, was a `zenodo.org/deposit/<id>` address (section 3). This code types that value as url and does not look up a citation for it.
- **No update or delete call.** A wrong identifier can only be dealt with in the DMPtool interface, and tickets say it cannot be removed there either. (F29)
- **Response.** Created status with the full plan JSON. Needs the `edit_dmps` scope.
- **The plan does not need a DMP ID.** The call finds the plan by stored identifier for ARK or DOI types, otherwise by numeric id. RSpace sends the stored plan id with type `url`. (G10)
- **Subscribers are notified.** Adding a related identifier touches the plan, which notifies plan subscribers such as DMPHub. Not traced further. (G11) `[not rechecked]`
- **Not confirmed.** No database uniqueness rule was found, so two simultaneous requests could both insert. Production may differ from the public source, and DMPtool is being rebuilt.

**The full list of API v2 calls.** From [`config/routes.rb`, lines 269 to 284](https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/config/routes.rb#L269-L284). All DMPtool links in this part point at commit `fa9dc01` of `CDLUC3/dmptool`, which is dated 11 December 2025 and was the head of the main branch on 17 November 2026 and again on 9 December 2026. (F84)

- `GET /api/v2/heartbeat`, `GET /api/v2/me`
- `GET /api/v2/plans`, `GET /api/v2/plans/:id`, `POST /api/v2/plans`
- `POST /api/v2/plans/:id/datasets`, `PUT /api/v2/plans/:id/datasets/:id`
- `POST /api/v2/related_identifiers` ([controller](https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/controllers/api/v2/related_identifiers_controller.rb))
- `GET /api/v2/templates`

**The datasets call.** `POST /api/v2/plans/:id/datasets`, read from [`datasets_controller.rb`](https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/controllers/api/v2/datasets_controller.rb) and [`deserialization/dataset.rb`](https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/services/api/v2/deserialization/dataset.rb). Not tested live. The files were not read again on 9 December 2026. The branch head has not moved, so the links show the same code.

- **Input.** Common Standard dataset entries under `items[0].dmp.dataset` ([controller line 18](https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/controllers/api/v2/datasets_controller.rb#L18)). A dataset needs a title or a `dataset_id`, and each distribution needs a host with a URL or host id ([validation, lines 47 to 52](https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/services/api/v2/json_validation_service.rb#L47-L52) and [lines 112 to 121](https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/services/api/v2/json_validation_service.rb#L112-L121)). (F85)

(**This below is significant because there is debate as to whether to use the related identifiers api or the datasets api to save DOIs in our writeback mechanism**)
- **A DOI still becomes a related identifier.** When `dataset_id` holds a DOI or ARK, the server does not create a dataset. It records a related identifier on the plan with type doi, relation `is_referenced_by`, and the value rewritten to `http://doi.org/...` ([lines 91 to 105](https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/services/api/v2/deserialization/dataset.rb#L91-L105)). A code comment says this stands until DMPtool supports versioning. It returns before the distribution is read ([lines 65 to 67](https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/services/api/v2/deserialization/dataset.rb#L65-L67)). (F86)
- **`access_url` is never stored.** The dataset reader takes host, licence, byte size and data access from a distribution ([lines 140 to 151](https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/services/api/v2/deserialization/dataset.rb#L140-L151)). It does not read `access_url` or `download_url`. (F87)
- **Without a DOI.** It finds or creates a research output by title and plan ([lines 114 to 121](https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/services/api/v2/deserialization/dataset.rb#L114-L121)).
- **The published code has defects.** (F88)
  - The create action calls `research_output_from_json` ([line 29](https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/controllers/api/v2/datasets_controller.rb#L29)), but the method is defined as `research_outputs_from_json` ([line 60](https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/controllers/api/v2/datasets_controller.rb#L60)). As written it raises an error before saving.
  - The update action returns "This API functionality has not yet been implemented." ([line 45](https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/controllers/api/v2/datasets_controller.rb#L45))
  - The file's last commit is dated 31 January 2023 ([history](https://github.com/CDLUC3/dmptool/commits/main/app/controllers/api/v2/datasets_controller.rb)). Whether production runs different code is not known.

**What sending the DRAC contact's fields to DMPtool would do today.** These follow from F85 to F88. `[inferred]` (F89)

- The DOI would be stored as a related identifier, as it is now. The relation would be `is_referenced_by`. The related identifiers call that RSpace uses today forces `documents`.
- The landing page in `access_url` would not be stored.
- Every researcher would have to reconnect DMPtool, because the call needs a scope RSpace does not request.
- As the public code is written, the call fails before saving anything.

**The rebuilt DMPtool.** From search summaries of the pages linked here. The pages were not read in full. `[docs]` `[unverified]`

- The rebuilt site gets a redesigned API that follows the RDA common API. Developers can apply for early access. Sources: [DMP Tool rebuild hub](https://blog.dmptool.org/rebuild-hub/), [Working Toward a Common Standard API for Machine-Actionable DMPs](https://blog.dmptool.org/2025/04/03/working-toward-a-common-standard-api-for-machine-actionable-dmps/).
- The rebuild hub expected a release in the first half of 2026. One secondary source says the target slipped from summer 2026 to late 2026 ([casrai.org](https://casrai.org/news/dmptool-rebuild-2026-timeline)). No primary source for the new date was found.
- Related works that a researcher accepts are to be stored in the plan's metadata as related identifiers, for plans that have a DMP ID. Source: [UC3 New Year Series: Data Management Planning in 2026](https://uc3.cdlib.org/2026/02/02/uc3-new-year-series-data-management-planning-in-2026/).
- Searched again on 9 December 2026. The search summaries repeated the statements above and gave no launch date.

**The plan's DOI (DMP ID).** (G9) `[not rechecked]`

- DMPtool mints it only when the researcher clicks Register on the plan's Finalize tab. It is never automatic.
- Conditions: registration is enabled, the plan is not a test plan and is complete enough (documented as at least half the questions answered), a funder is set, and the owner has linked an ORCID when ORCID publication is enabled.
- It calls DataCite if configured, otherwise CDL's DMPHub service. It is minted once per plan.
- Help pages say the tab that shows related works appears only on plans that have a DMP ID. `[guide]` `[unverified]`

**RSpace's side.**

- **Sign-in.** OAuth authorization code, started by `POST /apps/dmptool/connect` (`DMPToolOAuthController`). Scopes requested: `read_dmps` and `edit_dmps`. RSpace stores the access token and its expiry time. It stores no refresh token and never renews the token (section 11).
- A stored token from before the edit scope was added needs a disconnect and reconnect. `[jira]` RSDEV-903 `[not rechecked]`
- **Properties.** `dmptool.base.url` (default `https://dmptool.org`), `dmptool.client.id`, `dmptool.client.secret`, `dmptool.callback.base.url`.
- **Calls RSpace makes.** List plans (the researcher's own, public, or both), read a plan, download a plan's JSON, and add a related identifier. All go through `dmptool-java-client` 1.0.0.
- **Write-back.** `DmpToolReporter` sends one value per ticked DMPtool plan: the deposit's DOI link if it has one, otherwise the repository link (section 4).
- **A refusal with status 401** gives the plan notification the reason "DMPTool refused the update because RSpace is no longer authorised. Reconnect DMPTool on the Apps page." (`server.apps.json`, key `apps.dmpTool.errors.relatedIdentifierUnauthorised`). The other failure texts are in section 4.
- **The manual route still exists.** `POST /apps/dmptool/addDoiIdentifierToDmp` sends its value with the label `doi` whatever the value is (F20, section 4). Nothing in the RSpace interface calls it.

### DMP Assistant

**Service.** Production at `https://dmp-pgd.ca`, staging at `staging.dmp-pgd.ca`. Fork of DMPRoadmap 4.1.x. `[docs]` `[not rechecked]`

**API v2.** From two wiki pages in `portagenetwork/roadmap`, "API v2 Documentation" (last edited 5 May 2026) and "OAuth 2.0 Authentication" (last edited 4 May 2026). `[docs]` The list of calls was also checked against `config/routes.rb` and the v2 plans controller on the repository's default branch, `deployment-portage`, whose head is dated 8 December 2026.

| Call | What it does | Write behaviour |
| --- | --- | --- |
| `GET /api/v2/heartbeat` | Status check, no login | None |
| `GET /api/v2/me` | Profile of the token owner | None |
| `GET /api/v2/plans` | Plans the user has an active role on | None |
| `GET /api/v2/plans/:id` | One plan, optionally with questions and answers (`?complete=true`) | None |
| `POST /api/v2/plans` | Creates a plan from a Common Standard document. Needs the `write` scope. | Not idempotent as documented `[not rechecked]` |
| `PUT /api/v2/plans/:id` | Edits answers. Body `{"answers":[{"question_id":101,"value":"..."}]}`. Needs the `write` scope. | Each listed answer overwrites that question's existing answer |
| `GET /api/v2/templates` | Lists templates | None |
| `GET /api/v2/templates/:id` | One template | None |

- **No call adds a related identifier, a dataset or a distribution to an existing plan.** (F4) Creating a plan accepts `dataset` and `distribution` entries, but only for the new plan. The routes file holds one more v2 route, which creates a user's own access token for the DMP Assistant web interface.
- **The only edit to an existing plan is answers.** Title, contributors, funding, datasets and identifiers cannot be changed through the API. The value replaces the researcher's text. The public controller adds these rules:
  - The plan must be one the token's user has an active role on.
  - Each question must belong to the plan's template.
  - Only questions of the formats "Text area" and "Text field" are accepted. Others are refused with "Only plain text answers are currently allowed."
  - A request that names the same question twice is refused.
- **Login.** Two ways are documented. `[docs]`
  - OAuth authorization code with a refresh token, for third-party applications. Scopes `read` and `write`. The access token lasts 7200 seconds. The refresh token rotates. Application registration is done by the DMP Assistant service team.
  - A personal access token that a user generates on the "API Access" tab of their DMP Assistant profile, described as for simple integrations and testing. Generating a new one cancels the previous one.
- **Stated plans.** The plans list is to include plans shared with the user's organisation, once users must verify their organisation through single sign-on. A client credentials login is planned for organisation administrators. Nothing about related identifiers or research outputs. `[docs]`
- **Common Standard.** It says it complies with version 1.0. Maximum page size 100. `[docs]`
- **No related identifier model or table in the public source.** The default branch holds 2,098 files and folders on 9 December 2026, and none has "related" in its name. `db/schema.rb` has no related identifiers table. The plan JSON that the v2 API returns writes a plan's research outputs as `dataset` entries. The source has a research output model and web pages, and no v2 call creates or edits a research output on an existing plan.

**RSpace's side.**

- **Sign-in.** OAuth authorization code, started by `POST /apps/dmpassistant/connect` (`DMPAssistantController`). RSpace stores the access token and the refresh token. Before a call it renews a token that is within `dmpassistant.client.token.expire.threshold` seconds of expiry (default 120).
- **RSpace already asks for the `write` scope.** `dmpassistant.client.scope` defaults to `read write`.
- **Properties.** `dmpassistant.base.url` (default `https://dmp-pgd.ca`), `dmpassistant.client.id`, `dmpassistant.client.secret`, `dmpassistant.callback.base.url`, `dmpassistant.client.scope`, `dmpassistant.client.token.expire.threshold`.
- **Routes.** RSpace has a pass-through route under `/apps/dmpassistant` for every documented v2 call except the heartbeat, including `PUT /apps/dmpassistant/plans/{id}` for edit answers. The RSpace interface calls only the plans list, `importPlans` and connect.
- **Import.** `POST /apps/dmpassistant/importPlans` reads each plan with its questions and answers and stores it with source `DMP_ASSISTANT` (section 5). At most 50 plans per request.
- **No write-back.** RSpace has no reporter for DMP Assistant, so a ticked DMP Assistant plan is not updated after a deposit (section 4).
- **Production access.** A note in the integration's `package-info.java` says calls to `https://dmp-pgd.ca` pass through Cloudflare rules and an allowlist kept by Portage, and fail until Portage allowlists the address the RSpace server calls from. Not tested.

### Three shapes a deposit record can take when written back to a DMP platform

These are descriptions only.

| Shape | Example | Exists on DMPtool | Exists on DMP Assistant | RSpace on `main` | Facts |
| --- | --- | --- | --- | --- | --- |
| Related identifier on the plan | DMPtool's `dmproadmap_related_identifiers` | Yes | No | Used for DMPtool plans | A DMPRoadmap extension. The `dmproadmap_` prefix marks it as outside the standard. Small, add-only, no read of the plan needed. Carries an identifier, type and relation only. |
| Dataset entry (the DRAC contact's fields) | `dataset[].dataset_id`, `distribution[].access_url` | A call exists, but it turns a DOI into a related identifier, drops `access_url`, and its published code has defects (F85 to F88) | No, not for an existing plan | Not used | Defined in the Common Standard. Can also carry repository, title, and whether the dataset is public yet. Through the common API it needs a read, merge and full replace of the plan. `[not rechecked]` |
| Text in a plan answer | `PUT /api/v2/plans/:id` | n/a | Yes | Not used. A pass-through route exists and nothing calls it. | Needs a question of the format "Text area" or "Text field" in every template. Overwrites the researcher's answer. Free text, so no other system can read it as an identifier. Not tested from RSpace. |

## 7. Standards: Common Standard, platform APIs, common API

Three different things carry similar names.

- **S1. The RDA Common Standard.** An agreed JSON layout for a plan, published by a Research Data Alliance working group. Current version 1.3. It defines the document only, with no endpoints and no login. One top-level plan object holds the plan identifier, title, contact, contributors, project, funding and a list of datasets. Each dataset has an identifier and a list of distributions.
  - Version 1.1: `dataset_id {identifier, type: handle|doi|ark|url|other}`, `distribution {access_url, download_url, data_access: open|shared|closed, host{title,url}, license[], title}`. No related identifier.
  - `related_identifier` first appears in version 1.2. The README at the [1.0](https://github.com/RDA-DMP-Common/RDA-DMP-Common-Standard/blob/v1.0/README.md) and [1.1](https://github.com/RDA-DMP-Common/RDA-DMP-Common-Standard/blob/v1.1/README.md) tags does not contain the word. The README at the [1.2](https://github.com/RDA-DMP-Common/RDA-DMP-Common-Standard/blob/v1.2/README.md) and [1.3](https://github.com/RDA-DMP-Common/RDA-DMP-Common-Standard/blob/v1.3/README.md) tags does. Checked by downloading each tagged README on 17 November 2026. (F80) `[docs]`
  - It sits on the plan and on a dataset, 0..n, with `identifier`, `type` and `relation_type` required. Suggested values come from DataCite's lists. The [1.3 release notes](https://github.com/RDA-DMP-Common/RDA-DMP-Common-Standard/releases/tag/v1.3) include "Clarify reused data with is_reused and related_identifier". (F80) `[docs]`
  - `dataset.dataset_id` is required on every dataset entry (cardinality 1), with `identifier` and `type` both required. Suggested types: handle, doi, ark, url. `distribution.access_url` is optional (0..1) and described as "A URL of the resource that gives access to a distribution of the dataset. e.g. landing page." Source: the [current README](https://github.com/RDA-DMP-Common/RDA-DMP-Common-Standard#readme). (F80) `[docs]`
  - Release dates from the [releases page](https://github.com/RDA-DMP-Common/RDA-DMP-Common-Standard/releases): 1.0 on 26 November 2019, 1.1 on 11 November 2020, 1.2 on 26 November 2025, 1.3 on 30 September 2026. Version 1.3 is marked latest. `[docs]`
  - **GC maDMP Standard.** A Government of Canada working group publishes an extension of the Common Standard (`FAIRERdata/maDMP-Standard`, forked by the Canadian Space Agency as [`asc-csa/maDMP-Standard`](https://github.com/asc-csa/maDMP-Standard)), version 3.0, status "Under review". It also has `related_identifier` on the plan and on a dataset. The part of its README that was read does not mention DMP Assistant or the Alliance. (F81) `[docs]`
  - A search summary says a Common Standard maintenance review lists DMP Assistant among platforms not present in the discussion. The page was not read. `[unverified]`
  - One secondary source claims a version 2 replaces the dataset array. Not confirmed from a primary source. `[unverified]`
- **S2. Each platform's own API.** What RSpace calls today. DMPtool's related identifiers call belongs here. It was never part of any standard.
- **S3. The common API.** A separate specification from a second RDA working group (`RDA-DMP-Common/common-madmp-api`). Version 1.0.0 released 6 October 2026.

| Common API call | What it does |
| --- | --- |
| `GET /dmps` | List plans |
| `POST /dmps` | Create a plan |
| `GET /dmps/{id}` | Read one plan |
| `PUT /dmps/{id}` | Replace one plan in full |
| `DELETE /dmps/{id}` | Delete one plan |

- **No partial update.** To record a deposit, a client reads the whole plan, adds a dataset entry and sends the whole plan back. (F12)
- **Overwrite protection.** The replace call takes `If-Unmodified-Since` and answers 409 if the plan changed since it was read. (F13)
- **No related identifiers operation.** (F14)
- Media type `application/vnd.org.rd-alliance.dmp-common.v1.3+json`, bearer login.
- **Adoption.** DAMAP has implemented it. DMPtool has committed to it for its rebuilt site. The working group says several adoptions are pending without naming them. No platform RSpace integrates with is confirmed to run it.

Common Standard fields:

- **Two different things are called "related identifier".** DMPtool's `dmproadmap_related_identifiers` is a DMPRoadmap extension. The Common Standard's own `related_identifier` is a separate field with a similar purpose. DMP Assistant says it follows version 1.0 of the standard ([API v2 documentation](https://github.com/portagenetwork/roadmap/wiki/API-v2-Documentation)). The standard's README has no `related_identifier` at [version 1.0](https://github.com/RDA-DMP-Common/RDA-DMP-Common-Standard/blob/v1.0/README.md) or [version 1.1](https://github.com/RDA-DMP-Common/RDA-DMP-Common-Standard/blob/v1.1/README.md). So in the version DMP Assistant states, a dataset entry is the only standard place for a dataset's DOI. (F82) `[docs]`

- ** (For the future once maDMP/common api is a standard) A Common Standard dataset entry:** (dataset[].dataset_id plus distribution[].access_url). The dataset-entry route isn't used, because DMPtool's call for it turns a DOI into a related identifier anyway, drops access_url, and has defects in its published code (F85 to F88).
**A dataset entry always needs an identifier.** Because `dataset_id` is required, a dataset entry for a deposit with no DOI still needs some identifier with a type such as `url`. RSDEV-1516 criterion 4 ("the landing page URL plus the export's unique identifier") fits that shape: landing page in `access_url`, the other identifier in `dataset_id`. What that other identifier would be is to be decided.

Mapping of deposit values to Common Standard fields:

| Value from the deposit | Field |
| --- | --- |
| DOI | `dataset[].dataset_id` with type `doi` |
| Landing page | `dataset[].distribution[].access_url` |
| Repository | `dataset[].distribution[].host` |
| Title | `dataset[].title` |
| Private or published | `distribution[].data_access` and `dataset[].issued` |

**RPD-293** is a ResearchSpace ticket about RSpace's client code only: changing the calls RSpace makes so they use the common API. The platforms move on their own schedules. An audit comment on the ticket (10 July 2026) recommends a real plan model, one provider interface for all five platforms, write-back in the standard shape, and schema validation. That comment maps write-back to a replace or partial update call. The published API has only the full replace.

### Persistent identifiers and links in the standards

Taken from search summaries of the named sources on 17 November 2026. The pages themselves were not read in full.

- **FAIR.** Principle F1: data and metadata are assigned a globally unique and persistent identifier. Principle A1: they are retrievable by that identifier using a standardised protocol. (P6) `[docs]`
- **DataCite DOI states.** A DOI is Draft, Registered or Findable. A Draft DOI does not resolve and can be deleted. A Registered or Findable DOI cannot be deleted and cannot return to Draft. (P7) `[docs]`
- **DataCite landing pages.** A DOI should resolve to a landing page holding metadata about the item, and the page should show the DOI. For removed content the DOI is moved to Registered and pointed at a tombstone page. (P7) `[docs]`
- **Common Standard `access_url`.** Defined as a URL of the resource that gives access to a distribution of the dataset, with a landing page as the example. `download_url` is the address of a downloadable file. Both sit beside `dataset_id`, which holds the identifier. (P8) `[docs]`
- **Science Europe.** Its core requirements for plans ask: "How will the application of a unique and persistent identifier (such as a Digital Object Identifier (DOI)) to each data set be ensured?" (P9) `[docs]`
- **Ten principles for machine-actionable DMPs** (Miksa, Simms, Mietchen, Jones, 2019). Lists persistent identifiers as an essential component. Nothing more specific was read. (P10) `[docs]`
- **DMPtool.** Its 2023 release notes say research outputs are recorded in the DMP ID's metadata as related identifiers and passed to DataCite. (P11) `[docs]`
- **None of the sources found mentions recording an edit page, a draft page or a private share link on a plan.** The search was not exhaustive. (P12)

## 8. Repositories

### The deposit result

**The five connector libraries are now part of rspace-web since RSDEV-1324.** 
Every 'connector' class  returns a `RepositoryOperationResult`  `[code]`

| Slot | Field |
| --- | --- |
| Succeeded | `succeeded` |
| Message | `message`. the text comes from RSpace's message catalog (`repository.deposit.*` in `server.apps.json`). It is no longer fixed English written in the connector. |
| Repository link | `url` |
| DOI link | `doiUrl`. Added February 2026. A three-argument constructor leaves it null. Dataverse, Zenodo and Digital Commons Data fill it. Dryad and Figshare use the three-argument constructor. |

The libraries that call each repository's API are still separate: `dataverse-client-java` 3.0.0, `zenodo-java-client` 1.0.0, `dryad-java-client` 1.0.0, `figshare-client-java` 2.0.0 (new v3 api), `digital-commons-data-java-client` 1.1.0. `[code]`

Plan links travel in the request, as the list `dmpIdentifiers` on `SubmissionMetadata`. No slot reports them back. The one visible effect is on Digital Commons Data: when a plan link cannot be added to the draft, the deposit still succeeds and the message becomes "Export uploaded to Digital Commons Data successfully, but 1 plan link could not be added to the dataset. You can add it to the dataset by hand." `[code]`

RSpace has five repository connectors: Dataverse, Figshare, Dryad, Zenodo, Digital Commons Data. (F53) `App.isRepositoryApp` names six apps: those five and DSpace (`app.dspace`), which has no connector. Borealis is used through the Dataverse connector. FRDR has no connector.

### What each repository's own API returns at deposit

The repository's reply, before RSpace's connector class does anything with it. The next part covers what the connector class then passes to RSpace. (P25)

| Repository and call | DOI in the reply | Web addresses in the reply | State in the reply | Other identifiers |
| --- | --- | --- | --- | --- |
| Dataverse (and Borealis), create dataset | `persistentId`, for example `doi:10.70122/FK2/GPILXM` | None | Not given | `id` |
| Dataverse (and Borealis), read dataset | `persistentUrl`, `protocol`, `authority`, `identifier` | None | `latestVersion`, a draft | `id` |
| Zenodo, create deposition | `metadata.prereserve_doi.doi`, for example `10.5072/zenodo.1175878` | `links.html` and `links.latest_draft_html`, both the deposit page `https://sandbox.zenodo.org/deposit/1175878`. The other `links` values are API addresses: `self`, `bucket`, `files`, `edit`, `discard`, `publish`, `latest_draft`. | `state: unsubmitted`, `submitted: false` | `id`, `record_id`, `conceptrecid`, `metadata.prereserve_doi.recid` |
| Figshare, create item | None | None. `location` is the item's private API address. | Not given | `entity_id` |
| Figshare, create private link | None | `html_location`, the private share link | Not given | `token` |
| Figshare, publish | None | None. `location` is an API address. | Not given | None |
| Dryad, create submission | `identifier`, for example `doi:10.5072/FK2708471V` | The owner's `editLink`, read by the connector. `_links.self` and the other `_links` values are API paths. | `versionStatus`, `versionNumber` | `id` |
| Digital Commons Data, create draft | `doi.id`, for example `10.17632/d7s7hypvt4.1`, with `doi.status: reserved` and `doi.prefix` | None. `$ref` and the other paths are API paths to the draft. | `version: 1` | `id`, for example `d7s7hypvt4` |
| FRDR, create (no connector) | None. The API description never mentions a DOI. | `dc.identifier.uri`, a landing page address | Not given | `id`, `handle` |

What the table shows:

- **Dataverse and Digital Commons Data return no web address.** RSpace builds the Dataverse landing page from the server address and the DOI. The Digital Commons Data connector builds `<server>/drafts/<id>`.
- **Figshare returns a landing page only when the item is read.** That is a second call, which the connector never makes (F93).
- **Figshare is the only one that returns no DOI at deposit.** Dataverse, Zenodo, Dryad and Digital Commons Data all return one.
- **Zenodo's reply holds `id` and `record_id` with the same number**, 1175878 in the recorded reply, and the reserved DOI carries it too. Its `conceptrecid` is one lower, 1175877.

Where each row comes from:

- **Zenodo:** a recorded sandbox reply, `src/test/resources/json/newDeposition.json` in `zenodo-java-client`, dated 23 March 2023. `[code]`
- **Dryad:** a sample reply, `src/test/resources/dryadSubmissionResponse.json` in `dryad-java-client`. The sample has no edit link. That field comes from the connector, which calls `getEditLink()` on the reply. `[code]`
- **Digital Commons Data:** a recorded reply, `src/test/resources/json/depositionCreationResponse.json` in `digital-commons-data-java-client`, dated 25 July 2024. `[code]`
- **Dataverse:** the fields the client reads, in `Identifier` and `Dataset` in `dataverse-client-java`. A full recorded reply was not seen. `[code]`
- **Figshare:** Figshare's API description (F91). `[docs]`
- **FRDR:** the API description file from its dev machine (F38). `[docs]`
- The client libraries were read on their default branches on 17 November 2026.

### Every value each connector class returns

Read from each connector's deposit method on `main` on 8 December 2026. The five connector classes are part of rspace-web since RSDEV-1324. Every message comes from RSpace's message catalog, `repository.deposit.*` in `server.apps.json`. `[code]`

**When the deposit works.** Succeeded is true in every row.

| Connector and case | Message | Repository link | DOI link |
| --- | --- | --- | --- |
| Dataverse | "Deposit succeeded." | Landing page built from the server address and the DOI, `<server>/dataset.xhtml?persistentId=<protocol>:<DOI>`. If Dataverse's persistent address holds no DOI, that address itself. | Dataverse's `persistentUrl` |
| Zenodo | "Export uploaded to Zenodo successfully." | Zenodo's `links.html`, the deposit page | `https://doi.org/` plus the reserved DOI |
| Figshare, publish not chosen | "Deposit succeeded." | The web link of a new private share link. If that call fails, the article's private address, then its public address. | None |
| Figshare, publish chosen and it worked | "Deposit succeeded and the item was published." | The `location` value from Figshare's publish call, passed on unchanged. Figshare's API description gives this as an API address (F92). | None |
| Figshare, publish chosen and it failed | "Deposit succeeded, but publishing failed: <error>" | The same link as when publish is not chosen | None |
| Dryad | "Export uploaded to Dryad successfully." | The owner's edit link, on the host of the configured Dryad address | None |
| Digital Commons Data, no plan ticked or every plan link added | "Export uploaded to Digital Commons Data successfully." | `<server>/drafts/<id>` | `https://doi.org/` plus the draft's DOI id. None when the reply has no DOI id. |
| Digital Commons Data, one or more plan links not added | "Export uploaded to Digital Commons Data successfully, but 1 plan link could not be added to the dataset. You can add it to the dataset by hand." The number and the wording follow the count. | The same | The same |

**When the deposit fails.** Succeeded is false. The DOI link is empty in every row. The repository link is empty except where a row says otherwise.

| Connector | Message |
| --- | --- |
| Dataverse | "Deposit to Dataverse failed: <reason>". If the dataset was created before the failure, for example when the file upload fails, the repository link is the draft's landing page. |
| Zenodo | "Deposit to Zenodo failed: <reason>" |
| Figshare | "Deposit to Figshare failed: <reason>". If Figshare returns no location for the new article: "Deposit to Figshare failed: Figshare could not create the article." |
| Dryad | "Deposit to Dryad failed: <reason>" |
| Digital Commons Data | "Deposit to Digital Commons Data failed: <reason>" |

**What `<reason>` is** (`DepositFailureReason`). It is the repository's own error reply when there is one: an HTTP error response, or a client error with no underlying cause. For any other error, such as a failed connection or a failure to read the export file, it is "an unexpected error occurred. Ask your administrator to check the server log." The detail is then in the server log only, because such errors can name server file paths. `[code]`

**Other outcomes.**

- **Errors a connector does not catch.** Each connector catches client errors (`RestClientException`) and IO errors. Anything else reaches RSpace, which builds a failed result itself: "Submitting the deposit failed: <reason>", with both links empty (`AsyncDepositorImpl`). The same message is used when building the deposit metadata fails, for example on a licence address that is not valid. The missing reserved DOI on Zenodo (R5) takes this path, after the draft is created and the file is uploaded. (P21)
- **No file to deposit.** A PDF or Word export that produced no file gives a failed result with the message "No file to deposit" and both links empty.
- **Figshare can report success with no link.** If the private share link call fails and the article has neither a private nor a public address, the link is empty and the result is still a success. The connector logs a warning. (P23)

**How the message reaches the researcher.** RSpace shows it in the deposit-complete notification, with HTML characters escaped and cut to 1000 characters. `[code]`

**Messages exist in English only.** The messages are no longer written in the connectors, but the message catalog has only an `en-US` folder, so a researcher using RSpace in another language still sees English. The `<reason>` part is the repository's own text and is passed on as it is. RSDEV-1783 ("Translate repository deposit result messages") was To-Do on 8 December 2026. (C8) `[code]` `[jira]`

### Summary

Read on `main` on 8 December 2026. The "creates a DOI" column is what each repository's reply holds (see "What each repository's own API returns at deposit"). The other columns are from the connector code. `[code]`

| Repository | Repository creates a DOI at deposit | Connector passes a DOI link to RSpace | What the repository link is | State RSpace leaves the deposit in |
| --- | --- | --- | --- | --- |
| Dataverse (and Borealis) | Yes, reserved | Yes, Dataverse's `persistentUrl` | Landing page of the draft, built by RSpace from the server address and the DOI | Draft. The connector refuses to publish. |
| Zenodo | Yes, reserved on RSpace's request | Yes, `https://doi.org/` plus the reserved DOI | Zenodo's `links.html`, the owner's deposit page | Unpublished. The connector creates the deposition and uploads the file, and makes no other call. |
| Dryad | Yes, as the dataset's id | No. The connector uses the id only to upload the file. | The owner's edit link, which holds a secret code | In progress, not submitted |
| Digital Commons Data | Yes, status "reserved" | Yes, `https://doi.org/` plus the draft's DOI id | Draft page, `<server>/drafts/<id>` | Draft |
| Figshare | No DOI field in our client. Figshare's API has a reserve DOI call and returns the DOI when the item is read. Our client uses neither. | No | A private share link. If the researcher chose to publish, the publish reply's `location`, which Figshare's API description gives as an API address (F92). | Private unless publish was chosen |

Four of the five repositories supply a DOI at deposit. Three connectors pass it on: Dataverse, Zenodo and Digital Commons Data. (F54 to F58)

**rspace-web reads the DOI link in two places.** Both are in `AsyncDepositorImpl`. (F96) `[code]`

- **The RAiD report** (`reportDoiToRaid`). It takes the DOI link only when the repository is Dataverse or Zenodo. The check is a fixed list of two app names with the comment "only supports DATAVERSE and ZENODO". For any other repository, Digital Commons Data included, it sends an empty string to RAiD.
- **The plan write-back** (`buildDepositReport`, called by `updateDMPS`). It sends the DOI link when the connector passed one. Otherwise it sends the repository link, and for Dryad it first turns the edit link into the landing page with the secret code removed. The value is labelled a DOI only when its host is listed in the `deposit.doi.hosts` setting (default `doi.org` and `dx.doi.org`). Any other value is labelled a URL.

**The connector code is in rspace-web since RSDEV-1324**, so the connectors no longer have versions of their own. The libraries that call each repository's API are still separate, at the versions `pom.xml` pins: `dataverse-client-java` 3.0.0, `zenodo-java-client` 1.0.0, `dryad-java-client` 1.0.0, `figshare-client-java` 1.1.0, `digital-commons-data-java-client` 1.1.0. (F55) `[code]`

**rspace-web reads the DOI link in one place only.** `AsyncDepositorImpl.reportDoiToRaid` takes `getDoiUrl()` for the RAiD report, and only when the repository is Dataverse or Zenodo. The check is a fixed list of two app names with the comment "only supports DATAVERSE and ZENODO". For any other repository it sends an empty string to RAiD. The plan write-back (`updateDMPS`) passes the repository link, not the DOI link. Read at `595f0793f`. (F96) `[code]`

**No local clone exists** of the Dryad or Figshare connector repositories, or of the Figshare client library, under `/Users/neilhanlon/projects`. The Dataverse connector is cloned there. The Digital Commons Data connector was cloned on 19 November 2026 to `/Users/neilhanlon/projects/rspace-os-fork/rspace-digital-commons-data-adapter`. `[code]`

Connector versions read match rspace-web's `pom.xml`: Dataverse 4.0.0, Zenodo 1.0.0, Figshare 2.0.0, Dryad 2.0.0, Digital Commons Data 1.0.0. (F55) This is `main`. On the RSDEV-1687 branch , `pom.xml` line 1706 pins `rspace-digital-commons-data-adapter` 1.1.0, and the other four are unchanged. (H65) `[code]`

### What is written back to a DMPtool plan

Read on `main` on 8 December 2026. Only DMPtool plans are written to. `[code]`

- **Dataverse:** the DOI link. If that Dataverse uses Handles instead of DOIs, it is the Handle, sent as an ordinary link.
- **Zenodo:** the DOI link.
- **Digital Commons Data:** the DOI link. If the reply holds no DOI id, the draft page link.
- **Figshare:** no DOI link, so the repository link. Unless the researcher chose to publish, that is Figshare's private share link, which lets anyone holding it open the unpublished deposit.
- **Dryad:** no DOI link, so the repository link. RSpace first removes the secret edit code to make the public dataset page. If the link is not in a form RSpace recognises, nothing is written.

A value is labelled a DOI only when its host is listed in the `deposit.doi.hosts` setting (default `doi.org` and `dx.doi.org`). Anything else is written as a plain link.

### What happens to the repository link after publication

What someone who is not logged in gets when they open the link RSpace received at deposit, once the dataset is published. Checked on 17 November 2026 against published datasets that RSpace did not create.

| Repository | Link RSpace receives at deposit | After publication, not logged in | Where the DOI link ends | Evidence |
| --- | --- | --- | --- | --- |
| Dataverse (and Borealis) | Landing page of the draft | The same address is the public landing page | The same landing page | `[live]` F44 |
| Zenodo | Owner's edit page, `/deposit/<id>` | Forwards to the public record, `/records/<id>` | The same public record | `[live]` two records, F51 and P14 |
| Figshare | Private share link | Not tested. The link expires after 365 days by default. | Not tested | `[docs]` P15 |
| Dryad | Owner's edit link with a code | The public form without a code opens. With a code attached it returned Not Found. See the Dryad entry. | `/dataset/doi:<doi>` | `[live]` P17 |
| Digital Commons Data | Draft page, `/drafts/<id>` | Goes to a login page. The public page is `/datasets/<id>/<version>`. | The public page | `[live]` on Mendeley Data, P18 |
| FRDR | No connector | Not tested | Not tested | |

### Dataverse

- **DOI link.** Supplied by Dataverse (`persistentUrl`), for example `https://doi.org/10.70122/FK2/GPILXM`. Reserved when the draft is created, active when the researcher publishes. `[code]` `[jira]` PRT-1053
- **Repository link.** RSpace builds it: server address plus `/dataset.xhtml?persistentId=` plus protocol, prefix and suffix. Example `https://demo.dataverse.org/dataset.xhtml?persistentId=doi:10.70122/FK2/GPILXM`. `[code]`
- **Both links end at the same landing page.** Before publication the DOI link is not active and the repository link opens only for logged-in people with permission on the draft. A Dataverse guide says an unpublished DOI shows "DOI Not Found". `[guide]` `[unverified]`
- **A second guide describes the same lifecycle.** The BSC Dataverse guide says the DOI is reserved at DataCite when the draft is created, does not resolve at doi.org until then, and is registered with the public landing page at publication. It names Dataverse's Private URL feature as the way to share a draft. (P13) `[guide]`
- **A dataset keeps one DOI across versions.** (F50)
- **Other identifier types.** Newer Dataverse versions allow a different identifier type per collection. The connector also handles handles (`hdl`). The value arrives in the same field. (R4) `[code]`
- **The connector sends every ticked plan's link.** It adds them to Other References as plain text, after the RAiD (section 9). It also reads `metadataLanguage` and `igsnInventoryLinkedItems` from the extra properties. `[code]`
- **A failed deposit can carry a link.** Every caught error returns a failed result. If the dataset was created before the failure, for example when the file upload fails, the result holds the draft's landing page and no DOI link. The earlier case of success reported for a failure (P22) no longer exists. `[code]`
- **The server address is per user.** It comes from the user's app configuration (`DATAVERSE_URL`), so any Dataverse installation can be used without new code. `[code]`

### Borealis

- **It is a Dataverse installation**, run by Scholars Portal. RSDEV-1515 lists it among "our existing repository connectors". There is no Borealis-specific code in rspace-web. (F33)
- **Version.** Production and demo both reported Dataverse `v6.12.1.3-SP` on 17 November 2026. "SP" marks Scholars Portal's own build. (F42, F45) `[live]`
- **DOIs come from DataCite Canada.** (F34)
- **A published record has the fields the connector reads**: `persistentUrl: https://doi.org/10.5683/SP4/MM4DU0`, `protocol: doi`. (F43) `[live]`
- **That DOI link forwards** to `https://borealisdata.ca/dataset.xhtml?persistentId=doi:10.5683/SP4/MM4DU0`, the exact format RSpace builds. (F44) `[live]`
- **Demo site.** `https://demo.borealisdata.ca` is live and open to anyone. It is a separate installation that needs its own account, and its settings can differ from production. (F45 to F47) `[live]` `[guide]`
- **Draft DOI timing.** A UBC guide says the DOI is assigned when the first draft is created. Other library guides say at publication. (F34, F35) `[guide]`
- **To deposit from RSpace** the Dataverse settings need three values: server address, API token and collection short name. `[code]`
- **Not tested**: a draft deposit from RSpace into Borealis. No ticket records one. (R1)

### Zenodo

- **DOI link.** RSpace always asks Zenodo to reserve a DOI (`createZenodoSubmission` passes `true`) and builds the link from `metadata.prereserve_doi.doi`. Test data example on the sandbox: `10.5072/zenodo.1175878`. (F48) `[code]`
- **Repository link.** Zenodo's `links.html`, for example `https://sandbox.zenodo.org/deposit/1175878`. The client describes it as the page "where the user can amend and publish the deposition." It is not a landing page. (F49) `[code]`
- **After publication the old link still works.** On a public published record, not logged in, `zenodo.org/deposit/<id>` forwards to `/uploads/<id>` and then to `/records/<id>`. (F51, F52) `[live]` 17 November 2026
  - Two records tested. The second, record 3944275, was tested in a separate session the same day. There `/uploads/<id>` opened directly also forwarded to `/records/<id>`, and the DOI link ended at the same page. (P14) `[live]`
  - A logged-in owner may land on the edit page instead. (R9)
  - The `/deposit/` form is left over from Zenodo's old platform, replaced in October 2023. No statement from Zenodo that the forwarding is permanent was found. (R10)
- **The deposit id and the public record id match.** (P19)
  - Zenodo's own reply to a create call holds `id` and `record_id` with the same number, 1175878 in the recorded sandbox reply, and the reserved DOI is `10.5072/zenodo.1175878`. (P25) `[code]`
  - For record 3944275, `zenodo.org/deposit/3944275` ended at `zenodo.org/records/3944275`, and the DOI `10.5281/zenodo.3944275` carries the same number. `[live]` 17 November 2026
  - The first record tested (F51) is written up with the same id on both addresses. Its number was not rechecked in the second session.
  - A third-party example of Zenodo's API shows a published deposit with a `record_html` link carrying the deposit's own id. `[guide]` `[unverified]`
  - So the public record address has the form `zenodo.org/records/<id>`, where `<id>` is the number in the deposit page address RSpace receives. That address is the dataset's landing page. The deposit page address is not.
  - **Before publication** the deposit page opens only for the owner. Zenodo's help says a draft "is not publicly accessible". `[docs]` The public record address was not tested for an unpublished draft.
  - **After publication** the deposit page forwards an anonymous visitor to the public record, as described above. So the deposit page is owner-only before publication and not after.
  - **Limits.** Two records tested. No Zenodo statement that the two ids always match was found. A new version gets its own DOI (F50), and Zenodo DOIs carry the record's number, so a new version has a different record id. `[inferred]` An address built from the deposit id would therefore point at the version the deposit created.
- **Versions.** Each version gets its own DOI, plus one DOI covering all versions. (F50) `[docs]`
- **The connector assumes the reserved DOI is present.** `getDoiUrl()` reads `getMetadata().getPrereservedDoi().getDoi()` with no null check, after the file has uploaded. If it is missing, RSpace reports the deposit as failed although the draft exists on Zenodo. (R5) `[code]`
- **It carries every ticked plan's link.** Each becomes a related identifier `isDocumentedBy` of type `publication-datamanagementplan`, with `/api/v1` and `/api/v2` removed from the link. They are placed before the RAiD, which is `isPartOf` of type `other` (section 9). `[code]`
- **Not confirmed today**: that the reserved DOI becomes active at publication. This rests on general knowledge of Zenodo.
  - Zenodo's help says a draft "is not publicly accessible, but has a DOI pre-reserved which has not been activated", and that deleting the draft loses the reserved DOI. (P14) `[docs]`
  - A university guide says the DOI is formally registered only once the record is published. (P14) `[guide]`

### Figshare

Researched on 17 November 2026. Figshare's platform is closed source. Its public GitHub organisation ([github.com/figshare](https://github.com/figshare)) holds six repositories and none contains the API server. So the evidence is Figshare's published API description ([`swagger.json`](https://docs.figshare.com/swagger.json), OpenAPI 3.0.3, shown at [docs.figshare.com](https://docs.figshare.com/)), its [older article API page](https://docs.figshare.com/old_docs/api/articles/), its user guides, RSpace's own connector source, and live reads of public records. No deposit or publish call was made, because a publish on figshare.com creates a permanent public record.

**What RSpace does on a deposit.** From `FigshareRSpaceRepository` in rspace-web (`submitDeposit`, `doPost` and `getLinkToArticle`), read on `main` on 8 December 2026. `[code]` (F90)

1. Builds the item, with one related material per ticked plan link (section 9).
2. Creates a private item with `POST /account/articles`. If Figshare returns no location for it, the deposit fails.
3. Creates a private share link with `POST /account/articles/{id}/private_links`. If that fails, it reads the item and uses `url_private_html`, then `url_public_html`.
4. Uploads the export file, and for a zip also each file inside it.
5. Only when the researcher chose "publish" in the export dialog, calls `POST /account/articles/{id}/publish`.
6. If publishing succeeds, the repository link is replaced by the `location` value from the publish response. If publishing fails, the deposit still reports success, the message says "Deposit succeeded, but publishing failed: <error>", and the link stays the private share link.

Other connector facts: it always sends the tag "RSpace", and when no subject matches it sends the category "Software testing". It never reads the item back after publishing, never reads a DOI, and has no DOI field in its article model (`ArticlePresenter` in `figshare-client-java` 1.1.0). `[code]`

**What each Figshare call returns.** From the API description. `[docs]` (F91)

| Call | Success status | Response body | Notes |
| --- | --- | --- | --- |
| `POST /account/articles` (create) | 201 | `entity_id`, `location`, `warnings` | `location` is the item's private API address. The guide's own script sends a later update to it. |
| `POST /account/articles/{id}/private_links` | 201 | `location`, `html_location`, `token` | `html_location` is the web link, for example `https://figshare.com/s/<token>`. Links expire in 365 days by default. |
| `POST /account/articles/{id}/reserve_doi` | 200 | `doi` | Example `10.5072/FK2.FIGSHARE.20345`. It is in the current API description, not only the older page. |
| `POST /account/articles/{id}/publish` | 201 | `location` only | Also a `Location` header, described as "Location of newly published article". |

**The publish response holds one value, and it is an API address.** (F92)

- The response schema `Location` has a single required field, `location`, described as "Url for item". It has no DOI, no landing page and no version. `[docs]`
- Figshare's [older API page](https://docs.figshare.com/old_docs/api/articles/) gives the example `Location: https://api.figshare.com/v2/articles/123`. `[docs]`
- A live read of that form of address for a public record (`https://api.figshare.com/v2/articles/35043362`) returns JSON with content type `application/json`, not a web page. `[live]`
- So the repository link RSpace stores and shows for a published Figshare deposit, and sends to DMPtool, is expected to be the API address. `[inferred]` from the code and the documents. Not confirmed by a real publish.

**Where the DOI and the landing page are.** They come from a second call, reading the item: `GET /articles/{id}` (public, no login) or `GET /account/articles/{id}` (owner). `[docs]` `[live]` (F93)

| Field | Meaning | Live value for record 35043362 |
| --- | --- | --- |
| `doi` | The DOI of this version | `10.6084/m9.figshare.35043362.v1` |
| `url_public_html` and `figshare_url` | The public landing page | `https://tandf.figshare.com/articles/dataset/<title>/35043362` |
| `url_public_api` and `url` | The API address | `https://api.figshare.com/v2/articles/35043362` |
| `url_private_html` | The owner's edit page | `https://figshare.com/account/articles/35043362` |
| `version` | Version number | 1 |
| `status`, `is_public` | Publication state | `public`, true |
| `published_date` | Date first published, null if not published | 2026-11-17 |

- The owner's read also has `curation_status`, example "approved". `[docs]`
- An institution's portal uses its own domain and can use its own DOI prefix. A record on the USDA portal had DOI `10.15482/USDA.ADC/32029500.v1` and a landing page on `agdatacommons.nal.usda.gov`. `[live]`
- The public API returns 404 for an id that is not public. `[live]`

**DOIs and versions.** From Figshare's [versioning guide](https://info.figshare.com/user-guide/how-versioning-works/). `[docs]` `[live]` (F94)

- "Every Figshare item or collection version has a DOI." The exception is where a publisher or institution supplies its own DOI.
- The version DOI is the base DOI plus `.v` and the version number. "The base DOI always points to the latest public version."
- Live check: `https://doi.org/10.6084/m9.figshare.35043362` forwards to the landing page, and the `.v1` form forwards to the same page with `/1` appended.
- Each publish creates a new public version. Later edits change only the private copy until the item is published again. Changes to the title, authors or files trigger a new version. `[docs]`
- In Figshare's guide, an unpublished "Untitled Item" has `"doi": ""`. So an item has no DOI until one is reserved or the item is published. `[docs]` `[inferred]`
- The guide on [publishing with a paper](https://info.figshare.com/user-guide/how-to-publish-a-dataset-at-the-same-time-as-the-associated-paper/) says of a reserved DOI: "The DOI that was reserved, will now be minted (go live)" on publication. `[docs]`

**When a publish call does not make the item public.** (F95)

- **Embargo.** "If the whole article is under embargo, it will not be published immediately, but when the embargo expires or is lifted." `[docs]`
- **Institutional review.** Where an institution has review turned on, publishing sends the item for review first. The versioning guide says: "new versions or updates to existing versions are created only when the request is approved." The API has review calls (`GET /account/institution/reviews`) with status pending, approved, rejected or closed. `[docs]`
- **What the publish call returns for an item that goes to review is not documented.** `[unverified]`
- **Missing metadata.** The older page shows a 400 response, "Missing mandatory field for publication - authors". Figshare's [API guide](https://info.figshare.com/user-guide/how-to-use-the-figshare-api/) says categories and keywords "are required for publishing". `[docs]`

**Private share links.** `[docs]`

- A private share link lets anyone holding it view the unpublished item, with author details removed. Figshare's [guide](https://info.figshare.com/user-guide/how-to-use-private-links/) warns: "anyone with the link can access your item, even if your item is unpublished!" (P15)
- Private links expire in 365 days by default. An expiry date can be set, and the owner can disable a link. (P15)
- Whether a private link still opens after the item is published was not found. (P15)

**Reserving a DOI.** Figshare's [guide](https://info.figshare.com/user-guide/how-to-reserve-a-doi/) describes a "Reserve DOI" action on the metadata page, and says: "Once a DOI is reserved and before the item becomes public, you can disable the DOI if needed." The API call is listed in the table above. RSpace's client does not use it. (P16) `[docs]` `[code]`

**Figshare is the only repository where RSpace can publish at deposit.** Only its export dialog has a publish control (`FigshareRepo.tsx`). The Dataverse connector throws "Publishing deposit is not supported." if asked. The Zenodo, Dryad and Digital Commons Data connectors contain no publish code. (P24) `[code]`

**A deposit can succeed with no link at all.** If the private share link call fails and the item has neither `url_private_html` nor `url_public_html`, the link is empty and the result is still a success. (P23) `[code]`

### Dryad

- **A DOI exists from the start.** Dryad's reply contains `"identifier": "doi:10.7959/dryad.5dv41ns2h"`. Its help page says "as soon as you start a data submission, a DOI is reserved for that dataset" and that it "will remain unchanged through publication". (F57, F65) `[code]` `[docs]`
- **The DOI is not reserved with DataCite.** Dryad's source says "we are not reserving ahead with datacite, so just return the DOI". DataCite first hears of it from the publication job. (F63) `[code]` Dryad source at commit `66ac924`
- **Publication is far off.** RSpace never submits the dataset. Dryad's states are in_progress, processing, awaiting_payment, peer_review, queued, curation, action_required, withdrawn, embargoed, to_be_published, published, retracted. (F64) `[code]`
- **What RSpace does with the DOI.** It uses it as the dataset's id to upload the file, then drops it. The connector returns only the edit link. `[code]`
- **Why.** In 2022 the result had one link slot and the team filled it with the edit link, because the researcher must finish the dataset in Dryad. The test script says the link "should take you to the in-progress dataset". No ticket mentions the DOI. (F59) `[jira]`
- **The edit link ends in a secret code.** Dryad generates a random code, and a matching code allows changes to the submission without logging in. (F70) `[code]`
- **RSpace no longer writes that code into a plan.** Before RSDEV-1687 it swapped `/stash/edit/` for `/stash/dataset/` and left the code attached (F71). Now `getDryadPublicUrl` and `landingPath` in `AsyncDepositorImpl` turn the edit link into the landing page, on the link's own host: (E8, F72) `[code]`
  - `/stash/edit/<doi>/<code>` becomes `/stash/dataset/<doi>`.
  - `/edit/<doi>/<code>` becomes `/dataset/<doi>`.
  - A link already starting `/dataset/` or `/stash/dataset/`, with no query, fragment or user part, is sent unchanged.
  - Any other link sends nothing.
  - The DOI is taken as the first path segment after `/stash/edit/` or `/edit/`, and must start with `doi:`. `AsyncDepositorImplTest` covers each of these cases.
- **The local mock's link is rejected.** The Dryad mock returns the edit link `/stash/edit/dataset/doi%3A10.5061%2Fdryad.mock1`. Its first segment after `edit/` is `dataset`, not a DOI, so nothing is sent. The log outcome is `NOTHING_TO_SEND` and the plan line reads "Dryad returned no link that RSpace could add to the plan, so nothing was added." Whether Dryad itself ever returns a link with a `dataset/` segment after `edit/` is not known. (E8, H61) `[code]`
- **Nothing more is logged about a rejected link.** `NOTHING_TO_SEND` is the same outcome as a repository that returned nothing. (H62) `[code]`
- **The criterion about a landing page has not been shown live.** (H63) RSDEV-1687 criterion 2 (a landing page URL reported when there is no DOI) could not be shown on a local stack, because the only mocked repository without a DOI link is Dryad and its mock link is rejected. Which link shape the real Dryad returns could not be checked, because Dryad's test connection has been broken since June 2024 (RSDEV-288). `[code]` `[jira]`
- **The deposit notification still shows the edit link, with its code.** (H64) It shows the connector's link unchanged, and it goes to the researcher who made the deposit. The rewrite applies to what goes to DMPtool and to the plan notification. The code cannot reach DMPtool, the plan notification, or the DMPtool failure log lines, which hold the status only. `[code]`
- **The connector sends every ticked plan's link** as `relatedWorks` entries with the relationship `data_management_plan` (section 9). `[code]`
- **Live forwarding for a published dataset, not logged in.** Tested on `doi:10.5061/dryad.wwpzgmsgx`. (P17) `[live]` 17 November 2026
  - `/stash/dataset/<doi>` forwards to `/dataset/<doi>` and opens. This holds with the DOI written plainly or percent-encoded.
  - `/stash/dataset/<doi>/<code>` forwards to `/dataset/<doi>/<code>` and returns Not Found. The code used was made up. A real edit code was not tested.
  - `/stash/edit/<doi>` with no code ends on Dryad's home page.
  - The DOI link forwards to `/dataset/doi:<doi>`.
- **Dryad has never worked in production.** As of 22 April 2026 the Dryad production server has no callback URLs configured. So a link with a code, written by the old code, can only be on plans on DMPtool's test site. (F73) `[notes]`
- **The connection has been broken on test servers since June 2024** (RSDEV-288). Dryad said that RSpace was the only group using this type of authorization. (F62) `[jira]` See "Dryad connection" below.

### Dryad connection

Why a researcher cannot connect RSpace to Dryad's test site. First read on 19 November 2026. The code facts were read again on `main` on 8 December 2026.

- **How RSpace connects.** Clicking connect calls `POST /apps/dryad/connect`, which sends the browser to `<dryad.base.url>/oauth/authorize` with `client_id`, `redirect_uri`, `response_type=code`, `scope=all` and `state`. The `redirect_uri` is the RSpace server address plus `/apps/dryad/callback`, percent-encoded. The callback swaps the code for a token at `/oauth/token`, sending the same `redirect_uri`, then reads the Dryad user id from `/api/v2/test`. No refresh token is stored. (`DryadOAuthController`) (D1) `[code]`
- **The default Dryad address is the test site**, `https://sandbox.datadryad.org` (`dryad.base.url` in `defaultDeployment.properties`). The client id and secret are empty by default and set per server. (D1) `[code]`
- **Dryad's login is built on Doorkeeper**, a Ruby login library. Both error texts below are Doorkeeper's own messages. (D2) `[inferred]`
- **The error on an RSpace test server, 19 November 2026:** "The requested redirect uri is malformed or doesn't match client redirect URI." It is the same text reported in RSDEV-288 in June 2024. (D3) `[live]`
- **The request RSpace sent is correct.** Its `redirect_uri` decodes to exactly `https://<test server>/apps/dryad/callback`, the address the callback listens on. Dryad shows the error on its own page and never returns to RSpace. (D3) `[live]` `[code]`
- **Dryad recognises the client id.** For an unknown id Doorkeeper shows an unknown client error instead. So a client with that id exists on the test site, and its list of allowed return addresses does not hold the test server's address. Either Dryad changed or cleared the list, or the address was never on it. (D4) `[inferred]`
- **A different error on 22 April 2026:** "Translation missing: en.doorkeeper.errors.messages.invalid_request.missing_param". Doorkeeper found a required value missing from the request, and Dryad's site has no English text for that message. RSpace sends every standard value. One possible cause is that Dryad began requiring PKCE, an extra code challenge value RSpace does not send. Not confirmed. (D5) `[notes]` `[inferred]`
- **History of RSDEV-288.** (D6) `[jira]`
  - July 2024: ResearchSpace asked that Dryad confirm the client still works for a list of RSpace domains.
  - September 2024: Dryad replied that RSpace is the only group using this login method and that a bug had slipped through during other API updates. They said they would investigate.
  - October 2024: ResearchSpace asked whether RSpace could switch to a more common login method.
  - January 2026: no reply from Dryad was reported. ResearchSpace emailed Dryad again, asking them to look again, create a new client, or name another login method.
  - February 2026: testing for RSTEST-443 found the fault still present. The ticket is still In Progress.
- **The return address list is held by Dryad.** RSpace cannot change it, and no RSpace code change removes this error. A web search on 19 November 2026 found no public Dryad page on registering clients or return addresses. (D7) `[inferred]`

### Digital Commons Data

- It is the institutional edition of Mendeley Data. The API is titled "Digital Commons Data API", server `https://api.data.mendeley.com`. `[docs]`
- **A DOI exists from the start.** The reply contains `"doi": {"status": "reserved", "id": "10.17632/d7s7hypvt4.1", "prefix": "10.17632"}`. (F58) `[code]`
- **Three DOI states**: reserved, requested, allocated. (F66) `[docs]`
- **The DOI includes the version number** (`.1`). (F67) `[docs]`
- **The prefix is a separate field**, so it may differ between institutions. (F69) `[inferred]`
- **RSpace never publishes.** The publish call is `POST /active-data-entities/datasets/published` and our client has no method for it. (F68) `[code]` `[docs]`
- **What RSpace does with the DOI.** The connector passes it on as the DOI link, `https://doi.org/` plus the DOI's `id`. The repository link is still `<server>/drafts/<id>`. Until November 2026 the DOI was read and never used. `[code]`
- **Why it was left out at first.** Built in 2024 as a minimum. A ticket comment, 20 September 2024: "we only implemented the minimum viable solution." No ticket mentions the DOI. (F60) `[jira]`
- **Plans can be linked to a deposit here.** The export dialog shows the plan selector, and each ticked plan's link is added to the draft as a related link (section 9). `[code]`
- **Draft link after publication, not logged in.** Tested on `data.mendeley.com`, not on an institutional site. (P18) `[live]` 17 November 2026
  - `/drafts/zmx9x8828z`, the draft of a published dataset, goes to a login page.
  - The public page is `/datasets/w5y32cs5zx/1`. The draft's id and the published dataset's id differ in this example.
  - The DOI link `https://doi.org/10.17632/w5y32cs5zx.1` forwards to that public page.

### Digital Commons Data in RSpace

How RSpace connects to Digital Commons Data, where the connector lives, and how the DOI and the plan links are passed on. Read on `main` on 8 December 2026, and in the jar of the pinned client library.

**Settings.** (C1) `[code]`

- Five properties: `dcd.client.id`, `dcd.client.secret`, `dcd.base.url`, `dcd.callback.base.url`, `dcd.client.scope`.
- In rspace-web they are in `src/main/resources/deployments/defaultDeployment.properties`. The client id, the secret and the callback address are empty. `dcd.base.url` is `https://data.mendeley.com` and the scope is `openid profile email dcd:profile`.
- `DigitalCommonsDataController` reads all five. `PropertyHolder` reads `dcd.base.url` only.

**How RSpace uses it.** (C2) `[code]`

1. **Connecting.** `DigitalCommonsDataController` serves `/apps/digitalcommonsdata`: connect, callback, token refresh, a connection test and disconnect. It extends `BaseOAuth2Controller` and saves the researcher's token as a user connection.
2. **Wiring.** `BaseConfig.digitalCommonsDataRepository()` creates the connector. `RepositoryDepositHandlerImpl` and `DigitalCommonsDataUIConnectionConfig` give it the server address and the researcher's token.
3. **Depositing.** The export runs through the shared deposit path. `AsyncDepositorImpl` calls the connector's `submitDeposit`, which creates a draft, uploads the export file, adds one related link per ticked plan, and returns the deposit result.

**Where the code is.** (C3) `[code]`

| Part | Where | What it holds |
| --- | --- | --- |
| The connector | rspace-web, since RSDEV-1324. One class, `com.researchspace.dcd.rspaceadapter.DigitalCommonsDataRepository`, implementing `IRepository`. | Until then it was the separate project `rspace-digital-commons-data-adapter`. |
| `digital-commons-data-java-client` | A separate library under the `rspace-os` GitHub organisation, version 1.1.0, pinned in rspace-web's `pom.xml` and fetched through JitPack | The API client and its reply models. Its calls: create a draft, upload a file, add a related link, delete a draft, test the connection. |

**The DOI link.** (C4, C5) `[code]`

- **Why it was missing.** The client always read the DOI, and the shared deposit result always had a DOI link slot. The connector used the result's three-value constructor, so the DOI link was always empty.
- **The fix.** Pull request 9 on `rspace-digital-commons-data-adapter` was merged on 23 November 2026 and released as 1.1.0. The connector then moved into rspace-web with that change.
- After a deposit the result's DOI link is `https://doi.org/` followed by the DOI's `id`, for example `https://doi.org/10.17632/d7s7hypvt4.1`. The repository link, `<server>/drafts/<id>`, did not change.
- If the reply has no DOI, or a DOI with an empty `id`, the DOI link is left empty and the deposit still succeeds.

**The plan links.** `[code]`

- **The client call.** Version 1.1.0 of the client (RSDEV-1999) has `addRelatedLink`, which posts to `/active-data-entities/datasets/drafts/<id>/related_links`.
- **What the connector sends** (RSDEV-2003). After the file is uploaded, one call per ticked plan link, in order, with the relation `related_to` and the source type `dataset`. The link is sent as the platform published it.
- **Those two values are not confirmed.** They were seen on public Digital Commons Data datasets. No real deposit has shown that the call accepts them (section 14).
- **A link that cannot be added does not fail the deposit.** The other links are still tried, and the researcher is told how many were not added. A refusal is logged by its HTTP status, without the service's reply.
- **Two limits in the client.** It throws when the service accepts a link but sends an empty reply, so that link is counted as not added. It sets no time limits.

**What was needed before a plan could receive the DOI.** (C6) `[code]` All three are done on `main`.

1. A connector release that passes the DOI link on.
2. The plan selector for Digital Commons Data in the export dialog (`ExportRepo.tsx`).
3. The write-back sending the DOI link when there is one (`AsyncDepositorImpl.buildDepositReport`).

**A deposit on a test server.** (C7) `[live]` 19 November 2026

- A deposit from an RSpace test server created the draft `https://data.mendeley.com/drafts/85pj76r72h`.
- The draft's landing page shows "Reserved DOI: 10.17632/85pj76r72h.1".
- The draft id and the DOI suffix are the same here. In the P18 example the draft id and the published dataset's id differ.

### FRDR

No connector exists. Everything here comes from FRDR's documentation, its API description file on a dev machine, and Jira.

- **A DOI exists from the start.** "A Digital Object Identifier (DOI) is assigned as soon as you start a dataset deposit." The FRDR tech lead says the same in RPD-326. (F36) `[docs]` `[jira]`
- **The DOI link is dead until a curator approves.** The links "will not work until after a data deposit is approved by a curator." A curator can also return the deposit to the researcher. (F37) `[docs]`
- **States.** In Progress, In Curation, Under Embargo, Published. (F40) `[docs]`
- **Approval arrives by email only.** Neither the docs nor the API file describe a callback. (F40)
- **A new version gets a new DOI.** (F41) `[docs]`
- **The create call returns a landing page address.** In the OpenAPI file from `dev1-web-n1.frdr.ca`, `POST /collections/{id}` returns `id`, `handle` (a UUID) and `dc.identifier.uri` of the form `https://<host>/repo/dataset/<uuid>`. (F38) `[docs]`
- **The API file never mentions a DOI.** The word occurs zero times. FRDR's command-line client shows the DOI after the submit step, so it is reachable somehow. Which call and field carry it is not known. (F39)
- **Command-line client.** Not public. Commands create a submission (with a Globus transfer), submit it, and display a dataset. `[docs]`
- **Globus.** Large deposits move over Globus under the researcher's own identity, not a service account. RSpace's export builds a file locally and uploads it over HTTP. The architecture is undecided and blocked by RPD-212. (I4) `[jira]`
- **Metadata.** DataCite 4.7 is agreed. FRDR may require a Special Storage Group template, estimated at 2 to 3 extra weeks. (I5) `[jira]`
- **Dev machine.** `https://dev6-web-n1.frdr.ca/`, publicly reachable, nine test datasets, test DOIs `10.80217/dev6n.*`. Login was never tested. Production DOIs seen use prefix `10.20383`. (I6) `[jira]` `[docs]`
- **RSpace's deposit model does not fit curation.** The connector interface returns one result at the time of deposit. RSpace keeps no deposit record afterwards and has no polling or callback. (I2) `[code]`
- **Unanswered in the tickets**: how a researcher chooses FRDR over Borealis, whether FRDR itself writes back to the plan on publication, and how sensitivity tags travel. (I8) `[jira]`
- **RSpace minting DOIs itself** is out of scope until Phase 2 (RSDEV-1515). `[jira]`

## 9. Plan identifier in exports and deposit metadata

Background to RSDEV-1696. This was criterion 3 of RSDEV-1687 and was moved to its own ticket on 17 November 2026. RSDEV-1696 and RSDEV-2003 are merged. Read on `main` on 8 December 2026. `[code]` The decisions are recorded in `DevDocs/adr/0019-plan-references-in-exports.md`.

**One list of plans per export**

- **The ticked plans are turned into one list, once per export request.** `ExportController` calls `PlanReferenceResolver`, which gives each plan a title, a platform name and an identifier (`PlanReference`). The export file and the deposit metadata both use that list.
- **Only the exporter's own plans are used**, in the order of the user's plans. A ticked id that is not one of the user's plans is left out. If none is found, a warning is logged.
- **It runs inside the export request, before the request answers**, and reads each ticked plan's stored file.
- **Plans appear only on exports that go to a repository.** The export dialog sends ticked plans only with a repository deposit.
- **A ticked plan is used whatever state its platform is in.** Nothing checks whether the integration is enabled, available or connected. (H73)

**How a plan's identifier is chosen** (P28)

1. For DMPtool, DMPonline and DMP Assistant plans, `dmp_id.identifier` from the stored plan file. The file can hold the plan at the top level, inside a `dmp` object, or as the first entry of an `items` list. For Argos plans, `doi` from the stored file.
2. Otherwise the plan's stored DOI link.
3. Otherwise the plan's stored plan link.
4. A bare DOI (`10.<digits>/<rest>`) becomes `https://doi.org/<value>`.
5. A value that is not an http or https address with a host is skipped and the next source is tried.

- **The identifier is kept as the platform published it.** A DMPonline or DMP Assistant plan without a DOI is identified by its API address.
- **A stored file that cannot be read** logs a warning with the error type only, and the stored links are tried.
- **A plan with no identifier is still listed** by title and platform. A warning is logged.
- **DMP Assistant plans have an empty stored DOI link**, so their identifier comes from the stored file or the plan link (section 5). DSW plans are not read from a file and use their stored links.

**The export file**

- **`manifest.txt`** has three lines per plan, numbered from 1 in list order: `DMP <n> identifier`, `DMP <n> platform` and `DMP <n> title`. A plan with no identifier has no identifier line, and a plan with an unknown platform has no platform line. Line breaks in a title become spaces. The lines follow "Exported by", "OrcidID" and "ProjectID" (the RAiD). (`ArchiveManifest.addLinkedPlans`)
- **`ro-crate-metadata.json`** has, per plan, a `CreativeWork` entity with the id `#dmp-<n>`, `additionalType` "OutputManagementPlan" and `name`, plus `identifier` and `url` when the plan has an identifier. Each platform is an `Organization` entity, `#dmp-platform-<SOURCE>`, named as the plan's `publisher`. The root dataset lists the plans in `subjectOf`. Local ids are used because two plans can share a link. (`RoCrateHandler.addLinkedPlans`)
- **Export id.** Every archive export has a random UUID, `archiveId`, in `manifest.txt`. A PDF or Word export has none. (F22)
- **The RAiD follows the same route.** `ExportController` checks the project group's RAiD, `ExportArchiveDialogConfigDTO.toArchiveExportConfig` copies it to the archive settings, `ExportImportImpl.initializeArchiveManifest` writes the "ProjectID" line, and `RoCrateHandler.createRaidContextEntity` writes a `ResearchProject` entity.

**Which export holds which file** (P27)

The file RSpace builds is the file sent to the repository, so the manifest and the RO-Crate file sit inside the deposited dataset.

| Export format | `manifest.txt` | `ro-crate-metadata.json` | Where a ticked plan is named |
| --- | --- | --- | --- |
| XML archive (`.zip`) | Yes | No | Manifest, deposit metadata |
| HTML archive (`.zip`) | Yes | No | Manifest, deposit metadata |
| ELN archive (`.eln`) | Yes, moved into the schemas folder | Yes | Manifest, RO-Crate file, deposit metadata |
| PDF or Word | No | No | Deposit metadata only |

- **The RO-Crate file is written only for the ELN archive** (`AbstractArchiveExporter` checks `isELNArchive()`).
- **PDF and Word exports go through `POST /export/ajax/export`.** Archives go through `POST /export/ajax/exportArchive`. Both resolve the ticked plans.
- **Order.** The archive is built before the deposit. Write-back happens after the deposit (section 4).

**The deposit metadata**

- **`SubmissionMetadata.dmpIdentifiers`** holds the link of every ticked plan that has one, in list order. It is filled for every repository and for both export routes (`AsyncDepositorImpl.setPlanIdentifierOnSubmissionMetadata`). Plans without a link are left out. Repeats are not removed, so two ticked plans with the same link send that link twice.
- **Each connector maps the list to its repository's own field.**

  | Repository | Field | One entry per plan link | Link sent |
  | --- | --- | --- | --- |
  | Zenodo | `related_identifiers` | Relation `isDocumentedBy`, resource type `publication-datamanagementplan`, before the RAiD entry | `/api/v1` and `/api/v2` removed |
  | Dataverse and Borealis | Other References | Plain text, after the RAiD | As published |
  | Dryad | `relatedWorks` | Relationship `data_management_plan`. Identifier type `DOI` when the link's host is listed in `deposit.doi.hosts`, otherwise `URL`. | As published |
  | Figshare | `related_materials` | Relation `IsDocumentedBy`. Type `DOI` when the link's host is listed in `deposit.doi.hosts`, otherwise `URL`. | The bare DOI for type `DOI`, otherwise as published |
  | Digital Commons Data | Related links, added with one call per link after the file is uploaded | Relation `related_to`, source type `dataset` | As published |

- **Zenodo gets the plan page, not the API address.** So one Zenodo export can carry two addresses for the same DMPonline or DMP Assistant plan without a DOI: the export file holds the API address, and Zenodo receives the plan page.
- **A ticked plan cannot fail a deposit.** Nothing in this step throws for a plan. Any number of plans can be ticked for any repository.
- **On Digital Commons Data a link can be refused after the deposit has succeeded.** The deposit still succeeds and the researcher is told how many plan links were not added (section 8).
- **A ticked plan that no longer exists** is left out here, and the plan notification says "A plan you selected no longer exists, so it was not updated."
- **Argos.** An Argos plan's DOI now goes to every repository, and into the export file, as a `https://doi.org/` link. It is sent only when the stored plan file holds a DOI. Argos plans have a blank stored DOI link and plan link, so without a DOI nothing is sent to the repository and the researcher is not told. The plan is still named by title and platform in the export file. (F75)
- **None of the five mappings has been confirmed by a real deposit** (section 14).

## 10. Which plans the export dialog offers

Background to criterion 4 of RSDEV-1687. Read on `main` on 8 December 2026. `[code]`

**What the server sends**

- **Every stored plan, whatever is switched on.** (E7) The dialog asks `GET /repository/ajax/repo/uiConfig` (`RepositoryConfigurationController`), which lists the user's active repositories. To each one it attaches every stored plan of the user (`DMPUpdateHandler.linkablePlans`). DSW plans are included. The earlier check that at least one DMP integration is enabled, and the earlier DSW filter, are gone.
- **When no plans are attached.** The user has no active repository, or has no stored plan. If listing the plans fails, the repositories are returned without plans and a warning is logged.
- **Listing can change plan rows.** For each plan with no recorded platform it works the platform out from the stored file and saves it (H48).
- **What each plan carries** (`LinkedDMP`). RSpace's row id, the title, the platform's plan id, `platformName` and `writeBackStatus`. `platformName` is empty when the platform is unknown.
- **`writeBackStatus`** is `OK` or the reason the plan will not be updated. The reasons are checked in this order, and the same rule is used after a deposit:
  1. `UNKNOWN_SOURCE`: the plan has no recorded platform.
  2. `PLATFORM_OFF`: the integration is not both available and enabled.
  3. `NOT_SUPPORTED`: no reporter exists for the platform. Today that is every platform other than DMPtool.
  4. `NOT_CONNECTED`: the user has no connection to the platform.
- The test `DMPUpdateHandlerTest.everyPlanIsLinkableWhateverIsSwitchedOn` covers listing every plan.

**What the dialog shows**

- **The plan selector appears for all five repositories**: Dryad, Dataverse, Figshare, Zenodo and Digital Commons Data (section 8, H67). It appears only when the server attached plans.
- **It is a switch with a table under it.** The switch is labelled "Associate export with a Data Management Plans (DMPs)". The table has one row per plan, with a tick box, the title and the plan id.
- **Any number of plans can be ticked, for any repository.** Zenodo's one-plan limit and its alert are gone.
- **A plan that will not be updated shows a warning under its title and can still be ticked.** The four texts:
  - "<platform> is not connected, so this plan will not be updated."
  - "<platform> is switched off, so this plan will not be updated."
  - "RSpace cannot yet update plans on <platform>, so this plan will not be updated."
  - "RSpace does not know which service this plan came from, so it will not be updated."
- **A ticked plan with a warning is still used in the export.** It is named in the export file and its link is sent to the repository. Only the update of the plan itself is skipped (section 9).

**Where the plan selection is kept** (H75)

- **The export dialog holds the switch and the ticks itself** (`Export/repositories/common.ts`, type `RepositoryForm`, fields `linkDMP` and `selectedPlans`). They survive Back and Next, and a change of repository.
- **Ticks are sent only while the switch is on, and only for plans still in the list** (`Export/repositories/buildRepositoryConfig.ts`, `plansToSend`). With the switch off the request holds an empty `selectedDMPs`. The ticks are kept and are sent again when the switch is turned back on.
- **Changing the repository export choice on the format step resets the whole repository step**, the switch and the ticks included (`ExportDialog.tsx`).

**Wording** (H76)

- The same text, "<platform> is switched off, so this plan will not be updated.", is shown to a user who has not enabled the integration and to a user for whom the system administrator has made it unavailable. One can fix it on the Apps page and the other must ask an administrator.

**Accessibility** (H77)

- Each warning is linked to its plan's tick box with `aria-describedby`, and the tick box's label names the plan's title.

## 11. Failures and tokens

Read on `main` on 8 December 2026. `[code]` unless tagged otherwise.

**What the researcher is told**

- **Write-back outcomes are shown to the researcher.** After a deposit with ticked plans, a plan notification lists each plan with its outcome: the link that was added, the link that could not be added and why, or the reason the plan was not updated (not connected, switched off, not supported, unknown source, no link to add). The same outcome is written to the server log, one line per plan (section 4).
- **If the whole write-back step fails**, the researcher gets a notification that RSpace could not update the plans and that the deposit can be added to them by hand. The error is logged at ERROR.
- **Write-back cannot fail the deposit.** `updateDMPS` never throws, and it runs after the deposit-complete notification is sent.
- **What the plan line says when DMPtool does not accept the link.**
  - HTTP 401: "DMPTool refused the update because RSpace is no longer authorised. Reconnect DMPTool on the Apps page."
  - Any other HTTP error: "DMPTool refused the update (error <status>)."
  - No answer or a connection error: "DMPTool could not be reached."
  - No stored DMPtool connection: "Access token isn't enabled - user must connect in Apps page."
- **The RAiD report notifies the researcher of success or failure** (`notifyRaidUpdateComplete`, `raidUpdateCompleteNotification.vm`). It runs only for a Dataverse or Zenodo deposit with RAiD chosen.
- **Write-back has broken on several occasions.** TSK-384 ("Adding dataverse link to dmptool plans upon export from RSpace not working", To-Do), RSPAC-2789 ("Exporting to Dataverse/Dryad with a DMP does not work", Done), RSDEV-528 ("dmptool DMP not updated after exporting RSpace archive", Done), RSDEV-903 ("Dataverse export overwrites DOI link in DMP details metadata", Done), PRT-1053 ("Dataverse export with associated DMP creates dataset DOI but backlink does not appear in DMPHub", solved otherwise). `[jira]` read 8 December 2026

**Tokens**

- **Write-back uses the researcher's stored DMPtool access token.** It runs in a background job (`archiveTaskExecutor`) after the deposit. It does not refresh the token, so an expired or withdrawn token gives the 401 line above.
- **DMP Assistant's token refresh is in the web layer.** `DMPAssistantController.refreshToken` takes the request's model and user, and is called when a request finds the token near expiry. A background job cannot call it as it stands. That its access tokens last two hours is from DMP Assistant's documentation and was not rechecked. `[code]` `[docs]`
- **A slow service call writes its arguments to the app log.** `ServiceLoggerAspct` logs a warning for any service call that takes longer than `slow.transaction.time`, default 1000 ms. The line includes the call's arguments, each cut to 100 characters, unless the method carries `@IgnoreInServiceLoggerAspct` with `ignoreAllRequestParams` set. (E10)
- **That line no longer prints a repository's token.** `RepositoryConfig`, the argument that printed it, leaves its `identifier` and `password` out of its text form since RSDEV-1324. Before that, a slow deposit call wrote a Dryad token and a Zenodo key to the log (E10, H82).
- **The write-back log lines hold no token.** The summary line names the plan row, the user, the platform, the plan id and the outcome. The value sent is logged only when it is a DOI link. A repository link is not logged, because it can carry an access token (a Figshare private link). A DMPtool refusal logs the HTTP status only, because DMPtool's reply can repeat the link. (H78)

**What is logged, and where**

- **Where the lines go.** (H79) The Docker dev stack uses `log4j2-dev.xml`, whose root logger writes to the console only, so application lines go to the container's standard output (`./docker/dev/rspace-dev logs app`). The default configuration, `log4j2.xml`, sends the root logger to `error.log`. In both, request, audit, security and slow-request lines have their own files.
- **Levels.** (H80) A write-back that worked is an INFO line, "Write-back to plan row <row> of user <user> on <platform> (plan id <id>): REPORTED, written: true". Any other outcome is a WARN, one line per plan. A DMPtool refusal is a WARN with the HTTP status. A connection error is a WARN with only the exception class. ERROR is kept for a failure of the whole step and for a failure to send the notification. A full stack trace is logged when a plan's write-back throws (`DmpToolReporter`, `DMPUpdateHandler`) and when saving a detected platform fails (`DMPManagerImpl`). An alert on ERROR does not fire for a refused write-back.
- **A DMPtool call that never answers.** (H83) The DMPtool client (`DMPToolClientImpl`, `dmptool-java-client` 1.0.0, read with `javap`) builds `new RestTemplate()` with no time limits. A call that never answers logs nothing and sends no plan notification, because the notification is sent after the calls return. The deposit-complete notification is already sent by then. The background job's thread stays held, and the RAiD report waits on the same result (`reportDoiToRaid` waits for the deposit to finish), so it is blocked too. Not tested. RSDEV-1742 (To-Do on 8 December 2026) adds time limits to other clients and does not mention DMPtool. `[code]` `[jira]`
- **Analytics.** (H85) Each DMPtool write-back records a "DMP used" analytics event (`dmpsViewed`). With analytics off, the log reads "ignoring dmp usage event".

## 12. DataCite and B2INST inside RSpace

RSpace talks to DataCite directly only in Inventory, never in document export or repository deposit. `[code]`

- **DC1. IGSN identifiers for Inventory items.** RSpace is a DataCite client. A sysadmin enters the server address, account and DOI prefix. RSpace registers a draft DOI, publishes, retracts, updates or deletes it, and serves the public landing page. Code: `DataCiteConnector`, library `datacite-java-client` 1.4.0.
- **DC2. PIDINST identifiers for instruments.** A second client with its own settings. B2INST is the alternative provider.
- **DC3. Lookup of existing instrument DOIs.** Anonymous reads of the public DataCite registry.
- **DC4. Vocabulary only.** Inventory link relation types copy the DataCite 4.7 list. The metadata sidecar file uses a DataCite 4.3 style layout. The Fieldmark import requires DataCite to be enabled.

**RSpace does not mint dataset DOIs for repository deposits. The repository does.**

**B2INST** is a European registry for scientific instruments, built by EUDAT and run by GWDG at `b2inst.gwdg.de`. It issues Handles. RSpace's `B2instConnector` registers a draft, updates or deletes it, and submits it to a community where a curator must accept it. It cannot retract. It is the one place where RSpace already deals with an external service that holds a submission in curator review, reading the review request and the published record separately to work out the state.

## 13. Risks using DOI links

Risks that apply to any use of DOI links:

| Code | What |
| --- | --- |
| R6 | A DOI link does not open before publication. |
| R7 | If the researcher never publishes, the DOI never works. The repository link has the same weakness. |
| R8 | A Zenodo value sent as a DOI link changes type in DMPtool from url to doi, which triggers citation lookup. |
| R4 | Some Dataverse collections may use a non-DOI identifier. |
| | Dryad: higher chance than Dataverse or Zenodo of a DOI that never works, because DataCite is not told until publication and publication follows payment, peer review and curation. |
| | FRDR: a DOI that is dead for the length of curation and may never be approved. |
| | Digital Commons Data: the DOI names version 1. |

## 14. Not known or not verified

Checked on 8 December 2026 against the code on `main`, CI results and Jira. A question stays here only if none of those answers it.

| Code | Question | Who or what can answer |
| --- | --- | --- |
| M1 | Does DMP Assistant have any undocumented write call? | DMP Assistant contact |
| M2 | Does the DMP Assistant fork contain DMPtool's related identifiers model? | DMP Assistant contact |
| | Will DMP Assistant adopt the common API, and when? | DMP Assistant contact |
| M3 | Does DMP Assistant register a DOI for a plan, or is the plan identifier always a URL? | DMP Assistant contact |
| M4 | Application registration for staging and production, and test accounts. | DMP Assistant contact |
| M5 | Is background token refresh acceptable, and when does client credentials login arrive? | DMP Assistant contact |
| | Outcome of the 12 November 2026 meeting with the DMP Assistant contact. | Not recorded in this document |
| | Which shape will a DMP Assistant write call accept: a dataset entry, a related identifier, or something else? | DMP Assistant contact |
| F39 | Which FRDR API call and field return the DOI? | FRDR tech lead |
| | Does FRDR offer any callback or status call for curation outcomes? | FRDR |
| | Does FRDR write back to the plan itself on publication? | FRDR, DRAC contact |
| R1 | Does a draft deposit from RSpace work on Borealis? | A test on the demo site |
| R2 | Is a Borealis DOI assigned at first draft or at publication? | A test, with the limit that the demo site is a separate installation |
| R3 | Does Scholars Portal's custom build change anything the connector depends on? | A test on the demo site |
| | Can a new Borealis demo account create datasets without rights being granted? | Trying it |
| F28 | Is "no citation available" in DMPtool caused by a reserved DOI? | A test on DMPtool staging |
| | Does DMPtool show related works only on plans with a DMP ID? | A test on DMPtool staging |
| E2 | What does DMPtool reply to RSpace's write-back request, including when the type is `url`? The local mock has no handler for the call. | A test on DMPtool staging |
| F88 | Does DMPtool's `POST /api/v2/plans/:id/datasets` work in production? | A test on DMPtool staging, or DMPtool |
| | When does the rebuilt DMPtool launch, and does its API keep a related identifiers call? | DMPtool |
| H83 | What happens to a deposit, the plan notification and the RAiD report when DMPtool never answers? Section 11 gives what the code says. It has not been run. | A run with a mock that delays its reply, and a thread dump |
| H42 | Why did every DMPtool call right after a Dataverse deposit fail with a connection error on the local stack? Is it the two mocks sharing one host and port? | A run with the Dataverse and DMPtool mocks on different ports, or against the real services |
| F72 | Does the live Dryad site build edit links without `/stash`? RSpace accepts both forms. | Blocked by RSDEV-288 |
| E8 | Does Dryad ever return an edit link of the form `/stash/edit/dataset/<doi>`, as the local e2e mock does? RSpace rejects that form and sends nothing. | Dryad, or a test, blocked by RSDEV-288 |
| | Does the Dryad landing page RSpace writes to a plan, `/dataset/<doi>` or `/stash/dataset/<doi>` with the edit code removed, open before and after the dataset is published? | A test, blocked by RSDEV-288 |
| | Does Dryad's edit code stop working once the dataset is submitted? | Dryad |
| D4 | Which return addresses are on RSpace's client on Dryad's test site, and why was the test server's address removed or never added? | Dryad |
| D5 | Does Dryad's test site now require PKCE, and was that the missing value on 22 April 2026? | Dryad |
| | Does Figshare's reserve DOI call work on a private article created through the API by an ordinary account? It is in the current API description. | A test with a Figshare account |
| F92 | What exact `location` value does a real Figshare publish return? | A test publish, which creates a permanent public record on figshare.com |
| F95 | What does the publish call return when the institution has review turned on? | Figshare support, or a test on an institutional portal |
| | Does a Figshare private share link still open after the item is published? | A test, or Figshare |
| H66 | What does a real Figshare deposit with a plan ticked report? RSpace now sends each plan link as a related material. | A real Figshare deposit, because no Figshare mock exists |
| | Does an institutional Digital Commons Data site treat `/drafts/<id>` the way `data.mendeley.com` does? | A test on an institutional site |
| C5 | Does Digital Commons Data ever create a draft without a DOI in its reply? The connector handles that case, but it has not been seen. | Digital Commons Data, or the API documentation |
| C7 | Does the draft `85pj76r72h` keep that id when it is published, or does it get a new one as in the P18 example? | Publishing a test dataset |
| H68 | What does a real Digital Commons Data deposit with a plan ticked return and show? The code passes the DOI link on and adds each plan link as a related link. | A deposit on a test server, because the mock cannot be reached (E3) |
| | Does Digital Commons Data's "add a link" call accept the relation `related_to` and the source type `dataset`? They were seen on public datasets only. | A deposit on a test server with a plan ticked |
| R10 | Is Zenodo's forwarding from `/deposit/<id>` permanent? | Zenodo |
| P19 | Does a Zenodo deposit id always equal the public record id of the version it creates? | Zenodo's API documentation, or Zenodo |
| P19 | What does `zenodo.org/records/<id>` return for an unpublished draft? | A test with a draft on the Zenodo sandbox |
| | Do Zenodo, Dataverse and Dryad accept the plan links RSpace now sends, including several plans in one deposit and the same link twice? | A real deposit to each, with two plans ticked |
| | Does version 2 of the Common Standard replace the dataset array? | A primary RDA source |
| | Was "as a related identifier" in RSDEV-1516 criteria 2 and 3 meant as a technical term or as loose wording? | Ticket author |
| | What "the export's unique identifier" means in RSDEV-1516 criterion 4. The ticket does not define it. | Ticket author |
| H52 | How slow is the export screen's source detection when the file store is external and each read downloads the file? | A measurement on a server with an external file store |
| H58 | How many plans on production servers have an unknown source and a stored file that cannot be detected? | A count on production databases |
| H45 | What happens with two browser tabs and a stale export page, a double click on Export, and a plan deleted between the listing and the deposit? | A browser test. Only the server-side double submit and the deleted-plan server path were checked. |

## 15. Sources

DMP platforms and standards:

- DMPtool source: https://github.com/cdluc3/dmptool
- DMPtool wiki, API Edit DMP: https://github.com/CDLUC3/dmptool/wiki/API-Edit-DMP
- DMPtool blog, DMP IDs: https://blog.dmptool.org/2021/04/
- DMPtool blog, related identifiers release: https://blog.dmptool.org/2023/01/12/latest-dmptool-release/
- DMPtool blog, matching related works: https://blog.dmptool.org/2024/12/20/progress-update-matching-related-works-to-data-management-plans/
- DMP Assistant source: https://github.com/portagenetwork/roadmap
- DMP Assistant API v2: https://github.com/portagenetwork/roadmap/wiki/API-v2-Documentation
- DMPRoadmap API documentation: https://github.com/DMPRoadmap/roadmap/wiki/API-documentation
- Common API for maDMPs: https://github.com/RDA-DMP-Common/common-madmp-api
- RDA DMP Common Standard: https://github.com/RDA-DMP-Common/RDA-DMP-Common-Standard
- RDA DMP Common Standard releases: https://github.com/RDA-DMP-Common/RDA-DMP-Common-Standard/releases
- RDA DMP Common Standard, README at each release: https://github.com/RDA-DMP-Common/RDA-DMP-Common-Standard/blob/v1.0/README.md , https://github.com/RDA-DMP-Common/RDA-DMP-Common-Standard/blob/v1.1/README.md , https://github.com/RDA-DMP-Common/RDA-DMP-Common-Standard/blob/v1.2/README.md , https://github.com/RDA-DMP-Common/RDA-DMP-Common-Standard/blob/v1.3/README.md
- GC maDMP Standard, Canadian Space Agency fork: https://github.com/asc-csa/maDMP-Standard
- DMPtool API v2 routes: https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/config/routes.rb#L269-L284
- DMPtool datasets controller: https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/controllers/api/v2/datasets_controller.rb
- DMPtool dataset reader: https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/services/api/v2/deserialization/dataset.rb
- DMPtool API v2 validation: https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/services/api/v2/json_validation_service.rb
- DMPtool plans controller, scopes: https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/controllers/api/v2/plans_controller.rb#L13-L16
- DMPtool related identifiers controller: https://github.com/CDLUC3/dmptool/blob/fa9dc0100d14e72af2e5b2898616eaba5bb1a9d0/app/controllers/api/v2/related_identifiers_controller.rb
- DMP Tool rebuild hub: https://blog.dmptool.org/rebuild-hub/
- UC3, data management planning in 2026: https://uc3.cdlib.org/2026/02/02/uc3-new-year-series-data-management-planning-in-2026/
- Secondary source on the DMPtool rebuild timeline: https://casrai.org/news/dmptool-rebuild-2026-timeline
- UC3 on the common API: https://uc3.cdlib.org/2025/04/03/working-toward-a-common-standard-api-for-machine-actionable-dmps/
- DataCite DMP IDs: https://support.datacite.org/docs/dmp-ids
- DataCite DOI states: https://support.datacite.org/docs/what-does-the-state-of-the-doi-mean and https://support.datacite.org/docs/doi-states
- DataCite landing page best practices: https://support.datacite.org/docs/landing-pages
- DataCite, linking DMP IDs to other resources: https://support.datacite.org/docs/link-dmp-ids-to-other-resources
- GO FAIR principles: https://www.go-fair.org/FAIR-principles/
- Science Europe core requirements for data management plans: https://www.scienceeurope.org/media/vxedrtms/se-rdm-template-1-core-requirements-for-data-management-plans.odt
- Ten principles for machine-actionable data management plans: https://www.ncbi.nlm.nih.gov/pmc/articles/PMC6438441/

Repositories:

- FRDR docs: https://www.frdr-dfdr.ca/docs/en/depositing_data , https://www.frdr-dfdr.ca/docs/en/after_depositing , https://www.frdr-dfdr.ca/docs/en/dashboard , https://www.frdr-dfdr.ca/docs/en/faq , https://www.frdr-dfdr.ca/docs/en/advanced/
- Borealis: https://borealisdata.ca and demo https://demo.borealisdata.ca
- Scholars Portal Borealis guide: https://learn.scholarsportal.info/?p=12717
- Scholars Portal Dataverse API: https://docs.scholarsportal.info/Main/SP/Borealis/Borealis_Admin/Dataverse_API/
- UBC basic deposit guide: https://ubc-library-rc.github.io/rdm/content/05-1_Basic_Deposit.html
- University of Toronto Dataverse guide: https://library.utoronto.ca/researchdata/getting-started-u-t-dataverse
- Zenodo developer docs: https://developers.zenodo.org/
- Zenodo platform change, October 2023: https://blog.zenodo.org/2023/10/13/2023-10-13-zenodo-rdm/
- Zenodo help, reserving a DOI: https://help.zenodo.org/docs/deposit/describe-records/reserve-doi
- BSC Dataverse guide, DOI lifecycle: https://guides.bsc.es/dataverse/user-guide/citation/doi/
- Figshare private links: https://info.figshare.com/user-guide/how-to-use-private-links/
- Figshare, how to reserve a DOI: https://info.figshare.com/user-guide/how-to-reserve-a-doi/
- Figshare older API documentation, articles: https://docs.figshare.com/old_docs/api/articles/
- Figshare API documentation: https://docs.figshare.com/
- Figshare API description file: https://docs.figshare.com/swagger.json
- Figshare, how to use the API: https://info.figshare.com/user-guide/how-to-use-the-figshare-api/
- Figshare, how versioning works: https://info.figshare.com/user-guide/how-versioning-works/
- Figshare, publishing a dataset with a paper: https://info.figshare.com/user-guide/how-to-publish-a-dataset-at-the-same-time-as-the-associated-paper/
- Figshare public GitHub organisation: https://github.com/figshare
- Figshare public records read live: https://api.figshare.com/v2/articles/35043362 and https://api.figshare.com/v2/articles/32029500
- RSpace Figshare connector: https://github.com/rspace-os/rspace-figshare-adapter/blob/e4d680833ffdd0a37dbe7fc66e73210542e4e6f2/src/main/java/com/researchspace/figshare/rspaceadapter/FigshareRSpaceRepository.java
- RSpace Figshare client library: https://github.com/rspace-os/figshare-client-java/blob/7dff6459b9f35d1170e34bb640de8f270b2d9b3f/src/main/java/com/researchspace/figshare/impl/FigshareTemplate.java
- Mendeley Data FAQ: https://data.mendeley.com/faq
- Dryad source: https://github.com/datadryad/dryad-app
- Dryad submission API: https://github.com/datadryad/dryad-app/blob/main/documentation/apis/submission.md
- Dryad submission help: https://datadryad.org/help/submission_steps/submission
- Dryad test site: https://sandbox.datadryad.org
- RSpace Dryad login code: `src/main/java/com/researchspace/webapp/integrations/dryad/DryadOAuthController.java` in rspace-web at `595f0793fa`
- Digital Commons Data API docs: https://elsevier.digitalcommonsdata.com/api/docs/
- RSpace Digital Commons Data connector: https://github.com/rspace-os/rspace-digital-commons-data-adapter
- RSpace Digital Commons Data client library: https://github.com/rspace-os/digital-commons-data-java-client
- Connector change for the DOI link: https://github.com/rspace-os/rspace-digital-commons-data-adapter/pull/9
- Harvard guide to Mendeley Data: https://datamanagement.hms.harvard.edu/share/data-repositories/mendeley-data
- RSpace connectors: https://github.com/rspace-os

## 16. Export of DMP Plan DOIs

Read on `main` on 9 December 2026. `[code]` unless tagged otherwise. This section describes what RSpace does now that RSDEV-1687, RSDEV-1853, RSDEV-1696, RSDEV-2004 and RSDEV-2003 are merged. It stands on its own. The decisions are recorded in `DevDocs/adr/0019-plan-references-in-exports.md`.

### What it is for

- **Two directions.** Write-back runs after a deposit and puts the dataset's link on the plan (section 4). This section is the other direction. Before the deposit, RSpace puts each ticked plan's identifier into the dataset, so that someone who opens the dataset can see which plan it belongs to.
- **Three places receive the plan.** `manifest.txt` in the export file, `ro-crate-metadata.json` in the export file, and the metadata sent to the repository.
- **When a plan has an identifier, it is a link.** It is a DOI link when RSpace holds one for the plan, and otherwise the address the platform published for the plan.

### The route, step by step

1. **Tick.** The researcher ticks plans in the repository step of the export dialog (section 10). Any number of plans can be ticked, for any of the five repositories. Plans cannot be ticked for an export that is only downloaded.
2. **Request.** The ticked plans travel as `selectedDMPs`, a list of RSpace's own plan row ids, inside the repository settings of the export request (`RepoDepositConfig`). They are sent only while the dialog's switch is on, and only for plans still in the dialog's list (`Export/repositories/buildRepositoryConfig.ts`, `plansToSend`).
3. **One list.** `ExportController` hands the ids to `PlanReferenceResolver`, once per request and before the request answers. Each plan becomes a title, a platform name and an identifier (`PlanReference`).
4. **Export file.** RSpace builds the export file in the background and writes the list into it.
5. **Deposit.** The deposit runs with the finished file. `AsyncDepositorImpl.setPlanIdentifierOnSubmissionMetadata` puts the identifiers on the deposit metadata, and the repository's connector sends them.
6. **Write-back.** After the deposit, RSpace updates the plans themselves (section 4).

- **Two requests can start a deposit.** `POST /export/ajax/exportArchive` handles XML, HTML and ELN archives. `POST /export/ajax/export` handles PDF and Word. Both build the list with the same call.
- **The export file and the deposit metadata use the same list.** Two connectors then alter a link before sending it, Zenodo's and Figshare's (see "The deposit metadata").

### Which plans are in the list

- **Only the exporter's own plans.** A ticked plan that was deleted after the dialog opened is left out. If none of the ticked plans is found, a warning is logged.
- **Order.** The list is in the order the plan query returns the user's plans (`DMPDaoHibernate.findDMPsForUser`, which has no sort). It is not the order the plans were ticked. The numbers in the export file and the order of the entries sent to the repository both follow it.
- **The state of the platform is not checked.** A plan that shows a "will not be updated" warning in the dialog (section 10) is still named in the export file and still sent to the repository. Only the update of the plan itself is skipped.
- **The platform of an older plan is worked out earlier,** when the dialog lists the plans (`DMPManagerImpl.detectMissingSources`). So when an export runs, a plan whose platform can be detected already has it stored.

### How a plan's identifier is chosen

The identifier is the first of these that gives a usable link:

1. The identifier in the plan's stored file. This is read for DMPtool, DMPonline, DMP Assistant and Argos plans only.
2. The plan's stored DOI link.
3. The plan's stored plan link.

Two rules apply to every value:

- A bare DOI (`10.<digits>/<rest>`) becomes `https://doi.org/<value>`.
- A value that is not an http or https address with a host is skipped, and the next source is tried. Internal host names, such as a self-hosted DSW, are kept.

| Platform | Read from the stored file | Stored links (section 5) |
| --- | --- | --- |
| DMPtool | `dmp_id.identifier` | DOI link and plan link, as set at import |
| DMPonline | `dmp_id.identifier` | DOI link and plan link, as set at import |
| DMP Assistant | `dmp_id.identifier` | The DOI link is always blank. The plan link holds the identifier the import found. It is blank when the saved reply holds the plan inside an `items` list, because the import does not look there. |
| Argos | `doi` | Both blank |
| DSW | Not read | The DOI link is blank. The plan link is set at import and updated on a re-import. |
| Platform not known | Not read | Whatever the plan row holds |

- **Where `dmp_id` sits in the file.** The reader accepts the plan at the top level, inside a `dmp` object, or as the first entry of an `items` list that holds a `dmp` object.
- **The identifier is kept as the platform published it.** A DMPonline or DMP Assistant plan without a DOI is identified by its API address.
- **Argos.** The stored file's `doi` value is written as a `https://doi.org/` link. An Argos plan whose file holds no DOI has no identifier, because both stored links are blank. That the value is a bare DOI, present only for a published plan, is carried over from 1 December 2026 and was not read again.
- **A stored file that cannot be read** logs a warning with the error type only, and the stored links are tried.
- **A plan with no identifier is still in the list.** It is named by title and platform in the export file, and a warning is logged. It is left out of the deposit metadata. The researcher is not told.
- **Nothing is refreshed at export time.** A plan registered on its platform after it was imported keeps the identifier RSpace stored at import (section 5).

### The export file

The file RSpace builds is the file sent to the repository, so the manifest and the RO-Crate file sit inside the deposited dataset.

| Export format | `manifest.txt` | `ro-crate-metadata.json` | Where a ticked plan is named |
| --- | --- | --- | --- |
| XML archive (`.zip`) | Yes | No | Manifest, deposit metadata |
| HTML archive (`.zip`) | Yes | No | Manifest, deposit metadata |
| ELN archive (`.eln`) | Yes | Yes | Manifest, RO-Crate file, deposit metadata |
| PDF or Word | No | No | Deposit metadata only |

**`manifest.txt`** (`ArchiveManifest.addLinkedPlans`)

- Three lines per plan, numbered from 1 in list order.

  ```
  DMP 1 identifier:https://doi.org/10.48321/D1X
  DMP 1 platform:DMPTool
  DMP 1 title:Soil sampling plan
  DMP 2 platform:Argos
  DMP 2 title:Unpublished plan
  ```

- A plan with no identifier has no identifier line. A plan whose platform is not known has no platform line. The title line is always written, and line breaks in a title become spaces.
- The platform line holds the platform's display name: "DMPTool", "DMPonline", "DMP Assistant", "Argos" or "DSW / FAIR Wizard".
- The manifest is written with all of its lines sorted by name. So the plan lines sit together, in the order shown above, and with ten or more plans `DMP 10` comes before `DMP 2`.
- Each line is `name:value`, and the name ends at the first colon. A link in the value is read back whole.
- Nothing reads the plan lines when an archive is imported. The reader keeps every line and uses only the names it knows.

**`ro-crate-metadata.json`** (`RoCrateHandler.addLinkedPlans`, ELN archives only)

- One `CreativeWork` entity per plan. Its id is `#dmp-<n>`, where `<n>` is the plan's number in the manifest. It has `additionalType` "OutputManagementPlan" and `name`. It has `identifier` and `url`, both holding the same link, only when the plan has an identifier.
- One `Organization` entity per distinct platform, with the id `#dmp-platform-<platform code>`, for example `#dmp-platform-DMP_TOOL`, and the platform's display name. Each plan names its platform as `publisher`. A plan whose platform is not known has no `publisher`.
- The root dataset lists the plans in `subjectOf`. With no plans the root has no `subjectOf`.
- Local ids are used because two plans can share one link.

  ```json
  { "@id": "./", "@type": "Dataset", "subjectOf": [ {"@id": "#dmp-1"}, {"@id": "#dmp-2"} ] },
  { "@id": "#dmp-1", "@type": "CreativeWork", "additionalType": "OutputManagementPlan",
    "name": "Soil sampling plan",
    "identifier": "https://doi.org/10.48321/D1X", "url": "https://doi.org/10.48321/D1X",
    "publisher": {"@id": "#dmp-platform-DMP_TOOL"} },
  { "@id": "#dmp-platform-DMP_TOOL", "@type": "Organization", "name": "DMPTool" }
  ```

  The example shows the properties, not the exact layout of the written file.

- **The tag rewrite no longer touches other lines.** After the file is written, RSpace turns a single tag into a list. It now changes only lines that start with `"keywords" :`, so a plan title or description that contains the word "keywords" is left alone.

### The deposit metadata

- **`SubmissionMetadata.dmpIdentifiers`** is a list holding the link of every plan in the list that has one, in list order. It is filled for every repository and for both export requests. It can be empty.
- **Repeats are not removed.** Two ticked plans with the same link send that link twice.
- **Each connector maps the list to its repository's own field.** Shared code holds no rule for a particular repository.

| Repository | Field | One entry per plan link | Link sent |
| --- | --- | --- | --- |
| Zenodo | `related_identifiers` | Relation `isDocumentedBy`, resource type `publication-datamanagementplan`, before the RAiD entry | `/api/v1` and `/api/v2` removed |
| Dataverse and Borealis | Other References | Plain text, after the RAiD | As published |
| Dryad | `relatedWorks` | Relationship `data_management_plan`. Identifier type `DOI` or `URL`. | As published |
| Figshare | `related_materials` | Relation `IsDocumentedBy`. Identifier type `DOI` or `URL`. | The bare DOI for type `DOI`, otherwise as published |
| Digital Commons Data | Related links | Relation `related_to`, source type `dataset` | As published |

- **Zenodo gets the plan page, not the API address.** Its connector removes `/api/v1` and `/api/v2` from every plan link. So one Zenodo export can carry two addresses for the same DMPonline or DMP Assistant plan without a DOI: the export file holds the API address, and Zenodo receives the plan page.
- **Dataverse.** With no RAiD and no plan links, Other References is not set.
- **Dryad and Figshare decide `DOI` or `URL` by the link's host.** The type is `DOI` when the host is listed in the `deposit.doi.hosts` setting, which defaults to `doi.org,dx.doi.org`. The comparison ignores case and spaces. `AsyncDepositorImpl` uses the same setting to decide whether the dataset link it reports to a plan counts as a DOI (section 4).
- **Figshare's bare DOI** is the link without its host: `https://doi.org/10.48321/D1X` is sent as `10.48321/D1X`. Zenodo's and Figshare's connectors are the only code that alters a plan link.
- **Digital Commons Data takes one call per link,** made after the dataset is created and the file is uploaded. A link that cannot be added does not fail the deposit, and the remaining links are still tried. Each failure logs a warning with the link's position and the dataset id. For a link that Digital Commons Data refused, the warning holds the HTTP status only, without the link or the service's reply.
- **On the other four repositories the plan entries are part of the dataset's metadata,** so RSpace has no separate step in which one plan link can be refused.
- **With no plan links, no connector sends a plan entry.**

### What the researcher is told

- **Nothing, when every link is sent.** No notification names the plan identifiers.
- **Nothing, when a plan has no identifier.** The plan is left out of the deposit metadata and only the log records it.
- **Digital Commons Data only:** when at least one link could not be added, the deposit message changes from "Export uploaded to Digital Commons Data successfully." to "Export uploaded to Digital Commons Data successfully, but 1 plan link could not be added to the dataset. You can add it to the dataset by hand." For more than one link it reads "but 2 plan links could not be added to the dataset. You can add them to the dataset by hand."
- The notifications about updating the plan itself are in sections 4 and 11.

### Tests

- `PlanReferenceResolverTest`: the identifier rule, plan by plan.
- `ArchivalManifestTest`: the manifest lines.
- `RoCrateHandlerTest`: the plan and platform entities, and the tag rewrite.
- `AsyncDepositorImplTest`: filling the list on the deposit metadata.
- `ZenodoRSpaceRepositoryTest`, `DataverseRSpaceRepositoryTest`, `DryadRSpaceRepositoryTest`, `FigshareRSpaceRepositoryTest` and `DigitalCommonsDataRepositoryTest`: what each connector sends.
- `DoiHostsTest`: the host rule behind `DOI` or `URL`.
- `ExportControllerMVCIT.exportElnWithTickedPlanNamesThePlanInManifestAndRoCrate`: one ELN export from request to file. It runs through Spring.

### Not known or not verified

- **None of the five repository mappings has been confirmed by a real deposit.**
- **Digital Commons Data's relation `related_to` and source type `dataset`** were taken from public datasets. If Digital Commons Data refuses them, the deposit still succeeds and every plan link is reported as not added.
- **Digital Commons Data counts any error from the call as a link not added.** The description of pull request 1641 lists as a risk that the Java client throws when Digital Commons Data accepts a link and sends an empty reply. If that happens, the message reports a link as not added when it was added. Not checked against Digital Commons Data.
- **How Zenodo shows a plain plan link,** as opposed to a DOI link, has not been checked.
- **Whether DMP Assistant ever registers a DOI for a plan** (section 14).
- **"OutputManagementPlan" is DataCite's name for the type.** It is not the address of a schema.org class. `[docs]`

### Standards behind the RO-Crate shape

Carried over from 1 December 2026 and not read again. Only the ELN file format specification was read directly then. The other entries came from search summaries of the sources listed below.

- **The ELN file format** (TheELNConsortium) is a zipped RO-Crate. Its specification refers to RO-Crate 1.2. It says extra entities must be separate nodes in the top-level graph, and that any schema.org property may be added. It does not mention plans or projects. `[docs]`
- **RO-Crate defines no shape for a data management plan.** It recommends that every extra entity is linked from at least one other entity. A published mapping between RO-Crate and machine-actionable plans exists (the RO-Crate RDA maDMP Mapper). It converts a whole plan to a crate and back. It does not describe a plan as an entity inside a dataset's crate. `[docs]` `[unverified]`
- **No data management plan type was found in schema.org.** `[inferred]`
- **schema.org's `subjectOf`** is defined as "A CreativeWork or Event about this Thing". `[docs]`
- **DataCite has the relation "IsDocumentedBy" and the resource type "OutputManagementPlan".** No DataCite example was found that links a dataset to its plan with that relation. `[docs]`
- **DCSO** is an ontology version of the RDA Common Standard, at version 4.0.0. Its adoption as the official form of the standard was described as ongoing. `[docs]`

### Sources for this section

- Code on `main`, 9 December 2026: `PlanReferenceResolver`, `PlanReference`, `ExportController`, `AsyncDepositorImpl`, `ArchiveManifest`, `RoCrateHandler`, the five `*Repository` connector classes, `DoiHosts`, `buildRepositoryConfig.ts`, and the message catalog `server.apps.json`.
- `DevDocs/adr/0019-plan-references-in-exports.md`
- Jira: RSDEV-1696, RSDEV-1687, RSDEV-2003, RSDEV-2004, RSDEV-1516.
- ELN file format specification: https://raw.githubusercontent.com/TheELNConsortium/TheELNFileFormat/refs/heads/master/SPECIFICATION.md
- RO-Crate 1.1, representing contextual entities: https://www.researchobject.org/ro-crate/1.1/contextual-entities.html
- DataCite, connecting to works: https://support.datacite.org/docs/connecting-to-works
- DataCite crosswalk to the RDA standard for plans: https://support.datacite.org/docs/a-crosswalk-of-datacite-and-rda-mapping
- DCSO paper: https://jbiomedsem.biomedcentral.com/articles/10.1186/s13326-022-00274-4
- RO-Crate and machine-actionable plans mapping paper: https://repository.publisso.de/resource/frl:6424240/data

