# Document conversion

RSpace uses a conversion sidecar for document preview, Word import, and Word export. The sidecar
sends Office-to-PDF work to a private Gotenberg container and runs
JODConverter with a new LibreOffice process and profile for each Word conversion.

```text
RSpace --> conversion sidecar --> Gotenberg --> PDF
                    |
                    +--> JODConverter/LibreOffice --> HTML or DOCX
```

RSpace does not connect to Gotenberg directly. The sidecar accepts only the routes and multipart
parts used by RSpace:

| Route | Input | Output |
| --- | --- | --- |
| `POST /forms/libreoffice/convert` | One `files` part | PDF |
| `POST /v1/convert/html` | One `file` part | Self-contained HTML |
| `POST /v1/convert/docx` | One `file` part | DOCX |
| `GET /v1/capabilities` | No body | Protocol and role declaration |

Every Word conversion starts LibreOffice through a rootless bubblewrap sandbox. The process gets a
private network namespace, a read-only view of the LibreOffice runtime, and access only to its own
request directory. Its home, temporary files, and UNO socket are request-private. JODConverter
reaches the socket through one random host-side symlink, while LibreOffice sees only the request's
IPC directory as `/tmp`. The sandbox has no `/proc`, so LibreOffice cannot see other processes or
other requests' directories. Sandbox startup failure rejects the request. There is no unsandboxed
fallback.

## Supported RSpace workflows

- Gallery and ELN preview converts CSV, DOC, DOCX, Markdown, TXT, XLS, XLSX, PPT, PPTX, ODT, ODS,
  ODP, and RTF to PDF. PDF files pass through without conversion. Markdown uses LibreOffice's text
  filter because Gotenberg does not accept `.md` as an Office extension.
- Word import accepts DOC, DOCX, ODT, OTT, RTF, and TXT. Imported images become RSpace Gallery
  images after the sidecar returns self-contained HTML.
- Word export converts one RSpace document or notebook entry to DOCX.
- Office thumbnails convert through PDF before the existing PDF-to-PNG renderer runs.

Legacy Aspose properties remain as a compatibility fallback. A non-empty `conversion.url` takes
precedence, so a deployment cannot send the same request to both systems.

## Configuration

Set these properties in the deployment properties file:

```properties
conversion.url=http://conversion-sidecar:8080
conversion.cacheConverted=true
conversion.connectionRequestTimeoutMs=2000
conversion.connectTimeoutMs=5000
conversion.conversionTimeoutMs=180000
conversion.responseTimeoutMs=185000
conversion.maxInputBytes=209715200
conversion.maxOutputBytes=314572800
conversion.maxHtmlBytes=52428800
```

`conversion.url` must be an absolute HTTP origin. Keep the sidecar on a private network that accepts
traffic only from RSpace. Gotenberg remains on the internal `conversion` network.

RSpace disables redirects and retries, then checks the sidecar protocol and protocol version at
startup. A service that answers with a client error, a non-JSON body, or the wrong protocol stops
RSpace starting. An unreachable sidecar, or one answering with a server error, only logs a warning,
and conversions fail with `conversion.service-unavailable` until it is back. Host filtering
belongs to the deployment firewall and secure-tunnel configuration.

The sidecar defaults live in `application.properties`. Spring Boot also accepts each setting as an
environment variable, for example `converter.max-output-bytes` becomes
`CONVERTER_MAX_OUTPUT_BYTES`. Docker deployments can use environment variables for every sidecar
setting and keep the properties file as the defaults.

The sidecar property `converter.max-concurrent-office-conversions` sets the limit for each role.
The limit defaults to `2`. Neither role has a waiting queue. When each slot is occupied, the
sidecar returns HTTP 429 with `Retry-After: 1`. RSpace displays its localized service-busy error.
Actuator records active and rejected work under `rspace.conversion.office.*` and
`rspace.conversion.pdf.*`.

## Error contract

The sidecar does not return internal diagnostic text to RSpace. Each failed request returns an
`application/problem+json` response and an `X-RSpace-Conversion-Error` header. The `code`, `title`,
and `detail` fields contain the same logical error code. The problem body also includes a generated
`requestId` for future OpenTelemetry integration.

| Code | Meaning |
| --- | --- |
| `conversion.failed` | Conversion failed without a more specific result. |
| `conversion.input-invalid` | The source file or request is invalid, including a document Gotenberg cannot read (corrupt or password-protected). |
| `conversion.input-too-large` | The source file exceeds an input or expansion limit, or Gotenberg's body or LibreOffice memory limit. |
| `conversion.output-invalid` | A converter returned missing, malformed, or unexpected output. |
| `conversion.output-too-large` | Converted output exceeds its size limit. |
| `conversion.service-busy` | Every conversion slot is occupied. |
| `conversion.service-unavailable` | A converter or required sidecar resource is unavailable. |
| `conversion.timeout` | Conversion exceeded its time limit. |
| `conversion.unsupported` | The requested input or output format is unsupported. |

RSpace accepts only codes in `DocumentConversionError`. It maps an unknown code from an older or
incompatible sidecar to a general error based on the HTTP status. Before returning an error to an
RSpace client, the controller resolves the code's `errors.documentConversion.*` key with the
request locale.

