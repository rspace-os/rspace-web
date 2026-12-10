# Browser MCP quick setup

Add Playwright for Chrome and Firefox, plus Chrome DevTools for performance,
console and network diagnostics. These commands are for **Codex CLI** and
**Claude Code**, not Claude Desktop. Run them in a host terminal, outside the
RSpace Docker containers.

## Prerequisites

Install standalone pnpm (see [GettingStarted](GettingStarted.md#install-pnpm)),
Google Chrome stable, and your chosen agent CLI. Make them available on PATH.

```bash
pnpm --version
```

The commands below use `pnpm dlx` and `pnpm view` rather than `npx` and
`npm view`. Inside this repository, npm requires the exact Node.js version
pinned in the root `package.json` (`devEngines.runtime`) and fails with
`EBADDEVENGINES` otherwise, and agent CLIs start MCP servers in the project
folder. pnpm supplies the pinned Node.js, so any installed Node.js works.

Install the Firefox build matching Playwright MCP's Playwright dependency.
Desktop Firefox and the repository's test-browser installation may use a different build:

```bash
pnpm dlx "playwright@$(pnpm view @playwright/mcp@latest dependencies.playwright)" install firefox
```

On Linux, use `install --with-deps firefox` if browser system libraries
are missing. Installing those libraries may require administrator privileges.
Repeat the matching-browser installation if an MCP update reports a missing
Firefox executable.

## Codex

These commands add user-level entries to `~/.codex/config.toml`:

```bash
codex mcp add playwright-chrome -- pnpm dlx @playwright/mcp@latest --browser chrome --isolated
codex mcp add playwright-firefox -- pnpm dlx @playwright/mcp@latest --browser firefox --isolated
codex mcp add chrome-devtools -- pnpm dlx chrome-devtools-mcp@latest --isolated --no-usage-statistics

codex mcp list
```

The syntax and configuration location follow the [Codex MCP documentation](https://developers.openai.com/codex/mcp/).

## Claude Code

`--scope user` makes the servers available across your projects. Use
`--scope project` only to share configuration through a repository's `.mcp.json`.

```bash
claude mcp add --scope user --transport stdio playwright-chrome -- pnpm dlx @playwright/mcp@latest --browser chrome --isolated
claude mcp add --scope user --transport stdio playwright-firefox -- pnpm dlx @playwright/mcp@latest --browser firefox --isolated
claude mcp add --scope user --transport stdio chrome-devtools -- pnpm dlx chrome-devtools-mcp@latest --isolated --no-usage-statistics

claude mcp list
```

The `--` separates Claude's options from the server command and its options.
See the [Claude Code MCP documentation](https://code.claude.com/docs/en/mcp).

## Check the connection

Start a new agent session after registration. In Codex CLI or Claude Code,
run `/mcp` to inspect server status. Then ask:

> Use playwright-chrome to open https://example.com and take a snapshot.
> Repeat with playwright-firefox. Use chrome-devtools to open https://example.com
> and inspect console messages.

For RSpace, substitute the URL printed by `./docker/dev/rspace-dev ps`.
Chrome DevTools opens a separate Chrome session; it does not inspect the
Playwright session automatically. Log in separately when testing authenticated
pages.

## Profiles and troubleshooting

`--isolated` avoids shared persistent profiles, reducing "browser
already running" collisions between concurrent agents. Closing the session discards browser
state, including logins. See the
[Playwright MCP profile documentation](https://github.com/microsoft/playwright-mcp#browser-profile)
and [Chrome DevTools MCP configuration](https://github.com/ChromeDevTools/chrome-devtools-mcp/blob/main/docs/configuration.md).

Append `--headless` to a server command if the host has no graphical display.
If a name already exists, inspect it with `codex mcp get NAME` or
`claude mcp get NAME` before changing it. Do not delete another session's browser
profile or kill its browser to resolve a lock.

These servers can read browser content and act through the accounts
you log into. Use development accounts, not a personal browser profile.
The DevTools examples disable its default usage-statistics collection. See the [Chrome DevTools MCP README](https://github.com/ChromeDevTools/chrome-devtools-mcp#usage-statistics).
`@latest` downloads current packages; pin package versions if you need
reproducible tooling.
