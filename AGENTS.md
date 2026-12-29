# AGENTS.md

RSpace: a Java/Spring backend (Maven, Hibernate, Liquibase, MariaDB) and a React/TypeScript frontend in `src/main/webapp/ui` (pnpm). It runs as one application server against one database; don't add multi-node handling.

- Frontend commands run from the repository root: `pnpm test <file>`, `pnpm tsc`, `pnpm lint`, `pnpm run docs:check`. Pass options without a standalone `--`.
- Backend: `mvn test -Dtest=MyClassName -Dfast=true` runs one unit-test class; `mvn test -Dtest=MyClassName` runs a Spring test (throwaway MariaDB in Docker). Never run `mvn install` or deploy goals: local artifacts shadow JitPack.
- Prefer an existing dependency, a built-in, or a framework feature over a new hand-written utility; when you add a library, say why in the PR.
- Spotless strict, Biome (with `biome-plugins/`), `CodebaseConventionsTest` and the i18n checks enforce most conventions; their messages explain fixes.
- Add, remove or move folders and notebooks with content through `FolderManager`; `Folder.addChild`/`removeChild` update only the child's ACL.
- Load and change each record in one pass: a query flushes the session, so a document loaded before it and changed after is written twice.
- User-facing text goes in the en-US i18n catalogs (`server.*.json` for the backend); run `pnpm run i18n:extract --sync-primary`, never `--sync-all`.
- Never change an existing Liquibase changeset; add a new one under `src/main/resources/sqlUpdates/`.
- `rspace-os/rspace-web` is public: every pushed commit is disclosed. Put work on an undisclosed vulnerability, local commits included, in the private `ResearchSpace-ELN/rspace-web-closed-source` repository, branched from `develop`; contributors without access contact the `rspace-os/rspace-web` maintainers privately first.
- Describe security changes by the behavior they change; keep exploit steps, payloads and attack timing figures for private channels.
- Use made-up data in code, tests and fixtures: call a customer "a customer", and keep real user data and production hostnames out.
- GitHub comments you post start with `> Written by [agent name], an AI coding agent.`
