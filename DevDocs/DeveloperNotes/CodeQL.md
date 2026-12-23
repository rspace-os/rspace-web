# CodeQL code scanning

`.github/workflows/codeql.yml` runs GitHub CodeQL on every pull request to `main` and every push to
`main`. Results appear on the pull request as the `CodeQL` check and in the
repository's Security tab under Code scanning.

## What is scanned

Three analyses run in parallel: Java (`build-mode: none`, so nothing is compiled),
JavaScript/TypeScript, and GitHub Actions workflows. Paths are set in
`.github/codeql/codeql-config.yml`. Java covers the whole tree. JavaScript is limited to
`src/main/webapp/ui/src`; the legacy JavaScript under `src/main/webapp/scripts` is mostly
vendored and is excluded until its first-party files are triaged.

Pull requests and pushes run CodeQL's default query suite.

## When the check fails

Code scanning fails a pull request only for alerts that the pull request introduces. Alerts that
already exist on `main` show in the Security tab and do not block anyone.

If your change introduces an alert, read the alert's data-flow path on the pull request and fix
it. Only when one of the reasons below applies, dismiss it instead, with **Dismiss alert** on the
alert's annotation in the pull request. The Security tab lists only alerts on `main` by default,
so an alert that exists only on your pull request does not show there. RSpace team members with
write access can dismiss their own alerts, and other contributors should ask a team member. Do not
suppress it in code. The dismissal comment must let a later reader check the decision:

- **False positive**: the flow cannot happen, because the input is sanitised, checked or
  constrained before it is used. Name that sanitiser, check or constraint by class or method name.
- **Used in tests**: the code runs only in tests or test fixtures.
- **Won't fix**: the alert is accurate, but fixing it costs more than it is worth. Say why the
  remaining risk is acceptable.
- **Mitigated**: the flow is real, but a control outside the code, such as a firewall, blocks it.
  Name the control and where it applies.
