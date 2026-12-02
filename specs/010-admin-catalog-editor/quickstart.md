# Quickstart: Verify the Admin Catalog Editor

Run from the repository root with JDK 25, `./mvnw`, a Testcontainers-compatible Docker daemon, and Chrome/Chromium. Use synthetic text and schema-only PostgreSQL fixtures with isolated class-level seed and cleanup. Automated identity checks use WireMock and test signing keys; they must not contact a production IdP or storefront.

## Baseline and acceptance commands

Before feature code, record the reader baseline separately; the shared Markdown alignment must preserve legitimate formatting, links, game tokens, and ownership outcomes:

```sh
./mvnw -pl torg-codex -am \
  -Dtest='CatalogDrmArchitectureTest*,CatalogDrmDifferentialTest,CatalogOpenApiContractTest,CodexWebUiDifferentialTest,PublicationContentTilesTest' \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Pre-change baseline at `30b054f` (2026-11-29): the command above ran 247 tests
on JDK 25 with the Maven wrapper and rootless Podman; no failures, errors or skips.
Google Chrome 147 was available. For rootless Podman, point `DOCKER_HOST` at its
Unix socket and set `TESTCONTAINERS_RYUK_DISABLED=true`.

`EditorialFixtureIT` is the Phase 1 Failsafe smoke test. Use one suite-specific
`SET LOCAL editorial.fixture_suite` script per test class, followed by
`editorial-fixture-keys.sql` and the seed or cleanup in the **same** class-level
`@Sql` batch. Keys and publication Codex IDs are derived from that suite name.
Once T010 installs `torg_editorial_publication_resource(publication_id, resource_id)`,
append `editorial-resource-seed.sql` to the seed batch and put
`editorial-resource-cleanup.sql` before the catalog cleanup. Neither fixture
creates a production table or assigns a role. Suites that create records through
the editor (US2) run `editorial-created-cleanup.sql` first in the cleanup batch;
it removes the suite's audited creations (editor subjects prefixed with the suite
name), records named `<suite> …`, publications with Codex IDs `<suite>-…`, and all
element-collection rows of them and of the fixture keys. The US3 membership suite
appends `editorial-collections-seed.sql` to its seed batch: extra A and B members
named `collections …` (IDs `md5('editorial:<suite>:<key>')`, see
`EditorialTestSupport#fixtureId(String, String)`), hidden B members after the A
members of the base lists, a hidden B unlocking perk and a perk in a B group.
`EditorialListCreationIT` (FR-020, suite `creation`) uses only the base and resource
seeds; its created groups and lists are named `creation …` and removed by
`editorial-created-cleanup.sql`.

After implementation, run the focused integration classes planned for this feature, then the whole reactor:

```sh
./mvnw -pl torg-codex -am \
  -Dit.test='EditorialSecurityIT,EditorialCatalogIT,EditorialApiContractIT,EditorialEditorBrowserIT,EditorialIdentityLifecycleIT,EditorialLinkStabilityIT,EditorialCollectionIT' \
  -Dfailsafe.failIfNoSpecifiedTests=false verify

./mvnw clean verify
```

Confirm the selectors actually executed, including Chromium and the browser OpenID callback path through the production security chain. Stub remote identity endpoints rather than replacing that chain with a permissive test configuration.

### US3 membership checkpoint (T036, 2026-12-02)

`EditorialCollectionIT` (6 tests) and the `EditorialApiContractIT` membership checks
(13 tests, 3 of them for US3) passed against PostgreSQL in the combined acceptance run
(540 tests, 0 failures, 0 Checkstyle violations). Each collection type was changed by
an A-only editor through the browser, saved and reopened, with one member added and
one removed:

| Collection | Added / removed | Stored afterwards | Readers |
|---|---|---|---|
| Perk group (`collections-a-group`) | `Perk A2` / `Editorial perk` | `Perk A2` joined; `Editorial perk` left the group but kept its products; hidden B member unchanged | A owner sees only `Perk A2`; A+B owner also the hidden B perk |
| Spell list (`Editorial spells`) | `Spell A2` / `Editorial spell 4` | `[Spell B, Spell A2]`: hidden member kept in place, addition appended | A owner sees only `Spell A2`; A+B owner sees `Spell B` before `Spell A2`; B owner sees no member of the A list |
| Miracle list (`Editorial miracles`) | `Miracle A2` / `Editorial miracle` | `[Miracle B, Miracle A2]` | A owner sees only `Miracle A2` |
| Power list (`Editorial powers`) | `Power A2` / `Editorial power` | `[Power B, Power A2]` | A owner sees only `Power A2` |

Removed members still exist. Unlocking perks persist as canonical perk slugs next to a
retained hidden one; a list emptied of its last member saves as empty. Moving a perk from
a B group is denied to the A-only editor without any change and, for the A+B editor,
advances the perk and both groups (audited `relate` for the perk and the previous group),
so an older form of the previous group is stale. Duplicate, non-member, contradictory,
missing, wrong-category and out-of-scope selections fail with safe, identical messages
for the last three, without partial change; through the API the lookups offer only eligible
typed targets, and a mixed or stale multi-record move advances no revision.

### US4 parity checkpoint (T041, 2026-12-02)