The container runtime must permit the user namespaces and mount system calls that bubblewrap uses.
The development Compose service uses a restricted seccomp profile that permits namespace isolation.
The profile denies high-risk kernel operations. Docker's default AppArmor profile denies those
mounts, so on AppArmor hosts the sidecar runs under `docker/conversion-sidecar/apparmor/rspace-
conversion-sidecar` instead: Docker's default rules with `deny mount` replaced by `userns`, `mount`,
`remount`, `umount`, and `pivot_root`. The `userns` rule also satisfies Ubuntu's
`kernel.apparmor_restrict_unprivileged_userns`, so that setting stays enabled. Load the profile on
each Docker host with `sudo apparmor_parser -r -W docker/conversion-sidecar/apparmor/rspace-
conversion-sidecar` and start the container with `--security-opt apparmor=rspace-conversion-
sidecar`; it needs AppArmor 4 (Ubuntu 24.04 or later). `rspace-dev up` and CI load it automatically,
and hosts without AppArmor ignore the option. If the profile is missing, Docker refuses to start the
container; if bubblewrap is still blocked, `/health/ready` stays at `503`. The Java process also has
no capabilities after entrypoint setup. Tini runs as the container subreaper so that completed
bubblewrap helpers cannot accumulate against the PID limit.

## Input and output boundaries

The sidecar rejects unexpected multipart fields, query parameters, caller-supplied Gotenberg
controls, unsupported extensions, and oversized files. It also rejects unsafe DOCX, ODT, and OTT
packages, for previews as well as Word import: nested archives, macro artifacts, external OOXML
relationships, external ODF references, and embedded objects other than the `.xlsx` workbooks
behind Word charts. Ordinary hyperlinks to `http`, `https`, and `mailto` addresses pass (OOXML
hyperlink relationships, and ODF `text:a` and `draw:a` links that are not embedded or loaded with
the document), because LibreOffice follows none of them during conversion. Every
other ZIP-based input (XLSX, PPTX, ODS, ODP) gets the same entry-count, expansion, and
compression-ratio limits; embedded chart workbooks are allowed there. The per-entry
compression-ratio limit applies only to entries that expand beyond 100 KiB. It caps archive entries,
expanded bytes, response bytes, and conversion time. RSpace applies the same archive checks before
sending a file, and rejects PDFs with more than 2,000,000 structural objects (dictionaries, arrays,
and streams; scalar values are not counted) or 10,000 pages, both converted previews and uploaded
PDFs before thumbnail rendering.
Temporary request directories are removed after a response, a disconnect, or a conversion failure.
For PDF conversions, the sidecar generates a correlation ID and sends it to Gotenberg as
`Gotenberg-Trace`. This keeps the tracing seam without accepting caller-supplied Gotenberg headers.

RSpace validates the returned media type and size before publishing an atomic output file. It
opens generated PDFs with PDFBox and checks generated DOCX files as ZIP packages. Word import
removes active HTML, external image references, and invalid or oversized data-URI images before it
creates Gallery records. It keeps `http`, `https`, and `mailto` hyperlinks, marked `rel="nofollow"`.

## Tests

- `docker/conversion-sidecar/src/test/java`: request-shape, capability, and archive validation
  tests.
- `PdfConversionClientTest`, `JodConverterClientTest`, and `DataUriExtractorTest`: RSpace response
  validation and import sanitation tests.
- `documentConversion.conversion.e2e.ts`: PDF preview, DOCX import with three images, and DOCX
  export against the sidecar and Gotenberg. The `conversion` Playwright project runs in its own CI
  matrix entry.

Run the browser test from the repository root after `./docker/dev/rspace-dev up --e2e`:

```bash
RSPACE_BASE_URL=http://localhost:<app-port> E2E_BROWSER=conversion pnpm run test-e2e \
  src/eln/gallery/__tests__/documentConversion.conversion.e2e.ts --reporter=list
```

## Isolation, deadlines, and restart cleanup

The container entrypoint resolves its paired `gotenberg` address and installs IPv4
and IPv6 output rules before starting Java. Only established response traffic,
loopback health probes, and new TCP connections to that address on port 3000 are
allowed. After the fixed peer is written to a private JVM hosts file in `/tmp`, DNS traffic is
dropped ahead of the established-traffic rule, so the startup lookup's flow cannot be reused.
Recreate the sidecar whenever its paired Gotenberg address changes.

The entrypoint needs `NET_ADMIN`, `SETUID`, `SETGID`, and `SETPCAP` during setup.
It then changes to UID/GID 10001 and removes all permitted, inheritable, ambient,
and bounding capabilities before launching Java. Failure to install either
firewall or drop privileges prevents startup. Keep the root filesystem read-only
and use the supplied seccomp profile. CI applies the same container restrictions and resource limits
as the development Compose file and probes `/health/ready`; a container without the seccomp
profile is not an acceptance environment.

Each conversion first takes a capacity slot, then runs under one wall-clock deadline across archive
validation, worker startup, conversion, and response transfer. Expiry interrupts Word conversion or
closes the active PDF HTTP client, returns `504` with `conversion.timeout`, and removes partial
output. For Word conversion it also force-kills that request's LibreOffice process tree, and keeps
killing any restart until the LibreOffice manager has stopped. The slot is released only after those
processes exit, even if cleanup fails, so a hung LibreOffice cannot push the sidecar past its
concurrency limit. Responses declare `Content-Length`. A failure while streaming closes the
connection without an error body, so a client sees a body shorter than that length; a failure before
streaming starts returns an error response without the converted file's length. A failed upload copy
is deleted. Startup removes abandoned `request-*` and `pdf-*` directories plus owned upload/IPC
temporary files before accepting requests. The work directory must belong to one sidecar container;
it must not be shared between running sidecars.

Aggregate readiness requires both dependencies and available capacity in both
roles. A saturated role makes aggregate readiness return `503` until a slot is
released. Individual role readiness endpoints remain available.