`EditorialSecurityIT` (12 tests, suite `secured`, seeded per test because its
annotation-based WireMock issuer is only known after start) and
`EditorialApiContractIT` (19 tests) ran through the production chains: real OIDC
authorization-code callbacks, signed test JWTs validated by the resource server,
UMA exchanges and tickets from WireMock stubs, no permissive filter. Red first:
5 failures (browser UMA outage answered `403`, a refused browser exchange denied
the whole operation instead of granting nothing, a rejected bearer token had no
problem body, no operation telemetry); all green after T039. The combined
acceptance run (551 tests, 0 failures, 0 Checkstyle violations) included the
reader characterization replay, DRM differential and web UI differential suites.

| Identity | Spells found (API = browser) | Read, validate, preview, save |
|---|---|---|
| Chief | 3–8 | all allowed, including the unresolved legacy record |
| A-only | 4 | `404` on both surfaces for marker-free A+B (5), A+B with markers (6) and A with positive/negated B markers (7); a B marker of either polarity is `403` |
| A+B | 4–7 | allowed; saving a negated B marker on the marker-free shared record succeeds |
| Non-editor / unknown publication role | — | API `403`; browser callback `401` / every page `403` |
| Role without UMA permission | none | empty search and `404` (RPT without permission, refused browser exchange); plain token gets the same UMA challenge for hidden, missing and visible records |
| Permission service down | — | `503` on both surfaces without draft; an RPT still works |

Expired credentials are rejected (`401`, no redirect); a draft opened before the
browser deadline is redirected to sign-in on save, and renewed claims without the
role return `404` for save and preview without echoing it. Readers saw the same
responses anonymously, with an admin bearer token and with an admin session, and
`/login` stayed available. Logs carried no draft text, source, token or subject;
`torg.codex.editorial.operations` (`operation`, `area`, `outcome`) and ECS events
recorded the results. US5 rendering parity remains with its own checkpoint.

## End-to-end scenario

Use the [behavior contract](contracts/editorial-behavior.md) and [REST contract](contracts/admin-catalog.openapi.yaml). Configure a local Keycloak realm using test-only credentials, a separate admin browser client and API audience, and short-lived roles-bearing credentials. Create two synthetic publications `fixture-a`/`fixture-b` and identities for chief (`ROLE_CHIEF_EDITOR`), A-only (`ROLE_EDITOR_fixture-a`), A+B (both publication roles), and non-editor (neither role form). Provide a free-tier record with both positive and negative B conditions, a paid-only A record, shared A+B records with and without DRM markers, and one example of each collection type. Provision both role-backed publication permissions needed to edit the free-tier example; include a role without its corresponding UMA scope in the denial fixtures.

| Action | Expected outcome |
|---|---|
| Open `/admin` and a normal Codex page without admin sign-in | Only `/admin` prompts for OIDC. Reader anonymous access and DriveThruRPG sign-in still work. |
| Call admin operations with no token, a reader credential, a wrong-audience or expired token, or an ID token. Then exercise the plain access-token UMA challenge and retry with an RPT | Invalid credentials get programmatic denials. A scoped role alone does not grant source or write access. A valid RPT with the same permissions as the browser session produces the same authorized results. Challenges do not reveal hidden records or required marker publications. |
| As A-only and A+B editors, search for, read, validate, and try to save A+B records with and without DRM markers, and an A record with a B marker | A-only sees no editorial result on either surface, including browser preview. A+B sees all source, regardless of reader ownership. A-only can still edit a marker-free A-only record. |
| POST a permitted draft to the API, then submit it with an invalid condition and with a browser-only ownership parameter | Valid input returns `{"valid":true}` without saving or rendering. Invalid changes return safe errors; browser-only parameters are rejected. |
| In US5, insert positive and negative B markers, then toggle the separate browser preview between non-owner and owner | Both passages stay unchanged in the Markdown source. Each preview displays only the applicable passage, matching its ordinary reader view of the saved record. Simulation cannot access related records or alter a reader session. A B marker submitted by an A-only editor is denied on either surface. |
| Change unrelated Markdown, refresh the preview, and save and reopen | Untouched Codex markup survives exactly. Preview on its own does not write or replace the draft, and there is no client-rendered or locally stored preview fallback. |
| Create a publication as chief, add a paid entry, edit one record of every category, and update the four collection types | Data and audit survive reopening. Membership changes never delete catalog entries or expose reader-inaccessible members. Rename a target and confirm existing links and slug-backed references still work. |
| Open the same record twice; save one copy and submit the old revision | No overwrite or partial change. The still-authorized editor can reconcile the stale draft. |
| Remove an OIDC role while a browser session and API credential are valid; exercise expiry and renew without that role | The old role need not disappear immediately. Expired credentials cannot authorize access; activity alone cannot extend the browser's role snapshot. Renewed credentials without the role cannot read, validate, preview, or save the restricted draft, and denial does not echo protected source. Reader state is unchanged. |
| Inspect audit and account lifecycle using the documented operational access with a test clock | Authorized reviewers see actor UUID, target, time, action and revision; editors cannot read the audit via either surface. Verify one unique identity row per `(issuer, subject)`. Run the account jobs with `--torg.codex.job=<name>`. Closing the synthetic account blocks editorial use, and the mapping and audit remain until the three-year deadline. Verify deletion together at the deadline unless retention is on hold, with no change to catalog records. |

For SC-001, give five representative editors the same kind of pre-seeded correction without coaching. Record first-attempt completion and elapsed time per editor; at least four must locate, format with the toolbar, preview, save, and reopen the entry within three minutes.
